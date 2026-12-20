package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.ChapterDraftDto
import org.akbo.albedo.novels.data.novels.ManuscriptChapterDto
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.domain.novels.ContentError

/** A confirmation the editor is waiting for. */
enum class EditorConfirm { PUBLISH, UNPUBLISH }

/** Where leaving the editor stands. */
enum class LeaveState {
    STAY,

    /** Saving before leaving. */
    SAVING,

    /** The save failed: the writer is asked whether to leave anyway. */
    ASK,

    /** The screen may close. */
    LEFT,
}

/** The chapter changed elsewhere: both versions, so the writer can choose. */
data class ConflictState(
    /** The version on the server, once loaded. */
    val server: ChapterDraftDto? = null,
    val loading: Boolean = true,
    val error: ContentError? = null,
)

sealed interface EditorMessage {
    data class Published(
        val changes: Boolean,
    ) : EditorMessage

    data object Unpublished : EditorMessage

    /** Publishing needs the text on the server first. */
    data object SaveFirst : EditorMessage

    data object PublishBlocked : EditorMessage

    data object TitleRequired : EditorMessage

    data object BodyRequired : EditorMessage

    data class ActionFailed(
        val action: EditorConfirm,
        val error: ContentError,
    ) : EditorMessage

    /** The saved version is loaded; the writer's text is kept on the device to restore. */
    data object LoadedSaved : EditorMessage
}

data class EditorState(
    val status: PageStatus = PageStatus.LOADING,
    val loadError: ContentError? = null,
    val title: String = "",
    val body: String = "",
    /** The chapter as the service last described it (status, pending changes). */
    val chapter: ChapterDraftDto? = null,
    val novel: ManuscriptDto? = null,
    val save: SaveState = SaveState(),
    /** Unsaved text from an earlier session, offered for restoring. */
    val offered: LocalDraft? = null,
    val conflict: ConflictState? = null,
    val confirm: EditorConfirm? = null,
    /** A publish or unpublish (or the save before it) is running. */
    val busy: Boolean = false,
    val message: EditorMessage? = null,
    val leave: LeaveState = LeaveState.STAY,
    /** The title was left blank; the previous title is kept until one is entered. */
    val titleBlank: Boolean = false,
) {
    val chapterState: ChapterState?
        get() = chapter?.let { Chapters.state(it.isPublished, it.hasUnpublishedChanges) }

    val takenDown: Boolean get() = novel?.isTakenDown == true
}

/**
 * The chapter editor, free of Android so it runs in unit tests: loads the working draft, saves it
 * through a [ChapterSaver], offers unsaved text kept on the device, resolves conflicts, publishes
 * (saving first, then asking) and guards leaving.
 */
