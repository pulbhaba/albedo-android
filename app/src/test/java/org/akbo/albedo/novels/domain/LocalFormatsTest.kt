package org.akbo.albedo.novels.domain

import org.akbo.albedo.novels.domain.LocalFormats.Elapsed
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

class LocalFormatsTest {
    private val english = Locale.forLanguageTag("en")
    private val sinhala = Locale.forLanguageTag("si")
    private val utc = ZoneOffset.UTC
    private val instant = Instant.parse("2026-12-20T17:05:00Z")
    private val previous = Locale.getDefault()

    // A device language the app has no strings for: formats must follow the app's language instead.
    @Before
    fun useFrenchDevice() = Locale.setDefault(Locale.FRENCH)

    @After
    fun restore() = Locale.setDefault(previous)

    @Test
    fun `dates use the given language, not the device default`() {
        val englishDate = LocalFormats.shortDate(instant, utc, english)
        assertTrue(englishDate, englishDate.contains("Dec") && englishDate.contains("2026"))
        val sinhalaDate = LocalFormats.shortDate(instant, utc, sinhala)
        assertTrue(sinhalaDate, sinhalaDate.any { it in '\u0D80'..'\u0DFF' })
        assertTrue(!englishDate.contains("déc") && !sinhalaDate.contains("déc"))

        assertEquals("December 20, 2026", LocalFormats.longDate(LocalDate.of(2026, 12, 20), english))
        assertTrue(LocalFormats.time(instant, utc, english).let { it.contains("5:05") && it.contains("PM") })
    }

    @Test
    fun `date and time shows zoned and zone-less service times in the given zone`() {
        val sydney = ZoneId.of("Australia/Sydney")

        val zoned = LocalFormats.dateTime("2026-12-20T17:05:00+05:30", utc, english)
        assertTrue(zoned!!, zoned.contains("11:35"))
        val zonedInSydney = LocalFormats.dateTime("2026-12-20T17:05:00+05:30", sydney, english)
        assertTrue(
            zonedInSydney!!,
            zonedInSydney.contains("Dec 20") && zonedInSydney.contains("10:35") && zonedInSydney.contains("PM"),
        )

        // The auth service sends UTC without a zone: it is converted, not shown as sent.
        val plain = LocalFormats.dateTime("2026-12-20T17:05:00", utc, english)
        assertTrue(plain!!, plain.contains("5:05"))
        val plainInSydney = LocalFormats.dateTime("2026-12-21T05:00:00", sydney, english)
        assertTrue(
            plainInSydney!!,
            plainInSydney.contains("Dec 21") && plainInSydney.contains("4:00") && plainInSydney.contains("PM"),
        )

        val fractional = LocalFormats.dateTime("2026-12-21T05:00:00.123456", sydney, english)
        assertEquals(plainInSydney, fractional)
        val utcZ = LocalFormats.dateTime("2026-12-21T05:00:00Z", sydney, english)
        assertEquals(plainInSydney, utcZ)

        assertNull(LocalFormats.dateTime(null, utc, english))
        assertNull(LocalFormats.dateTime("  ", utc, english))
        assertNull(LocalFormats.dateTime("yesterday", utc, english))
    }

    @Test
    fun `counts are grouped in the given language`() {
        assertEquals("1,234", LocalFormats.count(1234, english))
        assertEquals("1,234", LocalFormats.count(1234, sinhala))
        assertEquals("7", LocalFormats.count(7, sinhala))
    }

    @Test
    fun `elapsed time picks the largest whole unit and dates after a week`() {
        fun ago(seconds: Long) = LocalFormats.elapsed(instant.minusSeconds(seconds), instant)
        assertEquals(Elapsed.Now, ago(30))
        assertEquals(Elapsed.Now, ago(-600))
        assertEquals(Elapsed.Minutes(1), ago(60))
        assertEquals(Elapsed.Minutes(59), ago(59 * 60 + 59))
        assertEquals(Elapsed.Hours(1), ago(3600))
        assertEquals(Elapsed.Hours(23), ago(24 * 3600 - 1))
        assertEquals(Elapsed.Days(1), ago(24 * 3600))
        assertEquals(Elapsed.Days(6), ago(7 * 24 * 3600 - 1))
        assertEquals(Elapsed.Older, ago(7 * 24 * 3600))
    }
}
