package org.akbo.albedo.novels.domain.novels

import org.akbo.albedo.novels.data.novels.ChapterContentDto
import org.akbo.albedo.novels.data.novels.PublishedChapterDto
import org.akbo.albedo.novels.data.novels.ReadingProgressDto

/** A neighbouring chapter in the reader. */
data class ChapterLink(
    val chapterId: String,
    val number: Int,
)

data class ChapterNavigation(
    val number: Int,
    val total: Int,
    val previous: ChapterLink?,
    val next: ChapterLink?,
) {
    /** The latest published chapter: the reader shows the end message. */
    val isLatest: Boolean get() = next == null
}

/** Where the novel page's primary action leads: the progress chapter, else chapter 1. */
data class ReadingTarget(
    val chapter: PublishedChapterDto,
    /** True for "Continue reading · Chapter N", false for "Start reading". */
    val resume: Boolean,
)

/** What the reader knows about saved progress when a chapter opens. */
sealed interface SavedProgress {
    data class Known(
        val progress: ReadingProgressDto?,
    ) : SavedProgress

    /** Loading it failed (not a `404`): it may exist, so nothing may overwrite it. */
    data object Unknown : SavedProgress
}

data class OpeningPlan(
    /** Scroll fraction to restore, or null to start at the top. */
    val restore: Double?,
    /** Whether opening saves progress at once (position 0). */
    val save: Boolean,
)

object Reader {
    private val blankLines = Regex("\n(?:[ \t]*\n)+")

    /**
     * Splits a plain-text body into paragraphs at blank lines. Single line breaks stay inside their
     * paragraph; the text is never parsed as HTML.
     */
    fun paragraphs(body: String?): List<String> {
        if (body.isNullOrEmpty()) {
            return emptyList()
        }
        return body
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split(blankLines)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    /** Published chapters are numbered without gaps, so neighbours are one number away. */
    fun navigation(content: ChapterContentDto): ChapterNavigation =
        ChapterNavigation(
            number = content.number,
            total = content.totalPublishedChapters,
            previous =
                content.previousChapterId?.takeIf { it.isNotEmpty() }?.let {
                    ChapterLink(
                        it,
                        content.number - 1,
                    )
                },
            next = content.nextChapterId?.takeIf { it.isNotEmpty() }?.let { ChapterLink(it, content.number + 1) },
        )

    /** The progress chapter while it is still published, otherwise chapter 1; null when there are none. */
    fun readingTarget(
        chapters: List<PublishedChapterDto>,
        progress: ReadingProgressDto?,
    ): ReadingTarget? {
        val first = chapters.firstOrNull() ?: return null
        val resumed = progress?.let { saved -> chapters.firstOrNull { it.chapterId == saved.chapterId } }
        return if (resumed != null) ReadingTarget(resumed, resume = true) else ReadingTarget(first, resume = false)
    }

    /** How far down the chapter the reader is, from 0 (top) to 1 (bottom). */
    fun scrollFraction(
        offset: Int,
        maxOffset: Int,
    ): Double = if (maxOffset <= 0) 0.0 else (offset.toDouble() / maxOffset).coerceIn(0.0, 1.0)

    /** The scroll offset for a saved fraction. */
    fun offsetFor(
        fraction: Double?,
        maxOffset: Int,
    ): Int {
        if (fraction == null || !fraction.isFinite() || maxOffset <= 0) {
            return 0
        }
        return Math.round(fraction.coerceIn(0.0, 1.0) * maxOffset).toInt()
    }

    /**
     * How a chapter opens. The saved chapter restores its position and sends nothing, so reopening
     * never resets the saved place; only the reader's own scrolling saves. Another chapter is saved
     * at the top. When progress could not be loaded nothing is saved, so an error never replaces it.
     */
    fun openingPlan(
        saved: SavedProgress,
        chapterId: String,
    ): OpeningPlan =
        when {
            saved !is SavedProgress.Known -> OpeningPlan(restore = null, save = false)
            saved.progress?.chapterId == chapterId ->
                OpeningPlan(
                    restore = saved.progress.position ?: 0.0,
                    save = false,
                )
            else -> OpeningPlan(restore = null, save = true)
        }
}
