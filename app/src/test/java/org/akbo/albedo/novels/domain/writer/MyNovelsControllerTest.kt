package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.data.novels.ManuscriptPage
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MyNovelsControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val fetches = mutableListOf<Pair<Int, CompletableDeferred<ApiResult<ManuscriptPage>>>>()

    private val controller =
        MyNovelsController(scope) { offset ->
            val answer = CompletableDeferred<ApiResult<ManuscriptPage>>()
            fetches += offset to answer
            answer.await()
        }

    private val state get() = controller.state.value
    private val ids get() = state.items.map { it.id }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun novel(id: String) = ManuscriptDto(id = id, title = "Novel $id")

    private fun answer(
        vararg ids: String,
        total: Int = ids.size,
        index: Int = fetches.lastIndex,
    ) = fetches[index].second.complete(ApiResult.Success(ManuscriptPage(ids.map(::novel), total)))

    @Test
    fun `loading, empty, error and ready are distinct`() {
        controller.load()
        assertEquals(ListStatus.LOADING, state.status)
        fetches.last().second.complete(ApiResult.Failure(ApiFailure.Malformed))
        assertEquals(ListStatus.ERROR, state.status)
        assertEquals(ContentError.Malformed, state.error)

        controller.load()
        answer()
        assertEquals(ListStatus.EMPTY, state.status)

        controller.refresh(userRefresh = true)
        answer("a", "b")
        assertEquals(ListStatus.READY, state.status)
        assertEquals(listOf("a", "b"), ids)
    }

    @Test
    fun `a failed refresh keeps the list`() {
        controller.load()
        answer("a")
        controller.refresh(userRefresh = true)
        assertTrue(state.refreshing)
        fetches.last().second.complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(listOf("a"), ids)
        assertEquals(ContentError.Unreachable, state.refreshError)
        assertFalse(state.refreshing)
        controller.dismissRefreshError()
        assertNull(state.refreshError)
    }

    @Test
    fun `stale answers are dropped`() {
        controller.load()
        controller.load()
        answer("new", index = 1)
        answer("old", index = 0)
        assertEquals(listOf("new"), ids)
    }

    @Test
    fun `load more appends the next page without repeats and stops at the total`() {
        controller.load()
        answer("a", "b", total = 4)
        assertTrue(state.canLoadMore)
        controller.loadMore()
        assertEquals(2, fetches.last().first)
        answer("b", "c", "d", total = 4)
        assertEquals(listOf("a", "b", "c", "d"), ids)
        assertFalse(state.canLoadMore)
    }

    @Test
    fun `a refresh drops a page still loading`() {
        controller.load()
        answer("a", total = 3)
        controller.loadMore()
        val page = fetches.last().second
        controller.refresh(userRefresh = true)
        page.complete(ApiResult.Success(ManuscriptPage(listOf(novel("x")), 3)))
        answer("a", "b", total = 2)
        assertEquals(listOf("a", "b"), ids)
    }
}
