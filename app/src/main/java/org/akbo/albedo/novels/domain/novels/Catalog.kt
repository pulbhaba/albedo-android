package org.akbo.albedo.novels.domain.novels

import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.CompletionStatus
import org.akbo.albedo.novels.data.novels.GenreDto
import org.akbo.albedo.novels.data.novels.NovelDto
import org.akbo.albedo.novels.data.novels.NovelPage

enum class CatalogSort(
    val wire: String,
) {
    UPDATED("updated"),
    POPULAR("popular"),
    NEW("new"),
    TITLE("title"),
}

/** What the reader chose on the catalog. Blank search and null filters mean "any". */
data class CatalogFilters(
    val query: String = "",
    val genre: String? = null,
    val status: CompletionStatus? = null,
    val sort: CatalogSort = CatalogSort.UPDATED,
) {
    /** Search, genre or status narrow the results (sort does not). */
    val isFiltered: Boolean get() = query.isNotBlank() || genre != null || status != null
}

object CatalogQuery {
    const val PAGE_SIZE = 20

    /** The service accepts offsets up to 100000. */
    const val MAX_OFFSET = 100_000

    /** The service accepts search text up to 100 characters. */
    const val MAX_SEARCH_LENGTH = 100

    private val genreSlug = Regex("^[a-z0-9][a-z0-9-]{0,49}$")

    /** The search text the service receives: trimmed and at most [MAX_SEARCH_LENGTH] characters. */
    fun searchText(query: String): String = query.trim().take(MAX_SEARCH_LENGTH).trim()

    /** `GET /novels` parameters; unset filters are left out. */
    fun params(
        filters: CatalogFilters,
        offset: Int,
        limit: Int = PAGE_SIZE,
    ): Map<String, String> =
        buildMap {
            searchText(filters.query).takeIf { it.isNotEmpty() }?.let { put("q", it) }
            filters.genre?.takeIf { genreSlug.matches(it) }?.let { put("genre", it) }
            filters.status?.let { put("status", it.wire) }
            put("sort", filters.sort.wire)
            put("limit", limit.coerceIn(1, 100).toString())
            put("offset", offset.coerceIn(0, MAX_OFFSET).toString())
        }
}

/** Which of the four list states a screen shows. */
enum class ListStatus { LOADING, ERROR, EMPTY, READY }

/** One request the feed wants sent; answers to an older [generation] are dropped. */
data class CatalogRequest(
    val generation: Int,
    val filters: CatalogFilters,
    val offset: Int,
) {
    val params: Map<String, String> get() = CatalogQuery.params(filters, offset)
}

/**
 * The catalog list with "load more" paging. Pure state: [CatalogFeed] computes the next state and
 * the request to send, so the paging rules are unit-tested without a server.
 */
data class CatalogFeedState(
    val filters: CatalogFilters = CatalogFilters(),
    val items: List<NovelDto> = emptyList(),
    val total: Int = 0,
    /** True once the first page of the current filters answered. */
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    /** The first page failed. */
    val error: ContentError? = null,
    /** A later page failed; the rows shown so far stay. */
    val loadMoreError: ContentError? = null,
    val endReached: Boolean = false,
    val generation: Int = 0,
) {
    val status: ListStatus
        get() =
            when {
                loading && items.isEmpty() -> ListStatus.LOADING
                error != null -> ListStatus.ERROR
                !loaded -> ListStatus.LOADING
                items.isEmpty() -> ListStatus.EMPTY
                else -> ListStatus.READY
            }

    val canLoadMore: Boolean
        get() =
            loaded &&
                items.isNotEmpty() &&
                !loading &&
                !loadingMore &&
                loadMoreError == null &&
                !endReached &&
                error == null
}

/** The feed after an answer, and a follow-up request when a rejected filter was dropped. */
data class CatalogUpdate(
    val state: CatalogFeedState,
    val next: CatalogRequest? = null,
)

object CatalogFeed {
    /** Starts over with [filters]: the first page, and any older answer is ignored. */
    fun start(
        state: CatalogFeedState,
        filters: CatalogFilters,
    ): Pair<CatalogFeedState, CatalogRequest> {
        val generation = state.generation + 1
        val next = CatalogFeedState(filters = filters, loading = true, generation = generation)
        return next to CatalogRequest(generation, filters, offset = 0)
    }

    /** The next page, or null when there is nothing more to load right now. */
    fun loadMore(state: CatalogFeedState): Pair<CatalogFeedState, CatalogRequest>? {
        if (!state.canLoadMore) {
            return null
        }
        val offset = state.items.size
        if (offset > CatalogQuery.MAX_OFFSET) {
            return null
        }
        return state.copy(loadingMore = true) to CatalogRequest(state.generation, state.filters, offset)
    }

    /** Lets a failed page be asked for again. */
    fun retryLoadMore(state: CatalogFeedState): Pair<CatalogFeedState, CatalogRequest>? =
        loadMore(state.copy(loadMoreError = null))

    fun receive(
        state: CatalogFeedState,
        request: CatalogRequest,
        result: ApiResult<NovelPage>,
    ): CatalogUpdate {
        if (request.generation != state.generation) {
            return CatalogUpdate(state)
        }
        val firstPage = request.offset == 0
        return when (result) {
            is ApiResult.Success -> CatalogUpdate(appended(state, request, result.value))
            is ApiResult.Failure -> {
                val failure = result.failure
                val field = (failure as? ApiFailure.Http)?.takeIf { it.status == BAD_REQUEST }?.field
                when {
                    // A genre the service does not know (retired, or from an old link) is dropped.
                    field == "genre" && request.filters.genre != null -> {
                        val (next, retry) = start(state, request.filters.copy(genre = null))
                        CatalogUpdate(next, retry)
                    }
                    // Past the last page the service accepts: stop paging and keep what is shown.
                    field == "offset" && !firstPage ->
                        CatalogUpdate(state.copy(loadingMore = false, endReached = true))
                    firstPage ->
                        CatalogUpdate(
                            state.copy(
                                loading = false,
                                items = emptyList(),
                                error = ContentError.of(failure),
                            ),
                        )
                    else -> CatalogUpdate(state.copy(loadingMore = false, loadMoreError = ContentError.of(failure)))
                }
            }
        }
    }

    private fun appended(
        state: CatalogFeedState,
        request: CatalogRequest,
        page: NovelPage,
    ): CatalogFeedState {
        val base = if (request.offset == 0) emptyList() else state.items
        // A novel updated between two pages can move and appear twice; keep its first place.
        val seen = base.mapTo(HashSet()) { it.id }
        val fresh = page.items.filter { seen.add(it.id) }
        val items = base + fresh
        val total = maxOf(page.total, items.size)
        return state.copy(
            items = items,
            total = total,
            loaded = true,
            loading = false,
            loadingMore = false,
            error = null,
            loadMoreError = null,
            endReached = page.items.isEmpty() || items.size >= total || request.offset + page.items.size >= total,
        )
    }

    private const val BAD_REQUEST = 400
}

/** Genre choices for the filter: the filter is hidden when they failed or there are none. */
data class GenreChoices(
    val loaded: Boolean = false,
    val failed: Boolean = false,
    val items: List<GenreDto> = emptyList(),
) {
    /** Keeps an applied genre clearable even when the list is empty. */
    fun showFilter(selected: String?): Boolean = !failed && (items.isNotEmpty() || !loaded || selected != null)

    /** The genre's name from the list, else the slug in words ("slice-of-life" → "Slice of life"). */
    fun nameFor(slug: String): String = items.firstOrNull { it.slug == slug }?.name ?: NovelFormat.slugInWords(slug)
}
