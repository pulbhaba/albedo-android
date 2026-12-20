package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.ManuscriptChapterDto
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.domain.novels.ContentError

/** A chapter action from the chapter list. */
enum class ChapterAction {
    PUBLISH,
    UNPUBLISH,
    DELETE,
}

/** The result of an action, shown once. */
sealed interface DashboardMessage {
    /** The action worked; readers see the change (or the chapter is gone). */
    data class Done(
        val action: ChapterAction,
        val title: String,
        val changes: Boolean = false,
    ) : DashboardMessage

    data class ActionFailed(
        val action: ChapterAction,
        val title: String,
        val error: ContentError,
    ) : DashboardMessage

    /** Publishing was refused because the novel is taken down; the novel was loaded again. */
    data object PublishBlocked : DashboardMessage

    /** Publishing needs a title. */
    data object TitleRequired : DashboardMessage

    /** Publishing needs some text. */
    data object BodyRequired : DashboardMessage

    data class CreateFailed(
        val error: ContentError,
    ) : DashboardMessage

    /** The new order was refused; the list is back in the old order. */
    data class ReorderFailed(
        val error: ContentError,
    ) : DashboardMessage

    /** A chapter moved; for screen readers. */
    data class Moved(
        val title: String,
        val position: Int,
    ) : DashboardMessage
}

enum class PageStatus { LOADING, ERROR, READY }

data class DashboardState(
    val status: PageStatus = PageStatus.LOADING,
    val novel: ManuscriptDto? = null,
    val chapters: List<ManuscriptChapterDto> = emptyList(),
    val error: ContentError? = null,
    val refreshing: Boolean = false,
    val refreshError: ContentError? = null,
    /** Chapters with an action on its way. */
    val busy: Set<String> = emptySet(),
    val creating: Boolean = false,
    /** A new order is being saved; moving waits until it answers. */
    val reordering: Boolean = false,
    val message: DashboardMessage? = null,
    /** A chapter was created; the screen opens it once. */
    val openChapter: String? = null,
) {
    val takenDown: Boolean get() = novel?.isTakenDown == true
}

/**
 * The novel's page for its author: the novel and its chapters, with New chapter, reorder, publish,
 * unpublish and delete. Free of Android so it runs in unit tests.
 *
 * - A refresh keeps what is shown and reports a failure as a notice; answers to an older load are
 *   dropped, and a load that overlapped a finished write is sent again.
 * - A write is applied only when the service confirms it: a failed one is reported and never shown
 *   as done. A refused reorder puts the chapters back in their old order.
 * - Publishing while the novel is taken down is refused (`409`): the novel is loaded again, so the
 *   takedown notice shows, and the reason is explained.
 * - Coroutine cancellation (the screen closing) is silent.
 */
