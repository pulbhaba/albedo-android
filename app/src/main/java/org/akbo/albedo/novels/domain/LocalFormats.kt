package org.akbo.albedo.novels.domain

import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Dates, times and counts in the language the app's strings resolved to (passed as [Locale]), not
 * the JVM default: on a device set to a language the app does not have, the text falls back to
 * English and so do the dates and numbers.
 */
object LocalFormats {
    /** A count with the language's grouping, such as "1,234". */
    fun count(
        value: Int,
        locale: Locale,
    ): String = NumberFormat.getIntegerInstance(locale).format(value)

    /** A calendar date such as "Dec 20, 2026". */
    fun shortDate(
        instant: Instant,
        zone: ZoneId,
        locale: Locale,
    ): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(instant.atZone(zone))

    /** A long calendar date such as "March 1, 2026". */
    fun longDate(
        date: LocalDate,
        locale: Locale,
    ): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale).format(date)

    /** A time of day such as "5:00 PM". */
    fun time(
        instant: Instant,
        zone: ZoneId,
        locale: Locale,
    ): String = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(instant.atZone(zone))

    /**
     * A date and time such as "Dec 20, 2026, 10:15 AM", shown in [zone]. Times with an offset or `Z`
     * keep their instant; times without a zone (the auth service sends UTC without one) are read as
     * UTC. Null when blank or unreadable.
     */
    fun dateTime(
        value: String?,
        zone: ZoneId,
        locale: Locale,
    ): String? {
        val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val formatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)
        return try {
            formatter.format(OffsetDateTime.parse(text).atZoneSameInstant(zone))
        } catch (_: DateTimeParseException) {
            try {
                formatter.format(LocalDateTime.parse(text).atOffset(ZoneOffset.UTC).atZoneSameInstant(zone))
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    /** How long ago something happened, in the largest whole unit, for relative-time text. */
    sealed interface Elapsed {
        /** Under a minute, or in the future (clock skew). */
        data object Now : Elapsed

        data class Minutes(
            val count: Int,
        ) : Elapsed

        data class Hours(
            val count: Int,
        ) : Elapsed

        data class Days(
            val count: Int,
        ) : Elapsed

        /** A week or more: shown as a date instead. */
        data object Older : Elapsed
    }

    private const val MINUTES_PER_HOUR = 60L
    private const val HOURS_PER_DAY = 24L
    private const val DAYS_PER_WEEK = 7L

    fun elapsed(
        instant: Instant,
        now: Instant,
    ): Elapsed {
        val minutes = Duration.between(instant, now).toMinutes()
        return when {
            minutes < 1 -> Elapsed.Now
            minutes < MINUTES_PER_HOUR -> Elapsed.Minutes(minutes.toInt())
            minutes < MINUTES_PER_HOUR * HOURS_PER_DAY -> Elapsed.Hours((minutes / MINUTES_PER_HOUR).toInt())
            minutes < MINUTES_PER_HOUR * HOURS_PER_DAY * DAYS_PER_WEEK ->
                Elapsed.Days((minutes / (MINUTES_PER_HOUR * HOURS_PER_DAY)).toInt())
            else -> Elapsed.Older
        }
    }
}
