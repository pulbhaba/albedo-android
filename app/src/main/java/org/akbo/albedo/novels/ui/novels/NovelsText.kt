package org.akbo.albedo.novels.ui.novels

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.novels.CompletionStatus
import org.akbo.albedo.novels.data.novels.NovelDto
import org.akbo.albedo.novels.domain.novels.CatalogSort
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.NovelFormat
import org.akbo.albedo.novels.ui.components.formatRelativeTime
import org.akbo.albedo.novels.ui.components.formatShortDate
import java.time.Instant

/** The message for a content error: the app's own text, or the service's when it sent one. */
@Composable
fun ContentError.message(): String =
    when (this) {
        ContentError.NotFound -> stringResource(R.string.error_content_not_found)
        ContentError.Forbidden -> stringResource(R.string.error_content_forbidden)
        ContentError.Unreachable -> stringResource(R.string.error_content_unreachable)
        ContentError.Malformed -> stringResource(R.string.error_unexpected_response)
        is ContentError.Server -> message.ifEmpty { stringResource(R.string.error_content_server) }
    }

@Composable
fun CompletionStatus.label(): String =
    stringResource(
        when (this) {
            CompletionStatus.ONGOING -> R.string.status_ongoing
            CompletionStatus.COMPLETED -> R.string.status_completed
            CompletionStatus.HIATUS -> R.string.status_hiatus
        },
    )

@Composable
fun CatalogSort.label(): String =
    stringResource(
        when (this) {
            CatalogSort.UPDATED -> R.string.sort_updated
            CatalogSort.POPULAR -> R.string.sort_popular
            CatalogSort.NEW -> R.string.sort_new
            CatalogSort.TITLE -> R.string.sort_title
        },
    )

@Composable
fun NovelDto.authorLabel(): String = author ?: stringResource(R.string.unknown_author)

/** "3 days ago" in the app language; null when the time is unknown. */
@Composable
fun relativeTime(instant: Instant?): String? = instant?.let { formatRelativeTime(it) }

/** When the novel last changed for readers, as relative time. */
@Composable
fun NovelDto.updatedLabel(): String? = relativeTime(NovelFormat.lastUpdated(latestChapterPublishedAt, updatedAt))

/** A calendar date such as "Dec 20, 2026" in the app language; null when unknown. */
@Composable
fun shortDate(value: String?): String? = NovelFormat.parseInstant(value)?.let { formatShortDate(it) }