class NovelDashboardController(
    private val scope: CoroutineScope,
    private val novelId: String,
    private val loadNovel: suspend (String) -> ApiResult<ManuscriptDto>,
    private val loadChapters: suspend (String) -> ApiResult<List<ManuscriptChapterDto>>,
    private val createChapter: suspend (String) -> ApiResult<ManuscriptChapterDto>,
    private val reorder: suspend (String, List<String>) -> ApiResult<List<ManuscriptChapterDto>>,
    private val publish: suspend (String, String) -> ApiResult<ManuscriptChapterDto>,
    private val unpublish: suspend (String, String) -> ApiResult<ManuscriptChapterDto>,
    private val deleteChapter: suspend (String, String) -> ApiResult<Unit>,
    /** A chapter delete was confirmed: its unsaved copies on the device can go. */
    private val onChapterDeleted: (String) -> Unit = {},
) {
    private val mutableState = MutableStateFlow(DashboardState())
    val state: StateFlow<DashboardState> = mutableState.asStateFlow()

    private var loadJob: Job? = null
    private var sequence = 0L

    /** Counts novel-only reloads; an older answer never replaces a newer one. */
    private var novelReloads = 0L

    /** Bumped when a write finishes, so loads that overlapped it are sent again. */
    private var writes = 0L

    fun load() {
        mutableState.update { it.copy(status = PageStatus.LOADING, error = null, refreshError = null) }
        start()
    }

    /** [userRefresh] shows the indicator; otherwise the screen came back and a running load is enough. */
    fun refresh(userRefresh: Boolean) {
        if (mutableState.value.status != PageStatus.READY) {
            if (loadJob?.isActive != true) load()
            return
        }
        if (!userRefresh && loadJob?.isActive == true) return
        mutableState.update { it.copy(refreshing = userRefresh || it.refreshing) }
        start()
    }

    private fun start() {
        loadJob?.cancel()
        val current = ++sequence
        loadJob =
            scope.launch {
                var answers: Pair<ApiResult<ManuscriptDto>, ApiResult<List<ManuscriptChapterDto>>>
                do {
                    val writesBefore = writes
                    answers =
                        coroutineScope {
                            val novelAnswer = async { loadNovel(novelId) }
                            val chaptersAnswer = async { loadChapters(novelId) }
                            novelAnswer.await() to chaptersAnswer.await()
                        }
                    if (current != sequence) return@launch
                } while (writesBefore != writes)
                apply(answers.first, answers.second)
            }
    }

    private fun apply(
        novel: ApiResult<ManuscriptDto>,
        chapters: ApiResult<List<ManuscriptChapterDto>>,
    ) {
        mutableState.update { state ->
            if (novel is ApiResult.Success && chapters is ApiResult.Success) {
                // A reorder on its way keeps its order until it answers.
                val loaded = Chapters.sorted(chapters.value)
                state.copy(
                    status = PageStatus.READY,
                    novel = novel.value,
                    chapters =
                        if (state.reordering) {
                            Chapters.inOrder(
                                loaded,
                                state.chapters.map { it.chapterId },
                            )
                        } else {
                            loaded
                        },
                    error = null,
                    refreshing = false,
                    refreshError = null,
                )
            } else {
                val failure = (novel as? ApiResult.Failure ?: chapters as ApiResult.Failure).failure
                val error = ContentError.of(failure)
                if (state.status == PageStatus.READY && error != ContentError.NotFound) {
                    state.copy(refreshing = false, refreshError = error)
                } else {
                    // A novel that is gone (deleted elsewhere) cannot stay on screen.
                    state.copy(status = PageStatus.ERROR, error = error, refreshing = false)
                }
            }
        }
    }

    /** Loads only the novel again (counts and status change with chapter actions). */
    private fun reloadNovel() {
        val current = sequence
        // Several actions can reload the novel at once; only the latest answer counts.
        val reload = ++novelReloads
        scope.launch {
            val result = loadNovel(novelId)
            if (current != sequence || reload != novelReloads || result !is ApiResult.Success) return@launch
            mutableState.update { it.copy(novel = result.value) }
        }
    }

    fun dismissRefreshError() {
        mutableState.update { it.copy(refreshError = null) }
    }

    fun dismissMessage() {
        mutableState.update { it.copy(message = null) }
    }

    fun chapterOpened() {
        mutableState.update { it.copy(openChapter = null) }
    }

    /** Appends a new chapter and asks the screen to open it. */
    fun newChapter() {
        // Waits for a reorder: the saved order must list every chapter, so none may appear meanwhile.
        if (mutableState.value.creating || mutableState.value.reordering) return
        mutableState.update { it.copy(creating = true, message = null) }
        scope.launch {
            val result =
                try {
                    createChapter(novelId)
                } finally {
                    writes++
                    mutableState.update { it.copy(creating = false) }
                }
            when (result) {
                is ApiResult.Success ->
                    mutableState.update { state ->
                        val chapters =
                            state.chapters.filterNot { it.chapterId == result.value.chapterId } + result.value
                        state.copy(chapters = Chapters.sorted(chapters), openChapter = result.value.chapterId)
                    }
                is ApiResult.Failure ->
                    mutableState.update {
                        it.copy(
                            message = DashboardMessage.CreateFailed(ContentError.of(result.failure)),
                        )
                    }
            }
            reloadNovel()
        }
    }

    /**
     * Moves a chapter by [delta] places (up is negative) and saves the whole order. The list shows
     * the new order at once and goes back to the old one when the service refuses it. Moving waits
     * while an earlier order is being saved.
     */
    fun move(
        chapterId: String,
        delta: Int,
    ) {
        val state = mutableState.value
        // A reorder lists every chapter, so it waits for creates and chapter actions on their way.
        if (state.reordering || state.creating || state.busy.isNotEmpty() || state.status != PageStatus.READY) return
        val from = state.chapters.indexOfFirst { it.chapterId == chapterId }
        val to = from + delta
        if (from < 0 || to !in state.chapters.indices) return
        val before = state.chapters.map { it.chapterId }
        val moved = Chapters.renumbered(Chapters.move(state.chapters, from, to))
        val title = state.chapters[from].title
        mutableState.update {
            it.copy(chapters = moved, reordering = true, message = DashboardMessage.Moved(title, to + 1))
        }
        scope.launch {
            val result =
                try {
                    reorder(novelId, moved.map { it.chapterId })
                } finally {
                    writes++
                    mutableState.update { it.copy(reordering = false) }
                }
            mutableState.update { current ->
                when (result) {
                    is ApiResult.Success ->
                        current.copy(
                            // Only the order comes from the answer; each chapter keeps its newest state.
                            chapters = Chapters.afterReorder(result.value, current.chapters),
                        )
                    is ApiResult.Failure ->
                        current.copy(
                            chapters = Chapters.inOrder(current.chapters, before),
                            message = DashboardMessage.ReorderFailed(ContentError.of(result.failure)),
                        )
                }
            }
        }
    }

    /** Runs a confirmed action on one chapter; a second tap while it runs is ignored. */
    fun act(
        chapterId: String,
        action: ChapterAction,
    ) {
        val state = mutableState.value
        val chapter = state.chapters.firstOrNull { it.chapterId == chapterId } ?: return
        // Chapter actions wait while a new order is being saved (the screen disables them).
        if (chapterId in state.busy || state.reordering) return
        if (action == ChapterAction.PUBLISH && state.takenDown) {
            mutableState.update { it.copy(message = DashboardMessage.PublishBlocked) }
            return
        }
        val changes = Chapters.state(chapter) == ChapterState.CHANGES
        mutableState.update { it.copy(busy = it.busy + chapterId, message = null) }
        scope.launch {
            val result: ApiResult<ManuscriptChapterDto?> =
                try {
                    when (action) {
                        ChapterAction.PUBLISH -> publish(novelId, chapterId)
                        ChapterAction.UNPUBLISH -> unpublish(novelId, chapterId)
                        ChapterAction.DELETE ->
                            when (val deleted = deleteChapter(novelId, chapterId)) {
                                is ApiResult.Success -> ApiResult.Success(null)
                                is ApiResult.Failure -> deleted
                            }
                    }
                } finally {
                    writes++
                    mutableState.update { it.copy(busy = it.busy - chapterId) }
                }
            when (result) {
                is ApiResult.Success -> {
                    if (action == ChapterAction.DELETE) onChapterDeleted(chapterId)
                    mutableState.update { current ->
                        val updated = result.value
                        val chapters =
                            if (updated == null) {
                                Chapters.renumbered(current.chapters.filterNot { it.chapterId == chapterId })
                            } else {
                                current.chapters.map { if (it.chapterId == chapterId) updated else it }
                            }
                        current.copy(
                            chapters = chapters,
                            message = DashboardMessage.Done(action, chapter.title, changes),
                        )
                    }
                    reloadNovel()
                }
                is ApiResult.Failure -> failed(action, chapter, result.failure)
            }
        }
    }

    private fun failed(
        action: ChapterAction,
        chapter: ManuscriptChapterDto,
        failure: ApiFailure,
    ) {
        val http = failure as? ApiFailure.Http
        val message =
            when {
                action == ChapterAction.PUBLISH && http?.status == CONFLICT -> DashboardMessage.PublishBlocked
                action == ChapterAction.PUBLISH && http?.status == BAD_REQUEST && http.field == "title" ->
                    DashboardMessage.TitleRequired
                action == ChapterAction.PUBLISH && http?.status == BAD_REQUEST && http.field == "body" ->
                    DashboardMessage.BodyRequired
                else -> DashboardMessage.ActionFailed(action, chapter.title, ContentError.of(failure))
            }
        mutableState.update { it.copy(message = message) }
        // The novel or chapter changed elsewhere (taken down, deleted): show what the service has now.
        if (message == DashboardMessage.PublishBlocked || http?.status == NOT_FOUND) {
            refresh(userRefresh = false)
        }
    }

    private companion object {
        const val BAD_REQUEST = 400
        const val NOT_FOUND = 404
        const val CONFLICT = 409
    }
}
