package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.domain.novels.ContentError
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val uploads = mutableListOf<Triple<ByteArray, String, (Float) -> Unit>>()
    private val uploadAnswers = mutableListOf<CompletableDeferred<ApiResult<ManuscriptDto>>>()
    private val removeAnswers = mutableListOf<CompletableDeferred<ApiResult<Unit>>>()
    private val previews = mutableListOf<CompletableDeferred<ApiResult<ByteArray?>>>()
    private val novels = mutableListOf<ManuscriptDto>()

    private val draft = ManuscriptDto(id = "n1", title = "Draft novel", status = "draft")

    private val controller =
        CoverController(
            scope = scope,
            upload = { bytes, type, progress ->
                uploads += Triple(bytes, type, progress)
                CompletableDeferred<ApiResult<ManuscriptDto>>().also { uploadAnswers += it }.await()
            },
            remove = { CompletableDeferred<ApiResult<Unit>>().also { removeAnswers += it }.await() },
            reloadNovel = { ApiResult.Success(draft) },
            ownerCover = { CompletableDeferred<ApiResult<ByteArray?>>().also { previews += it }.await() },
            onNovel = { novels += it },
        )

    private val state get() = controller.state.value

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun image(
        type: String? = "image/png",
        width: Int = 800,
        height: Int = 1200,
        size: Int = 1000,
    ) = PickedImage.Ready(ByteArray(size) { 1 }, type, width, height)

    @Test
    fun `images that break the rules are not sent`() {
        controller.picked(image(type = "image/gif"))
        assertEquals(CoverProblem.WrongType, state.problem)
        controller.picked(image(width = 150))
        assertEquals(CoverProblem.TooSmall(150, 1200), state.problem)
        controller.picked(image(height = 4500))
        assertEquals(CoverProblem.TooBig(800, 4500), state.problem)
        controller.picked(PickedImage.TooLarge(3_000_000, "image/jpeg"))
        assertEquals(CoverProblem.TooLarge(3_000_000), state.problem)
        controller.picked(PickedImage.Unreadable)
        assertEquals(CoverProblem.Unreadable, state.problem)
        assertTrue(uploads.isEmpty())
    }

    @Test
    fun `an upload shows progress and reports the new cover only when the service confirms`() {
        val picked = image(type = "image/jpg")
        controller.picked(picked)
        assertEquals(CoverPhase.UPLOADING, state.phase)
        assertEquals("image/jpeg", uploads.single().second)
        assertArrayEquals(picked.bytes, uploads.single().first)
        assertFalse(state.cropped)

        uploads.single().third(0.5f)
        assertEquals(0.5f, state.progress)
        assertTrue(novels.isEmpty())

        val uploaded = draft.copy(coverImageUrl = "/covers/n1/abc.png")
        uploadAnswers.single().complete(ApiResult.Success(uploaded))
        assertEquals(CoverPhase.IDLE, state.phase)
        assertEquals(CoverMessage.Uploaded, state.message)
        assertEquals(listOf(uploaded), novels)
        // A draft's cover is previewed through the author's route.
        previews.single().complete(ApiResult.Success(byteArrayOf(9)))
        assertArrayEquals(byteArrayOf(9), state.ownerImage)
    }

    @Test
    fun `refused uploads explain why`() {
        controller.picked(image())
        uploadAnswers.last().complete(ApiResult.Failure(ApiFailure.Http(413, "")))
        assertEquals(CoverProblem.Refused(413, ""), state.problem)
        controller.picked(image())
        uploadAnswers.last().complete(ApiResult.Failure(ApiFailure.Http(400, "Image is damaged.", "body")))
        assertEquals(CoverProblem.Refused(400, "Image is damaged."), state.problem)
        controller.picked(image())
        uploadAnswers.last().complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(CoverProblem.Failed(ContentError.Unreachable), state.problem)
        assertTrue(novels.isEmpty())
    }

    @Test
    fun `cancel stops the upload and changes nothing`() {
        controller.picked(image(width = 1200, height = 800))
        assertTrue(state.cropped)
        controller.cancel()
        assertEquals(CoverPhase.IDLE, state.phase)
        assertEquals(CoverMessage.Cancelled, state.message)
        // The screen shows what the service has after the cancel, not the late upload answer.
        assertEquals(listOf(draft), novels)
        uploadAnswers.single().complete(ApiResult.Success(draft.copy(coverImageUrl = "/covers/n1/x.png")))
        assertEquals(listOf(draft), novels)
    }

    @Test
    fun `remove reports only a confirmed removal`() {
        controller.removeCover()
        assertEquals(CoverPhase.REMOVING, state.phase)
        removeAnswers.single().complete(ApiResult.Failure(ApiFailure.Http(500, "")))
        assertEquals(ContentError.Server(500, ""), state.removeError)
        assertTrue(novels.isEmpty())

        controller.removeCover()
        removeAnswers.last().complete(ApiResult.Success(Unit))
        assertEquals(CoverMessage.Removed, state.message)
        assertEquals(listOf(draft), novels)
    }

    @Test
    fun `public covers load from their URL, not the author's route`() {
        controller.refreshPreview(draft.copy(status = "published", coverImageUrl = "/covers/n1/a.png"))
        assertTrue(previews.isEmpty())
        assertNull(state.ownerImage)
        controller.refreshPreview(draft.copy(coverImageUrl = "/covers/n1/a.png"))
        controller.refreshPreview(draft.copy(coverImageUrl = "/covers/n1/a.png"))
        assertEquals("the same cover is fetched once", 1, previews.size)
        previews.single().complete(ApiResult.Failure(ApiFailure.Network))
        assertTrue(state.ownerImageFailed)
    }
}
