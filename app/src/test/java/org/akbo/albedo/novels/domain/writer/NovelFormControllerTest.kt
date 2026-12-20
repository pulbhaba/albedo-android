package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.GenreDto
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.domain.FormMessage
import org.akbo.albedo.novels.domain.Message
import org.akbo.albedo.novels.domain.asForm
import org.akbo.albedo.novels.domain.novels.ContentError
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelFormControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val novel = ManuscriptDto(id = "n1", title = "The Lantern Road", synopsis = "A road.", isbn = "0306406152")

    private val loads = mutableListOf<CompletableDeferred<ApiResult<ManuscriptDto>>>()
    private val genreAnswers = mutableListOf<CompletableDeferred<ApiResult<List<GenreDto>>>>()
    private val creates = mutableListOf<Pair<JsonObject, CompletableDeferred<ApiResult<ManuscriptDto>>>>()
    private val updates = mutableListOf<Pair<JsonObject, CompletableDeferred<ApiResult<ManuscriptDto>>>>()
    private val deletes = mutableListOf<CompletableDeferred<ApiResult<Unit>>>()

    private fun controller(novelId: String?) =
        NovelFormController(
            scope = scope,
            novelId = novelId,
            loadNovel = { CompletableDeferred<ApiResult<ManuscriptDto>>().also { loads += it }.await() },
            loadGenres = { CompletableDeferred<ApiResult<List<GenreDto>>>().also { genreAnswers += it }.await() },
            create = { payload ->
                CompletableDeferred<ApiResult<ManuscriptDto>>().also { creates += payload to it }.await()
            },
            update = { _, payload ->
                CompletableDeferred<ApiResult<ManuscriptDto>>().also { updates += payload to it }.await()
            },
            deleteNovel = { CompletableDeferred<ApiResult<Unit>>().also { deletes += it }.await() },
        )

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `create validates first, then reports the new novel`() {
        val form = controller(null)
        form.start()
        genreAnswers.single().complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(GenreStatus.FAILED, form.state.value.genreStatus)

        form.submit()
        assertEquals(Message.NOVEL_TITLE_REQUIRED.asForm(), form.state.value.errors[NovelField.TITLE])
        assertTrue(creates.isEmpty())

        form.edit { it.copy(title = "New story") }
        assertNull("typing clears the field's error", form.state.value.errors[NovelField.TITLE])
        assertTrue(form.state.value.dirty)
        form.submit()
        form.submit()
        assertEquals(1, creates.size)
        creates.single().second.complete(ApiResult.Success(novel.copy(id = "n9", title = "New story")))
        assertEquals(NovelFormDone.Created("n9"), form.state.value.done)
        assertFalse(form.state.value.dirty)
    }

    @Test
    fun `a refused save keeps the form and shows the error under its field`() {
        val form = controller(null)
        form.edit { it.copy(title = "Story", isbn = "0306406152") }
        form.submit()
        creates.last().second.complete(ApiResult.Failure(ApiFailure.Http(409, "conflict")))
        assertEquals(Message.ISBN_IN_USE.asForm(), form.state.value.errors[NovelField.ISBN])
        assertNull(form.state.value.done)
        assertEquals("Story", form.state.value.form.title)

        form.submit()
        creates.last().second.complete(ApiResult.Failure(ApiFailure.Http(400, "Too many tags.", "tags")))
        assertEquals(FormMessage.Server("Too many tags."), form.state.value.errors[NovelField.TAGS])

        form.submit()
        creates.last().second.complete(ApiResult.Failure(ApiFailure.Http(503, "")))
        assertEquals(ContentError.Server(503, ""), form.state.value.submitError)
        assertNull(form.state.value.done)
    }

    @Test
    fun `settings send only the changed fields`() {
        val form = controller("n1")
        form.start()
        loads.single().complete(ApiResult.Success(novel))
        assertEquals("The Lantern Road", form.state.value.form.title)
        assertFalse(form.state.value.dirty)

        form.submit()
        assertTrue("nothing changed: nothing is sent", updates.isEmpty())
        assertEquals(NovelFormDone.Saved, form.state.value.done)
        form.doneHandled()

        form.edit { it.copy(synopsis = "", isbn = "") }
        form.submit()
        val payload = updates.single().first
        assertEquals(setOf("synopsis", "isbn"), payload.keys)
        assertEquals(JsonNull, payload["synopsis"])
        updates.single().second.complete(ApiResult.Success(novel.copy(synopsis = "", isbn = null)))
        assertEquals(NovelFormDone.Saved, form.state.value.done)
        assertFalse(form.state.value.dirty)
    }

    @Test
    fun `delete needs the exact title and reports failures`() {
        val form = controller("n1")
        form.start()
        loads.single().complete(ApiResult.Success(novel))
        assertFalse(form.confirmsDelete("the lantern road"))
        form.delete("The Lantern")
        assertTrue(deletes.isEmpty())

        assertTrue(form.confirmsDelete(" The Lantern Road "))
        form.delete("The Lantern Road")
        deletes.single().complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(ContentError.Unreachable, form.state.value.deleteError)
        assertNull(form.state.value.done)

        form.delete("The Lantern Road")
        deletes.last().complete(ApiResult.Success(Unit))
        assertEquals(NovelFormDone.Deleted, form.state.value.done)
    }

    @Test
    fun `a typed tag that was never added is saved and counts for the leave guard`() {
        val form = controller("n1")
        form.start()
        loads.single().complete(ApiResult.Success(novel.copy(tags = listOf("quest"))))
        form.editTagInput("slow burn")
        assertTrue("an unadded tag is unsaved work", form.state.value.dirty)

        form.submit()
        assertEquals("", form.state.value.tagInput)
        val sent = updates.single().first
        assertEquals(
            kotlinx.serialization.json.JsonArray(
                listOf(
                    kotlinx.serialization.json.JsonPrimitive("quest"),
                    kotlinx.serialization.json.JsonPrimitive("slow burn"),
                ),
            ),
            sent["tags"],
        )
    }

    @Test
    fun `leaving the tag field adds the typed tags`() {
        val form = controller(null)
        form.edit { it.copy(title = "Story") }
        form.editTagInput("a, b ,")
        form.commitTags()
        assertEquals(listOf("a", "b"), form.state.value.form.tags)
        assertEquals("", form.state.value.tagInput)
    }
}
