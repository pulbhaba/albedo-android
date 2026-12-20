package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.ManuscriptChapterDto
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.data.novels.ModerationDto
import org.akbo.albedo.novels.domain.novels.ContentError
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each request waits for the test to answer it; the unconfined scope runs the rest at once. */
class NovelDashboardControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private val novelAnswers = mutableListOf<CompletableDeferred<ApiResult<ManuscriptDto>>>()
    private val chapterAnswers = mutableListOf<CompletableDeferred<ApiResult<List<ManuscriptChapterDto>>>>()
    private val createAnswers = mutableListOf<CompletableDeferred<ApiResult<ManuscriptChapterDto>>>()
    private val reorders =
        mutableListOf<Pair<List<String>, CompletableDeferred<ApiResult<List<ManuscriptChapterDto>>>>>()
    private val publishAnswers = mutableListOf<CompletableDeferred<ApiResult<ManuscriptChapterDto>>>()
    private val unpublishAnswers = mutableListOf<CompletableDeferred<ApiResult<ManuscriptChapterDto>>>()
    private val deleteAnswers = mutableListOf<CompletableDeferred<ApiResult<Unit>>>()

    private val controller =
        NovelDashboardController(
            scope = scope,
            novelId = "n1",
            loadNovel = { CompletableDeferred<ApiResult<ManuscriptDto>>().also { novelAnswers += it }.await() },
            loadChapters = {
                CompletableDeferred<ApiResult<List<ManuscriptChapterDto>>>().also { chapterAnswers += it }.await()
            },
            createChapter = {
                CompletableDeferred<ApiResult<ManuscriptChapterDto>>()
                    .also { createAnswers += it }
                    .await()
            },
            reorder = { _, ids ->
                val answer = CompletableDeferred<ApiResult<List<ManuscriptChapterDto>>>()
                reorders += ids to answer
                answer.await()
            },
            publish = {
                _,
                _,
                ->
                CompletableDeferred<ApiResult<ManuscriptChapterDto>>().also { publishAnswers += it }.await()
            },
            unpublish = { _, _ ->
                CompletableDeferred<ApiResult<ManuscriptChapterDto>>().also { unpublishAnswers += it }.await()
            },
            deleteChapter = { _, _ -> CompletableDeferred<ApiResult<Unit>>().also { deleteAnswers += it }.await() },
        )

    private val state get() = controller.state.value
    private val ids get() = state.chapters.map { it.chapterId }

    private val novel = ManuscriptDto(id = "n1", title = "The Lantern Road", status = "draft")

    private fun chapter(
        id: String,
        order: Int,
        status: String = ManuscriptChapterDto.DRAFT,
    ) = ManuscriptChapterDto(
        chapterId = id,
        title = "Chapter $id",
        displayOrder = order,
        status = status,
        updatedAt = "2026-12-20T10:00:00Z",
    )

    private val a = chapter("a", 1)
    private val b = chapter("b", 2)
    private val c = chapter("c", 3)

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun answerLoad(
        novelResult: ApiResult<ManuscriptDto> = ApiResult.Success(novel),
        chapters: ApiResult<List<ManuscriptChapterDto>> = ApiResult.Success(listOf(c, a, b)),
    ) {
        novelAnswers.last().complete(novelResult)
        chapterAnswers.last().complete(chapters)
    }

    private fun loaded() {
        controller.load()
        answerLoad()
    }

    @Test
    fun `the first load shows loading, then the novel and its chapters in display order`() {
        controller.load()
        assertEquals(PageStatus.LOADING, state.status)
        answerLoad()
        assertEquals(PageStatus.READY, state.status)
        assertEquals(listOf("a", "b", "c"), ids)
        assertEquals("The Lantern Road", state.novel?.title)
    }

    @Test
    fun `a failed refresh keeps the content, a missing novel does not`() {
        loaded()
        controller.refresh(userRefresh = true)
        answerLoad(chapters = ApiResult.Failure(ApiFailure.Network))
        assertEquals(PageStatus.READY, state.status)
        assertEquals(ContentError.Unreachable, state.refreshError)
        assertEquals(listOf("a", "b", "c"), ids)

        controller.refresh(userRefresh = true)
        answerLoad(novelResult = ApiResult.Failure(ApiFailure.Http(404, "")))
        assertEquals(PageStatus.ERROR, state.status)
        assertEquals(ContentError.NotFound, state.error)
    }

    @Test
    fun `answers to an older load are dropped`() {
        loaded()
        controller.refresh(userRefresh = true)
        controller.refresh(userRefresh = true)
        // The first refresh was cancelled; only the second one's answers count.
        novelAnswers[1].complete(ApiResult.Success(novel.copy(title = "Old")))
        chapterAnswers[1].complete(ApiResult.Success(emptyList()))
        assertEquals("The Lantern Road", state.novel?.title)
        answerLoad(novelResult = ApiResult.Success(novel.copy(title = "New")))
        assertEquals("New", state.novel?.title)
        assertEquals(listOf("a", "b", "c"), ids)
    }

    @Test
    fun `a load that overlapped a write is sent again`() {
        loaded()
        controller.refresh(userRefresh = false)
        controller.act("a", ChapterAction.DELETE)
        deleteAnswers.last().complete(ApiResult.Success(Unit))
        // The novel is reloaded after the delete; then the refresh answers with the old list.
        novelAnswers.removeAt(novelAnswers.lastIndex).complete(ApiResult.Success(novel))
        answerLoad()
        assertEquals("the stale answer is not applied", listOf("b", "c"), ids)
        answerLoad(chapters = ApiResult.Success(listOf(chapter("b", 1), chapter("c", 2))))
        assertEquals(listOf("b", "c"), ids)
    }

    @Test
    fun `a refused reorder rolls back with a message`() {
        loaded()
        controller.move("c", -1)
        assertEquals(listOf("a", "c", "b"), ids)
        assertTrue(state.reordering)
        assertEquals(listOf("a", "c", "b"), reorders.single().first)
        assertEquals(DashboardMessage.Moved("Chapter c", 2), state.message)

        // Moving again waits for the first order.
        controller.move("a", 1)
        assertEquals(1, reorders.size)

        reorders.single().second.complete(ApiResult.Failure(ApiFailure.Http(400, "bad", "chapterIds")))
        assertEquals(listOf("a", "b", "c"), ids)
        assertEquals(listOf(1, 2, 3), state.chapters.map { it.displayOrder })
        assertFalse(state.reordering)
        assertEquals(DashboardMessage.ReorderFailed(ContentError.Server(400, "bad")), state.message)
    }

    @Test
    fun `a saved reorder keeps the new order`() {
        loaded()
        controller.move("a", 2)
        assertEquals(listOf("b", "c", "a"), ids)
        reorders.single().second.complete(ApiResult.Success(listOf(chapter("b", 1), chapter("c", 2), chapter("a", 3))))
        assertEquals(listOf("b", "c", "a"), ids)
        // Out-of-range moves do nothing.
        controller.move("b", -1)
        assertEquals(1, reorders.size)
    }

    @Test
    fun `publish shows the chapter as published only after the service confirms`() {
        loaded()
        controller.act("a", ChapterAction.PUBLISH)
        assertTrue("a" in state.busy)
        assertFalse(state.chapters.first().isPublished)
        controller.act("a", ChapterAction.PUBLISH)
        assertEquals("a second tap is ignored", 1, publishAnswers.size)

        publishAnswers.single().complete(ApiResult.Success(a.copy(status = ManuscriptChapterDto.PUBLISHED)))
        assertTrue(state.chapters.first().isPublished)
        assertFalse("a" in state.busy)
        assertEquals(DashboardMessage.Done(ChapterAction.PUBLISH, "Chapter a"), state.message)
        // The novel is loaded again: its status and counts changed.
        novelAnswers.last().complete(ApiResult.Success(novel.copy(status = "published", publishedChapterCount = 1)))
        assertEquals(true, state.novel?.isPublished)
    }

    @Test
    fun `failed actions are reported and never shown as done`() {
        loaded()
        controller.act("b", ChapterAction.UNPUBLISH)
        unpublishAnswers.single().complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(
            DashboardMessage.ActionFailed(ChapterAction.UNPUBLISH, "Chapter b", ContentError.Unreachable),
            state.message,
        )

        controller.act("c", ChapterAction.DELETE)
        deleteAnswers.single().complete(ApiResult.Failure(ApiFailure.Http(500, "")))
        assertEquals(listOf("a", "b", "c"), ids)

        controller.act("a", ChapterAction.PUBLISH)
        publishAnswers.last().complete(ApiResult.Failure(ApiFailure.Http(400, "Title required", "title")))
        assertEquals(DashboardMessage.TitleRequired, state.message)
        controller.act("a", ChapterAction.PUBLISH)
        publishAnswers.last().complete(ApiResult.Failure(ApiFailure.Http(400, "Body required", "body")))
        assertEquals(DashboardMessage.BodyRequired, state.message)
        assertFalse(state.chapters.first().isPublished)
    }

    @Test
    fun `a 409 on publish reloads the novel and explains the takedown`() {
        loaded()
        controller.act("a", ChapterAction.PUBLISH)
        publishAnswers.single().complete(ApiResult.Failure(ApiFailure.Http(409, "taken down")))
        assertEquals(DashboardMessage.PublishBlocked, state.message)
        val takenDown = novel.copy(moderation = ModerationDto("taken_down", "Spam", "2026-12-19T08:00:00Z"))
        answerLoad(novelResult = ApiResult.Success(takenDown))
        assertTrue(state.takenDown)

        // While taken down, publishing is refused without a request; unpublishing still works.
        controller.dismissMessage()
        controller.act("b", ChapterAction.PUBLISH)
        assertEquals(1, publishAnswers.size)
        assertEquals(DashboardMessage.PublishBlocked, state.message)
        controller.act("b", ChapterAction.UNPUBLISH)
        assertEquals(1, unpublishAnswers.size)
    }

    @Test
    fun `new chapter is appended and opened once`() {
        loaded()
        controller.newChapter()
        controller.newChapter()
        assertEquals(1, createAnswers.size)
        createAnswers.single().complete(ApiResult.Success(chapter("d", 4)))
        assertEquals(listOf("a", "b", "c", "d"), ids)
        assertEquals("d", state.openChapter)
        controller.chapterOpened()
        assertNull(state.openChapter)

        controller.newChapter()
        createAnswers.last().complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(DashboardMessage.CreateFailed(ContentError.Unreachable), state.message)
        assertNull(state.openChapter)
    }

    @Test
    fun `cancellation is silent`() {
        loaded()
        controller.act("a", ChapterAction.PUBLISH)
        scope.cancel()
        assertNull(state.message)
    }

    @Test
    fun `chapter actions and new chapters wait while a reorder is saving, and moves wait for them`() {
        loaded()
        controller.move("c", -1)
        controller.act("a", ChapterAction.DELETE)
        controller.act("b", ChapterAction.PUBLISH)
        controller.newChapter()
        assertTrue(deleteAnswers.isEmpty())
        assertTrue(publishAnswers.isEmpty())
        assertTrue(createAnswers.isEmpty())
        reorders.single().second.complete(ApiResult.Success(listOf(chapter("a", 1), chapter("c", 2), chapter("b", 3))))
        assertEquals(listOf("a", "c", "b"), ids)

        // While a publish is on its way, moving waits, so the order always lists every chapter.
        controller.act("b", ChapterAction.PUBLISH)
        controller.move("a", 1)
        assertEquals(1, reorders.size)
        publishAnswers.single().complete(ApiResult.Success(chapter("b", 3, ManuscriptChapterDto.PUBLISHED)))
        controller.move("a", 1)
        assertEquals(2, reorders.size)
        // The reorder answer carries the old status; the newer published state stays.
        reorders.last().second.complete(
            ApiResult.Success(listOf(chapter("c", 1), chapter("a", 2), chapter("b", 3))),
        )
        assertEquals(listOf("c", "a", "b"), ids)
        assertTrue(state.chapters.last().isPublished)
        assertNull(state.message as? DashboardMessage.ReorderFailed)
    }

    @Test
    fun `an older novel reload never replaces a newer one`() {
        loaded()
        controller.act("a", ChapterAction.PUBLISH)
        publishAnswers.last().complete(ApiResult.Success(a.copy(status = ManuscriptChapterDto.PUBLISHED)))
        val first = novelAnswers.last()
        controller.act("b", ChapterAction.PUBLISH)
        publishAnswers.last().complete(ApiResult.Success(b.copy(status = ManuscriptChapterDto.PUBLISHED)))
        val second = novelAnswers.last()
        second.complete(ApiResult.Success(novel.copy(publishedChapterCount = 2)))
        first.complete(ApiResult.Success(novel.copy(publishedChapterCount = 1)))
        assertEquals(2, state.novel?.publishedChapterCount)
    }
}