class ChapterEditorController(
    private val scope: CoroutineScope,
    private val loadChapter: suspend () -> ApiResult<ChapterDraftDto>,
    private val loadNovel: suspend () -> ApiResult<ManuscriptDto>,
    private val save: suspend (SaveRequest) -> ApiResult<ChapterDraftDto>,
    private val publishChapter: suspend () -> ApiResult<ManuscriptChapterDto>,
    private val unpublishChapter: suspend () -> ApiResult<ManuscriptChapterDto>,
    private val copies: LocalCopies?,
    private val storageKey: String,
    private val now: () -> Long = System::currentTimeMillis,
    private val autosaveDelay: Long = ChapterSaver.AUTOSAVE_DELAY,
    private val retryDelay: (Int) -> Long = ChapterSaver::backoff,
    private val localCopyDelay: Long = LOCAL_COPY_DELAY,
) {
    private val mutableState = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = mutableState.asStateFlow()

    private var saver: ChapterSaver? = null
    private var titleFocused = false
    private var copyJob: Job? = null
    private var loadSequence = 0L

    fun load() {
        val current = ++loadSequence
        mutableState.update { it.copy(status = PageStatus.LOADING, loadError = null) }
        scope.launch {
            val (chapter, novel) =
                coroutineScope {
                    val chapterAnswer = async { loadChapter() }
                    val novelAnswer = async { loadNovel() }
                    chapterAnswer.await() to novelAnswer.await()
                }
            if (current != loadSequence) return@launch
            when (chapter) {
                is ApiResult.Failure ->
                    mutableState.update {
                        it.copy(status = PageStatus.ERROR, loadError = ContentError.of(chapter.failure))
                    }
                is ApiResult.Success -> {
                    val draft = chapter.value
                    val saver = saver ?: newSaver(draft).also { saver = it }
                    saver.reset(SavedDraft(draft.title, draft.body, draft.updatedAt))
                    mutableState.update {
                        it.copy(
                            status = PageStatus.READY,
                            title = draft.title,
                            body = draft.body,
                            chapter = draft,
                            novel = (novel as? ApiResult.Success)?.value ?: it.novel,
                        )
                    }
                    val offered = saver.takeOfferedCopy(EditorText(draft.title, draft.body))
                    mutableState.update { it.copy(offered = offered) }
                }
            }
        }
    }

    private fun newSaver(draft: ChapterDraftDto): ChapterSaver =
        ChapterSaver(
            scope = scope,
            send = save,
            text = { mutableState.value.let { EditorText(it.title, it.body) } },
            draft = SavedDraft(draft.title, draft.body, draft.updatedAt),
            copies = copies,
            storageKey = storageKey,
            titleReady = { !titleFocused },
            onState = { save -> mutableState.update { it.copy(save = save) } },
            onSaved = { saved -> mutableState.update { it.copy(chapter = saved) } },
            onConflict = ::loadConflict,
            now = now,
            autosaveDelay = autosaveDelay,
            retryDelay = retryDelay,
        )

    fun editTitle(title: String) {
        mutableState.update { it.copy(title = title, titleBlank = false) }
        edited()
    }

    fun editBody(body: String) {
        mutableState.update { it.copy(body = body) }
        edited()
    }

    private fun edited() {
        saver?.edit()
        // Keep a copy on the device shortly after typing stops, so a crash or a killed process loses nothing.
        copyJob?.cancel()
        copyJob =
            scope.launch {
                delay(localCopyDelay)
                saver?.persistLocal()
            }
    }

    /** The title field gained or lost focus; leaving it saves the title (readers see titles at once). */
    fun titleFocus(focused: Boolean) {
        val wasFocused = titleFocused
        titleFocused = focused
        if (!wasFocused || focused) return
        if (mutableState.value.title.isBlank()) {
            mutableState.update { it.copy(titleBlank = true) }
            return
        }
        saver?.request(includeTitle = true)
    }

    /** Saves again now (after an error, or while waiting to retry). */
    fun retrySave() {
        saver?.request(includeTitle = true)
    }

    fun restoreOffered() {
        val copy = mutableState.value.offered ?: return
        mutableState.update { it.copy(title = copy.title.ifBlank { it.title }, body = copy.body, offered = null) }
        saver?.settleOfferedCopy()
        edited()
    }

    fun discardOffered() {
        mutableState.update { it.copy(offered = null) }
        saver?.settleOfferedCopy()
    }

    private fun loadConflict() {
        mutableState.update { it.copy(conflict = ConflictState()) }
        scope.launch {
            val result = loadChapter()
            mutableState.update { state ->
                val conflict = state.conflict ?: return@update state
                when (result) {
                    is ApiResult.Success -> state.copy(conflict = conflict.copy(server = result.value, loading = false))
                    is ApiResult.Failure ->
                        state.copy(conflict = conflict.copy(loading = false, error = ContentError.of(result.failure)))
                }
            }
        }
    }

    /** "Keep my text": saved again without the conflict check. */
    fun keepMine() {
        val saver = saver ?: return
        mutableState.update { it.copy(conflict = null) }
        scope.launch { saver.overwrite() }
    }

    /** "Load the saved version": the writer's text stays on the device as a copy to restore. */
    fun loadSaved() {
        val saver = saver ?: return
        val server = mutableState.value.conflict?.server
        if (server == null) {
            // Not loaded yet (or failed): load the chapter again.
            val copy = saver.offerCurrentText()
            mutableState.update { it.copy(conflict = null) }
            load()
            copy?.let { mutableState.update { state -> state.copy(message = EditorMessage.LoadedSaved) } }
            return
        }
        val copy = saver.offerCurrentText()
        saver.reset(SavedDraft(server.title, server.body, server.updatedAt))
        mutableState.update {
            it.copy(
                title = server.title,
                body = server.body,
                chapter = server,
                conflict = null,
                offered = copy,
                message = if (copy != null) EditorMessage.LoadedSaved else null,
            )
        }
    }

    /** Publish or Publish changes: saves first, then asks. */
    fun publish() {
        val saver = saver ?: return
        val state = mutableState.value
        if (state.busy) return
        if (state.takenDown) {
            mutableState.update { it.copy(message = EditorMessage.PublishBlocked) }
            return
        }
        if (state.title.isBlank()) {
            mutableState.update { it.copy(message = EditorMessage.TitleRequired, titleBlank = true) }
            return
        }
        mutableState.update { it.copy(busy = true, message = null) }
        scope.launch {
            val saved =
                try {
                    saver.flush()
                } finally {
                    mutableState.update { it.copy(busy = false) }
                }
            mutableState.update {
                if (saved) it.copy(confirm = EditorConfirm.PUBLISH) else it.copy(message = EditorMessage.SaveFirst)
            }
        }
    }

    fun unpublish() {
        if (mutableState.value.busy) return
        mutableState.update { it.copy(confirm = EditorConfirm.UNPUBLISH, message = null) }
    }

    fun dismissConfirm() {
        mutableState.update { it.copy(confirm = null) }
    }

    /** The writer confirmed [EditorState.confirm]. */
    fun confirm() {
        val saver = saver ?: return
        val action = mutableState.value.confirm ?: return
        val changes = mutableState.value.chapterState == ChapterState.CHANGES
        mutableState.update { it.copy(confirm = null, busy = true) }
        scope.launch {
            val result =
                try {
                    saver.runAction(
                        requireSaved = action == EditorConfirm.PUBLISH,
                        updatedAtOf = { chapter: ManuscriptChapterDto -> chapter.updatedAt },
                    ) { if (action == EditorConfirm.PUBLISH) publishChapter() else unpublishChapter() }
                } finally {
                    mutableState.update { it.copy(busy = false) }
                }
            when (result) {
                is ActionResult.Done -> {
                    val model = result.value
                    mutableState.update { state ->
                        state.copy(
                            chapter =
                                state.chapter?.copy(
                                    status = model.status,
                                    hasUnpublishedChanges = model.hasUnpublishedChanges,
                                    updatedAt = model.updatedAt,
                                    publishedAt = model.publishedAt,
                                    lastPublishedAt = model.lastPublishedAt,
                                    publishedVersion = model.publishedVersion,
                                ),
                            message =
                                if (action == EditorConfirm.PUBLISH) {
                                    EditorMessage.Published(changes)
                                } else {
                                    EditorMessage.Unpublished
                                },
                        )
                    }
                    reloadNovel()
                }
                ActionResult.Unsaved -> mutableState.update { it.copy(message = EditorMessage.SaveFirst) }
                is ActionResult.Failed -> failed(action, result.failure)
            }
        }
    }

    private fun failed(
        action: EditorConfirm,
        failure: ApiFailure,
    ) {
        val http = failure as? ApiFailure.Http
        val message =
            when {
                action == EditorConfirm.PUBLISH && http?.status == CONFLICT -> EditorMessage.PublishBlocked
                action == EditorConfirm.PUBLISH && http?.status == BAD_REQUEST && http.field == "title" ->
                    EditorMessage.TitleRequired
                action == EditorConfirm.PUBLISH && http?.status == BAD_REQUEST && http.field == "body" ->
                    EditorMessage.BodyRequired
                else -> EditorMessage.ActionFailed(action, ContentError.of(failure))
            }
        mutableState.update { it.copy(message = message) }
        if (message == EditorMessage.PublishBlocked) reloadNovel()
    }

    private fun reloadNovel() {
        scope.launch {
            val result = loadNovel()
            if (result is ApiResult.Success) mutableState.update { it.copy(novel = result.value) }
        }
    }

    fun dismissMessage() {
        mutableState.update { it.copy(message = null) }
    }

    /** Back: leaves at once when everything is saved; otherwise saves, then asks if that failed. */
    fun leave() {
        val saver = saver
        if (saver == null || saver.isClean()) {
            mutableState.update { it.copy(leave = LeaveState.LEFT) }
            return
        }
        if (mutableState.value.leave == LeaveState.SAVING) return
        mutableState.update { it.copy(leave = LeaveState.SAVING) }
        scope.launch {
            val saved = saver.flush()
            mutableState.update { it.copy(leave = if (saved) LeaveState.LEFT else LeaveState.ASK) }
        }
    }

    /** Leaves with unsaved text; it stays on the device and is offered next time. */
    fun leaveAnyway() {
        saver?.persistLocal()
        mutableState.update { it.copy(leave = LeaveState.LEFT) }
    }

    fun stay() {
        mutableState.update { it.copy(leave = LeaveState.STAY) }
    }

    /** The app went to the background: keep a copy now and save. */
    fun onBackground() {
        val saver = saver ?: return
        saver.persistLocal()
        if (saver.hasChanges()) saver.request()
    }

    /** The screen is gone: unsaved text stays on the device; answers still on their way are ignored. */
    fun close() {
        copyJob?.cancel()
        saver?.let {
            it.persistLocal()
            it.dispose()
        }
    }

    companion object {
        const val LOCAL_COPY_DELAY = 750L
        private const val BAD_REQUEST = 400
        private const val CONFLICT = 409
    }
}
