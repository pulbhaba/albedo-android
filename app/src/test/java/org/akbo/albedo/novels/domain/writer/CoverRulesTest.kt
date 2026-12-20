package org.akbo.albedo.novels.domain.writer

import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.domain.novels.ContentError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverRulesTest {
    @Test
    fun `only JPEG, PNG and WebP up to 2 MiB are uploaded`() {
        assertNull(CoverRules.checkFile("image/jpeg", 1))
        assertNull(CoverRules.checkFile("image/PNG; charset=binary", CoverRules.MAX_BYTES))
        assertNull(CoverRules.checkFile("image/webp", 10))
        assertEquals("image/jpeg", CoverRules.mediaType("image/jpg"))
        assertEquals(CoverProblem.WrongType, CoverRules.checkFile("image/gif", 10))
        assertEquals(CoverProblem.WrongType, CoverRules.checkFile(null, 10))
        assertEquals(CoverProblem.Empty, CoverRules.checkFile("image/png", 0))
        assertEquals(CoverProblem.TooLarge(2_097_153), CoverRules.checkFile("image/png", CoverRules.MAX_BYTES + 1))
    }

    @Test
    fun `each side must be 200 to 4000 pixels`() {
        assertNull(CoverRules.checkDimensions(200, 4000))
        assertEquals(CoverProblem.TooSmall(199, 300), CoverRules.checkDimensions(199, 300))
        assertEquals(CoverProblem.TooBig(4001, 300), CoverRules.checkDimensions(4001, 300))
        assertEquals(CoverProblem.Unreadable, CoverRules.checkDimensions(0, 0))
        assertTrue(CoverRules.isPortrait(800, 1200))
        assertFalse(CoverRules.isPortrait(1200, 800))
    }

    @Test
    fun `sizes round up so a file over the limit never reads as 2 MB`() {
        assertEquals("2 MB", CoverRules.formatSize(CoverRules.MAX_BYTES))
        assertEquals("2.1 MB", CoverRules.formatSize(CoverRules.MAX_BYTES + 1))
        assertEquals("820 KB", CoverRules.formatSize(820L * 1024))
        assertEquals("1 KB", CoverRules.formatSize(1))
    }

    @Test
    fun `refusals map to their messages`() {
        assertEquals(CoverProblem.Refused(413, ""), CoverRules.problemOf(ApiFailure.Http(413, "too large", "body")))
        assertEquals(CoverProblem.WrongType, CoverRules.problemOf(ApiFailure.Http(415, "nope", "Content-Type")))
        assertEquals(
            CoverProblem.Refused(400, "Image is 100x100."),
            CoverRules.problemOf(ApiFailure.Http(400, "Image is 100x100.", "body")),
        )
        assertEquals(CoverProblem.Failed(ContentError.Unreachable), CoverRules.problemOf(ApiFailure.Network))
    }

    @Test
    fun `words count like the service`() {
        assertEquals(0, Words.count(""))
        assertEquals(3, Words.count("  one two\nthree "))
        assertEquals(3, Words.count("මගේ පළමු නවකතාව"))
        // Each CJK character is a word, including supplementary-plane Han.
        assertEquals(4, Words.count("漢字 and\uD840\uDC00"))
    }
}
