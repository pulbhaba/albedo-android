package org.akbo.albedo.novels.domain.admin

import java.text.Normalizer

/** Why a takedown reason, genre slug or genre name cannot be sent. */
enum class ModerationProblem {
    REASON_REQUIRED,
    REASON_TOO_LONG,
    REASON_INVISIBLE,
    NAME_REQUIRED,
    NAME_TOO_LONG,
    NAME_INVISIBLE,
    SLUG_REQUIRED,
    SLUG_TOO_LONG,
    SLUG_FORMAT,
}

/** The novels service's moderation rules, checked before sending (the service checks them again). */
object ModerationRules {
    const val MAX_REASON = 500
    const val MAX_GENRE_NAME = 60
    const val MAX_SLUG = 40

    /** The search text of the novel list: at most 100 characters, trimmed. */
    const val MAX_NOVEL_QUERY = 100

    private val SLUG = Regex("^[a-z0-9]+(-[a-z0-9]+)*$")

    // Any Unicode whitespace (no-break space too), like Python's str.split() on the service.
    private val WHITESPACE = Regex("(?U)\\s+")
    private val NOT_SLUG = Regex("[^a-z0-9]+")
    private val MARKS = Regex("\\p{M}+")

    /**
     * A takedown reason: trimmed, 1–500 characters (code points); line breaks and tabs are allowed,
     * other control and invisible format characters are not.
     */
    fun reasonProblem(reason: String): ModerationProblem? {
        val text = reason.trim()
        return when {
            text.isEmpty() -> ModerationProblem.REASON_REQUIRED
            AdminRules.length(text) > MAX_REASON -> ModerationProblem.REASON_TOO_LONG
            text.codePoints().anyMatch {
                isControlOrFormat(
                    it,
                ) &&
                    it != '\n'.code &&
                    it != '\r'.code &&
                    it != '\t'.code
            } ->
                ModerationProblem.REASON_INVISIBLE
            else -> null
        }
    }

    /** A genre name as the service stores it: whitespace runs collapsed to one space, trimmed. */
    fun genreName(name: String): String = name.replace(WHITESPACE, " ").trim()

    /** A genre name: 1–60 characters after collapsing whitespace, no control or invisible characters. */
    fun nameProblem(name: String): ModerationProblem? {
        val text = genreName(name)
        return when {
            text.isEmpty() -> ModerationProblem.NAME_REQUIRED
            AdminRules.length(text) > MAX_GENRE_NAME -> ModerationProblem.NAME_TOO_LONG
            text.codePoints().anyMatch { isInvisible(it) } -> ModerationProblem.NAME_INVISIBLE
            else -> null
        }
    }

    /** A slug: lower-case letters and digits with single hyphens between words, at most 40, trimmed. */
    fun slugProblem(slug: String): ModerationProblem? {
        val text = slug.trim()
        return when {
            text.isEmpty() -> ModerationProblem.SLUG_REQUIRED
            text.length > MAX_SLUG -> ModerationProblem.SLUG_TOO_LONG
            !SLUG.matches(text) -> ModerationProblem.SLUG_FORMAT
            else -> null
        }
    }

    /** The slug suggested for a name, like the web app: accents dropped, lower case, hyphens, at most 40. */
    fun suggestSlug(name: String): String =
        Normalizer
            .normalize(name, Normalizer.Form.NFKD)
            .replace(MARKS, "")
            .lowercase()
            .replace(NOT_SLUG, "-")
            .trim('-')
            .take(MAX_SLUG)
            .trimEnd('-')

    private fun isControlOrFormat(codePoint: Int): Boolean =
        Character.getType(codePoint).toByte().let { it == Character.CONTROL || it == Character.FORMAT }

    /** Control (Cc), format (Cf), unassigned, private use and surrogate code points: Unicode category C. */
    private fun isInvisible(codePoint: Int): Boolean =
        when (Character.getType(codePoint).toByte()) {
            Character.CONTROL,
            Character.FORMAT,
            Character.UNASSIGNED,
            Character.PRIVATE_USE,
            Character.SURROGATE,
            -> true
            else -> false
        }
}
