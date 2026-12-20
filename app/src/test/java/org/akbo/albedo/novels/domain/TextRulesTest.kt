package org.akbo.albedo.novels.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextRulesTest {
    private fun accepted(text: String) = assertFalse(text, TextRules.hasDisallowedCharacter(text))

    private fun refused(text: String) = assertTrue(text, TextRules.hasDisallowedCharacter(text))

    @Test
    fun `accepts joiners inside Indic words and emoji sequences`() {
        // Sinhala rakaransaya: al-lakuna + ZWJ + ra.
        accepted("ශ්\u200Dරී")
        accepted("ශ්\u200Dරී ලංකාව")
        // ZWNJ between two Sinhala letters.
        accepted("අ\u200Cවන")
        // Malayalam chillu at the end of a word: virama + ZWJ, then a space.
        accepted("അവന\u0D4D\u200D പോയി")
        // Kannada half form at the end of the text.
        accepted("ಕ\u0CCD\u200D")
        // Devanagari virama + ZWNJ + ZWJ.
        accepted("क\u094D\u200C\u200Dष")
        // Emoji sequences, with VS16 before the joiner.
        accepted("👩\u200D💻")
        accepted("❤\uFE0F\u200D🔥")
        accepted("🏳\uFE0F\u200D🌈")
    }

    @Test
    fun `refuses joiners at the edges, doubled or next to whitespace`() {
        refused("\u200Dpen")
        refused("\u200Cpen")
        refused("pen\u200D")
        refused("pen\u200C")
        refused("a\u200D\u200Db")
        refused("a\u200C\u200Cb")
        refused("a \u200Db")
        refused("a\u200D b")
        refused("a\u200C b")
        refused("a\t\u200Db")
        refused("a\n\u200Db")
        refused("\u200D")
        // A ZWNJ + ZWJ pair needs a virama first.
        refused("a\u200C\u200D")
        // A ZWNJ after a ZWJ is not the virama pair.
        refused("क\u094D\u200D\u200C")
        // A virama at the start does not license a following joiner when the joiner is first.
        refused("\u200D\u0DCA")
    }

    @Test
    fun `blank fillers and stray variation selectors are not visible neighbours`() {
        for (filler in listOf("\u034F", "\u115F", "\u1160", "\u2800", "\u3164", "\uFFA0")) {
            refused("a\u200D$filler")
            refused("$filler\u200Da")
        }
        // A selector counts only right after a visible non-selector.
        refused("\uFE0F\u200Da")
        refused("a\uFE0F\uFE0F\u200Db")
        refused(" \uFE0F\u200Da")
        accepted("a\uFE0F\u200Db")
        accepted("a\u180B\u200Db")
        accepted("a\uDB40\uDD00\u200Db")
        refused("a\u200D\uFE0F")
    }

    @Test
    fun `refuses other hidden characters`() {
        val hiddenCharacters =
            listOf("\u202E", "\u200B", "\uE000", "\u2060", "\u200E", "\u200F", "\u061C", "\u00AD", "\uFEFF")
        for (hidden in hiddenCharacters) {
            refused("pen${hidden}name")
        }
        refused("pen\uDB40\uDC41name") // tag character
        refused("pen\nname")
        refused("pen\u0000name")
        refused("pen\u2028name")
        refused("pen\u2029name")
        refused("\uD800")
        accepted("Plain name")
        accepted("සිංහල නම")
    }

    @Test
    fun `unassigned code points are accepted and count as visible`() {
        // The device's Unicode data may be older than the services'; the services judge new characters.
        accepted("pen\u0378name")
        accepted("a\u200D\u0378")
        accepted("\u0378\u200Cb")
        // A newer emoji ZWJ sequence: woman + ZWJ + red hair.
        accepted("👩\u200D🦰")
    }

    @Test
    fun `allowed characters are accepted but do not make joiners visible`() {
        assertFalse(TextRules.hasDisallowedCharacter("a\r\nb\tc", TextRules.LINE_BREAKS_AND_TABS))
        assertTrue(TextRules.hasDisallowedCharacter("a\r\nb\tc"))
        assertTrue(TextRules.hasDisallowedCharacter("a\n\u200Db", TextRules.LINE_BREAKS_AND_TABS))
        assertTrue(TextRules.hasDisallowedCharacter("a\u202Eb", TextRules.LINE_BREAKS_AND_TABS))
    }

    @Test
    fun `hidden-character check refuses every joiner`() {
        assertTrue(TextRules.hasHiddenCharacter("ශ්\u200Dරී"))
        assertTrue(TextRules.hasHiddenCharacter("a\u200Cb"))
        assertFalse(TextRules.hasHiddenCharacter("reader@example.org"))
    }

    @Test
    fun `the virama list is the 65 combining class 9 code points of Unicode 15`() {
        assertEquals(65, TextRules.VIRAMAS.size)
        for (virama in listOf(0x094D, 0x0D4D, 0x0DCA, 0x0CCD, 0x11F42)) {
            assertTrue(Integer.toHexString(virama), virama in TextRules.VIRAMAS)
        }
    }
}
