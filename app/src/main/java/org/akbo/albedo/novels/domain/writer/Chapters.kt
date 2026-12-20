package org.akbo.albedo.novels.domain.writer

import org.akbo.albedo.novels.data.novels.ManuscriptChapterDto

/** What readers see of a chapter, from the author's side. */
enum class ChapterState {
    /** Readers cannot open it. */
    DRAFT,

    /** Readers see the current text. */
    PUBLISHED,

    /** Published, and the working draft has changes readers do not see yet. */
    CHANGES,
}

/** The publish action a chapter offers. */
enum class PublishAction {
    PUBLISH,
    PUBLISH_CHANGES,
}

/** Chapter rules shared by the chapter list and the editor (web `manuscripts.ts`). */
object Chapters {
    fun state(
        published: Boolean,
        hasUnpublishedChanges: Boolean,
    ): ChapterState =
        when {
            !published -> ChapterState.DRAFT
            hasUnpublishedChanges -> ChapterState.CHANGES
            else -> ChapterState.PUBLISHED
        }

    fun state(chapter: ManuscriptChapterDto): ChapterState = state(chapter.isPublished, chapter.hasUnpublishedChanges)

    /** Publish for a draft, Publish changes when readers see an older text, else nothing to publish. */
    fun publishAction(state: ChapterState): PublishAction? =
        when (state) {
            ChapterState.DRAFT -> PublishAction.PUBLISH
            ChapterState.CHANGES -> PublishAction.PUBLISH_CHANGES
            ChapterState.PUBLISHED -> null
        }

    fun sorted(chapters: List<ManuscriptChapterDto>): List<ManuscriptChapterDto> = chapters.sortedBy { it.displayOrder }

    /** Moves one item; positions out of range leave the list unchanged. */
    fun <T> move(
        items: List<T>,
        from: Int,
        to: Int,
    ): List<T> {
        if (from == to || from !in items.indices || to !in items.indices) return items
        val copy = items.toMutableList()
        copy.add(to, copy.removeAt(from))
        return copy
    }

    /** Display orders contiguous from 1 in list order, as the service stores them. */
    fun renumbered(chapters: List<ManuscriptChapterDto>): List<ManuscriptChapterDto> =
        chapters.mapIndexed { index, chapter ->
            if (chapter.displayOrder == index + 1) chapter else chapter.copy(displayOrder = index + 1)
        }

    /** True when [ids] lists every ID in [reference] exactly once. */
    fun isPermutation(
        ids: List<String>,
        reference: List<String>,
    ): Boolean = ids.size == reference.size && ids.toSet().size == ids.size && ids.toSet() == reference.toSet()

    /**
     * The list after a reorder was saved: the order of the service's answer applied to [current],
     * so a chapter that changed while the reorder was on its way (published, renamed) keeps its
     * newer state. An answer that does not hold exactly the current chapters leaves [current] as is.
     */
    fun afterReorder(
        reply: List<ManuscriptChapterDto>,
        current: List<ManuscriptChapterDto>,
    ): List<ManuscriptChapterDto> {
        val order = sorted(reply).map { it.chapterId }
        return if (isPermutation(order, current.map { it.chapterId })) inOrder(current, order) else current
    }

    /**
     * [chapters] arranged in [order] (chapter IDs), for rolling back a refused reorder without losing
     * changes made to the chapters meanwhile. Chapters missing from [order] keep their place at the end.
     */
    fun inOrder(
        chapters: List<ManuscriptChapterDto>,
        order: List<String>,
    ): List<ManuscriptChapterDto> {
        val byId = chapters.associateBy { it.chapterId }
        val ordered = order.mapNotNull { byId[it] }
        return renumbered(ordered + chapters.filter { it.chapterId !in order })
    }
}
