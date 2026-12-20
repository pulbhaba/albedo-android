package org.akbo.albedo.novels.domain.novels

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.math.abs

/** What a cover shows: an image (with the generated cover behind it while loading or on failure). */
data class CoverArt(
    /** The image to load without a token, or null for the generated cover only. */
    val imageUrl: String?,
    val generated: GeneratedCover,
)

/** A generated cover: a gradient whose hue follows the novel, with the title's initials. */
data class GeneratedCover(
    val initials: String,
    /** Hue of the gradient's first colour, 0–359; the second is 40° further. */
    val hue: Int,
) {
    val secondHue: Int get() = (hue + HUE_STEP) % FULL_CIRCLE

    private companion object {
        const val HUE_STEP = 40
        const val FULL_CIRCLE = 360
    }
}

object Covers {
    /** The service's shape: `/covers/{novelId}/{sha256}.{ext}`. */
    private val coverImagePath = Regex("^/covers/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+\\.(?:jpe?g|png|webp)$")

    private const val FULL_CIRCLE = 360
    private const val MAX_INITIALS = 2

    /**
     * The cover of a novel: an uploaded cover ([coverImageUrl], relative to [novelsBaseUrl]) wins,
     * then an external [coverUrl] (absolute `https` only), then the generated cover.
     */
    fun art(
        id: String,
        title: String,
        coverImageUrl: String?,
        coverUrl: String?,
        novelsBaseUrl: String,
    ): CoverArt =
        CoverArt(
            imageUrl = uploadedCoverUrl(coverImageUrl, novelsBaseUrl) ?: safeCoverUrl(coverUrl),
            generated = generated(id, title),
        )

    /** The public URL of an uploaded cover, or null when there is none or the path is not a cover path. */
    fun uploadedCoverUrl(
        coverImageUrl: String?,
        novelsBaseUrl: String,
    ): String? {
        if (coverImageUrl == null || !coverImagePath.matches(coverImageUrl)) {
            return null
        }
        return novelsBaseUrl.trimEnd('/') + coverImageUrl
    }

    /**
     * Only absolute `https` URLs are loaded as cover images: the app blocks cleartext outside the
     * local stack, so an `http` cover would only cost a failed request before the generated one.
     */
    fun safeCoverUrl(value: String?): String? {
        val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val scheme = text.substringBefore(':', missingDelimiterValue = "").lowercase()
        if (scheme != "https") {
            return null
        }
        return text.toHttpUrlOrNull()?.toString()
    }

    /** The web app's generated cover: same hash, hue and initials, so a novel looks alike everywhere. */
    fun generated(
        id: String,
        title: String,
    ): GeneratedCover {
        val hue = (abs(hashString("$id:$title").toLong()) % FULL_CIRCLE).toInt()
        val initials =
            title
                .split(Regex("\\s+"))
                .mapNotNull(::initialOf)
                .take(MAX_INITIALS)
                .joinToString("")
                .uppercase()
        return GeneratedCover(initials.ifEmpty { "?" }, hue)
    }

    /** JavaScript's `(hash * 31 + charCodeAt(i)) | 0` over UTF-16 code units. */
    private fun hashString(value: String): Int {
        var hash = 0
        for (char in value) {
            hash = hash * 31 + char.code
        }
        return hash
    }

    /** First letter or digit of a word, in any script, as a whole code point; null when it has none. */
    private fun initialOf(word: String): String? {
        var index = 0
        while (index < word.length) {
            val codePoint = word.codePointAt(index)
            if (!isPunctuation(codePoint)) {
                return String(Character.toChars(codePoint))
            }
            index += Character.charCount(codePoint)
        }
        return null
    }

    /** ASCII and general punctuation, which never count as an initial (the web's list). */
    @Suppress("MagicNumber")
    private fun isPunctuation(codePoint: Int): Boolean =
        codePoint in 0x21..0x2F ||
            codePoint in 0x3A..0x40 ||
            codePoint in 0x5B..0x60 ||
            codePoint in 0x7B..0x7E ||
            codePoint in 0xA0..0xBF ||
            codePoint in 0x2000..0x206F ||
            codePoint in 0x2E00..0x2E7F ||
            codePoint in 0x3000..0x303F
}
