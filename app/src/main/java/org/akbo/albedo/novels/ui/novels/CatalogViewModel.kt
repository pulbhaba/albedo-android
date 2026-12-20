package org.akbo.albedo.novels.ui.novels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.CompletionStatus
import org.akbo.albedo.novels.data.novels.GenreCache
import org.akbo.albedo.novels.data.novels.NovelsRepository
import org.akbo.albedo.novels.domain.novels.CatalogFeed
import org.akbo.albedo.novels.domain.novels.CatalogFeedState
import org.akbo.albedo.novels.domain.novels.CatalogFilters
import org.akbo.albedo.novels.domain.novels.CatalogQuery
import org.akbo.albedo.novels.domain.novels.CatalogRequest
import org.akbo.albedo.novels.domain.novels.CatalogSort
import org.akbo.albedo.novels.domain.novels.GenreChoices

data class CatalogState(
    val feed: CatalogFeedState = CatalogFeedState(),
    /** What is in the search box; applied to the filters after a short pause. */
    val searchText: String = "",
    val genres: GenreChoices = GenreChoices(),
) {
    val filters: CatalogFilters get() = feed.filters
}

class CatalogViewModel(
    private val novels: NovelsRepository,
    private val genreCache: GenreCache,
) : ViewModel() {
    private val mutableState = MutableStateFlow(CatalogState())
    val state: StateFlow<CatalogState> = mutableState.asStateFlow()

    private var searchJob: Job? = null

    init {
        loadGenres()
        start(CatalogFilters())
    }

    /** Typing applies the search after a pause, so every keystroke does not reload the list. */
    fun updateSearch(text: String) {
        val limited = text.take(CatalogQuery.MAX_SEARCH_LENGTH)
        mutableState.update { it.copy(searchText = limited) }
        searchJob?.cancel()
        searchJob =
            viewModelScope.launch {
                delay(SEARCH_DELAY_MILLIS)
                applySearch()
            }
    }

    /** The keyboard's search action applies the text at once. */
    fun applySearch() {
        searchJob?.cancel()
        val current = mutableState.value
        val query = CatalogQuery.searchText(current.searchText)
        if (query != CatalogQuery.searchText(current.filters.query)) {
            start(current.filters.copy(query = query))
        }
    }

    fun setGenre(slug: String?) = changeFilters { it.copy(genre = slug) }

    fun setStatus(status: CompletionStatus?) = changeFilters { it.copy(status = status) }

    fun setSort(sort: CatalogSort) = changeFilters { it.copy(sort = sort) }

    /** Clears search, genre and status; the sort stays. */
    fun clearFilters() {
        searchJob?.cancel()
        mutableState.update { it.copy(searchText = "") }
        start(CatalogFilters(sort = mutableState.value.filters.sort))
    }

    /** Loads the first page again, and the genres when they failed. */
    fun retry() {
        if (mutableState.value.genres.failed) {
            loadGenres()
        }
        start(mutableState.value.filters)
    }

    fun loadMore() {
        CatalogFeed.loadMore(mutableState.value.feed)?.let(::send)
    }

    fun retryLoadMore() {
        CatalogFeed.retryLoadMore(mutableState.value.feed)?.let(::send)
    }

    fun loadGenres() {
        mutableState.update { it.copy(genres = it.genres.copy(failed = false)) }
        viewModelScope.launch {
            val genres =
                when (val result = genreCache.get()) {
                    is ApiResult.Success -> GenreChoices(loaded = true, items = result.value)
                    is ApiResult.Failure -> GenreChoices(loaded = true, failed = true)
                }
            mutableState.update { it.copy(genres = genres) }
        }
    }

    private fun changeFilters(change: (CatalogFilters) -> CatalogFilters) {
        val current = mutableState.value.filters
        // Any pending search text goes along with the filter change.
        val next = change(current.copy(query = CatalogQuery.searchText(mutableState.value.searchText)))
        searchJob?.cancel()
        if (next != current) {
            start(next)
        }
    }

    private fun start(filters: CatalogFilters) {
        send(CatalogFeed.start(mutableState.value.feed, filters))
    }

    private fun send(step: Pair<CatalogFeedState, CatalogRequest>) {
        val (feed, request) = step
        mutableState.update { it.copy(feed = feed) }
        viewModelScope.launch {
            val result = novels.catalog(request.params)
            val update = CatalogFeed.receive(mutableState.value.feed, request, result)
            mutableState.update { it.copy(feed = update.state) }
            update.next?.let { retry -> send(update.state to retry) }
        }
    }

    private companion object {
        const val SEARCH_DELAY_MILLIS = 400L
    }
}
