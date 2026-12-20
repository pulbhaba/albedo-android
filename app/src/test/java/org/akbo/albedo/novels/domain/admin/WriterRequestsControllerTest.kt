package org.akbo.albedo.novels.domain.admin

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.akbo.albedo.novels.data.admin.WriterRequestDto
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WriterRequestsControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val fetches = mutableListOf<Pair<String, CompletableDeferred<ApiResult<List<WriterRequestDto>>>>>()
    private val resolutions = mutableListOf<Triple<String, Boolean, String?>>()
    private val answers = mutableListOf<CompletableDeferred<ApiResult<WriterRequestDto>>>()
    private val pending = mutableListOf<Int?>()

    private val controller =
        WriterRequestsController(
            scope = scope,
            fetch = { status ->
                val answer = CompletableDeferred<ApiResult<List<WriterRequestDto>>>()
                fetches += status to answer
                answer.await()
            },
            resolve = { id, approve, reason ->
                resolutions += Triple(id, approve, reason)
                val answer = CompletableDeferred<ApiResult<WriterRequestDto>>()
                answers += answer
                answer.await()
            },
            onPendingChanged = { pending += it },
        )

    private val state get() = controller.state.value

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun request(
        id: String,
        status: String = "PENDING",
    ) = WriterRequestDto(id = id, username = "user$id", status = status)

    private fun loadPending(vararg ids: String) {
        controller.load()
        fetches.last().second.complete(ApiResult.Success(ids.map { request(it) }))
    }

    @Test
    fun `pending is the default and its count is reported`() {
        loadPending("1", "2")
        assertEquals("PENDING", fetches.single().first)
        assertEquals(ListStatus.READY, state.status)
        assertEquals(listOf(2), pending)
    }

    @Test
    fun `an empty list is empty and a failure is an error`() {
        loadPending()
        assertEquals(ListStatus.EMPTY, state.status)
        assertEquals(listOf(0), pending)
        controller.setFilter(RequestFilter.REJECTED)
        fetches.last().second.complete(ApiResult.Failure(ApiFailure.Malformed))
        assertEquals(ListStatus.ERROR, state.status)
        assertEquals(ContentError.Malformed, state.error)
    }

    @Test
    fun `answers for another filter are dropped`() {
        loadPending("1")
        controller.setFilter(RequestFilter.APPROVED)
        val approved = fetches.last()
        controller.setFilter(RequestFilter.REJECTED)
        approved.second.complete(ApiResult.Success(listOf(request("9", "APPROVED"))))
        assertEquals(ListStatus.LOADING, state.status)
        fetches.last().second.complete(ApiResult.Success(listOf(request("8", "REJECTED"))))
        assertEquals(listOf("8"), state.items.map { it.id })
        assertEquals(RequestFilter.REJECTED, state.filter)
    }

    @Test
    fun `approving with a reason removes the request from Pending once confirmed`() {
        loadPending("1", "2")
        controller.startResolution("1", approve = true)
        controller.editReason("  Welcome aboard ")
        controller.submitResolution()
        assertEquals(Triple("1", true, "Welcome aboard"), resolutions.single())
        assertNull(state.resolving)
        assertTrue("1" in state.busy)
        assertEquals(listOf("1", "2"), state.items.map { it.id })

        answers.single().complete(ApiResult.Success(request("1", "APPROVED")))
        assertEquals(listOf("2"), state.items.map { it.id })
        assertEquals(RequestMessage.Resolved("user1", approved = true), state.message)
        assertTrue(state.busy.isEmpty())
        assertEquals(listOf(2, null), pending)
    }

    @Test
    fun `rejecting without a reason sends none`() {
        loadPending("1")
        controller.startResolution("1", approve = false)
        controller.editReason("   ")
        controller.submitResolution()
        assertEquals(Triple("1", false, null), resolutions.single())
        answers.single().complete(ApiResult.Success(request("1", "REJECTED")))
        assertEquals(ListStatus.EMPTY, state.status)
        assertEquals(RequestMessage.Resolved("user1", approved = false), state.message)
    }

    @Test
    fun `a refused resolution keeps the request and reports it`() {
        loadPending("1")
        controller.startResolution("1", approve = true)
        controller.submitResolution()
        answers.single().complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(listOf("1"), state.items.map { it.id })
        assertEquals("PENDING", state.items.single().status)
        assertEquals(RequestMessage.Failed("user1", approve = true, error = AdminError.Unreachable), state.message)
    }

    @Test
    fun `a request resolved elsewhere reloads the list`() {
        loadPending("1")
        controller.startResolution("1", approve = false)
        controller.submitResolution()
        answers.single().complete(ApiResult.Failure(ApiFailure.Http(400, "Request is not pending.")))
        assertEquals(2, fetches.size)
        fetches.last().second.complete(ApiResult.Success(emptyList()))
        assertEquals(ListStatus.EMPTY, state.status)
    }

    @Test
    fun `a reason over the limit is not sent`() {
        loadPending("1")
        controller.startResolution("1", approve = false)
        controller.editReason("a".repeat(AdminRules.MAX_RESOLUTION_REASON + 1))
        controller.submitResolution()
        assertTrue(resolutions.isEmpty())
        assertTrue(state.resolving!!.reasonTooLong)
    }

    @Test
    fun `double taps send one resolution`() {
        loadPending("1")
        controller.startResolution("1", approve = true)
        controller.submitResolution()
        controller.submitResolution()
        controller.startResolution("1", approve = true)
        controller.startResolution("1", approve = false)
        assertEquals(1, resolutions.size)
        assertNull(state.resolving)
    }

    @Test
    fun `resolved requests cannot be resolved again`() {
        controller.setFilter(RequestFilter.APPROVED)
        fetches.last().second.complete(ApiResult.Success(listOf(request("1", "APPROVED"))))
        controller.startResolution("1", approve = false)
        assertNull(state.resolving)
    }

    @Test
    fun `a failed refresh keeps the list`() {
        loadPending("1")
        controller.refresh(userRefresh = true)
        fetches.last().second.complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(listOf("1"), state.items.map { it.id })
        assertEquals(ContentError.Unreachable, state.refreshError)
    }

    @Test
    fun `a list load that overlapped a resolution is sent again`() {
        loadPending("1", "2")
        controller.refresh(userRefresh = false)
        controller.startResolution("1", approve = true)
        controller.submitResolution()
        answers.single().complete(ApiResult.Success(request("1", "APPROVED")))
        fetches[1].second.complete(ApiResult.Success(listOf(request("1"), request("2"))))
        assertEquals(3, fetches.size)
        fetches.last().second.complete(ApiResult.Success(listOf(request("2"))))
        assertEquals(listOf("2"), state.items.map { it.id })
    }
}

class PendingRequestsCounterTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val fetches = mutableListOf<CompletableDeferred<ApiResult<List<WriterRequestDto>>>>()
    private val counter =
        PendingRequestsCounter(scope) {
            val answer = CompletableDeferred<ApiResult<List<WriterRequestDto>>>()
            fetches += answer
            answer.await()
        }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `counts pending requests, keeps the last count on failure and drops older answers`() {
        assertNull(counter.count.value)
        counter.load()
        fetches.last().complete(
            ApiResult.Success(
                listOf(
                    WriterRequestDto(id = "1", username = "a", status = "PENDING"),
                    WriterRequestDto(id = "2", username = "b", status = "PENDING"),
                ),
            ),
        )
        assertEquals(2, counter.count.value)
        counter.load()
        fetches.last().complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(2, counter.count.value)
        counter.load()
        val older = fetches.last()
        counter.set(5)
        older.complete(ApiResult.Success(emptyList()))
        assertEquals(5, counter.count.value)
    }
}
