package org.akbo.albedo.novels.domain.writer

import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.domain.novels.ContentError
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/** Why a chosen image cannot be uploaded, checked before sending it (web `covers.ts`). */
sealed interface CoverProblem {
    /** Not JPEG, PNG or WebP. */
    data object WrongType : CoverProblem

    data object Empty : CoverProblem

    /** Larger than [CoverRules.MAX_BYTES]; [size] is the image's size in bytes. */
    data class TooLarge(
        val size: Long,
    ) : CoverProblem

    data class TooSmall(
        val width: Int,
        val height: Int,
    ) : CoverProblem

    data class TooBig(
        val width: Int,
        val height: Int,
    ) : CoverProblem

    /** The image could not be decoded: damaged, or not the format its type claims. */
    data object Unreadable : CoverProblem

    /** The upload was refused or failed; [serverMessage] is the service's explanation, if any. */
    data class Refused(
        val status: Int,
        val serverMessage: String,
    ) : CoverProblem

    data class Failed(
        val error: ContentError,
    ) : CoverProblem
}

/** The service's cover upload rules. */
object CoverRules {
    val MEDIA_TYPES = listOf("image/jpeg", "image/png", "image/webp")

    /** 2 MiB, shown as "2 MB" like the web app. */
    const val MAX_BYTES = 2L * 1024 * 1024
    const val MIN_SIDE = 200
    const val MAX_SIDE = 4000

    private const val KIB = 1024.0
    private const val MIB = 1024.0 * 1024.0
    private const val TENTHS = 10.0
    private const val PORTRAIT = 2.0 / 3.0
    private const val PORTRAIT_TOLERANCE = 0.05

    /** The media type without parameters, lower case, or null when it is not one the service takes. */
    fun mediaType(type: String?): String? {
        val bare = type?.substringBefore(';')?.trim()?.lowercase() ?: return null
        return when (bare) {
            "image/jpg" -> "image/jpeg"
            in MEDIA_TYPES -> bare
            else -> null
        }
    }

    /** What can be checked without decoding: type and size. */
    fun checkFile(
        type: String?,
        size: Long,
    ): CoverProblem? =
        when {
            mediaType(type) == null -> CoverProblem.WrongType
            size <= 0 -> CoverProblem.Empty
            size > MAX_BYTES -> CoverProblem.TooLarge(size)
            else -> null
        }

    /** Checks decoded dimensions against the service bounds. */
    fun checkDimensions(
        width: Int,
        height: Int,
    ): CoverProblem? =
        when {
            width <= 0 || height <= 0 -> CoverProblem.Unreadable
            width < MIN_SIDE || height < MIN_SIDE -> CoverProblem.TooSmall(width, height)
            width > MAX_SIDE || height > MAX_SIDE -> CoverProblem.TooBig(width, height)
            else -> null
        }

    /** Covers display at 2:3; other shapes are cropped. */
    fun isPortrait(
        width: Int,
        height: Int,
    ): Boolean = height > 0 && abs(width.toDouble() / height - PORTRAIT) <= PORTRAIT_TOLERANCE

    /** "1.4 MB", "820 KB": rounded up, so a file just over the limit never reads as "2 MB". */
    fun formatSize(bytes: Long): String =
        if (bytes >= MIB) {
            val tenths = ceil(bytes / MIB * TENTHS) / TENTHS
            val text = if (tenths % 1.0 == 0.0) tenths.toLong().toString() else tenths.toString()
            "$text MB"
        } else {
            "${max(1L, ceil(bytes / KIB).toLong())} KB"
        }

    /** A refused or failed upload: `413`, `415` and `400` have their own messages. */
    fun problemOf(failure: ApiFailure): CoverProblem =
        when {
            failure is ApiFailure.Http && failure.status == PAYLOAD_TOO_LARGE ->
                CoverProblem.Refused(
                    failure.status,
                    "",
                )
            failure is ApiFailure.Http && failure.status == UNSUPPORTED_MEDIA_TYPE -> CoverProblem.WrongType
            failure is ApiFailure.Http && failure.status == BAD_REQUEST ->
                CoverProblem.Refused(failure.status, failure.message)
            else -> CoverProblem.Failed(ContentError.of(failure))
        }

    private const val BAD_REQUEST = 400
    private const val PAYLOAD_TOO_LARGE = 413
    private const val UNSUPPORTED_MEDIA_TYPE = 415
}
