package org.akbo.albedo.novels.domain.novels

import org.akbo.albedo.novels.data.novels.LatestChapterDto
import org.akbo.albedo.novels.data.novels.LibraryItemDto
import org.akbo.albedo.novels.data.novels.NovelDto
import org.akbo.albedo.novels.data.novels.ReadingProgressDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTest {
    private fun item(
        id: String = "n1",
        publishedChapterCount: Int = 5,
        progress: ReadingProgressDto? = null,
        latestPublishedAt: String? = "2026-12-18T10:00:00Z",
        latestNumber: Int = 5,
        unread: Int = 0,
        hasLatest: Boolean = true,
    ) = LibraryItemDto(
        novel = NovelDto(id = id, title = "Novel $id", publishedChapterCount = publishedChapterCount),
        progress = progress,
        latestChapter =
            if (hasLatest) LatestChapterDto("c$latestNumber", latestNumber, "Latest", latestPublishedAt) else null,
        unreadChapterCount = unread,
    )

    private fun progress(
        number: Int? = 3,
        updatedAt: String? = "2026-12-10T08:00:00Z",
    ) = ReadingProgressDto("c$number", chapterNumber = number, position = 0.4, updatedAt = updatedAt)

    @Test
    fun `without progress the novel is not started and has no continue target or badge`() {
        val reading = Library.reading(item(unread = 5))

        assertEquals(LibraryProgress.NOT_STARTED, reading.progress)
        assertNull(reading.readUpTo)
        assertEquals(5, reading.total)
        assertEquals(5, reading.unread)
        assertFalse(reading.hasNewChapter)
        assertNull(reading.continueChapterId)
    }

    @Test
    fun `with progress it reads up to chapter N of the published count and continues there`() {
        val reading = Library.reading(item(progress = progress(number = 3), unread = 2))

        assertEquals(LibraryProgress.READING, reading.progress)
        assertEquals(3, reading.readUpTo)
        assertEquals(5, reading.total)
        assertEquals(2, reading.unread)
        assertEquals("c3", reading.continueChapterId)
    }

    @Test
    fun `nothing unread is caught up`() {
        val reading = Library.reading(item(progress = progress(number = 5), unread = 0))

        assertEquals(LibraryProgress.CAUGHT_UP, reading.progress)
        assertFalse(reading.hasNewChapter)
    }

    @Test
    fun `the total falls back to the latest chapter number and unknown values stay unknown`() {
        assertEquals(4, Library.reading(item(publishedChapterCount = 0, latestNumber = 4)).total)
        assertNull(Library.reading(item(publishedChapterCount = 0, hasLatest = false)).total)
        assertNull(Library.reading(item(progress = progress(number = null), unread = 1)).readUpTo)
        assertEquals(0, Library.reading(item(progress = progress(), unread = -3)).unread)
    }

    private fun hasNew(
        unread: Int,
        published: String?,
        saved: String?,
    ): Boolean {
        val listed = item(progress = progress(updatedAt = saved), unread = unread, latestPublishedAt = published)
        return Library.reading(listed).hasNewChapter
    }

    @Test
    fun `new chapter needs an unread chapter published after the progress was saved`() {
        assertTrue(hasNew(1, "2026-12-18T10:00:00Z", "2026-12-10T08:00:00Z"))
        // Published before the reader's last save: already known about.
        assertFalse(hasNew(1, "2026-12-01T10:00:00Z", "2026-12-10T08:00:00Z"))
        // Nothing unread.
        assertFalse(hasNew(0, "2026-12-18T10:00:00Z", "2026-12-10T08:00:00Z"))
        // Same instant in another offset is not after.
        assertFalse(hasNew(1, "2026-12-10T10:00:00+02:00", "2026-12-10T08:00:00Z"))
        // Unknown or unreadable times never show the badge.
        assertFalse(hasNew(1, null, "2026-12-10T08:00:00Z"))
        assertFalse(hasNew(1, "2026-12-18T10:00:00Z", null))
        assertFalse(hasNew(1, "soon", "2026-12-10T08:00:00Z"))
    }

    @Test
    fun `restore follows the last known order whatever order restores happen in`() {
        val a = item("a")
        val b = item("b")
        val c = item("c")
        val order = listOf("a", "b", "c")

        assertEquals(listOf(a, b, c), Library.restore(Library.restore(listOf(b), a, 0, order), c, 1, order))
        assertEquals(listOf(a, b, c), Library.restore(Library.restore(listOf(b), c, 1, order), a, 0, order))
        // Unknown to the order: back at its index.
        assertEquals(listOf(a, c, b), Library.restore(listOf(a, b), c, 1, order = listOf("a", "b")))
        assertEquals(listOf("a", "b", "c"), Library.keepInOrder(listOf("a", "c"), "b", order))
        assertEquals(listOf("a", "c"), Library.keepInOrder(listOf("a", "c"), "x", order))
    }

    @Test
    fun `restore puts a novel back at its place once`() {
        val a = item("a")
        val b = item("b")
        val c = item("c")

        assertEquals(listOf(a, b, c), Library.restore(listOf(a, c), b, 1))
        assertEquals(listOf(a, b), Library.restore(listOf(a), b, 5))
        assertEquals(listOf(b, a), Library.restore(listOf(a), b, -1))
        val list = listOf(a, b)
        assertSame(list, Library.restore(list, b, 0))
        assertEquals(listOf(a), Library.without(list, "b"))
    }
}
