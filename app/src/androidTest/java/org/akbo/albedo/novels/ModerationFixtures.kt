package org.akbo.albedo.novels

import org.akbo.albedo.novels.data.admin.ModeratedChapterDto
import org.akbo.albedo.novels.data.admin.ModeratedNovelDto
import org.akbo.albedo.novels.data.admin.ModerationGenreDto
import org.akbo.albedo.novels.data.admin.NovelFilters
import org.akbo.albedo.novels.data.admin.NovelModerationDto
import org.akbo.albedo.novels.data.novels.ChapterContentDto
import org.akbo.albedo.novels.domain.admin.AdminError
import org.akbo.albedo.novels.domain.admin.GenreFieldError
import org.akbo.albedo.novels.domain.admin.GenreForm
import org.akbo.albedo.novels.domain.admin.GenresState
import org.akbo.albedo.novels.domain.admin.ModeratedChapterState
import org.akbo.albedo.novels.domain.admin.ModeratedNovelState
import org.akbo.albedo.novels.domain.admin.ModerationDialog
import org.akbo.albedo.novels.domain.admin.ModerationProblem
import org.akbo.albedo.novels.domain.admin.PagedListState
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.akbo.albedo.novels.domain.writer.PageStatus

/** Moderation and genre screen states for UI tests and screenshots; no server involved. */
object ModerationFixtures {
    private val published = NovelModerationDto(state = NovelModerationDto.PUBLISHED)

    private val takenDown =
        NovelModerationDto(
            state = NovelModerationDto.TAKEN_DOWN,
            reason = "Chapters 3 to 5 are copied from another author's published work.",
            at = "2026-12-20T09:30:00Z",
            by = "admin",
        )

    private val chapters =
        listOf(
            ModeratedChapterDto(
                chapterId = "c1",
                number = 1,
                title = "The lantern",
                publishedAt = "2026-11-02T10:00:00Z",
            ),
            ModeratedChapterDto(
                chapterId = "c2",
                number = 2,
                title = "Monsoon roads",
                publishedAt = "2026-11-09T10:00:00Z",
            ),
        )

    val moon =
        ModeratedNovelDto(
            id = "n1",
            title = "Moonlight over Kandy",
            authorId = "kasun_writes",
            authorName = "Kasun",
            genres = listOf("fantasy"),
            tags = listOf("monsoon"),
            completionStatus = "ongoing",
            publishedChapterCount = 2,
            favoriteCount = 14,
            updatedAt = "2026-12-19T10:00:00Z",
            moderation = published,
            chapters = chapters,
        )

    val moonTakenDown = moon.copy(moderation = takenDown)

    val novels =
        PagedListState(
            filters = NovelFilters(),
            status = ListStatus.READY,
            items =
                listOf(
                    moon.copy(chapters = null),
                    moonTakenDown.copy(id = "n2", title = "Paper boats", authorName = "Nimali P.", chapters = null),
                ),
            total = 2,
            pages = 1,
        )

    val novel = ModeratedNovelState(status = PageStatus.READY, novel = moon)

    val novelTakenDown = ModeratedNovelState(status = PageStatus.READY, novel = moonTakenDown)

    val takedownDialog =
        novel.copy(
            dialog =
                ModerationDialog.Takedown(
                    reason = "",
                    changing = false,
                    problem = ModerationProblem.REASON_REQUIRED,
                ),
        )

    val takedownRefused =
        novel.copy(
            dialog = ModerationDialog.Takedown(reason = "Copied", changing = false),
            actionError = AdminError.Refused(400, "reason must not contain control characters."),
        )

    val restoreDialog = novelTakenDown.copy(dialog = ModerationDialog.Restore, acting = true)

    val chapter =
        ModeratedChapterState(
            chapterId = "c1",
            status = PageStatus.READY,
            chapter =
                ChapterContentDto(
                    chapterId = "c1",
                    novelTitle = "Moonlight over Kandy",
                    title = "The lantern",
                    number = 1,
                    totalPublishedChapters = 2,
                    nextChapterId = "c2",
                    body = "The rain had not stopped for three days.\n\nKasun lit the lantern and waited.",
                    wordCount = 15,
                ),
        )

    val genres =
        GenresState(
            status = ListStatus.READY,
            items =
                listOf(
                    ModerationGenreDto("fantasy", "Fantasy", retired = false, novelCount = 12),
                    ModerationGenreDto("romance", "Romance", retired = false, novelCount = 0),
                    ModerationGenreDto("western", "Western", retired = true, novelCount = 1),
                ),
        )

    val genresSlugTaken =
        genres.copy(
            form = GenreForm(name = "Fantasy", slug = "fantasy", slugError = GenreFieldError.SlugTaken("fantasy")),
        )

    val genresBusy = genres.copy(busy = setOf("romance"))

    val genresConfirmRetire = genres.copy(confirmRetire = genres.items.first())
}
