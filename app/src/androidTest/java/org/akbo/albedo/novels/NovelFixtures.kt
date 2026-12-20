package org.akbo.albedo.novels

import org.akbo.albedo.novels.data.novels.ChapterContentDto
import org.akbo.albedo.novels.data.novels.GenreDto
import org.akbo.albedo.novels.data.novels.LatestChapterDto
import org.akbo.albedo.novels.data.novels.LibraryItemDto
import org.akbo.albedo.novels.data.novels.NovelDto
import org.akbo.albedo.novels.data.novels.PublishedChapterDto
import org.akbo.albedo.novels.data.novels.ReadingProgressDto
import org.akbo.albedo.novels.domain.novels.CatalogFeedState
import org.akbo.albedo.novels.domain.novels.CatalogFilters
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.GenreChoices
import org.akbo.albedo.novels.domain.novels.LibraryState
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.akbo.albedo.novels.domain.novels.Reader
import org.akbo.albedo.novels.domain.novels.ReaderSettings
import org.akbo.albedo.novels.domain.novels.ReaderTheme
import org.akbo.albedo.novels.ui.novels.CatalogState
import org.akbo.albedo.novels.ui.novels.NovelState
import org.akbo.albedo.novels.ui.novels.ReaderState
import org.akbo.albedo.novels.ui.novels.ScrollTarget
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Catalog, novel and reader states for UI tests and screenshots; no server involved. */
object NovelFixtures {
    private val now: Instant = Instant.now()

    private fun ago(
        amount: Long,
        unit: ChronoUnit,
    ): String = now.minus(amount, unit).toString()

    val genres =
        GenreChoices(
            loaded = true,
            items =
                listOf(
                    GenreDto("fantasy", "Fantasy"),
                    GenreDto("mystery", "Mystery"),
                    GenreDto("romance", "Romance"),
                    GenreDto("slice-of-life", "Slice of life"),
                ),
        )

    val lanternRoad =
        NovelDto(
            id = "n-lantern",
            title = "The Lantern Road",
            authorName = "Nimali Perera",
            synopsis =
                "A lamplighter's daughter follows the last lit road out of a drowning city.\n\n" +
                    "Every lantern she lights shows her a memory that is not her own.",
            genres = listOf("fantasy", "mystery"),
            tags = listOf("quest", "found family", "slow burn"),
            completionStatus = "ongoing",
            publishedChapterCount = 3,
            latestChapterPublishedAt = ago(2, ChronoUnit.DAYS),
            favoriteCount = 128,
            inLibrary = true,
            progress = ReadingProgressDto("c2", chapterNumber = 2, position = 0.42),
        )

    val catalogNovels =
        listOf(
            lanternRoad,
            NovelDto(
                id = "n-monsoon",
                title = "සිත්තරා කතා",
                authorName = "කසුන් සිල්වා",
                genres = listOf("slice-of-life"),
                completionStatus = "completed",
                publishedChapterCount = 24,
                latestChapterPublishedAt = ago(3, ChronoUnit.HOURS),
            ),
            NovelDto(
                id = "n-glass",
                title = "Glass Harbour",
                authorName = "Ayesha Fernando",
                genres = listOf("romance"),
                completionStatus = "hiatus",
                publishedChapterCount = 1,
                latestChapterPublishedAt = ago(40, ChronoUnit.DAYS),
            ),
            NovelDto(
                id = "n-ninth",
                title = "The Ninth Bell of Kandy",
                authorId = "ravi_w",
                genres = listOf("mystery"),
                completionStatus = "ongoing",
                publishedChapterCount = 12,
                latestChapterPublishedAt = ago(6, ChronoUnit.DAYS),
            ),
        )

    val catalog =
        CatalogState(
            feed =
                CatalogFeedState(
                    items = catalogNovels,
                    total = 41,
                    loaded = true,
                    generation = 1,
                ),
            genres = genres,
        )

    val catalogLoading = CatalogState(feed = CatalogFeedState(loading = true, generation = 1), genres = genres)

    val catalogNoMatch =
        CatalogState(
            feed =
                CatalogFeedState(
                    filters = CatalogFilters(query = "dragons"),
                    loaded = true,
                    endReached = true,
                    generation = 2,
                ),
            searchText = "dragons",
            genres = genres,
        )

    val catalogEmpty =
        CatalogState(feed = CatalogFeedState(loaded = true, endReached = true, generation = 1), genres = genres)

    val catalogError =
        CatalogState(
            feed = CatalogFeedState(error = ContentError.Unreachable, generation = 1),
            genres = GenreChoices(loaded = true, failed = true),
        )

    val chapters =
        listOf(
            PublishedChapterDto("c1", "The Last Lit Road", 1, publishedAt = ago(20, ChronoUnit.DAYS)),
            PublishedChapterDto("c2", "Salt and Lamp Oil", 2, publishedAt = ago(9, ChronoUnit.DAYS)),
            PublishedChapterDto("c3", "A Memory Not Mine", 3, publishedAt = ago(2, ChronoUnit.DAYS)),
        )

