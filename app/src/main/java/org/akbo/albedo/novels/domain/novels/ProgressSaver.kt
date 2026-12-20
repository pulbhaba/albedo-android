package org.akbo.albedo.novels.domain.novels

import kotlin.math.roundToLong

/** One `PUT /novels/{id}/progress`. */
data class ProgressSave(
    val novelId: String,
    val chapterId: String,
    /** Scroll fraction 0–1, or null when unknown. */
    val position: Double?,
)

/** Sends saves in the order given; failures are the sink's to ignore. */
fun interface ProgressSink {
    fun send(save: ProgressSave)
}

fun interface Cancellable {
    fun cancel()
}

/** Runs an action later, on the same thread as the [ProgressSaver] calls. */
fun interface SaveScheduler {
    fun schedule(
        delayMillis: Long,
        action: () -> Unit,
    ): Cancellable
}

/**
 * Saves the reader's place without flooding the server, with the web app's rules:
 *
 * - [open] saves at once when a chapter opens (position 0), unless the saved chapter is being
 *   restored (see [Reader.openingPlan]);
 * - [scrolled] records the position and saves it at most once per [intervalMillis];
 * - [flush] sends a position that has not been sent yet: on moving to another chapter, leaving
 *   the reader, or the app going to the background.
 *
 * The [sink] keeps each handed-over place until the server accepts it and sends it again after a
 * failure (last write wins), so "saved" here means "handed to the sink". Not thread-safe:
 * call it and run the [scheduler]'s actions on one thread (the main thread in the app).
 */
class ProgressSaver(
    private val sink: ProgressSink,
    private val scheduler: SaveScheduler,
    private val now: () -> Long,
    private val intervalMillis: Long = SAVE_INTERVAL_MILLIS,
) {
    private var novelId = ""
    private var chapterId = ""
    private var position: Double? = null
    private var savedPosition: Double? = null
    private var lastSaveAt: Long? = null
    private var timer: Cancellable? = null

    /**
     * A chapter opened: anything pending for the previous one is sent, then this one is followed.
     * With [save] false nothing is sent until the reader scrolls to another position.
     */
    fun open(
        novelId: String,
        chapterId: String,
        position: Double? = 0.0,
        save: Boolean = true,
    ) {
        flush()
        this.novelId = novelId
        this.chapterId = chapterId
        this.position = position?.let(::roundPosition)
        if (save) {
            send()
        } else {
            savedPosition = this.position
        }
    }

    /** The reader scrolled the open chapter (only the reader's own scrolling, never a restore). */
    fun scrolled(position: Double) {
        if (chapterId.isEmpty()) {
            return
        }
        this.position = roundPosition(position)
        if (timer != null || this.position == savedPosition) {
            return
        }
        val wait = lastSaveAt?.let { (it + intervalMillis - now()).coerceAtLeast(0) } ?: 0
        timer =
            scheduler.schedule(wait) {
                timer = null
                if (this.position != savedPosition) {
                    send()
                }
            }
    }

    /** Sends a position that has not been sent yet. */
    fun flush() {
        cancelTimer()
        if (chapterId.isNotEmpty() && position != savedPosition) {
            send()
        }
    }

    /** Stops following the chapter (after a final [flush]). */
    fun close() {
        cancelTimer()
        novelId = ""
        chapterId = ""
        position = null
        savedPosition = null
    }

    private fun cancelTimer() {
        timer?.cancel()
        timer = null
    }

    private fun send() {
        savedPosition = position
        lastSaveAt = now()
        sink.send(ProgressSave(novelId, chapterId, position))
    }

    companion object {
        const val SAVE_INTERVAL_MILLIS = 15_000L
        private const val SCALE = 10_000.0

        /** Positions are sent with four decimals; finer changes are not worth a request. */
        fun roundPosition(position: Double): Double {
            val clamped = if (position.isFinite()) position.coerceIn(0.0, 1.0) else 0.0
            return (clamped * SCALE).roundToLong() / SCALE
        }
    }
}
