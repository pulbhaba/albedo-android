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
        // Exactly 20:1 still fits both limits.
        val limit = CoverResize.target(PixelSize(8000, 400))
        assertEquals(PixelSize(4000, 200), limit)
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

    @Test
    fun `images longer than 20 to 1 are not decoded for resizing`() {
        assertFalse(CoverResize.needed(3 * mib, PixelSize(30000, 1000)))
        assertFalse(CoverResize.needed(3 * mib, PixelSize(1000, 20001)))
        assertTrue(CoverResize.needed(3 * mib, PixelSize(8000, 400)))
    }

    @Test
    fun `every image that is resized keeps both edges within 200 to 4000`() {
        val sizes =
            listOf(
                PixelSize(4032, 3024),
                PixelSize(3024, 4032),
                PixelSize(8000, 400),
                PixelSize(400, 8000),
                PixelSize(6000, 400),
                PixelSize(12000, 9000),
                PixelSize(4000, 200),
                PixelSize(250, 5000),
            )
        for (size in sizes) {
            assertTrue(size.toString(), CoverResize.needed(3 * mib, size))
            val target = CoverResize.target(size)
            assertTrue("$size -> $target", target.shortEdge >= CoverRules.MIN_SIDE)
            assertTrue("$size -> $target", target.longEdge <= CoverRules.MAX_SIDE)
        }
    }

    @Test
    fun `EXIF orientations turn the pixels upright`() {
        assertEquals(Upright(0, mirror = false), CoverResize.upright(1))
        assertEquals(Upright(0, mirror = false), CoverResize.upright(0))
        assertEquals(Upright(0, mirror = true), CoverResize.upright(2))
        assertEquals(Upright(180, mirror = false), CoverResize.upright(3))
        assertEquals(Upright(180, mirror = true), CoverResize.upright(4))
        assertEquals(Upright(90, mirror = true), CoverResize.upright(5))
        assertEquals(Upright(90, mirror = false), CoverResize.upright(6))
        assertEquals(Upright(270, mirror = true), CoverResize.upright(7))
        assertEquals(Upright(270, mirror = false), CoverResize.upright(8))
    }

    @Test
    fun `a quarter turn swaps width and height`() {
        assertEquals(PixelSize(3024, 4032), CoverResize.uprightSize(photo, 6))
        assertEquals(PixelSize(3024, 4032), CoverResize.uprightSize(photo, 8))
        assertEquals(photo, CoverResize.uprightSize(photo, 3))
        assertEquals(photo, CoverResize.uprightSize(photo, 1))
    }
}
