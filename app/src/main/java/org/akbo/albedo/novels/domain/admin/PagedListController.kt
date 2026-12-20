package org.akbo.albedo.novels.domain.admin

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.admin.Paged
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.ListStatus

data class PagedListState<T, F>(
    val filters: F,
    val status: ListStatus = ListStatus.LOADING,
    val items: List<T> = emptyList(),
    /** Matches on the server across all pages. */
    val total: Int = 0,
    /** Why the first load failed (status [ListStatus.ERROR]). */
    val error: ContentError? = null,
    /** A pull to refresh is running over the shown list. */
    val refreshing: Boolean = false,
    /** A refresh failed; the list shown is the last one loaded. */
    val refreshError: ContentError? = null,
    val loadingMore: Boolean = false,
    val loadMoreError: ContentError? = null,
    /** Pages loaded so far (0-based index of the next page). */
    val pages: Int = 0,
) {
    val hasMore: Boolean get() = status == ListStatus.READY && items.size < total
}

/**
 * A searchable, paged administration list (users, moderated novels), free of Android so it runs in
 * unit tests.
 *
 * - Only the first load for a set of filters shows the loading and error states; a refresh keeps
 *   the list and reports a failure as a notice.
 * - Every load has a sequence number: answers to an older load or older filters are dropped, and a
 *   page that arrives after a newer load started is ignored.
 * - Load more appends the next page, skipping items already shown (by [keyOf]); an empty page means
 *   the total was out of date and stops offering more.
 * - Only a `204` or an explicit empty page is empty (the repository reads bodies strictly).
 * - Coming back to the screen keeps a loaded list ([resume]); an item changed elsewhere is updated
 *   in place with [replace], so loaded pages and the scroll position stay.
 * - Coroutine cancellation (the screen closing) is silent.
 */
class PagedListController<T, F>(
    private val scope: CoroutineScope,
    initialFilters: F,
    private val keyOf: (T) -> String,
    private val fetch: suspend (filters: F, page: Int) -> ApiResult<Paged<T>>,
) {
    private val mutableState = MutableStateFlow(PagedListState<T, F>(filters = initialFilters))
    val state: StateFlow<PagedListState<T, F>> = mutableState.asStateFlow()

    private var loadJob: Job? = null
    private var moreJob: Job? = null
    private var sequence = 0L

    private val loaded: Boolean
        get() = mutableState.value.status == ListStatus.READY || mutableState.value.status == ListStatus.EMPTY

    /** First load, or Try again after it failed. */
    fun load() {
        mutableState.update { it.copy(status = ListStatus.LOADING, error = null, refreshError = null) }
        start()
    }

    /** New filters start a new list; the same filters again change nothing. */
    fun setFilters(filters: F) {
        if (filters == mutableState.value.filters && (loaded || loadJob?.isActive == true)) return
        mutableState.update {
            it.copy(filters = filters, status = ListStatus.LOADING, items = emptyList(), total = 0, pages = 0)
        }
        start()
    }

    /** [userRefresh] is a pull to refresh; otherwise the screen came back and a running load is enough. */
    fun refresh(userRefresh: Boolean) {
        if (!loaded) {
            if (loadJob?.isActive != true) load()
            return
        }
        if (!userRefresh && loadJob?.isActive == true) return
        mutableState.update { it.copy(refreshing = userRefresh || it.refreshing) }
        start()
    }

    /**
     * The screen came back (from a detail screen or another tab). A loaded list is kept as it is,
     * with its pages and scroll position; changes made elsewhere arrive through [replace]. Only a
     * list whose first load failed is tried again.
     */
    fun resume() {
        if (mutableState.value.status == ListStatus.ERROR && loadJob?.isActive != true) load()
    }

    /** Replaces one shown item with a newer copy (for example after a change on its detail screen). */
    fun replace(item: T) {
        val key = keyOf(item)
        mutableState.update { state -> state.copy(items = state.items.map { if (keyOf(it) == key) item else it }) }
    }

    private fun start() {
        loadJob?.cancel()
        moreJob?.cancel()
        val current = ++sequence
        val filters = mutableState.value.filters
        mutableState.update { it.copy(loadingMore = false, loadMoreError = null) }
        loadJob =
            scope.launch {
                val result = fetch(filters, 0)
                if (current != sequence) return@launch
                mutableState.update { state ->
                    when (result) {
                        is ApiResult.Success -> {
                            val items = result.value.items.distinctBy(keyOf)
                            state.copy(
                                status = if (items.isEmpty()) ListStatus.EMPTY else ListStatus.READY,
                                items = items,
                                total = if (items.isEmpty()) 0 else maxOf(result.value.total, items.size),
                                pages = 1,
                                error = null,
                                refreshing = false,
                                refreshError = null,
                            )
                        }
                        is ApiResult.Failure -> {
                            val error = ContentError.of(result.failure)
                            if (state.status == ListStatus.READY || state.status == ListStatus.EMPTY) {
                                state.copy(refreshing = false, refreshError = error)
                            } else {
                                state.copy(
                                    status = ListStatus.ERROR,
                                    error = error,
                                    items = emptyList(),
                                    refreshing = false,
                                )
                            }
                        }
                    }
                }
            }
    }

    /** The next page, appended; an item already shown is not repeated. A second call while one runs is ignored. */
    fun loadMore() {
        val current = mutableState.value
        if (!current.hasMore || current.loadingMore || loadJob?.isActive == true) return
        val startedOn = sequence
        mutableState.update { it.copy(loadingMore = true, loadMoreError = null) }
        moreJob =
            scope.launch {
                val result = fetch(current.filters, current.pages)
                if (startedOn != sequence) return@launch
                mutableState.update { state ->
                    when (result) {
                        is ApiResult.Success -> {
                            val known = state.items.map(keyOf).toSet()
                            val added =
                                result.value.items
                                    .filter { keyOf(it) !in known }
                                    .distinctBy(keyOf)
                            val items = state.items + added
                            val total =
                                if (result.value.items.isEmpty()) items.size else maxOf(result.value.total, items.size)
                            state.copy(items = items, total = total, pages = state.pages + 1, loadingMore = false)
                        }
                        is ApiResult.Failure ->
                            state.copy(loadingMore = false, loadMoreError = ContentError.of(result.failure))
                    }
                }
            }
    }

    fun dismissRefreshError() {
        mutableState.update { it.copy(refreshError = null) }
    }
}
