package org.akbo.albedo.novels.domain.writer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverResizeTest {
    private val photo = PixelSize(4032, 3024)
    private val mib = 1024L * 1024

    @Test
    fun `a typical phone photo needs resizing, a cover within the limits does not`() {
        assertTrue(CoverResize.needed(3 * mib, photo))
        assertTrue(CoverResize.needed(mib, PixelSize(4500, 3000)))
        assertTrue(CoverResize.needed(3 * mib, PixelSize(1200, 1800)))
        assertFalse(CoverResize.needed(mib, PixelSize(1200, 1800)))
        assertFalse(CoverResize.needed(2 * mib, PixelSize(4000, 4000)))
    }

    @Test
    fun `images too small or unreadable are not resized`() {
        assertFalse(CoverResize.needed(3 * mib, PixelSize(5000, 150)))
        assertFalse(CoverResize.needed(3 * mib, PixelSize(0, 0)))
    }

    @Test
    fun `the target keeps the aspect ratio with a long edge of 1600`() {
        assertEquals(PixelSize(1600, 1200), CoverResize.target(photo))
        assertEquals(PixelSize(1200, 1600), CoverResize.target(PixelSize(3024, 4032)))
        assertEquals(PixelSize(1067, 1600), CoverResize.target(PixelSize(2000, 3000)))
    }

    @Test
    fun `the target never upscales`() {
        assertEquals(PixelSize(1000, 1500), CoverResize.target(PixelSize(1000, 1500)))
    }

    @Test
    fun `a very long image keeps its short edge at the minimum`() {
        val target = CoverResize.target(PixelSize(6000, 400))
        assertEquals(200, target.height)
        assertEquals(3000, target.width)
        val extreme = CoverResize.target(PixelSize(30000, 1000))
        assertTrue(extreme.longEdge <= CoverRules.MAX_SIDE)
    }

    @Test
    fun `the sample size is the largest power of two that still covers the target`() {
        assertEquals(2, CoverResize.sampleSize(photo, PixelSize(1600, 1200)))
        assertEquals(1, CoverResize.sampleSize(PixelSize(2000, 3000), PixelSize(1067, 1600)))
        assertEquals(4, CoverResize.sampleSize(PixelSize(8000, 6000), PixelSize(1600, 1200)))
        assertEquals(1, CoverResize.sampleSize(PixelSize(1000, 1500), PixelSize(1000, 1500)))
    }

    @Test
    fun `quality steps down until the image is under the limit`() {
        val tried = mutableListOf<Int>()
        val result =
            CoverResize.encodeUnderLimit { quality ->
                tried += quality
                ByteArray(if (quality > 75) 3 * mib.toInt() else 1000) { quality.toByte() }
            }
        assertEquals(listOf(90, 85, 80, 75), tried)
        assertArrayEquals(ByteArray(1000) { 75.toByte() }, result)
    }

    @Test
    fun `an image that never fits gives nothing`() {
        assertNull(CoverResize.encodeUnderLimit { ByteArray(3 * mib.toInt()) })
        assertNull(CoverResize.encodeUnderLimit { ByteArray(0) })
    }
}
