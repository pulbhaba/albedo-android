package org.akbo.albedo.novels.domain.novels

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.LibraryItemDto
import org.akbo.albedo.novels.data.novels.NovelDto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drives [LibraryController] on an unconfined scope: each request waits for the test to answer it,
 * and answering runs the rest at once, so every step is checked in order.
 */
class LibraryControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private val fetches = mutableListOf<CompletableDeferred<ApiResult<List<LibraryItemDto>>>>()
    private val writes = mutableListOf<Pair<String, Boolean>>()
    private val writeAnswers = mutableListOf<CompletableDeferred<ApiResult<Unit>>>()
    private val chapterAnswers = mutableListOf<CompletableDeferred<ApiResult<String?>>>()

    private val controller =
        LibraryController(
            scope = scope,
            fetch = { CompletableDeferred<ApiResult<List<LibraryItemDto>>>().also { fetches += it }.await() },
            setInLibrary = { novelId, inLibrary ->
                writes += novelId to inLibrary
                CompletableDeferred<ApiResult<Unit>>().also { writeAnswers += it }.await()
            },
            firstChapter = { CompletableDeferred<ApiResult<String?>>().also { chapterAnswers += it }.await() },
        )

    private val state get() = controller.state.value
    private val ids get() = state.items.map { it.novel.id }

    private val a = item("a")
    private val b = item("b")
    private val c = item("c")

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun item(id: String) = LibraryItemDto(novel = NovelDto(id = id, title = "Novel $id"))

    private fun answerFetch(
        items: List<LibraryItemDto>,
        index: Int = fetches.lastIndex,
    ) = fetches[index].complete(ApiResult.Success(items))

    private fun failFetch(failure: ApiFailure = ApiFailure.Network) =
        fetches.last().complete(ApiResult.Failure(failure))

    private fun answerWrite(result: ApiResult<Unit> = ApiResult.Success(Unit)) = writeAnswers.last().complete(result)

    private fun loaded(vararg items: LibraryItemDto) {
        controller.load()
        answerFetch(items.toList())
    }

    @Test
    fun `loading, empty, error and ready are distinct`() {
        controller.load()
        assertEquals(ListStatus.LOADING, state.status)

        failFetch(ApiFailure.Http(503, "down"))
        assertEquals(ListStatus.ERROR, state.status)
        assertEquals(ContentError.Server(503, "down"), state.error)

        controller.load()
        assertEquals(ListStatus.LOADING, state.status)
        assertNull(state.error)
        answerFetch(emptyList())
        assertEquals(ListStatus.EMPTY, state.status)

        controller.refresh(userRefresh = true)
        answerFetch(listOf(a, b))
        assertEquals(ListStatus.READY, state.status)
        assertEquals(listOf("a", "b"), ids)
    }

    @Test
    fun `a failed refresh keeps the list with a notice, and the next one clears it`() {
        loaded(a, b)

        controller.refresh(userRefresh = true)
        assertTrue(state.refreshing)
        failFetch()

        assertEquals(ListStatus.READY, state.status)
        assertEquals(listOf("a", "b"), ids)
        assertEquals(ContentError.Unreachable, state.refreshError)
        assertEquals(false, state.refreshing)

        controller.refresh(userRefresh = true)
        answerFetch(listOf(a))
        assertNull(state.refreshError)
        assertEquals(listOf("a"), ids)
    }

    @Test
    fun `a malformed library is an error, never an empty list`() {
        controller.load()
        fetches.last().complete(ApiResult.Failure(ApiFailure.Malformed))

        assertEquals(ListStatus.ERROR, state.status)
        assertEquals(ContentError.Malformed, state.error)
    }

    @Test
    fun `an older answer is dropped`() {
        loaded(a)
        controller.refresh(userRefresh = true)
        controller.refresh(userRefresh = true)

        answerFetch(listOf(a, b, c), index = 2)
        answerFetch(listOf(a), index = 1)

        assertEquals(listOf("a", "b", "c"), ids)
    }

    @Test
    fun `coming back does not start a second load while one runs`() {
        controller.load()
        controller.refresh(userRefresh = false)

        assertEquals(1, fetches.size)
    }

    @Test
    fun `removal is optimistic and a failure restores the novel at its place with a message`() {
        loaded(a, b, c)

        controller.remove("b")
        assertEquals(listOf("a", "c"), ids)
        assertEquals(listOf("b" to false), writes)

        answerWrite(ApiResult.Failure(ApiFailure.Http(500, "")))

        assertEquals(listOf("a", "b", "c"), ids)
        assertEquals(LibraryMessage.RemoveFailed("Novel b", ContentError.Server(500, "")), state.message)
        assertNull(state.undo)
    }

    @Test
    fun `removing the only novel shows the empty state until a failure brings it back`() {
        loaded(a)

        controller.remove("a")
        assertEquals(ListStatus.EMPTY, state.status)

        answerWrite(ApiResult.Failure(ApiFailure.Network))
        assertEquals(ListStatus.READY, state.status)
        assertEquals(listOf("a"), ids)
    }

    @Test
    fun `a second tap on remove sends one request`() {
        loaded(a, b)

        controller.remove("a")
        controller.remove("a")

        assertEquals(listOf("a" to false), writes)
    }

    @Test
    fun `undo is offered once the removal succeeded and adds the novel back once`() {
        loaded(a, b, c)
        controller.remove("b")
        assertNull(state.undo)

        answerWrite()
        assertEquals(RemovedNovel(b, 1), state.undo)

        controller.undo()
        controller.undo()

        assertEquals(listOf("a", "b", "c"), ids)
        assertEquals(listOf("b" to false, "b" to true), writes)
        assertNull(state.undo)
        assertEquals(setOf("b"), state.restoring)
        // Not removable again until the Undo finished.
        controller.remove("b")
        assertEquals(2, writes.size)

        answerWrite()
        assertEquals(listOf("a", "b", "c"), ids)
        assertEquals(emptySet<String>(), state.restoring)
    }

    @Test
    fun `a failed undo removes the novel again with a message`() {
        loaded(a, b)
        controller.remove("a")
        answerWrite()
        controller.undo()

        answerWrite(ApiResult.Failure(ApiFailure.Network))

        assertEquals(listOf("b"), ids)
        assertEquals(LibraryMessage.UndoFailed("Novel a", ContentError.Unreachable), state.message)
    }

    @Test
    fun `leaving the screen ends the undo offer, also for a removal still on its way`() {
        loaded(a, b, c)
        controller.remove("a")
        answerWrite()
        controller.leave()
        assertNull(state.undo)
        controller.undo()
        assertEquals(1, writes.size)

        controller.remove("b")
        controller.leave()
        answerWrite()

        assertNull(state.undo)
        assertEquals(listOf("c"), ids)
    }

    @Test
    fun `a new removal replaces the previous undo`() {
        loaded(a, b, c)
        controller.remove("a")
        answerWrite()

        controller.remove("b")
        assertNull(state.undo)
        answerWrite()

        assertEquals(RemovedNovel(b, 0), state.undo)
    }

    @Test
    fun `an earlier removal finishing later does not replace the newer undo`() {
        loaded(a, b, c)
        controller.remove("a")
        controller.remove("b")

        writeAnswers[1].complete(ApiResult.Success(Unit))
        assertEquals(RemovedNovel(b, 0), state.undo)
        writeAnswers[0].complete(ApiResult.Success(Unit))

        assertEquals(RemovedNovel(b, 0), state.undo)
        controller.undo()
        assertEquals(listOf("b" to true), writes.drop(2))
        assertEquals(listOf("b", "c"), ids)
    }

    @Test
    fun `two failed removals restore the original order whichever fails first`() {
        loaded(a, b, c)
        controller.remove("a")
        controller.remove("c")
        assertEquals(listOf("b"), ids)

        writeAnswers[0].complete(ApiResult.Failure(ApiFailure.Network))
        writeAnswers[1].complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(listOf("a", "b", "c"), ids)

        controller.remove("a")
        controller.remove("c")
        writeAnswers[3].complete(ApiResult.Failure(ApiFailure.Network))
        writeAnswers[2].complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(listOf("a", "b", "c"), ids)
    }

    @Test
    fun `undo puts the novel back in the original order after an earlier removal failed`() {
        loaded(a, b, c)
        controller.remove("a")
        controller.remove("b")
        writeAnswers[1].complete(ApiResult.Success(Unit))
        writeAnswers[0].complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(listOf("a", "c"), ids)

        controller.undo()

        assertEquals(listOf("a", "b", "c"), ids)
    }

    @Test
    fun `a removal on its way stays hidden from a fresh answer`() {
        loaded(a, b)
        controller.remove("a")

        controller.refresh(userRefresh = true)
        answerFetch(listOf(a, b))

        assertEquals(listOf("b"), ids)
    }

    @Test
    fun `an answer that started before a removal finished is loaded again`() {
        loaded(a, b)
        controller.refresh(userRefresh = true)
        controller.remove("a")
        answerWrite()

        // The server answered before it removed the novel.
        answerFetch(listOf(a, b), index = 1)
        assertEquals(3, fetches.size)
        assertEquals(listOf("b"), ids)

        answerFetch(listOf(b))
        assertEquals(listOf("b"), ids)
        assertNull(state.refreshError)
    }

    @Test
    fun `an undo on its way stays shown in a fresh answer`() {
        loaded(a, b)
        controller.remove("a")
        answerWrite()
        controller.undo()

        controller.refresh(userRefresh = true)
        answerFetch(listOf(b))

        assertEquals(listOf("a", "b"), ids)
    }

    @Test
    fun `cancellation is silent`() {
        loaded(a, b)
        controller.remove("a")
        controller.startReading("b")

        scope.cancel()

        assertNull(state.message)
        assertNull(state.undo)
        assertNull(state.navigation)
        assertEquals(listOf("b"), ids)
    }

    @Test
    fun `start reading opens chapter one, or the novel page without chapters, or reports a failure`() {
        loaded(a)

        controller.startReading("a")
        assertEquals("a", state.opening)
        controller.startReading("a")
        assertEquals(1, chapterAnswers.size)
        chapterAnswers.last().complete(ApiResult.Success("c1"))
        assertNull(state.opening)
        assertEquals(LibraryNavigation.OpenReader("a", "c1"), state.navigation)
        controller.navigationHandled()

        controller.startReading("a")
        chapterAnswers.last().complete(ApiResult.Success(null))
        assertEquals(LibraryNavigation.OpenNovel("a"), state.navigation)
        controller.navigationHandled()

        controller.startReading("a")
        chapterAnswers.last().complete(ApiResult.Failure(ApiFailure.Network))
        assertNull(state.navigation)
        assertEquals(LibraryMessage.StartFailed(ContentError.Unreachable), state.message)
    }

    @Test
    fun `start reading answered after leaving does not navigate`() {
        loaded(a)
        controller.startReading("a")
        controller.leave()

        chapterAnswers.last().complete(ApiResult.Success("c1"))

        assertNull(state.navigation)
        assertNull(state.opening)
    }
}
