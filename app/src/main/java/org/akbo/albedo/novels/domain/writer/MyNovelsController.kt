package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.data.novels.ManuscriptPage
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.ListStatus

data class MyNovelsState(
    val status: ListStatus = ListStatus.LOADING,
    val items: List<ManuscriptDto> = emptyList(),
    /** Novels on the server across all pages. */
    val total: Int = 0,
    /** Why the first load failed (status [ListStatus.ERROR]). */
    val error: ContentError? = null,
    /** A pull to refresh is running over the shown list. */
    val refreshing: Boolean = false,
    /** A refresh failed; the list shown is the last one loaded. */
    val refreshError: ContentError? = null,
    val loadingMore: Boolean = false,
    val loadMoreError: ContentError? = null,
) {
    val canLoadMore: Boolean get() = status == ListStatus.READY && items.size < total && !loadingMore
}

/**
 * The writer's novels (`GET /manuscripts`), free of Android so it runs in unit tests.
 *
 * Only the first load (or Try again after it failed) shows the loading and error states; a refresh
 * keeps the list and reports a failure as a notice. Answers to an older load are dropped, and a page
 * loaded after a newer refresh started is ignored. Coroutine cancellation is silent.
 */
class MyNovelsController(
    private val scope: CoroutineScope,
    private val fetch: suspend (offset: Int) -> ApiResult<ManuscriptPage>,
) {
    private val mutableState = MutableStateFlow(MyNovelsState())
    val state: StateFlow<MyNovelsState> = mutableState.asStateFlow()

    private var loadJob: Job? = null
    private var moreJob: Job? = null
    private var sequence = 0L

    private val loaded: Boolean
        get() = mutableState.value.status == ListStatus.READY || mutableState.value.status == ListStatus.EMPTY

    fun load() {
        mutableState.update { it.copy(status = ListStatus.LOADING, error = null, refreshError = null) }
        start()
    }

    /** [userRefresh] is a pull to refresh; otherwise the screen came back and a running load is enough. */
    fun refresh(userRefresh: Boolean) {
        if (!loaded) {
            if (loadJob?.isActive != true) load()
            return
        }
        if (!userRefresh && loadJob?.isActive == true) return
        mutableState.update { it.copy(refreshing = userRefresh) }
        start()
    }

    private fun start() {
        loadJob?.cancel()
        moreJob?.cancel()
        val current = ++sequence
        mutableState.update { it.copy(loadingMore = false, loadMoreError = null) }
        loadJob =
            scope.launch {
                val result = fetch(0)
                if (current != sequence) return@launch
                mutableState.update { state ->
                    when (result) {
                        is ApiResult.Success -> {
                            val items = result.value.items.distinctBy { it.id }
                            state.copy(
                                status = if (items.isEmpty()) ListStatus.EMPTY else ListStatus.READY,
                                items = items,
                                total = maxOf(result.value.total, items.size),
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

    /** The next page, appended; a novel already shown is not repeated. */
    fun loadMore() {
        val current = mutableState.value
        if (!current.canLoadMore || loadJob?.isActive == true) return
        val startedOn = sequence
        mutableState.update { it.copy(loadingMore = true, loadMoreError = null) }
        moreJob =
            scope.launch {
                val result = fetch(current.items.size)
                if (startedOn != sequence) return@launch
                mutableState.update { state ->
                    when (result) {
                        is ApiResult.Success -> {
                            val known = state.items.map { it.id }.toSet()
                            val added = result.value.items.filter { it.id !in known }
                            val items = state.items + added
                            // An empty page means the total was out of date: stop offering more.
                            val total = if (added.isEmpty()) items.size else maxOf(result.value.total, items.size)
                            state.copy(items = items, total = total, loadingMore = false)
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
