package org.akbo.albedo.novels.domain.admin

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.admin.ModeratedNovelDto
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.writer.PageStatus

/** The confirmation dialog of a moderation action. */
sealed interface ModerationDialog {
    /** Take down, or change the reason of a novel already taken down ([changing]). */
    data class Takedown(
        val reason: String,
        val changing: Boolean,
        /** Shown once the administrator tried to send an invalid reason. */
        val problem: ModerationProblem? = null,
    ) : ModerationDialog

    data object Restore : ModerationDialog
}

/** A confirmed moderation action, shown once. */
enum class ModerationDone { TAKEN_DOWN, REASON_CHANGED, RESTORED }

data class ModeratedNovelState(
    val status: PageStatus = PageStatus.LOADING,
    val novel: ModeratedNovelDto? = null,
    val error: ContentError? = null,
    val refreshing: Boolean = false,
    val refreshError: ContentError? = null,
    val dialog: ModerationDialog? = null,
    /** The action is on its way; the dialog's buttons wait. */
    val acting: Boolean = false,
    /** Why the last action was refused; shown in the open dialog. */
    val actionError: AdminError? = null,
    val done: ModerationDone? = null,
)

/**
 * One moderated novel: its state, the last administrator's action, its published chapters, and
 * Take down (with a 1–500 character reason), Change reason and Restore, each confirmed in a dialog.
 * Free of Android so it runs in unit tests.
 *
 * - The novel shows the service's answer only: a refused action keeps the dialog open with the
 *   reason, and the novel as it was. A second submit while one is on its way is ignored.
 * - A refresh keeps the novel shown; answers to an older load are dropped, and a load that
 *   overlapped a finished action is sent again.
 * - Coroutine cancellation (the screen closing) is silent.
 */
class ModeratedNovelController(
    private val scope: CoroutineScope,
    private val novelId: String,
    private val loadNovel: suspend (String) -> ApiResult<ModeratedNovelDto>,
    private val takedown: suspend (String, String) -> ApiResult<ModeratedNovelDto>,
    private val restore: suspend (String) -> ApiResult<ModeratedNovelDto>,
    /** The service confirmed an action; lists showing this novel can update its row. */
    private val onChanged: (ModeratedNovelDto) -> Unit = {},
) {
    private val mutableState = MutableStateFlow(ModeratedNovelState())
    val state: StateFlow<ModeratedNovelState> = mutableState.asStateFlow()

    private var loadJob: Job? = null
    private var sequence = 0L
    private var writes = 0L

    fun load() {
        mutableState.update { it.copy(status = PageStatus.LOADING, error = null, refreshError = null) }
        start()
    }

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
                var result: ApiResult<ModeratedNovelDto>
                do {
                    val writesBefore = writes
                    result = loadNovel(novelId)
                    if (current != sequence) return@launch
                } while (writesBefore != writes)
                mutableState.update { state ->
                    when (result) {
                        is ApiResult.Success ->
                            state.copy(
                                status = PageStatus.READY,
                                novel = result.value,
                                error = null,
                                refreshing = false,
                                refreshError = null,
                            )
                        is ApiResult.Failure -> {
                            val error = ContentError.of(result.failure)
                            if (state.status == PageStatus.READY && error != ContentError.NotFound) {
                                state.copy(refreshing = false, refreshError = error)
                            } else {
                                state.copy(status = PageStatus.ERROR, error = error, refreshing = false, dialog = null)
                            }
                        }
                    }
                }
            }
    }

    /** Opens the takedown dialog; a novel already taken down starts from its current reason. */
    fun openTakedown() {
        val state = mutableState.value
        val novel = state.novel ?: return
        if (state.dialog != null || state.acting) return
        val changing = novel.isTakenDown
        val reason = if (changing) novel.moderation.reason.orEmpty() else ""
        mutableState.update {
            it.copy(dialog = ModerationDialog.Takedown(reason, changing), actionError = null, done = null)
        }
    }

    fun openRestore() {
        val state = mutableState.value
        if (state.novel?.isTakenDown != true || state.dialog != null || state.acting) return
        mutableState.update { it.copy(dialog = ModerationDialog.Restore, actionError = null, done = null) }
    }

    fun editReason(reason: String) {
        mutableState.update { state ->
            val dialog = state.dialog as? ModerationDialog.Takedown ?: return@update state
            // A shown problem follows the text, so it clears as soon as the reason is fixed.
            val problem = dialog.problem?.let { ModerationRules.reasonProblem(reason) }
            state.copy(dialog = dialog.copy(reason = reason, problem = problem))
        }
    }

    /** Closing the dialog waits while its action is on its way. */
    fun dismissDialog() {
        if (mutableState.value.acting) return
        mutableState.update { it.copy(dialog = null, actionError = null) }
    }

    fun doneShown() {
        mutableState.update { it.copy(done = null) }
    }

    fun dismissRefreshError() {
        mutableState.update { it.copy(refreshError = null) }
    }

    /** Sends the open dialog's action. */
    fun confirm() {
        val state = mutableState.value
        if (state.acting) return
        val dialog = state.dialog ?: return
        val action: suspend () -> ApiResult<ModeratedNovelDto>
        val done: ModerationDone
        when (dialog) {
            is ModerationDialog.Takedown -> {
                val problem = ModerationRules.reasonProblem(dialog.reason)
                if (problem != null) {
                    mutableState.update { it.copy(dialog = dialog.copy(problem = problem)) }
                    return
                }
                val reason = dialog.reason.trim()
                action = { takedown(novelId, reason) }
                done = if (dialog.changing) ModerationDone.REASON_CHANGED else ModerationDone.TAKEN_DOWN
            }
            ModerationDialog.Restore -> {
                action = { restore(novelId) }
                done = ModerationDone.RESTORED
            }
        }
        mutableState.update { it.copy(acting = true, actionError = null) }
        scope.launch {
            val result =
                try {
                    action()
                } finally {
                    writes++
                    mutableState.update { it.copy(acting = false) }
                }
            when (result) {
                is ApiResult.Success -> {
                    mutableState.update { current ->
                        // The action's answer has no chapter list; the chapters do not change with it.
                        val chapters = result.value.chapters ?: current.novel?.chapters
                        current.copy(
                            novel = result.value.copy(chapters = chapters),
                            dialog = null,
                            done = done,
                        )
                    }
                    onChanged(result.value)
                }
                is ApiResult.Failure -> {
                    val error = AdminError.of(result.failure)
                    mutableState.update { it.copy(actionError = error) }
                    // Gone for administrators (never published, or deleted): show that.
                    if (error == AdminError.NotFound) refresh(userRefresh = false)
                }
            }
        }
    }
}
