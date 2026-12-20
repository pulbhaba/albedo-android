package org.akbo.albedo.novels.domain.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModerationRulesTest {
    @Test
    fun `a takedown reason is trimmed and 1 to 500 characters`() {
        assertEquals(ModerationProblem.REASON_REQUIRED, ModerationRules.reasonProblem(""))
        assertEquals(ModerationProblem.REASON_REQUIRED, ModerationRules.reasonProblem(" \n\t "))
        assertNull(ModerationRules.reasonProblem("x"))
        assertNull(ModerationRules.reasonProblem("  " + "a".repeat(500) + "  "))
        assertEquals(ModerationProblem.REASON_TOO_LONG, ModerationRules.reasonProblem("a".repeat(501)))
        // Code points, not UTF-16 units.
        assertNull(ModerationRules.reasonProblem("\uD83D\uDE00".repeat(500)))
        assertNull(ModerationRules.reasonProblem("සිංහල හේතුව"))
        // The shared joiner rule accepts the zero-width joiner of "ශ්‍රී".
        assertNull(ModerationRules.reasonProblem("ශ්\u200Dරී"))
        assertNull(ModerationRules.reasonProblem("ශ්\u200Dරී ලංකාව\nඅ\u200Cවන"))
    }

    @Test
    fun `a takedown reason allows line breaks and tabs but no other control characters`() {
        assertNull(ModerationRules.reasonProblem("Copied text.\r\nSee\tthe report."))
        assertEquals(ModerationProblem.REASON_INVISIBLE, ModerationRules.reasonProblem("bad\u0000reason"))
        assertEquals(ModerationProblem.REASON_INVISIBLE, ModerationRules.reasonProblem("bad\u202Ereason"))
        assertEquals(ModerationProblem.REASON_INVISIBLE, ModerationRules.reasonProblem("bad\u200Breason"))
        assertEquals(ModerationProblem.REASON_INVISIBLE, ModerationRules.reasonProblem("bad\uE000reason"))
        // Joiners next to a line break, tab or space, or doubled, are refused.
        assertEquals(ModerationProblem.REASON_INVISIBLE, ModerationRules.reasonProblem("bad\n\u200Dreason"))
        assertEquals(ModerationProblem.REASON_INVISIBLE, ModerationRules.reasonProblem("bad\u200D\treason"))
        assertEquals(ModerationProblem.REASON_INVISIBLE, ModerationRules.reasonProblem("bad \u200Creason"))
        assertEquals(ModerationProblem.REASON_INVISIBLE, ModerationRules.reasonProblem("bad\u200D\u200Dreason"))
    }

    @Test
    fun `genre slugs are lower-case words with single hyphens`() {
        for (slug in listOf("fantasy", "slice-of-life", "sci-fi-2", "a".repeat(40), " padded ")) {
            assertNull(slug, ModerationRules.slugProblem(slug))
        }
        assertEquals(ModerationProblem.SLUG_REQUIRED, ModerationRules.slugProblem("  "))
        assertEquals(ModerationProblem.SLUG_TOO_LONG, ModerationRules.slugProblem("a".repeat(41)))
        for (slug in listOf("Fantasy", "slice_of_life", "double--hyphen", "-start", "end-", "with space", "ශ")) {
            assertEquals(slug, ModerationProblem.SLUG_FORMAT, ModerationRules.slugProblem(slug))
        }
    }

    @Test
    fun `genre names collapse whitespace and are 1 to 60 characters`() {
        assertEquals("Slice of Life", ModerationRules.genreName("  Slice \n of   Life "))
        // No-break and other Unicode spaces collapse too, as the service's str.split() does.
        assertEquals("Slice of Life", ModerationRules.genreName("Slice\u00A0of\u2003Life\u3000"))
        assertNull(ModerationRules.nameProblem("Slice of Life"))
        assertEquals(ModerationProblem.NAME_REQUIRED, ModerationRules.nameProblem("   "))
        assertNull(ModerationRules.nameProblem("a".repeat(60)))
        assertEquals(ModerationProblem.NAME_TOO_LONG, ModerationRules.nameProblem("a".repeat(61)))
        assertEquals(ModerationProblem.NAME_INVISIBLE, ModerationRules.nameProblem("Zero\u200Bwidth"))
    }

    @Test
    fun `genre names follow the shared joiner rule`() {
        assertNull(ModerationRules.nameProblem("ශ්\u200Dරී"))
        assertNull(ModerationRules.nameProblem("അവന\u0D4D\u200D പോയി"))
        assertNull(ModerationRules.nameProblem("ಕ\u0CCD\u200D"))
        assertNull(ModerationRules.nameProblem("क\u094D\u200C\u200Dष"))
        assertNull(ModerationRules.nameProblem("❤\uFE0F\u200D🔥"))
        val refused = listOf("\u200DFantasy", "Fantasy\u200C", "Fan\u200D\u200Dtasy", "Fan \u200Dtasy", "Fan\u202Etasy")
        for (name in refused) {
            assertEquals(name, ModerationProblem.NAME_INVISIBLE, ModerationRules.nameProblem(name))
        }
    }

    @Test
    fun `the suggested slug follows the name like the web app`() {
        assertEquals("slice-of-life", ModerationRules.suggestSlug("Slice of Life"))
        assertEquals("cafe-romance", ModerationRules.suggestSlug("  Café  Romance! "))
        assertEquals("sci-fi-2", ModerationRules.suggestSlug("Sci-Fi 2"))
        assertEquals("", ModerationRules.suggestSlug("ශ්‍රී"))
        val long = ModerationRules.suggestSlug("word ".repeat(20))
        assertEquals(null, ModerationRules.slugProblem(long))
    }
}
