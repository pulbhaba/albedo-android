package org.akbo.albedo.novels.domain.novels

import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.CompletionStatus
import org.akbo.albedo.novels.data.novels.GenreDto
import org.akbo.albedo.novels.data.novels.NovelDto
import org.akbo.albedo.novels.data.novels.NovelPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {
    private fun novels(vararg ids: String) = ids.map { NovelDto(id = it, title = "Novel $it") }

    private fun page(
        items: List<NovelDto>,
        total: Int,
    ) = ApiResult.Success(NovelPage(items, total, 20, 0))

    @Test
    fun `query leaves out unset filters and always sends sort and paging`() {
        assertEquals(
            mapOf("sort" to "updated", "limit" to "20", "offset" to "0"),
            CatalogQuery.params(CatalogFilters(query = "   "), offset = 0),
        )
    }

    @Test
    fun `query sends trimmed search, genre, status and sort`() {
        val filters =
            CatalogFilters(
                query = "  lantern road  ",
                genre = "slice-of-life",
                status = CompletionStatus.HIATUS,
                sort = CatalogSort.TITLE,
            )

        assertEquals(
            mapOf(
                "q" to "lantern road",
                "genre" to "slice-of-life",
                "status" to "hiatus",
                "sort" to "title",
                "limit" to "20",
                "offset" to "40",
            ),
            CatalogQuery.params(filters, offset = 40),
        )
    }

    @Test
    fun `query caps search length and offset and drops an invalid genre slug`() {
        val params = CatalogQuery.params(CatalogFilters(query = "x".repeat(150), genre = "Not A Slug"), 200_000)

        assertEquals(100, params.getValue("q").length)
        assertEquals("100000", params.getValue("offset"))
        assertFalse(params.containsKey("genre"))
    }

    @Test
    fun `filtered means search, genre or status, not sort`() {
        assertFalse(CatalogFilters(sort = CatalogSort.POPULAR).isFiltered)
        assertTrue(CatalogFilters(query = "a").isFiltered)
        assertTrue(CatalogFilters(genre = "fantasy").isFiltered)
        assertTrue(CatalogFilters(status = CompletionStatus.COMPLETED).isFiltered)
    }

    @Test
    fun `first page loads, then more pages append until the total`() {
        val (loading, first) = CatalogFeed.start(CatalogFeedState(), CatalogFilters())
        assertEquals(ListStatus.LOADING, loading.status)
        assertEquals(0, first.offset)

        val ready = CatalogFeed.receive(loading, first, page(novels("a", "b"), total = 3)).state
        assertEquals(ListStatus.READY, ready.status)
        assertTrue(ready.canLoadMore)

        val (more, second) = CatalogFeed.loadMore(ready)!!
        assertTrue(more.loadingMore)
        assertEquals(2, second.offset)
        assertEquals("2", second.params["offset"])
        assertNull("one page at a time", CatalogFeed.loadMore(more))

        val done = CatalogFeed.receive(more, second, page(novels("c"), total = 3)).state
        assertEquals(listOf("a", "b", "c"), done.items.map { it.id })
        assertTrue(done.endReached)
        assertNull(CatalogFeed.loadMore(done))
    }

    @Test
    fun `duplicates across pages keep their first place`() {
        val (loading, first) = CatalogFeed.start(CatalogFeedState(), CatalogFilters())
        val ready = CatalogFeed.receive(loading, first, page(novels("a", "b"), total = 4)).state
        val (more, second) = CatalogFeed.loadMore(ready)!!

        val next = CatalogFeed.receive(more, second, page(novels("b", "c"), total = 4)).state

        assertEquals(listOf("a", "b", "c"), next.items.map { it.id })
    }

    @Test
    fun `an empty page ends paging`() {
        val (loading, first) = CatalogFeed.start(CatalogFeedState(), CatalogFilters())
        val ready = CatalogFeed.receive(loading, first, page(novels("a"), total = 5)).state
        val (more, second) = CatalogFeed.loadMore(ready)!!

        val next = CatalogFeed.receive(more, second, page(emptyList(), total = 5)).state

        assertTrue(next.endReached)
    }

    @Test
    fun `an answer for older filters is dropped`() {
        val (loading, old) = CatalogFeed.start(CatalogFeedState(), CatalogFilters(query = "old"))
        val (newer, _) = CatalogFeed.start(loading, CatalogFilters(query = "new"))

        val after = CatalogFeed.receive(newer, old, page(novels("x"), total = 1)).state

        assertEquals(newer, after)
        assertEquals(ListStatus.LOADING, after.status)
    }

    @Test
    fun `no results is the empty state, not an error`() {
        val (loading, first) = CatalogFeed.start(CatalogFeedState(), CatalogFilters(query = "zzz"))

        val empty = CatalogFeed.receive(loading, first, page(emptyList(), total = 0)).state

        assertEquals(ListStatus.EMPTY, empty.status)
        assertTrue(empty.filters.isFiltered)
        assertFalse(empty.canLoadMore)
        assertFalse("even if the total disagrees", empty.copy(endReached = false).canLoadMore)
    }

    @Test
    fun `a failed first page is the error state and a malformed answer is never empty`() {
        val (loading, first) = CatalogFeed.start(CatalogFeedState(), CatalogFilters())

        val failed = CatalogFeed.receive(loading, first, ApiResult.Failure(ApiFailure.Malformed)).state

        assertEquals(ListStatus.ERROR, failed.status)
        assertEquals(ContentError.Malformed, failed.error)
        assertFalse(failed.canLoadMore)
    }

    @Test
    fun `a failed later page keeps the rows and can be retried`() {
        val (loading, first) = CatalogFeed.start(CatalogFeedState(), CatalogFilters())
        val ready = CatalogFeed.receive(loading, first, page(novels("a"), total = 2)).state
        val (more, second) = CatalogFeed.loadMore(ready)!!

        val failed = CatalogFeed.receive(more, second, ApiResult.Failure(ApiFailure.Network)).state

        assertEquals(ListStatus.READY, failed.status)
        assertEquals(ContentError.Unreachable, failed.loadMoreError)
        assertNull(CatalogFeed.loadMore(failed))
        assertEquals(1, CatalogFeed.retryLoadMore(failed)!!.second.offset)
    }

    @Test
    fun `a 400 naming genre drops the genre and asks again`() {
        val filters = CatalogFilters(query = "a", genre = "retired")
        val (loading, first) = CatalogFeed.start(CatalogFeedState(), filters)

        val update =
            CatalogFeed.receive(loading, first, ApiResult.Failure(ApiFailure.Http(400, "Unknown genre", "genre")))

        val retry = checkNotNull(update.next)
        assertNull(retry.filters.genre)
        assertEquals("a", retry.filters.query)
        assertEquals(retry.generation, update.state.generation)
        assertNull(update.state.filters.genre)
        assertEquals(ListStatus.LOADING, update.state.status)
    }

    @Test
    fun `a 400 naming offset on a later page stops paging`() {
        val (loading, first) = CatalogFeed.start(CatalogFeedState(), CatalogFilters())
        val ready = CatalogFeed.receive(loading, first, page(novels("a"), total = 9)).state
        val (more, second) = CatalogFeed.loadMore(ready)!!

        val update = CatalogFeed.receive(more, second, ApiResult.Failure(ApiFailure.Http(400, "", "offset")))

        assertNull(update.next)
        assertTrue(update.state.endReached)
        assertNull(update.state.loadMoreError)
        assertEquals(listOf("a"), update.state.items.map { it.id })
    }

    @Test
    fun `other 400s are shown as errors`() {
        val (loading, first) = CatalogFeed.start(CatalogFeedState(), CatalogFilters())

        val update = CatalogFeed.receive(loading, first, ApiResult.Failure(ApiFailure.Http(400, "Bad sort", "sort")))

        assertNull(update.next)
        assertEquals(ContentError.Server(400, "Bad sort"), update.state.error)
    }

    @Test
    fun `genre filter is hidden when genres failed or none exist`() {
        val genres = listOf(GenreDto("fantasy", "Fantasy"))
        assertTrue(GenreChoices().showFilter(null))
        assertTrue(GenreChoices(loaded = true, items = genres).showFilter(null))
        assertFalse(GenreChoices(loaded = true, failed = true).showFilter(null))
        assertFalse(GenreChoices(loaded = true).showFilter(null))
        assertTrue("an applied genre stays clearable", GenreChoices(loaded = true).showFilter("fantasy"))
    }

    @Test
    fun `genre names come from the list, else from the slug`() {
        val choices = GenreChoices(loaded = true, items = listOf(GenreDto("sci-fi", "Science fiction")))

        assertEquals("Science fiction", choices.nameFor("sci-fi"))
        assertEquals("Slice of life", choices.nameFor("slice-of-life"))
    }

    @Test
    fun `content errors map statuses`() {
        assertEquals(ContentError.NotFound, ContentError.of(ApiFailure.Http(404, "x")))
        assertEquals(ContentError.Forbidden, ContentError.of(ApiFailure.Http(403, "")))
        assertEquals(ContentError.Unreachable, ContentError.of(ApiFailure.Network))
        assertEquals(ContentError.Malformed, ContentError.of(ApiFailure.Malformed))
        assertEquals(ContentError.Server(502, ""), ContentError.of(ApiFailure.Http(502, "")))
    }
}
