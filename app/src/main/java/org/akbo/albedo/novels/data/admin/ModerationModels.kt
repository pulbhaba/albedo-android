package org.akbo.albedo.novels.data.admin

import kotlinx.serialization.Serializable
import org.akbo.albedo.novels.data.novels.CompletionStatus
import org.akbo.albedo.novels.data.novels.FlexibleIdSerializer

/** A novel's moderation: `published` or `taken_down`, with the last administrator's action. */
@Serializable
data class NovelModerationDto(
    val state: String,
    /** The takedown reason the author sees; null while published. */
    val reason: String? = null,
    /** When an administrator last took the novel down or restored it. */
    val at: String? = null,
    /** The administrator who did. */
    val by: String? = null,
) {
    val isTakenDown: Boolean get() = state == TAKEN_DOWN

    companion object {
        const val PUBLISHED = "published"
        const val TAKEN_DOWN = "taken_down"
    }
}

/** A published chapter of a moderated novel; [number] counts published chapters from 1. */
@Serializable
data class ModeratedChapterDto(
    @Serializable(with = FlexibleIdSerializer::class)
    val chapterId: String,
    val number: Int,
    val title: String = "",
    val publishedAt: String? = null,
    val lastPublishedAt: String? = null,
)

/**
 * A novel as administrators see it (`/moderation/novels`): published at least once, never its
 * drafts. [chapters] is filled only by the detail endpoint.
 */
@Serializable
data class ModeratedNovelDto(
    @Serializable(with = FlexibleIdSerializer::class)
    val id: String,
    val title: String,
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
    val latestChapterPublishedAt: String? = null,
    val favoriteCount: Int = 0,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val moderation: NovelModerationDto,
    val chapters: List<ModeratedChapterDto>? = null,
) {
    val isTakenDown: Boolean get() = moderation.isTakenDown

    val completion: CompletionStatus get() = CompletionStatus.of(completionStatus)

    /** The pen name, else the author ID; null when neither is known. */
    val author: String? get() = authorName?.trim()?.takeIf { it.isNotEmpty() } ?: authorId?.takeIf { it.isNotBlank() }
}

/** A genre as administrators see it: retired ones too, with how many novels use it. */
@Serializable
data class ModerationGenreDto(
    val slug: String,
    val name: String,
    val retired: Boolean,
    val novelCount: Int = 0,
)
