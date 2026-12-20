package org.akbo.albedo.novels

import org.akbo.albedo.novels.data.novels.ChapterDraftDto
import org.akbo.albedo.novels.data.novels.GenreDto
import org.akbo.albedo.novels.data.novels.ManuscriptChapterDto
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.data.novels.ModerationDto
import org.akbo.albedo.novels.domain.FormErrors
import org.akbo.albedo.novels.domain.FormMessage
import org.akbo.albedo.novels.domain.Message
import org.akbo.albedo.novels.domain.asForm
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.akbo.albedo.novels.domain.writer.ConflictState
import org.akbo.albedo.novels.domain.writer.CoverPhase
import org.akbo.albedo.novels.domain.writer.CoverProblem
import org.akbo.albedo.novels.domain.writer.CoverState
import org.akbo.albedo.novels.domain.writer.DashboardState
import org.akbo.albedo.novels.domain.writer.EditorState
import org.akbo.albedo.novels.domain.writer.GenreStatus
import org.akbo.albedo.novels.domain.writer.LocalDraft
import org.akbo.albedo.novels.domain.writer.MyNovelsState
import org.akbo.albedo.novels.domain.writer.NovelField
import org.akbo.albedo.novels.domain.writer.NovelForm
import org.akbo.albedo.novels.domain.writer.NovelFormState
import org.akbo.albedo.novels.domain.writer.PageStatus
import org.akbo.albedo.novels.domain.writer.SaveState
import org.akbo.albedo.novels.domain.writer.SaveStatus

/** Writer screen states for UI tests and screenshots; no server involved. */
object WriterFixtures {
    val lanternRoad =
        ManuscriptDto(
            id = "n1",
            title = "The Lantern Road",
            status = "published",
            synopsis = "A courier carries the last lantern across a drowned kingdom.",
            genres = listOf("fantasy"),
            tags = listOf("quest", "found family"),
            completionStatus = "ongoing",
            publishedChapterCount = 2,
            chapterCount = 3,
            draftChapterCount = 1,
            updatedAt = "2026-12-19T18:30:00Z",
        )

    val saltAndSilk =
        ManuscriptDto(
            id = "n2",
            title = "Salt and Silk",
            status = "draft",
            completionStatus = "ongoing",
            chapterCount = 1,
            draftChapterCount = 1,
            updatedAt = "2026-12-18T09:00:00Z",
        )

    val takenDown =
        ManuscriptDto(
            id = "n3",
            title = "Night Market Ledger",
            status = "published",
            completionStatus = "hiatus",
            publishedChapterCount = 1,
            chapterCount = 2,
            draftChapterCount = 1,
            updatedAt = "2026-12-17T12:00:00Z",
            moderation =
                ModerationDto(
                    state = ManuscriptDto.TAKEN_DOWN,
                    reason = "The synopsis links to an unrelated shop.",
                    at = "2026-12-19T08:00:00Z",
                ),
        )

    val myNovels =
        MyNovelsState(status = ListStatus.READY, items = listOf(lanternRoad, saltAndSilk, takenDown), total = 3)

    val myNovelsEmpty = MyNovelsState(status = ListStatus.EMPTY)

    val myNovelsError = MyNovelsState(status = ListStatus.ERROR, error = ContentError.Unreachable)

    private fun chapter(
        id: String,
        order: Int,
        title: String,
        status: String,
        changes: Boolean = false,
        words: Int,
    ) = ManuscriptChapterDto(
        chapterId = id,
        title = title,
        displayOrder = order,
        status = status,
        hasUnpublishedChanges = changes,
        wordCount = words,
        updatedAt = "2026-12-19T18:30:00Z",
        publishedAt = if (status == ManuscriptChapterDto.PUBLISHED) "2026-12-10T10:00:00Z" else null,
        lastPublishedAt = if (status == ManuscriptChapterDto.PUBLISHED) "2026-12-12T10:00:00Z" else null,
    )

    val chapters =
        listOf(
            chapter("c1", 1, "The drowned gate", ManuscriptChapterDto.PUBLISHED, words = 2140),
            chapter("c2", 2, "Lanterns at low tide", ManuscriptChapterDto.PUBLISHED, changes = true, words = 1875),
            chapter("c3", 3, "The ferryman’s price", ManuscriptChapterDto.DRAFT, words = 312),
        )

