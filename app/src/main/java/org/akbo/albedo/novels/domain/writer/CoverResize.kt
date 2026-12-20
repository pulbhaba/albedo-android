package org.akbo.albedo.novels.domain.writer

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A width and height in pixels. */
data class PixelSize(
    val width: Int,
    val height: Int,
) {
    val longEdge: Int get() = max(width, height)
    val shortEdge: Int get() = min(width, height)
}

/**
 * Sizing for covers that are too large to upload as picked, such as a 12 MP phone photo: they are
 * scaled to at most [MAX_LONG_EDGE] on the long edge (the service downscales to that size anyway)
 * and re-encoded as JPEG under [CoverRules.MAX_BYTES]. Free of Android so it runs in unit tests.
 */
object CoverResize {
    /** The long edge the novels service keeps; larger covers are downscaled to it. */
    const val MAX_LONG_EDGE = 1600

    /** JPEG qualities tried in order until the result fits. */
    val QUALITIES = listOf(90, 85, 80, 75, 70, 60, 50, 40)

    /**
     * Whether a picked image of a supported type should be downscaled: it is over the byte limit or
     * over the per-side limit, at least the minimum size on its short edge, and no longer than 20:1
     * (so the result fits 200–4000 px on both edges).
     */
    fun needed(
        bytes: Long,
        size: PixelSize,
    ): Boolean {
        if (size.width <= 0 || size.height <= 0) return false
        if (size.shortEdge < CoverRules.MIN_SIDE) return false
        // Longer than 20:1, no size fits both 200 and 4000 px: refused as it is, without decoding it.
        if (size.longEdge.toLong() * CoverRules.MIN_SIDE > size.shortEdge.toLong() * CoverRules.MAX_SIDE) return false
        return bytes > CoverRules.MAX_BYTES || size.longEdge > CoverRules.MAX_SIDE
    }

    /**
     * The size to scale to: the aspect ratio kept, at most [MAX_LONG_EDGE] on the long edge, never
     * larger than the source, and the short edge kept at least [CoverRules.MIN_SIDE] (a very long
     * image keeps a longer long edge, up to [CoverRules.MAX_SIDE]).
     */
    fun target(source: PixelSize): PixelSize {
        val long = source.longEdge.toDouble()
        val short = source.shortEdge.toDouble()
        var scale = min(1.0, MAX_LONG_EDGE / long)
        if (short * scale < CoverRules.MIN_SIDE) scale = min(1.0, CoverRules.MIN_SIDE / short)
        scale = min(scale, CoverRules.MAX_SIDE / long)
        val width = max(1, (source.width * scale).roundToInt())
        val height = max(1, (source.height * scale).roundToInt())
        return PixelSize(min(width, CoverRules.MAX_SIDE), min(height, CoverRules.MAX_SIDE))
    }

    /**
     * The largest power-of-two `inSampleSize` that still decodes at least [target] on each side, so
     * the decoder does most of the shrinking without loading the full image.
     */
    fun sampleSize(
        source: PixelSize,
        target: PixelSize,
    ): Int {
        var sample = 1
        while (source.width / (sample * 2) >= target.width && source.height / (sample * 2) >= target.height) {
            sample *= 2
        }
        return sample
    }

    /**
     * Encodes with each of [QUALITIES] until the result is at most [CoverRules.MAX_BYTES]; null when
     * even the lowest quality is too large. [encode] returns the JPEG bytes for a quality.
     */
    fun encodeUnderLimit(encode: (quality: Int) -> ByteArray): ByteArray? {
        for (quality in QUALITIES) {
            val bytes = encode(quality)
            if (bytes.isNotEmpty() && bytes.size <= CoverRules.MAX_BYTES) return bytes
        }
        return null
    }

    /**
     * How to turn the decoded pixels upright for an EXIF `Orientation` tag: rotate clockwise by
     * [Upright.degrees], then mirror horizontally when [Upright.mirror]. `BitmapFactory` ignores the
     * tag and a re-encoded JPEG carries no EXIF, so the rotation has to be applied to the pixels.
     */
    fun upright(orientation: Int): Upright =
        when (orientation) {
            ORIENTATION_FLIP_HORIZONTAL -> Upright(0, mirror = true)
            ORIENTATION_ROTATE_180 -> Upright(180, mirror = false)
            ORIENTATION_FLIP_VERTICAL -> Upright(180, mirror = true)
            ORIENTATION_TRANSPOSE -> Upright(90, mirror = true)
            ORIENTATION_ROTATE_90 -> Upright(90, mirror = false)
            ORIENTATION_TRANSVERSE -> Upright(270, mirror = true)
            ORIENTATION_ROTATE_270 -> Upright(270, mirror = false)
            else -> Upright(0, mirror = false)
        }

    /** The upright size: width and height swap for a quarter turn. */
    fun uprightSize(
        size: PixelSize,
        orientation: Int,
    ): PixelSize = if (upright(orientation).degrees % 180 == 0) size else PixelSize(size.height, size.width)

    private const val ORIENTATION_FLIP_HORIZONTAL = 2
    private const val ORIENTATION_ROTATE_180 = 3
    private const val ORIENTATION_FLIP_VERTICAL = 4
    private const val ORIENTATION_TRANSPOSE = 5
    private const val ORIENTATION_ROTATE_90 = 6
    private const val ORIENTATION_TRANSVERSE = 7
    private const val ORIENTATION_ROTATE_270 = 8
}

/** A clockwise rotation, then an optional horizontal mirror. */
data class Upright(
    val degrees: Int,
    val mirror: Boolean,
)
