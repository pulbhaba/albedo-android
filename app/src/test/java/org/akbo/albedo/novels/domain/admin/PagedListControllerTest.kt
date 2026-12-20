package org.akbo.albedo.novels.domain.admin

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.akbo.albedo.novels.data.admin.Paged
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PagedListControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val fetches = mutableListOf<Triple<String, Int, CompletableDeferred<ApiResult<Paged<String>>>>>()

    private val controller =
        PagedListController<String, String>(scope, initialFilters = "", keyOf = { it }) { filters, page ->
            val answer = CompletableDeferred<ApiResult<Paged<String>>>()
            fetches += Triple(filters, page, answer)
            answer.await()
        }

    private val state get() = controller.state.value

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun answer(
        vararg items: String,
        total: Int = items.size,
    ) = fetches.last().third.complete(ApiResult.Success(Paged(items.toList(), total)))

    @Test
    fun `loading, empty, error and ready are distinct`() {
        controller.load()
        assertEquals(ListStatus.LOADING, state.status)
        fetches.last().third.complete(ApiResult.Failure(ApiFailure.Malformed))
        assertEquals(ListStatus.ERROR, state.status)
        controller.load()
        answer()
        assertEquals(ListStatus.EMPTY, state.status)
        assertEquals(0, state.total)
        controller.refresh(userRefresh = true)
        answer("a", total = 30)
        assertEquals(ListStatus.READY, state.status)
        assertEquals(30, state.total)
    }

    @Test
    fun `new filters drop answers for older ones`() {
        controller.load()
        answer("a")
        controller.setFilters("x")
        val older = fetches.last()
        controller.setFilters("xy")
        older.third.complete(ApiResult.Success(Paged(listOf("old"), 1)))
        assertEquals(ListStatus.LOADING, state.status)
        answer("new")
        assertEquals(listOf("new"), state.items)
        assertEquals("xy", fetches.last().first)
        controller.setFilters("xy")
        assertEquals(3, fetches.size)
    }

    @Test
    fun `load more asks for the next page and skips repeats`() {
        controller.load()
        answer("a", "b", total = 4)
        assertTrue(state.hasMore)
        controller.loadMore()
        controller.loadMore()
        assertEquals(2, fetches.size)
        assertEquals(1, fetches.last().second)
        answer("b", "c", total = 4)
        assertEquals(listOf("a", "b", "c"), state.items)
        controller.loadMore()
        assertEquals(2, fetches.last().second)
        // An empty page means the total was out of date.
        answer(total = 4)
        assertFalse(state.hasMore)
    }

    @Test
    fun `a page that arrives after a refresh started is ignored`() {
        controller.load()
        answer("a", total = 3)
        controller.loadMore()
        val page = fetches.last()
        controller.refresh(userRefresh = true)
        page.third.complete(ApiResult.Success(Paged(listOf("z"), 3)))
        assertEquals(listOf("a"), state.items)
        answer("a", "b", total = 3)
        assertEquals(listOf("a", "b"), state.items)
    }

    @Test
    fun `a failed refresh or page keeps the list`() {
        controller.load()
        answer("a", total = 3)
        controller.refresh(userRefresh = true)
        fetches.last().third.complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(listOf("a"), state.items)
        assertEquals(ContentError.Unreachable, state.refreshError)
        assertFalse(state.refreshing)
        controller.loadMore()
        fetches.last().third.complete(ApiResult.Failure(ApiFailure.Http(500, "")))
        assertEquals(listOf("a"), state.items)
        assertEquals(ContentError.Server(500, ""), state.loadMoreError)
    }

    @Test
    fun `replace updates a shown item`() {
        controller.load()
        answer("a", "b")
        controller.replace("b")
        assertEquals(listOf("a", "b"), state.items)
    }

    @Test
    fun `coming back keeps a loaded list with its pages and reloads only after a failed first load`() {
        controller.load()
        answer("a", total = 3)
        controller.loadMore()
        answer("b", total = 3)
        controller.resume()
        assertEquals(2, fetches.size)
        assertEquals(listOf("a", "b"), state.items)
        assertEquals(2, state.pages)

        controller.setFilters("x")
        fetches.last().third.complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(ListStatus.ERROR, state.status)
        controller.resume()
        assertEquals(4, fetches.size)
        controller.resume()
        assertEquals(4, fetches.size)
    }

    @Test
    fun `a changed item is updated in place without a reload`() {
        val keyed =
            PagedListController<Pair<String, Int>, String>(scope, "", keyOf = { it.first }) { _, _ ->
                ApiResult.Success(Paged(listOf("a" to 1, "b" to 1), 2))
            }
        keyed.load()
        keyed.replace("b" to 2)
        assertEquals(listOf("a" to 1, "b" to 2), keyed.state.value.items)
    }
}
