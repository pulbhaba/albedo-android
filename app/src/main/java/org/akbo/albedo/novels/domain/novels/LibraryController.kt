package org.akbo.albedo.novels.domain.novels

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.LibraryItemDto

/** A removal the server accepted; Undo adds the novel back at [index]. */
data class RemovedNovel(
    val item: LibraryItemDto,
    val index: Int,
)

/** A failed action, shown once as a message. */
sealed interface LibraryMessage {
    /** The removal failed; the novel is back in the list. */
    data class RemoveFailed(
        val title: String,
        val error: ContentError,
    ) : LibraryMessage

    /** Undo failed; the novel stays removed. */
    data class UndoFailed(
        val title: String,
        val error: ContentError,
    ) : LibraryMessage

    /** "Start reading" could not find the first chapter. */
    data class StartFailed(
        val error: ContentError,
    ) : LibraryMessage
}

/** Where the library asks to go after an action that had to ask the server first. */
sealed interface LibraryNavigation {
    data class OpenReader(
        val novelId: String,
        val chapterId: String,
    ) : LibraryNavigation

    data class OpenNovel(
        val novelId: String,
    ) : LibraryNavigation
}

data class LibraryState(
    val status: ListStatus = ListStatus.LOADING,
    val items: List<LibraryItemDto> = emptyList(),
    /** Why the first load failed (status [ListStatus.ERROR]). */
    val error: ContentError? = null,
    /** A pull to refresh is running over the shown list. */
    val refreshing: Boolean = false,
    /** A refresh failed; the list shown is the last one loaded. */
    val refreshError: ContentError? = null,
    /** The last removal, while Undo is offered. */
    val undo: RemovedNovel? = null,
    val message: LibraryMessage? = null,
    /** The novel whose first chapter "Start reading" is looking up. */
    val opening: String? = null,
    val navigation: LibraryNavigation? = null,
    /** Novels whose Undo is still on its way; they cannot be removed until it finishes. */
    val restoring: Set<String> = emptySet(),
)

/**
 * The library list and its actions, free of Android so it runs in unit tests; the screen's
 * ViewModel drives it on its own scope.
 *
 * - A refresh keeps the shown list and reports a failure as a notice; only the first load (or a
 *   retry after it failed) shows the loading and error states.
 * - Answers to an older load are dropped. An answer that started before a removal or Undo finished
 *   may not include it, so it is loaded again; novels whose removal is still on its way stay
 *   hidden and novels whose Undo is on its way stay shown.
 * - Removal is optimistic: the novel leaves the list at once and comes back at its place with a
 *   message when the request fails. Undo is offered only once the server removed it, works once,
 *   and is dropped when the screen is left ([leave]), so a novel never comes back on its own.
 * - Coroutine cancellation (the screen closing) is silent: nothing is restored or reported.
 */
