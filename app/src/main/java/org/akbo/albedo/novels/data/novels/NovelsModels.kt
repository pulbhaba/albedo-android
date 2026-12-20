package org.akbo.albedo.novels.data.novels

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * An identifier the service sends as a string (novel IDs are strings today) or a number. Either
 * reads as its text; anything else (an object, an empty string) makes the response malformed.
 */
object FlexibleIdSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("FlexibleId", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeString()
        val text = (element as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.trim()
        if (text.isNullOrEmpty()) {
            throw SerializationException("Expected an identifier, got $element")
        }
        return text
    }

    override fun serialize(
        encoder: Encoder,
        value: String,
    ) = encoder.encodeString(value)
}

/** Author-set novel status. */
enum class CompletionStatus(
    val wire: String,
) {
    ONGOING("ongoing"),
    COMPLETED("completed"),
    HIATUS("hiatus"),
    ;

    companion object {
        /** Unknown or missing values read as ongoing, like the web app. */
        fun of(value: String?): CompletionStatus = entries.firstOrNull { it.wire == value } ?: ONGOING
    }
}

/** A reader's place in a novel (`GET/PUT /novels/{id}/progress`, and inside the novel). */
@Serializable
data class ReadingProgressDto(
    @Serializable(with = FlexibleIdSerializer::class)
    val chapterId: String,
    /** The chapter's current number among the published chapters. */
    val chapterNumber: Int? = null,
    /** Scroll fraction 0–1; null when it was not saved. */
    val position: Double? = null,
    val updatedAt: String? = null,
)

/** A novel as the reader endpoints return it. */
@Serializable
data class NovelDto(
    @Serializable(with = FlexibleIdSerializer::class)
    val id: String,
    val title: String,
    val authorId: String? = null,
    /** Pen name, else the author's username. */
    val authorName: String? = null,
    val synopsis: String? = null,
    /** External cover URL the author pasted. */
    val coverUrl: String? = null,
    /** Uploaded cover, `/covers/{id}/{sha256}.{ext}` relative to the novels service. */
    val coverImageUrl: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val completionStatus: String? = null,
    val publishedChapterCount: Int = 0,
    val latestChapterPublishedAt: String? = null,
    val favoriteCount: Int? = null,
    val updatedAt: String? = null,
    /** `GET /novels/{id}` only. */
    val inLibrary: Boolean = false,
    /** `GET /novels/{id}` only; null without progress. */
    val progress: ReadingProgressDto? = null,
) {
    val completion: CompletionStatus get() = CompletionStatus.of(completionStatus)

    /** The author's pen name, else the author ID; null when neither is known. */
    val author: String? get() = authorName?.trim()?.takeIf { it.isNotEmpty() } ?: authorId?.takeIf { it.isNotBlank() }
}

/** `GET /novels`: one page of the catalog. [total] is the number of matches across all pages. */
data class NovelPage(
    val items: List<NovelDto>,
    val total: Int,
    val limit: Int?,
    val offset: Int?,
)

@Serializable
data class GenreDto(
    val slug: String,
    val name: String,
)

/** A published chapter in the table of contents; [number] counts published chapters from 1. */
@Serializable
data class PublishedChapterDto(
    @Serializable(with = FlexibleIdSerializer::class)
    val chapterId: String,
    val title: String = "",
    val number: Int,
    val publishedAt: String? = null,
    val wordCount: Int? = null,
)

/** `GET /novels/{id}/chapters/{chapterId}`: the published body and its neighbours. */
@Serializable
data class ChapterContentDto(
    @Serializable(with = FlexibleIdSerializer::class)
    val chapterId: String,
    val novelTitle: String? = null,
    val title: String = "",
    val number: Int,
    val totalPublishedChapters: Int,
    val previousChapterId: String? = null,
    val nextChapterId: String? = null,
    /** Plain text; never rendered as HTML. */
    val body: String = "",
    val wordCount: Int? = null,
    val publishedAt: String? = null,
)

/** Body of `PUT /novels/{id}/progress`. A missing [position] means unknown, like `null`. */
@Serializable
data class SaveProgressRequest(
    val chapterId: String,
    val position: Double?,
)

/** The last published chapter of a novel in the library; its [number] is the published chapter count. */
@Serializable
data class LatestChapterDto(
    @Serializable(with = FlexibleIdSerializer::class)
    val chapterId: String,
    val number: Int,
    val title: String = "",
    val publishedAt: String? = null,
)

/**
 * A novel in the reader's library (`GET /library`). The UI says "Library"; the service calls the
 * relation a favorite. Taken-down or unpublished novels are left out by the service.
 */
@Serializable
data class LibraryItemDto(
    val novel: NovelDto,
    val favoritedAt: String? = null,
    /** The reader's place, or null before they start. */
    val progress: ReadingProgressDto? = null,
    /** Null while the novel has no published chapter. */
    val latestChapter: LatestChapterDto? = null,
    /** Published chapters after the progress chapter, or all of them without progress. */
    val unreadChapterCount: Int = 0,
)