    val dashboard = DashboardState(status = PageStatus.READY, novel = lanternRoad, chapters = chapters)

    val dashboardDraftNovel =
        DashboardState(
            status = PageStatus.READY,
            novel = saltAndSilk,
            chapters = listOf(chapter("s1", 1, "Harbour lights", ManuscriptChapterDto.DRAFT, words = 980)),
        )

    val dashboardEmpty = DashboardState(status = PageStatus.READY, novel = saltAndSilk.copy(chapterCount = 0))

    val dashboardTakenDown =
        DashboardState(
            status = PageStatus.READY,
            novel = takenDown,
            chapters =
                listOf(
                    chapter("t1", 1, "Ledger of lanterns", ManuscriptChapterDto.PUBLISHED, words = 1500),
                    chapter("t2", 2, "Stall forty-one", ManuscriptChapterDto.DRAFT, words = 640),
                ),
        )

    val genres =
        listOf(
            GenreDto("fantasy", "Fantasy"),
            GenreDto("romance", "Romance"),
            GenreDto("mystery", "Mystery"),
            GenreDto("science-fiction", "Science fiction"),
            GenreDto("historical", "Historical"),
        )

    val newNovelWithErrors =
        NovelFormState(
            form = NovelForm(title = "", coverUrl = "ftp://images.example.org/cover.png", tags = listOf("quest")),
            genres = genres,
            genreStatus = GenreStatus.READY,
            errors =
                FormErrors(
                    fields =
                        mapOf(
                            NovelField.TITLE to Message.NOVEL_TITLE_REQUIRED.asForm(),
                            NovelField.COVER_URL to Message.COVER_URL_INVALID.asForm(),
                        ),
                ),
        )

    val settings =
        NovelFormState(
            novelId = lanternRoad.id,
            novel = lanternRoad,
            form = NovelForm.from(lanternRoad),
            original = NovelForm.from(lanternRoad),
            genres = genres,
            genreStatus = GenreStatus.READY,
        )

    val settingsIsbnTaken =
        settings.copy(
            form = NovelForm.from(lanternRoad).copy(isbn = "0306406152"),
            errors = FormErrors.field(NovelField.ISBN, Message.ISBN_IN_USE.asForm()),
        )

    val serverFieldError: FormMessage = FormMessage.Server("Genre fantasy is retired.")

    private val draftChapter =
        ChapterDraftDto(
            chapterId = "c2",
            title = "Lanterns at low tide",
            displayOrder = 2,
            status = ManuscriptChapterDto.PUBLISHED,
            hasUnpublishedChanges = true,
            wordCount = 1875,
            updatedAt = "2026-12-19T18:30:00Z",
            body = "The tide went out at dusk.\n\nMira counted the lanterns twice, then a third time.",
        )

    val editor =
        EditorState(
            status = PageStatus.READY,
            title = draftChapter.title,
            body = draftChapter.body,
            chapter = draftChapter,
            novel = lanternRoad,
            save = SaveState(status = SaveStatus.SAVED, savedAt = 1_766_250_000_000L),
        )

    val editorOffline =
        editor.copy(
            body = draftChapter.body + "\n\nThe ferryman did not look up.",
            save = SaveState(status = SaveStatus.OFFLINE, dirty = true, attempts = 2),
            offered =
                LocalDraft(
                    title = draftChapter.title,
                    body = "An older unsaved version.",
                    baseUpdatedAt = "2026-12-18T10:00:00Z",
                    storedAt = 1_766_200_000_000L,
                ),
        )

    val editorConflict =
        editor.copy(
            body = "My version of the chapter, typed on this phone.",
            save = SaveState(status = SaveStatus.CONFLICT, dirty = true),
            conflict =
                ConflictState(
                    server = draftChapter.copy(body = "The version saved on another device."),
                    loading = false,
                ),
        )

    val editorTakenDown =
        editor.copy(
            novel = takenDown,
            chapter = draftChapter.copy(status = ManuscriptChapterDto.DRAFT, hasUnpublishedChanges = false),
        )

    val coverUploading = CoverState(phase = CoverPhase.UPLOADING, progress = 0.45f)

    val coverTooSmall = CoverState(problem = CoverProblem.TooSmall(150, 220))
}
