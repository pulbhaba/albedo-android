package org.akbo.albedo.novels.domain.admin

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.akbo.albedo.novels.data.admin.ModeratedChapterDto
import org.akbo.albedo.novels.data.admin.ModeratedNovelDto
import org.akbo.albedo.novels.data.admin.NovelModerationDto
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.ChapterContentDto
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.writer.PageStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeratedNovelControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val loads = mutableListOf<CompletableDeferred<ApiResult<ModeratedNovelDto>>>()
    private val actions = mutableListOf<Pair<String, CompletableDeferred<ApiResult<ModeratedNovelDto>>>>()
    private val changed = mutableListOf<ModeratedNovelDto>()

    private val controller =
        ModeratedNovelController(
            scope = scope,
            novelId = "n1",
            loadNovel = {
                val answer = CompletableDeferred<ApiResult<ModeratedNovelDto>>()
                loads += answer
                answer.await()
            },
            takedown = { _, reason ->
                val answer = CompletableDeferred<ApiResult<ModeratedNovelDto>>()
                actions += "takedown:$reason" to answer
                answer.await()
            },
            restore = {
                val answer = CompletableDeferred<ApiResult<ModeratedNovelDto>>()
                actions += "restore" to answer
                answer.await()
            },
            onChanged = { changed += it },
        )

    private val state get() = controller.state.value

    @After
    fun tearDown() {
        scope.cancel()
    }

    private val chapters = listOf(ModeratedChapterDto(chapterId = "c1", number = 1, title = "One"))

    private fun novel(
        takenDown: Boolean = false,
        reason: String? = null,
        withChapters: Boolean = true,
    ) = ModeratedNovelDto(
        id = "n1",
        title = "Moon",
        moderation =
            NovelModerationDto(
                state = if (takenDown) NovelModerationDto.TAKEN_DOWN else NovelModerationDto.PUBLISHED,
                reason = reason,
                at = if (takenDown) "2026-12-20T10:00:00Z" else null,
                by = if (takenDown) "admin" else null,
            ),
        chapters = if (withChapters) chapters else null,
    )

    private fun loaded(novel: ModeratedNovelDto = novel()) {
        controller.load()
        loads.last().complete(ApiResult.Success(novel))
    }

    @Test
    fun `take down asks for a reason and validates it before sending`() {
        loaded()
        controller.openTakedown()
        assertEquals(ModerationDialog.Takedown("", changing = false), state.dialog)
        controller.confirm()
        assertTrue(actions.isEmpty())
        assertEquals(ModerationProblem.REASON_REQUIRED, (state.dialog as ModerationDialog.Takedown).problem)
        controller.editReason("a".repeat(501))
        assertEquals(ModerationProblem.REASON_TOO_LONG, (state.dialog as ModerationDialog.Takedown).problem)
        controller.confirm()
        assertTrue(actions.isEmpty())
        controller.editReason("  Copied from another author  ")
        assertNull((state.dialog as ModerationDialog.Takedown).problem)
        controller.confirm()
        assertEquals("takedown:Copied from another author", actions.single().first)
        assertTrue(state.acting)
    }

    @Test
    fun `a confirmed takedown shows the service answer and keeps the chapters`() {
        loaded()
        controller.openTakedown()
        controller.editReason("Copied")
        controller.confirm()
        controller.confirm()
        assertEquals(1, actions.size)
        actions.single().second.complete(
            ApiResult.Success(novel(takenDown = true, reason = "Copied", withChapters = false)),
        )
        assertTrue(state.novel!!.isTakenDown)
        assertEquals("Copied", state.novel!!.moderation.reason)
        assertEquals(chapters, state.novel!!.chapters)
        assertNull(state.dialog)
        assertEquals(ModerationDone.TAKEN_DOWN, state.done)
        assertTrue(changed.single().isTakenDown)
    }

    @Test
    fun `a refused takedown keeps the dialog and the novel as it was`() {
        loaded()
        controller.openTakedown()
        controller.editReason("Copied")
        controller.confirm()
        actions.single().second.complete(
            ApiResult.Failure(ApiFailure.Http(400, "Reason is invalid.", field = "reason")),
        )
        assertFalse(state.novel!!.isTakenDown)
        assertTrue(state.dialog is ModerationDialog.Takedown)
        assertEquals(AdminError.Refused(400, "Reason is invalid."), state.actionError)
        assertFalse(state.acting)
        assertTrue(changed.isEmpty())
    }

    @Test
    fun `changing the reason starts from the current one`() {
        loaded(novel(takenDown = true, reason = "Spam"))
        controller.openTakedown()
        assertEquals(ModerationDialog.Takedown("Spam", changing = true), state.dialog)
        controller.editReason("Spam links")
        controller.confirm()
        actions.single().second.complete(ApiResult.Success(novel(takenDown = true, reason = "Spam links")))
        assertEquals(ModerationDone.REASON_CHANGED, state.done)
    }

    @Test
    fun `restore is confirmed and only offered while taken down`() {
        loaded()
        controller.openRestore()
        assertNull(state.dialog)
        loaded(novel(takenDown = true, reason = "Spam"))
        controller.openRestore()
        assertEquals(ModerationDialog.Restore, state.dialog)
        controller.confirm()
        assertEquals("restore", actions.single().first)
        controller.dismissDialog()
        assertEquals(ModerationDialog.Restore, state.dialog)
        actions.single().second.complete(ApiResult.Success(novel()))
        assertFalse(state.novel!!.isTakenDown)
        assertEquals(ModerationDone.RESTORED, state.done)
    }

    @Test
    fun `a novel gone for administrators reloads into not found`() {
        loaded(novel(takenDown = true, reason = "Spam"))
        controller.openRestore()
        controller.confirm()
        actions.single().second.complete(ApiResult.Failure(ApiFailure.Http(404, "")))
        assertEquals(AdminError.NotFound, state.actionError)
        loads.last().complete(ApiResult.Failure(ApiFailure.Http(404, "")))
        assertEquals(PageStatus.ERROR, state.status)
        assertEquals(ContentError.NotFound, state.error)
        assertNull(state.dialog)
    }

    @Test
    fun `a load that overlapped an action is sent again`() {
        loaded()
        controller.refresh(userRefresh = true)
        controller.openTakedown()
        controller.editReason("Copied")
        controller.confirm()
        actions.single().second.complete(ApiResult.Success(novel(takenDown = true, reason = "Copied")))
        loads.last().complete(ApiResult.Success(novel()))
        assertTrue(state.novel!!.isTakenDown)
        loads.last().complete(ApiResult.Success(novel(takenDown = true, reason = "Copied")))
        assertTrue(state.novel!!.isTakenDown)
    }

    @Test
    fun `a failed refresh keeps the novel`() {
        loaded()
        controller.refresh(userRefresh = true)
        loads.last().complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(PageStatus.READY, state.status)
        assertEquals(ContentError.Unreachable, state.refreshError)
    }
}

class ModeratedChapterControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val loads = mutableListOf<Pair<String, CompletableDeferred<ApiResult<ChapterContentDto>>>>()
    private val controller =
        ModeratedChapterController(scope, "n1", "c1") { _, chapterId ->
            val answer = CompletableDeferred<ApiResult<ChapterContentDto>>()
            loads += chapterId to answer
            answer.await()
        }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `next opens the next chapter and drops the older answer`() {
        controller.load()
        loads.last().second.complete(
            ApiResult.Success(
                ChapterContentDto(
                    chapterId = "c1",
                    number = 1,
                    totalPublishedChapters = 2,
                    nextChapterId = "c2",
                    body = "a",
                ),
            ),
        )
        controller.next()
        assertEquals("c2", loads.last().first)
        val c2 = loads.last()
        controller.open("c1")
        c2.second.complete(ApiResult.Failure(ApiFailure.Http(404, "")))
        assertEquals(PageStatus.LOADING, controller.state.value.status)
        loads.last().second.complete(ApiResult.Failure(ApiFailure.Http(404, "")))
        assertEquals(ContentError.NotFound, controller.state.value.error)
    }
}
