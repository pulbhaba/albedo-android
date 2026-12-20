package org.akbo.albedo.novels.domain.writer

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.novels.CompletionStatus
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.domain.FormErrors
import org.akbo.albedo.novels.domain.FormMessage
import org.akbo.albedo.novels.domain.Message
import org.akbo.albedo.novels.domain.asForm

/** The fields of the novel form, in screen order. */
enum class NovelField {
    TITLE,
    SYNOPSIS,
    COVER_URL,
    GENRES,
    TAGS,
    COMPLETION_STATUS,
    ISBN,
}

/** The editable novel metadata as the form holds it. The Draft/Published state is not editable. */
data class NovelForm(
    val title: String = "",
    val synopsis: String = "",
    val coverUrl: String = "",
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val completion: CompletionStatus = CompletionStatus.ONGOING,
    val isbn: String = "",
) {
    companion object {
        fun from(novel: ManuscriptDto): NovelForm =
            NovelForm(
                title = novel.title,
                synopsis = novel.synopsis.orEmpty(),
                coverUrl = novel.coverUrl.orEmpty(),
                genres = novel.genres,
                tags = novel.tags,
                completion = novel.completion,
                isbn = novel.isbn.orEmpty(),
            )
    }
}

/** The novels service's metadata rules, checked before saving, and the request bodies (web `manuscripts.ts`). */
object NovelForms {
    const val MAX_TITLE_LENGTH = 255
    const val MAX_SYNOPSIS_LENGTH = 5000
    const val MAX_COVER_URL_LENGTH = 500
    const val MAX_ISBN_LENGTH = 32
    const val MAX_GENRES = 3
    const val MAX_TAGS = 10
    const val MAX_TAG_LENGTH = 30

    private val whitespace = Regex("\\s+")

    /** Collapses whitespace in a tag; "" when nothing is left. */
    fun normalizeTag(value: String): String = value.replace(whitespace, " ").trim()

    /** Adds the comma-separated tags in [input], skipping blanks and case-insensitive duplicates. */
    fun addTags(
        tags: List<String>,
        input: String,
    ): List<String> {
        val result = tags.toMutableList()
        input.split(',').map(::normalizeTag).forEach { tag ->
            if (tag.isNotEmpty() && result.none { it.equals(tag, ignoreCase = true) }) {
                result += tag
            }
        }
        return result
    }

    /** Selects or deselects a genre; a fourth genre is not added. */
    fun toggleGenre(
        genres: List<String>,
        slug: String,
    ): List<String> =
        when {
            slug in genres -> genres - slug
            genres.size >= MAX_GENRES -> genres
            else -> genres + slug
        }

    /** An absolute `http` or `https` address, as the service accepts for an external cover. */
    fun isHttpUrl(value: String): Boolean {
        val scheme = value.substringBefore(':', missingDelimiterValue = "").lowercase()
        return (scheme == "http" || scheme == "https") &&
            !value.any(Char::isWhitespace) &&
            value.toHttpUrlOrNull() != null
    }

    fun validate(form: NovelForm): FormErrors<NovelField> {
        val errors = mutableMapOf<NovelField, FormMessage>()
        val title = form.title.trim()
        val coverUrl = form.coverUrl.trim()
        when {
            title.isEmpty() -> errors[NovelField.TITLE] = Message.NOVEL_TITLE_REQUIRED.asForm()
            title.length > MAX_TITLE_LENGTH -> errors[NovelField.TITLE] = Message.TOO_LONG.asForm(MAX_TITLE_LENGTH)
        }
        if (form.synopsis.trim().length > MAX_SYNOPSIS_LENGTH) {
            errors[NovelField.SYNOPSIS] = Message.TOO_LONG.asForm(MAX_SYNOPSIS_LENGTH)
        }
        when {
            coverUrl.isNotEmpty() && !isHttpUrl(coverUrl) ->
                errors[NovelField.COVER_URL] =
                    Message.COVER_URL_INVALID.asForm()
            coverUrl.length > MAX_COVER_URL_LENGTH ->
                errors[NovelField.COVER_URL] = Message.TOO_LONG.asForm(MAX_COVER_URL_LENGTH)
        }
        if (form.genres.size > MAX_GENRES) {
            errors[NovelField.GENRES] = Message.GENRES_LIMIT.asForm(MAX_GENRES)
        }
        when {
            form.tags.size > MAX_TAGS -> errors[NovelField.TAGS] = Message.TAGS_LIMIT.asForm(MAX_TAGS)
            form.tags.any { it.length > MAX_TAG_LENGTH } ->
                errors[NovelField.TAGS] =
                    Message.TAG_TOO_LONG.asForm(MAX_TAG_LENGTH)
        }
        if (form.isbn.trim().length > MAX_ISBN_LENGTH) {
            errors[NovelField.ISBN] = Message.TOO_LONG.asForm(MAX_ISBN_LENGTH)
        }
        return FormErrors(fields = errors)
    }

