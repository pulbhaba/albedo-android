package org.akbo.albedo.novels.domain.novels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoversTest {
    private val base = "http://10.0.2.2:8000"

    @Test
    fun `an uploaded cover is loaded from the novels base URL and wins over coverUrl`() {
        val art = Covers.art("n1", "T", "/covers/n1/abc123.webp", "https://img.example.org/c.jpg", "$base/")

        assertEquals("$base/covers/n1/abc123.webp", art.imageUrl)
    }

    @Test
    fun `an external https coverUrl is used when there is no upload`() {
        assertEquals(
            "https://img.example.org/c.jpg",
            Covers.art("n1", "T", null, " https://img.example.org/c.jpg ", base).imageUrl,
        )
        assertEquals("https://img.example.org/c.jpg", Covers.safeCoverUrl("HTTPS://img.example.org/c.jpg"))
    }

    @Test
    fun `http, unsafe or unknown sources fall back to the generated cover`() {
        assertNull(Covers.uploadedCoverUrl("/manuscripts/n1/cover", base))
        assertNull(Covers.uploadedCoverUrl("https://evil.example/covers/n1/a.png", base))
        assertNull(Covers.uploadedCoverUrl("/covers/n1/../a.png", base))
        assertNull(
            "cleartext is blocked, so it is never requested",
            Covers.safeCoverUrl("http://img.example.org/c.jpg"),
        )
        assertNull(Covers.safeCoverUrl("javascript:alert(1)"))
        assertNull(Covers.safeCoverUrl("file:///sdcard/a.png"))
        assertNull(Covers.safeCoverUrl("/relative.png"))
        assertNull(Covers.safeCoverUrl(""))
        assertNull(Covers.art("n1", "T", null, null, base).imageUrl)
    }

    @Test
    fun `generated covers match the web app's initials and hue`() {
        assertEquals(GeneratedCover("TL", 344), Covers.generated("n1", "The Lantern Road"))
        assertEquals(GeneratedCover("QT", 299), Covers.generated("42", "  \u201cQuoted\u201d title"))
        assertEquals(GeneratedCover("සක", 79), Covers.generated("x", "සිත්තරා කතා"))
        assertEquals(GeneratedCover("?", 77), Covers.generated("y", "..."))
        assertEquals("A", Covers.generated("z", "a").initials)
        assertEquals("\uD835\uDD38B", Covers.generated("z", "\uD835\uDD38lpha beta").initials)
    }

    @Test
    fun `the second gradient hue is 40 degrees on`() {
        assertEquals(24, GeneratedCover("A", 344).secondHue)
    }
}