class LibraryController(
    private val scope: CoroutineScope,
    private val fetch: suspend () -> ApiResult<List<LibraryItemDto>>,
    private val setInLibrary: suspend (novelId: String, inLibrary: Boolean) -> ApiResult<Unit>,
    /** The first published chapter's ID, or null when the novel has none. */
    private val firstChapter: suspend (novelId: String) -> ApiResult<String?>,
) {
    private val mutableState = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = mutableState.asStateFlow()

    private var loadJob: Job? = null
    private var loadSequence = 0L

    /** Bumped whenever a removal or Undo finishes, so loads that overlapped it are sent again. */
    private var writes = 0L

    /** Removals on their way: hidden from every answer until they finish. */
    private val removing = mutableMapOf<String, RemovedNovel>()

    /** Undos on their way: kept in every answer until they finish. */
    private val adding = mutableMapOf<String, RemovedNovel>()

    /** The list's order in the last answer (novel IDs, including novels being removed or added back). */
    private var order: List<String> = emptyList()

    /** Counts removals started; only the latest one may offer Undo. */
    private var removals = 0L

    /** Bumped by [leave]: results of actions started on an earlier visit no longer offer Undo or navigate. */
    private var visit = 0L

    private val loaded: Boolean
        get() = mutableState.value.status == ListStatus.READY || mutableState.value.status == ListStatus.EMPTY

    /** The first load, or Try again after it failed: shows the loading state. */
    fun load() {
        mutableState.update { it.copy(status = ListStatus.LOADING, error = null, refreshError = null) }
        startLoad()
    }

    /**
     * Loads again over the shown list. [userRefresh] is a pull to refresh (shows its indicator);
     * otherwise it is the screen coming back, which does nothing while a load is already running.
     */
    fun refresh(userRefresh: Boolean) {
        if (!loaded) {
            if (loadJob?.isActive != true) load()
            return
        }
        if (!userRefresh && loadJob?.isActive == true) return
        mutableState.update { it.copy(refreshing = userRefresh) }
        startLoad()
    }

    private fun startLoad() {
        loadJob?.cancel()
        val sequence = ++loadSequence
        loadJob =
            scope.launch {
                var result: ApiResult<List<LibraryItemDto>>
                do {
                    val writesBefore = writes
                    result = fetch()
                    if (sequence != loadSequence) return@launch
                    // A removal or Undo finished while this answer was on its way: it may predate it.
                } while (writesBefore != writes)
                apply(result)
            }
    }

    private fun apply(result: ApiResult<List<LibraryItemDto>>) {
        mutableState.update { current ->
            when (result) {
                is ApiResult.Success -> {
                    var nextOrder = result.value.map { it.novel.id }
                    (removing.keys + adding.keys).forEach { id ->
                        nextOrder = Library.keepInOrder(nextOrder, id, order)
                    }
                    order = nextOrder
                    var items = result.value.filterNot { it.novel.id in removing }
                    adding.values.forEach { items = Library.restore(items, it.item, it.index, order) }
                    current.copy(
                        status = statusOf(items),
                        items = items,
                        error = null,
                        refreshing = false,
                        refreshError = null,
                    )
                }
                is ApiResult.Failure -> {
                    val error = ContentError.of(result.failure)
                    if (current.status == ListStatus.READY || current.status == ListStatus.EMPTY) {
                        // Keep what is shown, with a notice that it may be out of date.
                        current.copy(refreshing = false, refreshError = error)
                    } else {
                        current.copy(status = ListStatus.ERROR, error = error, items = emptyList(), refreshing = false)
                    }
                }
            }
        }
    }

    fun dismissRefreshError() {
        mutableState.update { it.copy(refreshError = null) }
    }

    /** Removes the novel from the list at once and asks the server; a second tap is ignored. */
    fun remove(novelId: String) {
        val current = mutableState.value
        if (novelId in removing || novelId in adding) return
        val index = current.items.indexOfFirst { it.novel.id == novelId }
        if (index < 0) return
        val entry = RemovedNovel(current.items[index], index)
        val startedOn = visit
        val removal = ++removals
        removing[novelId] = entry
        mutableState.update {
            val items = Library.without(it.items, novelId)
            // A new removal replaces the Undo of the previous one.
            it.copy(items = items, status = statusOf(items), undo = null, message = null)
        }
        scope.launch {
            val result =
                try {
                    setInLibrary(novelId, false)
                } finally {
                    removing.remove(novelId)
                    writes++
                }
            mutableState.update {
                when (result) {
                    // Only the latest removal offers Undo, even when an earlier one finishes later.
                    is ApiResult.Success ->
                        if (startedOn == visit && removal == removals) it.copy(undo = entry) else it
                    is ApiResult.Failure -> {
                        val items = Library.restore(it.items, entry.item, entry.index, order)
                        it.copy(
                            items = items,
                            status = statusOf(items),
                            message =
                                LibraryMessage.RemoveFailed(entry.item.novel.title, ContentError.of(result.failure)),
                        )
                    }
                }
            }
        }
    }

    /** Adds the last removed novel back at its place; works once. */
    fun undo() {
        val entry = mutableState.value.undo ?: return
        val novelId = entry.item.novel.id
        if (novelId in adding || novelId in removing) return
        adding[novelId] = entry
        mutableState.update {
            val items = Library.restore(it.items, entry.item, entry.index, order)
            it.copy(
                items = items,
                status = statusOf(items),
                undo = null,
                message = null,
                restoring = adding.keys.toSet(),
            )
        }
        scope.launch {
            val result =
                try {
                    setInLibrary(novelId, true)
                } finally {
                    adding.remove(novelId)
                    writes++
                    mutableState.update { it.copy(restoring = adding.keys.toSet()) }
                }
            if (result is ApiResult.Failure) {
                mutableState.update {
                    val items = Library.without(it.items, novelId)
                    it.copy(
                        items = items,
                        status = statusOf(items),
                        message = LibraryMessage.UndoFailed(entry.item.novel.title, ContentError.of(result.failure)),
                    )
                }
            }
        }
    }

    /** The Undo offer timed out or was dismissed. */
    fun dismissUndo() {
        mutableState.update { it.copy(undo = null) }
    }

    fun dismissMessage() {
        mutableState.update { it.copy(message = null) }
    }

    /** "Start reading": looks up chapter 1, then asks to open it (or the novel page when there is none). */
    fun startReading(novelId: String) {
        if (mutableState.value.opening != null) return
        val startedOn = visit
        mutableState.update { it.copy(opening = novelId, message = null) }
        scope.launch {
            val result =
                try {
                    firstChapter(novelId)
                } finally {
                    mutableState.update { it.copy(opening = null) }
                }
            if (startedOn != visit) return@launch
            mutableState.update {
                when (result) {
                    is ApiResult.Success ->
                        it.copy(
                            navigation =
                                result.value?.let { chapterId -> LibraryNavigation.OpenReader(novelId, chapterId) }
                                    ?: LibraryNavigation.OpenNovel(novelId),
                        )
                    is ApiResult.Failure ->
                        it.copy(message = LibraryMessage.StartFailed(ContentError.of(result.failure)))
                }
            }
        }
    }

    fun navigationHandled() {
        mutableState.update { it.copy(navigation = null) }
    }

    /**
     * The screen was left (another tab, the novel page, the app in the background): the Undo offer
     * and pending messages end, and actions still on their way no longer offer Undo or navigate.
     */
    fun leave() {
        visit++
        mutableState.update { it.copy(undo = null, message = null, navigation = null) }
    }

    private fun statusOf(items: List<LibraryItemDto>): ListStatus =
        if (items.isEmpty()) ListStatus.EMPTY else ListStatus.READY
}
