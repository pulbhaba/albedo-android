package org.akbo.albedo.novels.domain.novels

import org.akbo.albedo.novels.data.novels.ChapterContentDto
import org.akbo.albedo.novels.data.novels.PublishedChapterDto
import org.akbo.albedo.novels.data.novels.ReadingProgressDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ReaderTest {
    @Test
    fun `paragraphs split at blank lines and keep single line breaks`() {
        val body = "First line\nsecond line\n\n  Second paragraph  \r\n \t \r\nThird\r\rFourth\n\n\n"

        assertEquals(
            listOf("First line\nsecond line", "Second paragraph", "Third", "Fourth"),
            Reader.paragraphs(body),
        )
    }

    @Test
    fun `markup stays plain text and empty bodies have no paragraphs`() {
        assertEquals(
            listOf("<b>bold</b> &amp; <script>x</script>"),
            Reader.paragraphs("<b>bold</b> &amp; <script>x</script>"),
        )
        assertEquals(emptyList<String>(), Reader.paragraphs(""))
        assertEquals(emptyList<String>(), Reader.paragraphs(null))
        assertEquals(emptyList<String>(), Reader.paragraphs("\n \n\t\n"))
    }

    private fun content(
        number: Int,
        previous: String?,
        next: String?,
    ) = ChapterContentDto(
        chapterId = "c$number",
        number = number,
        totalPublishedChapters = 3,
        previousChapterId = previous,
        nextChapterId = next,
    )

    @Test
    fun `navigation links neighbours and marks the latest chapter`() {
        val middle = Reader.navigation(content(2, "c1", "c3"))
        val last = Reader.navigation(content(3, "c2", null))
        val first = Reader.navigation(content(1, null, "c2"))

        assertEquals(ChapterLink("c1", 1), middle.previous)
        assertEquals(ChapterLink("c3", 3), middle.next)
        assertFalse(middle.isLatest)
        assertTrue(last.isLatest)
        assertNull(first.previous)
        assertEquals(3, last.total)
    }

    private val chapters =
        listOf(
            PublishedChapterDto("c1", "One", 1),
            PublishedChapterDto("c2", "Two", 2),
        )

    @Test
    fun `reading target continues the saved chapter, else starts at chapter 1`() {
        assertEquals(
            ReadingTarget(chapters[1], resume = true),
            Reader.readingTarget(chapters, ReadingProgressDto("c2")),
        )
        assertEquals(ReadingTarget(chapters[0], resume = false), Reader.readingTarget(chapters, null))
        assertEquals(
            "a chapter that is no longer published starts over",
            ReadingTarget(chapters[0], resume = false),
            Reader.readingTarget(chapters, ReadingProgressDto("gone")),
        )
        assertNull(Reader.readingTarget(emptyList(), ReadingProgressDto("c1")))
    }

    @Test
    fun `scroll fraction and offset convert both ways`() {
        assertEquals(0.5, Reader.scrollFraction(500, 1000), 0.0)
        assertEquals(1.0, Reader.scrollFraction(1200, 1000), 0.0)
        assertEquals(0.0, Reader.scrollFraction(10, 0), 0.0)
        assertEquals(250, Reader.offsetFor(0.25, 1000))
        assertEquals(1000, Reader.offsetFor(3.0, 1000))
        assertEquals(0, Reader.offsetFor(null, 1000))
        assertEquals(0, Reader.offsetFor(Double.NaN, 1000))
    }

    @Test
    fun `opening the saved chapter restores without saving`() {
        val saved = SavedProgress.Known(ReadingProgressDto("c2", position = 0.6))

        assertEquals(OpeningPlan(restore = 0.6, save = false), Reader.openingPlan(saved, "c2"))
        assertEquals(
            OpeningPlan(restore = 0.0, save = false),
            Reader.openingPlan(SavedProgress.Known(ReadingProgressDto("c2")), "c2"),
        )
    }

    @Test
    fun `opening another chapter saves it at the top`() {
        assertEquals(
            OpeningPlan(restore = null, save = true),
            Reader.openingPlan(SavedProgress.Known(ReadingProgressDto("c1", position = 0.9)), "c2"),
        )
        assertEquals(OpeningPlan(restore = null, save = true), Reader.openingPlan(SavedProgress.Known(null), "c1"))
    }

    @Test
    fun `unknown progress never saves on open`() {
        assertEquals(OpeningPlan(restore = null, save = false), Reader.openingPlan(SavedProgress.Unknown, "c1"))
    }

    @Test
    fun `service times parse with or without a zone`() {
        assertEquals(Instant.parse("2026-12-18T10:00:00Z"), NovelFormat.parseInstant("2026-12-18T10:00:00Z"))
        assertEquals(Instant.parse("2026-12-18T08:00:00Z"), NovelFormat.parseInstant("2026-12-18T10:00:00+02:00"))
        assertEquals(Instant.parse("2026-12-18T10:00:00Z"), NovelFormat.parseInstant("2026-12-18T10:00:00"))
        assertNull(NovelFormat.parseInstant("yesterday"))
        assertNull(NovelFormat.parseInstant(null))
        assertEquals(
            Instant.parse("2026-12-01T00:00:00Z"),
            NovelFormat.lastUpdated(null, "2026-12-01T00:00:00Z"),
        )
    }

    @Test
    fun `reader settings read from storage with defaults for invalid values`() {
        val stored = ReaderSettings(fontSize = 24, font = ReaderFont.SANS, theme = ReaderTheme.SEPIA).toStored()

        assertEquals(
            ReaderSettings(fontSize = 24, font = ReaderFont.SANS, theme = ReaderTheme.SEPIA),
            ReaderSettings.fromStored(stored),
        )
        assertEquals(
            ReaderSettings(),
            ReaderSettings.fromStored(
                mapOf("fontSize" to "19", "font" to "comic", "theme" to null, "lineSpacing" to ""),
            ),
        )
    }

    @Test
    fun `text size steps along the scale and stops at its ends`() {
        assertEquals(20, ReaderSettings(fontSize = 18).stepFontSize(1).fontSize)
        assertEquals(16, ReaderSettings(fontSize = 16).stepFontSize(-1).fontSize)
        assertEquals(26, ReaderSettings(fontSize = 26).stepFontSize(1).fontSize)
        assertFalse(ReaderSettings(fontSize = 26).canGrow)
        assertFalse(ReaderSettings(fontSize = 16).canShrink)
    }
}
