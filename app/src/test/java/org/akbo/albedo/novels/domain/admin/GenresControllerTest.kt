package org.akbo.albedo.novels.domain.admin

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.akbo.albedo.novels.data.admin.ModerationGenreDto
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenresControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val fetches = mutableListOf<CompletableDeferred<ApiResult<List<ModerationGenreDto>>>>()
    private val sent = mutableListOf<String>()
    private val answers = mutableListOf<CompletableDeferred<ApiResult<ModerationGenreDto>>>()

    private val controller =
        GenresController(
            scope = scope,
            fetch = {
                val answer = CompletableDeferred<ApiResult<List<ModerationGenreDto>>>()
                fetches += answer
                answer.await()
            },
            create = { slug, name ->
                sent += "create $slug $name"
                CompletableDeferred<ApiResult<ModerationGenreDto>>().also { answers += it }.await()
            },
            update = { slug, name, retired ->
                sent += "update $slug $name $retired"
                CompletableDeferred<ApiResult<ModerationGenreDto>>().also { answers += it }.await()
            },
        )

    private val state get() = controller.state.value

    @After
    fun tearDown() {
        scope.cancel()
    }

    private val fantasy = ModerationGenreDto("fantasy", "Fantasy", retired = false, novelCount = 3)
    private val poetry = ModerationGenreDto("poetry", "Poetry", retired = false, novelCount = 0)

    private fun loaded() {
        controller.load()
        fetches.last().complete(ApiResult.Success(listOf(fantasy, poetry)))
    }

    @Test
    fun `empty and error lists are distinct`() {
        controller.load()
        fetches.last().complete(ApiResult.Success(emptyList()))
        assertEquals(ListStatus.EMPTY, state.status)
        controller.load()
        fetches.last().complete(ApiResult.Failure(ApiFailure.Malformed))
        assertEquals(ListStatus.ERROR, state.status)
    }

    @Test
    fun `the slug follows the name until edited`() {
        loaded()
        controller.editName("Slice of Life")
        assertEquals("slice-of-life", state.form.slug)
        controller.editSlug("sol")
        controller.editName("Slice of Life Stories")
        assertEquals("sol", state.form.slug)
        controller.editSlug("")
        controller.editName("Horror")
        assertEquals("horror", state.form.slug)
    }

    @Test
    fun `invalid slugs and names are not sent`() {
        loaded()
        controller.add()
        assertEquals(GenreFieldError.Rule(ModerationProblem.NAME_REQUIRED), state.form.nameError)
        assertEquals(GenreFieldError.Rule(ModerationProblem.SLUG_REQUIRED), state.form.slugError)
        controller.editName("Slice of Life")
        controller.editSlug("Slice_Of_Life")
        controller.add()
        assertNull(state.form.nameError)
        assertEquals(GenreFieldError.Rule(ModerationProblem.SLUG_FORMAT), state.form.slugError)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `adding sends the slug and collapsed name and appends the answer`() {
        loaded()
        controller.editName("  Slice   of Life ")
        controller.add()
        controller.add()
        assertEquals(listOf("create slice-of-life Slice of Life"), sent)
        assertTrue(state.adding)
        answers.single().complete(ApiResult.Success(ModerationGenreDto("slice-of-life", "Slice of Life", false, 0)))
        assertEquals(listOf("fantasy", "poetry", "slice-of-life"), state.items.map { it.slug })
        assertEquals(GenreForm(), state.form)
        assertEquals(GenreDone.Added("Slice of Life"), state.done)
    }

    @Test
    fun `an existing slug is a 409 on the slug field`() {
        loaded()
        controller.editName("Fantasy")
        controller.add()
        answers.single().complete(ApiResult.Failure(ApiFailure.Http(409, "Genre exists.")))
        assertEquals(GenreFieldError.SlugTaken("fantasy"), state.form.slugError)
        assertEquals("Fantasy", state.form.name)
        assertEquals(2, state.items.size)
    }

    @Test
    fun `a 400 with a field goes to that field, anything else to the form`() {
        loaded()
        controller.editName("Odd")
        controller.add()
        answers.last().complete(ApiResult.Failure(ApiFailure.Http(400, "Name is not allowed.", field = "name")))
        assertEquals(GenreFieldError.Refused("Name is not allowed."), state.form.nameError)
        controller.add()
        answers.last().complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(AdminError.Unreachable, state.form.formError)
    }

    @Test
    fun `rename saves only a changed valid name`() {
        loaded()
        controller.startRename("poetry")
        controller.saveRename()
        assertNull(state.renaming)
        assertTrue(sent.isEmpty())

        controller.startRename("poetry")
        controller.editRename("   ")
        controller.saveRename()
        assertEquals(GenreFieldError.Rule(ModerationProblem.NAME_REQUIRED), state.renaming!!.error)
        controller.editRename("Verse")
        controller.saveRename()
        controller.saveRename()
        assertEquals(listOf("update poetry Verse null"), sent)
        answers.single().complete(ApiResult.Success(poetry.copy(name = "Verse")))
        assertEquals("Verse", state.items.first { it.slug == "poetry" }.name)
        assertNull(state.renaming)
        assertEquals(GenreDone.Renamed("Verse"), state.done)
    }

    @Test
    fun `retiring a genre in use asks first, unused ones and bringing back do not`() {
        loaded()
        controller.setRetired("fantasy", true)
        assertEquals(fantasy, state.confirmRetire)
        assertTrue(sent.isEmpty())
        controller.dismissRetire()
        controller.setRetired("fantasy", true)
        controller.confirmRetire()
        assertEquals("update fantasy null true", sent.single())
        answers.single().complete(ApiResult.Success(fantasy.copy(retired = true)))
        assertTrue(state.items.first().retired)

        controller.setRetired("poetry", true)
        assertNull(state.confirmRetire)
        assertEquals("update poetry null true", sent.last())
        answers.last().complete(ApiResult.Success(poetry.copy(retired = true)))
        controller.setRetired("fantasy", false)
        assertEquals("update fantasy null false", sent.last())
    }

    @Test
    fun `a refused change keeps the genre and shows on its row`() {
        loaded()
        controller.setRetired("poetry", true)
        controller.setRetired("poetry", true)
        assertEquals(1, sent.size)
        assertTrue("poetry" in state.busy)
        answers.single().complete(ApiResult.Failure(ApiFailure.Http(500, "")))
        assertFalse(state.items.first { it.slug == "poetry" }.retired)
        assertEquals(GenreRowError("poetry", AdminError.Refused(500, "")), state.rowError)
        assertTrue(state.busy.isEmpty())
    }

    @Test
    fun `a missing genre reloads the list`() {
        loaded()
        controller.setRetired("poetry", true)
        answers.single().complete(ApiResult.Failure(ApiFailure.Http(404, "")))
        assertEquals(AdminError.NotFound, state.rowError!!.error)
        assertEquals(2, fetches.size)
    }

    @Test
    fun `nothing is added before the list has loaded`() {
        controller.load()
        controller.editName("Horror")
        controller.add()
        assertTrue(sent.isEmpty())
        fetches.last().complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(ListStatus.ERROR, state.status)
        controller.add()
        assertTrue(sent.isEmpty())
        assertEquals(ListStatus.ERROR, state.status)
    }

    @Test
    fun `an add that lands after the list was replaced by an error reloads instead of showing it alone`() {
        loaded()
        controller.editName("Horror")
        controller.add()
        // A reload fails into the error state while the add is on its way.
        controller.load()
        fetches.last().complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(ListStatus.ERROR, state.status)
        answers.single().complete(ApiResult.Success(ModerationGenreDto("horror", "Horror", false, 0)))
        assertEquals(ListStatus.LOADING, state.status)
        assertTrue(state.items.isEmpty())
        assertEquals(GenreDone.Added("Horror"), state.done)
        fetches.last().complete(
            ApiResult.Success(listOf(fantasy, poetry, ModerationGenreDto("horror", "Horror", false, 0))),
        )
        assertEquals(listOf("fantasy", "poetry", "horror"), state.items.map { it.slug })
    }

    @Test
    fun `a refused slug is marked on the slug field`() {
        loaded()
        controller.editName("Odd")
        controller.add()
        answers.last().complete(ApiResult.Failure(ApiFailure.Http(400, "slug must be lower-case", field = "slug")))
        assertEquals(GenreFieldError.Refused("slug must be lower-case"), state.form.slugError)
    }
}
