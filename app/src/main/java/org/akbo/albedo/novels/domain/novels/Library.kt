package org.akbo.albedo.novels.domain.novels

import org.akbo.albedo.novels.data.novels.LibraryItemDto

/** Where the reader is in a library novel. */
enum class LibraryProgress {
    /** No saved progress: "Start reading". */
    NOT_STARTED,

    /** Saved progress with chapters left. */
    READING,

    /** Saved progress and nothing unread. */
    CAUGHT_UP,
}

/** What a library row says about the reader's place in the novel. */
data class LibraryReading(
    val progress: LibraryProgress,
    /** The progress chapter's number, when the service sent it. */
    val readUpTo: Int?,
    /** The number of published chapters; null when unknown. */
    val total: Int?,
    /** Unread published chapters, never negative. */
    val unread: Int,
    /** An unread chapter was published after the reader last saved progress. */
    val hasNewChapter: Boolean,
    /** The chapter "Continue reading" opens; null without progress. */
    val continueChapterId: String?,
)

object Library {
    /**
     * The row's reading summary, by the web app's rules: "Read up to chapter N of M" uses the
     * progress chapter number and the novel's published chapter count (else the latest chapter's
     * number), and "New chapter" shows when something is unread and the latest chapter was published
     * after the progress was saved. Unknown or unreadable times never show the badge.
     */
    fun reading(item: LibraryItemDto): LibraryReading {
        val unread = item.unreadChapterCount.coerceAtLeast(0)
        val total =
            item.novel.publishedChapterCount.takeIf { it > 0 }
                ?: item.latestChapter?.number?.takeIf { it > 0 }
        val progress = item.progress
        if (progress == null) {
            return LibraryReading(
                progress = LibraryProgress.NOT_STARTED,
                readUpTo = null,
                total = total,
                unread = unread,
                hasNewChapter = false,
                continueChapterId = null,
            )
        }
        val published = NovelFormat.parseInstant(item.latestChapter?.publishedAt)
        val saved = NovelFormat.parseInstant(progress.updatedAt)
        return LibraryReading(
            progress = if (unread > 0) LibraryProgress.READING else LibraryProgress.CAUGHT_UP,
            readUpTo = progress.chapterNumber?.takeIf { it > 0 },
            total = total,
            unread = unread,
            hasNewChapter = unread > 0 && published != null && saved != null && published.isAfter(saved),
            continueChapterId = progress.chapterId,
        )
    }

    /**
     * [items] with [item] back at its place, unchanged when the novel is already listed (a restore
     * never shows a novel twice). [order] is the list's order as last known (novel IDs): the novel
     * goes before the first later novel that is still listed, or at the end, so restores that
     * happen in any order rebuild the original order. A novel missing from [order] goes back at
     * [index] (or at the end when the list got shorter).
     */
    fun restore(
        items: List<LibraryItemDto>,
        item: LibraryItemDto,
        index: Int,
        order: List<String> = emptyList(),
    ): List<LibraryItemDto> {
        if (items.any { it.novel.id == item.novel.id }) return items
        val ids = items.map { it.novel.id }
        val position = placeIn(ids, item.novel.id, order) ?: index.coerceIn(0, items.size)
        return items.toMutableList().apply { add(position, item) }
    }

    /**
     * [order] with [novelId] placed by [previousOrder] (before the first later ID still in
     * [order], else at the end); unchanged when it is already there or [previousOrder] does not know it.
     */
    fun keepInOrder(
        order: List<String>,
        novelId: String,
        previousOrder: List<String>,
    ): List<String> {
        if (novelId in order) return order
        val position = placeIn(order, novelId, previousOrder) ?: return order
        return order.toMutableList().apply { add(position, novelId) }
    }

    /** Where [novelId] goes in [ids] by [order], or null when [order] does not know it. */
    private fun placeIn(
        ids: List<String>,
        novelId: String,
        order: List<String>,
    ): Int? {
        val known = order.indexOf(novelId)
        if (known < 0) return null
        val next = order.drop(known + 1).firstOrNull { it in ids } ?: return ids.size
        return ids.indexOf(next)
    }

    /** [items] without the novel [novelId]. */
    fun without(
        items: List<LibraryItemDto>,
        novelId: String,
    ): List<LibraryItemDto> = items.filterNot { it.novel.id == novelId }
}