    /** The `POST /manuscripts` body; empty optional values are left out. */
    fun createPayload(form: NovelForm): JsonObject {
        val fields =
            linkedMapOf(
                "title" to JsonPrimitive(form.title.trim()),
                "genres" to strings(form.genres),
                "tags" to strings(cleanTags(form.tags)),
                "completionStatus" to JsonPrimitive(form.completion.wire),
            )
        form.synopsis
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.let { fields["synopsis"] = JsonPrimitive(it) }
        form.coverUrl
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.let { fields["coverUrl"] = JsonPrimitive(it) }
        form.isbn
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.let { fields["isbn"] = JsonPrimitive(it) }
        return JsonObject(fields)
    }

    /**
     * The `PATCH /manuscripts/{id}` body: only the fields that differ from [original]. Clearing the
     * synopsis, cover URL or ISBN sends `null`. Empty when nothing changed.
     */
    fun updatePayload(
        form: NovelForm,
        original: NovelForm,
    ): JsonObject {
        val fields = linkedMapOf<String, kotlinx.serialization.json.JsonElement>()

        fun text(
            name: String,
            value: String,
            before: String,
            clearable: Boolean,
        ) {
            val now = value.trim()
            if (now != before.trim()) {
                fields[name] = if (now.isEmpty() && clearable) JsonNull else JsonPrimitive(now)
            }
        }
        text("title", form.title, original.title, clearable = false)
        text("synopsis", form.synopsis, original.synopsis, clearable = true)
        text("coverUrl", form.coverUrl, original.coverUrl, clearable = true)
        text("isbn", form.isbn, original.isbn, clearable = true)
        if (form.genres != original.genres) fields["genres"] = strings(form.genres)
        val tags = cleanTags(form.tags)
        if (tags != original.tags) fields["tags"] = strings(tags)
        if (form.completion != original.completion) fields["completionStatus"] = JsonPrimitive(form.completion.wire)
        return JsonObject(fields)
    }

    /** The form field a service validation error names, or null for a field the form does not show. */
    fun fieldOf(serviceField: String?): NovelField? =
        when (serviceField) {
            "title" -> NovelField.TITLE
            "synopsis" -> NovelField.SYNOPSIS
            "coverUrl" -> NovelField.COVER_URL
            "genres" -> NovelField.GENRES
            "tags" -> NovelField.TAGS
            "completionStatus" -> NovelField.COMPLETION_STATUS
            "isbn" -> NovelField.ISBN
            else -> null
        }

    /**
     * Field errors for a refused save: a `400` naming a form field shows the service's message
     * under that field; a `409` means the ISBN belongs to another novel. Null for any other failure,
     * which the form shows as a whole.
     */
    fun fieldErrors(failure: ApiFailure): FormErrors<NovelField>? {
        if (failure !is ApiFailure.Http) return null
        return when (failure.status) {
            BAD_REQUEST -> {
                val field = fieldOf(failure.field) ?: return null
                val message =
                    failure.message.takeIf { it.isNotEmpty() }?.let { FormMessage.Server(it) }
                        ?: Message.UNEXPECTED_RESPONSE.asForm()
                FormErrors.field(field, message)
            }
            CONFLICT -> FormErrors.field(NovelField.ISBN, Message.ISBN_IN_USE.asForm())
            else -> null
        }
    }

    private fun cleanTags(tags: List<String>): List<String> = tags.map(::normalizeTag).filter { it.isNotEmpty() }

    private fun strings(values: List<String>): JsonArray = JsonArray(values.map(::JsonPrimitive))

    private const val BAD_REQUEST = 400
    private const val CONFLICT = 409
}
