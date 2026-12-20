package org.akbo.albedo.novels.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.domain.admin.AdminError
import org.akbo.albedo.novels.domain.admin.AdminRole
import org.akbo.albedo.novels.domain.admin.AdminRules
import org.akbo.albedo.novels.domain.admin.UserChange
import org.akbo.albedo.novels.domain.admin.UserChangeError
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.ui.novels.message
import org.akbo.albedo.novels.ui.theme.Amber1
import org.akbo.albedo.novels.ui.theme.Blue3
import org.akbo.albedo.novels.ui.theme.Green1
import org.akbo.albedo.novels.ui.theme.Red1
import org.akbo.albedo.novels.ui.writer.Badge
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

@Composable
fun AdminRole.label(): String =
    stringResource(
        when (this) {
            AdminRole.READER -> R.string.role_user
            AdminRole.WRITER -> R.string.role_editor
            AdminRole.ADMINISTRATOR -> R.string.role_admin
        },
    )

/** What a role grants, for the role switches. */
@Composable
fun AdminRole.grants(): String =
    stringResource(
        when (this) {
            AdminRole.READER -> R.string.admin_role_reader_grants
            AdminRole.WRITER -> R.string.admin_role_writer_grants
            AdminRole.ADMINISTRATOR -> R.string.admin_role_admin_grants
        },
    )

/** A list or page error in an administrator's terms. */
@Composable
fun ContentError.adminMessage(): String =
    when (this) {
        ContentError.Forbidden -> stringResource(R.string.admin_error_forbidden)
        else -> message()
    }

/**
 * A refused change in the app's language. The expected refusals (`400`, `409`) read as [fallback],
 * which the caller words for the action; the service's own message, which is English, is shown only
 * for unexpected statuses that have no translation.
 */
@Composable
fun AdminError.message(fallback: String): String =
    when (this) {
        AdminError.NotFound -> stringResource(R.string.admin_error_account_gone)
        AdminError.Forbidden -> stringResource(R.string.admin_error_forbidden)
        AdminError.Unreachable -> stringResource(R.string.error_content_unreachable)
        AdminError.Malformed -> stringResource(R.string.error_unexpected_response)
        is AdminError.Refused ->
            if (status == BAD_REQUEST || status == CONFLICT) fallback else message.ifEmpty { fallback }
    }

/** A refused role or enabled change; the last-admin `409` has its own translated sentence. */
@Composable
fun UserChangeError.text(): String =
    when {
        AdminRules.isLastAdmin(error) && change is UserChange.Role -> stringResource(R.string.admin_last_admin_role)
        AdminRules.isLastAdmin(error) -> stringResource(R.string.admin_last_admin_disable)
        else -> error.message(stringResource(R.string.admin_change_failed))
    }

private const val BAD_REQUEST = 400
private const val CONFLICT = 409

/**
 * A date and time such as "Dec 20, 2026, 10:15 AM" in the device language. Auth times have no zone
 * and are shown as sent; times with an offset are shown in the device's zone. Null when unknown.
 */
fun adminDateTime(value: String?): String? {
    val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val formatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    return try {
        formatter.format(OffsetDateTime.parse(text).atZoneSameInstant(ZoneId.systemDefault()))
    } catch (_: DateTimeParseException) {
        try {
            formatter.format(LocalDateTime.parse(text))
        } catch (_: DateTimeParseException) {
            null
        }
    }
}

enum class BadgeTone { NEUTRAL, GOOD, WARNING, BAD }

@Composable
fun ToneBadge(
    text: String,
    tone: BadgeTone,
    modifier: Modifier = Modifier,
) {
    val color =
        when (tone) {
            BadgeTone.NEUTRAL -> Blue3
            BadgeTone.GOOD -> Green1
            BadgeTone.WARNING -> Amber1
            BadgeTone.BAD -> Red1
        }
    Badge(text = text, color = color, modifier = modifier)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BadgeRow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        content()
    }
}

/** A section heading with its description. */
@Composable
fun AdminHeader(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text(
            description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Load more at the end of a paged list, with its error and Try again. */
@Composable
fun LoadMoreFooter(
    loading: Boolean,
    error: String?,
    onLoadMore: () -> Unit,
    testTag: String,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (loading) {
            CircularProgressIndicator()
        } else {
            OutlinedButton(onClick = onLoadMore, modifier = Modifier.testTag(testTag)) {
                Text(stringResource(if (error != null) R.string.action_try_again else R.string.load_more))
            }
        }
    }
}
