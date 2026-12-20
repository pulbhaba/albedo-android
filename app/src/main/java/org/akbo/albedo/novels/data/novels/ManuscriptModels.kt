package org.akbo.albedo.novels.data.novels

import kotlinx.serialization.Serializable

/** An administrator's takedown as the author sees it. */
@Serializable
data class ModerationDto(
    val state: String,
    val reason: String? = null,
    val at: String? = null,
)

/**
 * A novel as the writer's endpoints return it (`/manuscripts`): the reader fields plus the chapter
 * counts and the takedown, if any.
 */
@Serializable
data class ManuscriptDto(
    @Serializable(with = FlexibleIdSerializer::class)
    val id: String,
    val title: String,
    /** `draft` until the first chapter is published, then `published`; never set directly. */
    val status: String? = null,
    val authorId: String? = null,
    val authorName: String? = null,
    val isbn: String? = null,
    val synopsis: String? = null,
    val coverUrl: String? = null,
    val coverImageUrl: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val completionStatus: String? = null,
    val publishedChapterCount: Int = 0,
    val chapterCount: Int = 0,
    val draftChapterCount: Int = 0,
    val latestChapterPublishedAt: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val moderation: ModerationDto? = null,
) {
    val completion: CompletionStatus get() = CompletionStatus.of(completionStatus)

    /** Readers see the novel once one of its chapters is published. */
    val isPublished: Boolean get() = status?.lowercase() == "published"

    /** Taken down by an administrator: publishing is refused until it is restored. */
    val isTakenDown: Boolean get() = moderation?.state == TAKEN_DOWN

    /** Whether the public `/covers/...` URL serves the uploaded cover (published and not taken down). */
    val coverIsPublic: Boolean get() = isPublished && !isTakenDown

    companion object {
        const val TAKEN_DOWN = "taken_down"
    }
}

/** `GET /manuscripts`: one page of the writer's novels. */
data class ManuscriptPage(
    val items: List<ManuscriptDto>,
    val total: Int,
)

/** A chapter in the author's view. [updatedAt] is the conflict check token of draft saves. */
@Serializable
data class ManuscriptChapterDto(
    @Serializable(with = FlexibleIdSerializer::class)
    val chapterId: String,
    val title: String = "",
    val displayOrder: Int = 0,
    /** `draft` or `published`: whether readers can open the chapter. */
    val status: String = DRAFT,
    /** Published, and the working draft differs from what readers see. */
    val hasUnpublishedChanges: Boolean = false,
    val wordCount: Int = 0,
    val publishedVersion: Int? = null,
    val latestVersion: Int? = null,
    val createdAt: String? = null,
    val updatedAt: String,
    /** First publication; kept after unpublishing. */
    val publishedAt: String? = null,
    val lastPublishedAt: String? = null,
) {
    val isPublished: Boolean get() = status == PUBLISHED

    companion object {
        const val DRAFT = "draft"
        const val PUBLISHED = "published"
    }
}

/** The working draft of a chapter: the chapter model plus the latest body. */
@Serializable
data class ChapterDraftDto(
    @Serializable(with = FlexibleIdSerializer::class)
    val chapterId: String,
    val title: String = "",
    val displayOrder: Int = 0,
    val status: String = ManuscriptChapterDto.DRAFT,
    val hasUnpublishedChanges: Boolean = false,
    val wordCount: Int = 0,
    val publishedVersion: Int? = null,
    val latestVersion: Int? = null,
    val version: Int? = null,
    val createdAt: String? = null,
    val updatedAt: String,
    val publishedAt: String? = null,
    val lastPublishedAt: String? = null,
    /** Plain text; required, so a draft without a body is malformed rather than empty. */
    val body: String,
) {
    val isPublished: Boolean get() = status == ManuscriptChapterDto.PUBLISHED

    /** The chapter model part, for the chapter list. */
    fun asChapter(): ManuscriptChapterDto =
        ManuscriptChapterDto(
            chapterId = chapterId,
            title = title,
            displayOrder = displayOrder,
            status = status,
            hasUnpublishedChanges = hasUnpublishedChanges,
            wordCount = wordCount,
            publishedVersion = publishedVersion,
            latestVersion = latestVersion,
            createdAt = createdAt,
            updatedAt = updatedAt,
            publishedAt = publishedAt,
            lastPublishedAt = lastPublishedAt,
        )
}
