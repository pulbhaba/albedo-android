package org.akbo.albedo.novels.domain

/**
 * The hidden-character rule the auth and novels services and the web app share (albedo-novels
 * `domain/text.py`, albedo-fe `src/domain/account.ts`).
 *
 * Control and format characters can hide or reorder text (bidi overrides and isolates, zero-width
 * spaces, the byte-order mark), so validated fields refuse them. The zero-width joiner (U+200D) and
 * non-joiner (U+200C) are format characters too, but many scripts need them inside ordinary words:
 * Sinhala writes "ශ්‍රී" with a joiner after the al-lakuna, Malayalam writes old-style chillu letters
 * as a virama and a joiner at the end of a word, and emoji sequences use the joiner as well.
 *
 * A joiner is accepted when it is not the first character and either the character before it is a
 * virama (or it is a ZWJ after a virama + ZWNJ pair), whatever follows; or it sits between two
 * visible characters. Every other joiner is refused.
 */
object TextRules {
    const val ZERO_WIDTH_NON_JOINER = 0x200C
    const val ZERO_WIDTH_JOINER = 0x200D

    /** Line breaks and tabs, which a multi-line takedown reason may contain. */
    const val LINE_BREAKS_AND_TABS = "\r\n\t"

    /**
     * Viramas: the 65 code points with canonical combining class 9 in Unicode 15. Listed explicitly
     * because neither the JVM nor Android exposes combining classes, and so the rule does not change
     * with the platform's Unicode version.
     */
    val VIRAMAS: Set<Int> =
        setOf(
            0x094D, 0x09CD, 0x0A4D, 0x0ACD, 0x0B4D, 0x0BCD, 0x0C4D, 0x0CCD, 0x0D3B,
            0x0D3C, 0x0D4D, 0x0DCA, 0x0E3A, 0x0EBA, 0x0F84, 0x1039, 0x103A, 0x1714,
            0x1715, 0x1734, 0x17D2, 0x1A60, 0x1B44, 0x1BAA, 0x1BAB, 0x1BF2, 0x1BF3,
            0x2D7F, 0xA806, 0xA82C, 0xA8C4, 0xA953, 0xA9C0, 0xAAF6, 0xABED, 0x10A3F,
            0x11046, 0x11070, 0x1107F, 0x110B9, 0x11133, 0x11134, 0x111C0, 0x11235,
            0x112EA, 0x1134D, 0x11442, 0x114C2, 0x115BF, 0x1163F, 0x116B6, 0x1172B,
            0x11839, 0x1193D, 0x1193E, 0x119E0, 0x11A34, 0x11A47, 0x11A99, 0x11C3F,
            0x11D44, 0x11D45, 0x11D97, 0x11F41, 0x11F42,
        )

    /**
     * Letters and marks that render as blank, so they never count as a visible neighbour of a
     * joiner: the combining grapheme joiner, Hangul fillers and the Braille blank.
     */
    val INVISIBLE_FILLERS: Set<Int> = setOf(0x034F, 0x115F, 0x1160, 0x2800, 0x3164, 0xFFA0)

    /**
     * True when the text has a character that can hide or reorder text: control (Cc), format (Cf),
     * surrogate (Cs), private-use (Co) or unassigned (Cn) code points, or line and paragraph
     * separators; joiners included. For values that never need a joiner, such as email addresses.
     */
    fun hasHiddenCharacter(text: String): Boolean = text.codePoints().anyMatch { isHidden(it) }

    /**
     * True when the text has a hidden character the services refuse: like [hasHiddenCharacter],
     * except that joiners meeting the joiner rule are accepted, and so is every character in
     * [allowed] (line breaks and tabs in a takedown reason).
     */
    fun hasDisallowedCharacter(
        text: String,
        allowed: String = "",
    ): Boolean {
        val points = text.codePoints().toArray()
        return points.indices.any { index ->
            val point = points[index]
            isHidden(point) && allowed.codePoints().noneMatch { it == point } && !isAllowedJoiner(points, index)
        }
    }

    /** True when `points[index]` is a ZWJ or ZWNJ that the shared joiner rule accepts. */
    fun isAllowedJoiner(
        points: IntArray,
        index: Int,
    ): Boolean {
        val point = points[index]
        if ((point != ZERO_WIDTH_JOINER && point != ZERO_WIDTH_NON_JOINER) || index == 0) return false
        val previous = points[index - 1]
        if (previous in VIRAMAS) return true
        val viramaPair = point == ZERO_WIDTH_JOINER && previous == ZERO_WIDTH_NON_JOINER && index >= 2
        if (viramaPair && points[index - 2] in VIRAMAS) return true
        return isVisibleAt(points, index - 1) && isVisibleAt(points, index + 1)
    }

    /**
     * True when `points[index]` draws something: a letter, mark, number, punctuation or symbol that
     * is not whitespace or a blank filler. A variation selector counts only directly after a
     * visible non-selector, so an emoji with VS16 can still be joined.
     */
    fun isVisibleAt(
        points: IntArray,
        index: Int,
    ): Boolean {
        if (index !in points.indices) return false
        val point = points[index]
        if (isVariationSelector(point)) {
            return index > 0 && !isVariationSelector(points[index - 1]) && isVisibleAt(points, index - 1)
        }
        return !Character.isWhitespace(point) && !isOtherOrSeparator(point) && point !in INVISIBLE_FILLERS
    }

    /** VS1–VS16, VS17–VS256 and the Mongolian free variation selectors. */
    fun isVariationSelector(point: Int): Boolean =
        point in 0xFE00..0xFE0F || point in 0xE0100..0xE01EF || point in 0x180B..0x180D || point == 0x180F

    /** Cc, Cf, Cs, Co, Cn, Zl and Zp: the categories validated text refuses. */
    private fun isHidden(point: Int): Boolean =
        when (Character.getType(point).toByte()) {
            Character.CONTROL,
            Character.FORMAT,
            Character.SURROGATE,
            Character.PRIVATE_USE,
            Character.UNASSIGNED,
            Character.LINE_SEPARATOR,
            Character.PARAGRAPH_SEPARATOR,
            -> true
            else -> false
        }

    /** Any C (other) or Z (separator) category. */
    private fun isOtherOrSeparator(point: Int): Boolean =
        isHidden(point) || Character.getType(point).toByte() == Character.SPACE_SEPARATOR
}
