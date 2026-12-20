package org.akbo.albedo.novels.domain.writer

import org.akbo.albedo.novels.data.novels.ManuscriptChapterDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaptersTest {
    private fun chapter(
        id: String,
        order: Int,
        status: String = ManuscriptChapterDto.DRAFT,
        changes: Boolean = false,
    ) = ManuscriptChapterDto(
        chapterId = id,
        title = "Chapter $id",
        displayOrder = order,
        status = status,
        hasUnpublishedChanges = changes,
        updatedAt = "2026-12-20T10:00:00Z",
    )

    private val a = chapter("a", 1)
    private val b = chapter("b", 2)
    private val c = chapter("c", 3)

    @Test
    fun `state and publish action follow status and pending changes`() {
        assertEquals(ChapterState.DRAFT, Chapters.state(a))
        assertEquals(ChapterState.PUBLISHED, Chapters.state(chapter("p", 1, ManuscriptChapterDto.PUBLISHED)))
        assertEquals(
            ChapterState.CHANGES,
            Chapters.state(chapter("p", 1, ManuscriptChapterDto.PUBLISHED, changes = true)),
        )
        // A draft never shows pending changes.
        assertEquals(ChapterState.DRAFT, Chapters.state(chapter("d", 1, changes = true)))
        assertEquals(PublishAction.PUBLISH, Chapters.publishAction(ChapterState.DRAFT))
        assertEquals(PublishAction.PUBLISH_CHANGES, Chapters.publishAction(ChapterState.CHANGES))
        assertNull(Chapters.publishAction(ChapterState.PUBLISHED))
    }

    @Test
    fun `move and renumber`() {
        assertEquals(listOf("b", "a", "c"), Chapters.move(listOf(a, b, c), 1, 0).map { it.chapterId })
        assertEquals(listOf("a", "b", "c"), Chapters.move(listOf(a, b, c), 2, 3).map { it.chapterId })
        val renumbered = Chapters.renumbered(listOf(c, a, b))
        assertEquals(listOf(1, 2, 3), renumbered.map { it.displayOrder })
        assertEquals(listOf("c", "a", "b"), renumbered.map { it.chapterId })
    }

    @Test
    fun `a reorder answer gives only the order, and only when it holds the current chapters`() {
        assertTrue(Chapters.isPermutation(listOf("b", "a"), listOf("a", "b")))
        assertFalse(Chapters.isPermutation(listOf("a", "a"), listOf("a", "b")))
        assertFalse(Chapters.isPermutation(listOf("a"), listOf("a", "b")))

        val sent = listOf(b.copy(displayOrder = 1), a.copy(displayOrder = 2))
        assertEquals(sent, Chapters.afterReorder(emptyList(), sent))
        assertEquals(sent, Chapters.afterReorder(listOf(a), sent))
        val reply = listOf(a.copy(displayOrder = 2), b.copy(displayOrder = 1))
        assertEquals(listOf("b", "a"), Chapters.afterReorder(reply, sent).map { it.chapterId })
        // A chapter published while the reorder was on its way keeps its newer state.
        val current = listOf(a.copy(status = ManuscriptChapterDto.PUBLISHED), b)
        val merged = Chapters.afterReorder(reply, current)
        assertEquals(listOf("b", "a"), merged.map { it.chapterId })
        assertTrue(merged[1].isPublished)
        assertEquals(listOf(1, 2), merged.map { it.displayOrder })
    }

    @Test
    fun `rolling back keeps changes made meanwhile`() {
        val published = b.copy(status = ManuscriptChapterDto.PUBLISHED)
        val rolledBack = Chapters.inOrder(listOf(c, published, a), listOf("a", "b", "c"))
        assertEquals(listOf("a", "b", "c"), rolledBack.map { it.chapterId })
        assertTrue(rolledBack[1].isPublished)
        assertEquals(listOf(1, 2, 3), rolledBack.map { it.displayOrder })
        // A chapter created meanwhile stays, at the end.
        val d = chapter("d", 4)
        assertEquals(listOf("a", "b", "d"), Chapters.inOrder(listOf(b, d, a), listOf("a", "b")).map { it.chapterId })
    }
}
