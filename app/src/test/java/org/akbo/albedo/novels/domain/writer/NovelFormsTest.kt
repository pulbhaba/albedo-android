package org.akbo.albedo.novels.domain.writer

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.novels.CompletionStatus
import org.akbo.albedo.novels.domain.FormMessage
import org.akbo.albedo.novels.domain.Message
import org.akbo.albedo.novels.domain.asForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelFormsTest {
    private val filled =
        NovelForm(
            title = "  The Lantern Road ",
            synopsis = "A road. ",
            coverUrl = "https://images.example.org/lantern.jpg",
            genres = listOf("fantasy"),
            tags = listOf("quest", " slow  burn "),
            completion = CompletionStatus.HIATUS,
            isbn = "0-306-40615-2",
        )

    @Test
    fun `validation matches the service rules`() {
        assertTrue(NovelForms.validate(filled).isEmpty)
        assertEquals(
            Message.NOVEL_TITLE_REQUIRED.asForm(),
            NovelForms.validate(NovelForm(title = "  "))[NovelField.TITLE],
        )

        val errors =
            NovelForms.validate(
                NovelForm(
                    title = "x".repeat(256),
                    synopsis = "s".repeat(5001),
                    coverUrl = "ftp://example.org/a.png",
                    genres = listOf("a", "b", "c", "d"),
                    tags = List(11) { "t$it" },
                    isbn = "9".repeat(33),
                ),
            )
        assertEquals(Message.TOO_LONG.asForm(255), errors[NovelField.TITLE])
        assertEquals(Message.TOO_LONG.asForm(5000), errors[NovelField.SYNOPSIS])
        assertEquals(Message.COVER_URL_INVALID.asForm(), errors[NovelField.COVER_URL])
        assertEquals(Message.GENRES_LIMIT.asForm(3), errors[NovelField.GENRES])
        assertEquals(Message.TAGS_LIMIT.asForm(10), errors[NovelField.TAGS])
        assertEquals(Message.TOO_LONG.asForm(32), errors[NovelField.ISBN])

        assertEquals(
            Message.TAG_TOO_LONG.asForm(30),
            NovelForms.validate(NovelForm(title = "T", tags = listOf("x".repeat(31))))[NovelField.TAGS],
        )
        // http is accepted like the service does; display loads only https.
        assertNull(
            NovelForms.validate(NovelForm(title = "T", coverUrl = "http://example.org/a.png"))[NovelField.COVER_URL],
        )
        assertFalse(NovelForms.isHttpUrl("https://exa mple.org/a.png"))
        assertFalse(NovelForms.isHttpUrl("javascript:alert(1)"))
    }

    @Test
    fun `tags are normalised and de-duplicated, genres stop at three`() {
        assertEquals(listOf("quest", "slow burn"), NovelForms.addTags(listOf("quest"), " Quest, slow   burn ,, "))
        assertEquals(listOf("a", "b", "c"), NovelForms.toggleGenre(listOf("a", "b", "c"), "d"))
        assertEquals(listOf("a", "c"), NovelForms.toggleGenre(listOf("a", "b", "c"), "b"))
        assertEquals(listOf("a", "d"), NovelForms.toggleGenre(listOf("a"), "d"))
    }

    @Test
    fun `create leaves out empty optional values`() {
        val payload = NovelForms.createPayload(NovelForm(title = " Only a title "))
        assertEquals(JsonPrimitive("Only a title"), payload["title"])
        assertEquals(JsonPrimitive("ongoing"), payload["completionStatus"])
        assertEquals(JsonArray(emptyList()), payload["genres"])
        assertFalse("synopsis" in payload)
        assertFalse("coverUrl" in payload)
        assertFalse("isbn" in payload)

        val full = NovelForms.createPayload(filled)
        assertEquals(JsonPrimitive("A road."), full["synopsis"])
        assertEquals(JsonArray(listOf(JsonPrimitive("quest"), JsonPrimitive("slow burn"))), full["tags"])
        assertEquals(JsonPrimitive("hiatus"), full["completionStatus"])
    }

    @Test
    fun `update sends only changed fields and null to clear`() {
        val original =
            filled.copy(
                title = "The Lantern Road",
                synopsis = "A road.",
                tags = listOf("quest", "slow burn"),
            )
        assertTrue(NovelForms.updatePayload(original, original).isEmpty())
        // Whitespace-only changes are not changes.
        assertTrue(NovelForms.updatePayload(original.copy(title = " The Lantern Road "), original).isEmpty())

        val cleared = original.copy(synopsis = " ", coverUrl = "", isbn = "", completion = CompletionStatus.COMPLETED)
        val payload = NovelForms.updatePayload(cleared, original)
        assertEquals(setOf("synopsis", "coverUrl", "isbn", "completionStatus"), payload.keys)
        assertEquals(JsonNull, payload["synopsis"])
        assertEquals(JsonNull, payload["coverUrl"])
        assertEquals(JsonNull, payload["isbn"])
        assertEquals(JsonPrimitive("completed"), payload["completionStatus"])

        val lists = NovelForms.updatePayload(original.copy(genres = emptyList(), tags = listOf("quest")), original)
        assertEquals(JsonArray(emptyList()), lists["genres"])
        assertEquals(JsonArray(listOf(JsonPrimitive("quest"))), lists["tags"])
    }

    @Test
    fun `refusals map to the field they name`() {
        val genre = NovelForms.fieldErrors(ApiFailure.Http(400, "Genre fantasy is retired.", "genres"))
        assertEquals(FormMessage.Server("Genre fantasy is retired."), genre?.get(NovelField.GENRES))

        val isbn = NovelForms.fieldErrors(ApiFailure.Http(409, "conflict"))
        assertEquals(Message.ISBN_IN_USE.asForm(), isbn?.get(NovelField.ISBN))

        // A field the form does not show, and other failures, belong to the whole form.
        assertNull(NovelForms.fieldErrors(ApiFailure.Http(400, "Status cannot be changed.", "status")))
        assertNull(NovelForms.fieldErrors(ApiFailure.Http(503, "down")))
        assertNull(NovelForms.fieldErrors(ApiFailure.Network))
        assertEquals(NovelField.COVER_URL, NovelForms.fieldOf("coverUrl"))
    }
}
