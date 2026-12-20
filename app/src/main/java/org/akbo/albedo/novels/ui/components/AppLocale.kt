package org.akbo.albedo.novels.ui.components

import android.icu.text.RelativeDateTimeFormatter
import android.icu.util.ULocale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.domain.LocalFormats
import org.akbo.albedo.novels.domain.LocalFormats.Elapsed
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * The language the app's strings resolved to (`locale_tag` in each `values` folder), so dates and
 * numbers match the text: on a device set to a language the app does not have, both fall back to
 * English instead of mixing.
 */
@Composable
fun appLocale(): Locale {
    val tag = stringResource(R.string.locale_tag)
    return remember(tag) { Locale.forLanguageTag(tag) }
}

/** A count with the app language's grouping, such as "1,234". */
@Composable
fun formatCount(value: Int): String = LocalFormats.count(value, appLocale())

/** A calendar date such as "Dec 20, 2026" in the app language. */
@Composable
fun formatShortDate(instant: Instant): String = LocalFormats.shortDate(instant, ZoneId.systemDefault(), appLocale())

/** A time of day such as "5:00 PM" in the app language. */
@Composable
fun formatTime(millis: Long): String =
    LocalFormats.time(Instant.ofEpochMilli(millis), ZoneId.systemDefault(), appLocale())

/** "3 days ago" in the app language; a date after a week. */
@Composable
fun formatRelativeTime(
    instant: Instant,
    now: Instant = Instant.now(),
): String {
    val locale = appLocale()
    val formatter = remember(locale) { RelativeDateTimeFormatter.getInstance(ULocale.forLocale(locale)) }

    fun ago(
        count: Int,
        unit: RelativeDateTimeFormatter.RelativeUnit,
    ) = formatter.format(count.toDouble(), RelativeDateTimeFormatter.Direction.LAST, unit)

    return when (val elapsed = LocalFormats.elapsed(instant, now)) {
        Elapsed.Now ->
            formatter.format(RelativeDateTimeFormatter.Direction.PLAIN, RelativeDateTimeFormatter.AbsoluteUnit.NOW)
        is Elapsed.Minutes -> ago(elapsed.count, RelativeDateTimeFormatter.RelativeUnit.MINUTES)
        is Elapsed.Hours -> ago(elapsed.count, RelativeDateTimeFormatter.RelativeUnit.HOURS)
        is Elapsed.Days -> ago(elapsed.count, RelativeDateTimeFormatter.RelativeUnit.DAYS)
        Elapsed.Older -> LocalFormats.shortDate(instant, ZoneId.systemDefault(), locale)
    }
}