    val novel =
        NovelState(
            loading = false,
            novel = lanternRoad,
            chapters = chapters,
            progress = lanternRoad.progress,
            inLibrary = true,
            favoriteCount = 128,
            genres = genres,
        )

    val novelUnstarted = novel.copy(progress = null, inLibrary = false, favoriteCount = 127)

    val novelNotFound = NovelState(loading = false, error = ContentError.NotFound)

    private val body =
        """
        The rain had not stopped for nineteen days when Ila climbed the tower for the last time.

        Below her the city folded into the water street by street, the way paper softens in a cup of tea. The lamps along the harbour wall were already out.

        "Only the road," her father had said. "Light the road and it will remember you."

        She struck the flint. The wick caught, and for a moment the flame showed her a kitchen she had never stood in, and a woman singing a song she almost knew.
        """.trimIndent()

    private fun content(
        number: Int,
        previous: String?,
        next: String?,
        text: String = body,
    ) = ChapterContentDto(
        chapterId = "c$number",
        novelTitle = lanternRoad.title,
        title = chapters[number - 1].title,
        number = number,
        totalPublishedChapters = 3,
        previousChapterId = previous,
        nextChapterId = next,
        body = text,
    )

    private fun reader(
        content: ChapterContentDto,
        settings: ReaderSettings = ReaderSettings(),
    ) = ReaderState(
        chapterId = content.chapterId,
        loading = false,
        content = content,
        paragraphs = Reader.paragraphs(content.body),
        navigation = Reader.navigation(content),
        scrollTarget = ScrollTarget(token = 1, fraction = null),
        novel = lanternRoad,
        chapters = chapters,
        settings = settings,
    )

    val readerMiddle = reader(content(2, "c1", "c3"))

    /** A short last chapter, so the end message is on screen. */
    val readerLast =
        reader(
            content(3, "c2", null, text = "She lit the last lantern on the road.\n\nThe city behind her went dark."),
            ReaderSettings(theme = ReaderTheme.SEPIA, fontSize = 20),
        )

    /** A Sinhala chapter, to check the reader's fonts and line height with conjuncts and vowel signs. */
    val readerSinhala =
        reader(
            content(
                2,
                "c1",
                "c3",
                text =
                    listOf(
                        "වැස්ස නතර වුණේ නැහැ. ඉලා අන්තිම වතාවට කුළුණ නැග්ගේ දහනව වෙනි දවසේ.",
                        "ඇයට පහළින් නගරය වීදියෙන් වීදිය වතුරට නැමුණා.",
                        "වරාය තාප්පය දිගේ තිබුණු ලාම්පු දැනටමත් නිවී ගොස් තිබුණා.",
                        "“පාර විතරයි,” ඇගේ තාත්තා කිව්වා. “පාරට එළිය දෙන්න, එතකොට ඒක ඔයාව මතක තියාගනී.”",
                        "ශ්‍රී ලංකාවේ කඳුකරයෙන් ක්‍රමයෙන් පහළට බැසගත් මීදුම, ප්‍රදීපාගාරයේ ආලෝකය වසා දැමුවා.",
                    ).joinToString("\n\n"),
            ).copy(title = "ලුණු සහ ලාම්පු තෙල්"),
        )

    val readerNotFound = ReaderState(chapterId = "gone", loading = false, error = ContentError.NotFound)

    val libraryItems =
        listOf(
            LibraryItemDto(
                novel = lanternRoad,
                favoritedAt = ago(20, ChronoUnit.DAYS),
                progress =
                    ReadingProgressDto(
                        "c2",
                        chapterNumber = 2,
                        position = 0.42,
                        updatedAt = ago(5, ChronoUnit.DAYS),
                    ),
                latestChapter = LatestChapterDto("c3", 3, "The Ferryman's Lamp", ago(2, ChronoUnit.DAYS)),
                unreadChapterCount = 1,
            ),
            LibraryItemDto(
                novel = catalogNovels[1],
                progress =
                    ReadingProgressDto(
                        "m24",
                        chapterNumber = 24,
                        position = 1.0,
                        updatedAt = ago(1, ChronoUnit.HOURS),
                    ),
                latestChapter = LatestChapterDto("m24", 24, "අවසන් සිත්තම", ago(3, ChronoUnit.HOURS)),
                unreadChapterCount = 0,
            ),
            LibraryItemDto(
                novel = catalogNovels[3],
                progress = null,
                latestChapter = LatestChapterDto("k12", 12, "The Bell Tolls Twice", ago(6, ChronoUnit.DAYS)),
                unreadChapterCount = 12,
            ),
        )

    val library = LibraryState(status = ListStatus.READY, items = libraryItems)

    val libraryLoading = LibraryState()

    val libraryEmpty = LibraryState(status = ListStatus.EMPTY)

    val libraryError = LibraryState(status = ListStatus.ERROR, error = ContentError.Unreachable)

    val libraryRefreshFailed = library.copy(refreshError = ContentError.Unreachable)
}
