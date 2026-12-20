package org.akbo.albedo.novels.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.account.RoleRequestStatus
import org.akbo.albedo.novels.data.admin.WriterRequestDto
import org.akbo.albedo.novels.domain.admin.AdminError
import org.akbo.albedo.novels.domain.admin.AdminRules
import org.akbo.albedo.novels.domain.admin.RequestFilter
import org.akbo.albedo.novels.domain.admin.RequestMessage
import org.akbo.albedo.novels.domain.admin.Resolution
import org.akbo.albedo.novels.domain.admin.WriterRequestsState
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.akbo.albedo.novels.ui.components.EmptyState
import org.akbo.albedo.novels.ui.components.ErrorState
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone

object WriterRequestsTags {
    const val LIST = "writer-requests-list"
    const val REQUEST = "writer-requests-request"
    const val APPROVE = "writer-requests-approve"
    const val REJECT = "writer-requests-reject"
    const val REASON = "writer-requests-reason"
    const val SUBMIT = "writer-requests-submit"
    const val MESSAGE = "writer-requests-message"
    const val REFRESH_FAILED = "writer-requests-refresh-failed"
}

/**
 * Writer requests by status (Pending first). Pending requests can be approved or rejected with an
 * optional reason the requester sees; the request's buttons are disabled while its answer is on the
 * way, and it leaves the Pending list only once the service confirms.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WriterRequestsSection(
    state: WriterRequestsState,
    pendingCount: Int?,
    onFilter: (RequestFilter) -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    onReason: (String) -> Unit,
    onSubmit: () -> Unit,
    onCancel: () -> Unit,
    onDismissMessage: () -> Unit,
    onDismissRefreshError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag(WriterRequestsTags.LIST),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                AdminHeader(
                    title = stringResource(R.string.admin_requests_title),
                    description = stringResource(R.string.admin_requests_intro),
                )
            }
            item(key = "filters") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RequestFilter.entries.forEach { filter ->
                        val label = filter.label()
                        val count = pendingCount.takeIf { filter == RequestFilter.PENDING }
                        val text =
                            if (count != null) stringResource(R.string.filter_with_count, label, count) else label
                        FilterChip(
                            selected = state.filter == filter,
                            onClick = { onFilter(filter) },
                            label = { Text(text) },
                        )
                    }
                }
            }
            state.message?.let { message ->
                item(key = "message") {
                    val failed = message is RequestMessage.Failed
                    Notice(
                        text = requestMessageText(message),
                        tone = if (failed) NoticeTone.ERROR else NoticeTone.SUCCESS,
                        modifier =
                            Modifier
                                .testTag(WriterRequestsTags.MESSAGE)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                    ) {
                        TextButton(onClick = onDismissMessage) { Text(stringResource(R.string.action_close)) }
                    }
                }
            }
            state.refreshError?.let { error ->
                item(key = "refresh-failed") {
                    Notice(
                        title = stringResource(R.string.admin_requests_refresh_failed),
                        text = error.adminMessage(),
                        tone = NoticeTone.WARNING,
                        modifier = Modifier.testTag(WriterRequestsTags.REFRESH_FAILED),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = onRefresh) { Text(stringResource(R.string.action_try_again)) }
                            TextButton(onClick = onDismissRefreshError) { Text(stringResource(R.string.action_close)) }
                        }
                    }
                }
            }
            when (state.status) {
                ListStatus.LOADING ->
                    item(key = "loading") { LoadingState(stringResource(R.string.admin_requests_loading)) }
                ListStatus.ERROR ->
                    item(key = "error") {
                        ErrorState(
                            title = stringResource(R.string.admin_requests_error),
                            message = state.error?.adminMessage().orEmpty(),
                            onRetry = onRetry,
                        )
                    }
                ListStatus.EMPTY ->
                    item(key = "empty") {
                        val (title, body) =
                            when (state.filter) {
                                RequestFilter.PENDING ->
                                    R.string.admin_requests_none_pending to R.string.admin_requests_none_pending_body
                                RequestFilter.APPROVED ->
                                    R.string.admin_requests_none_approved to R.string.admin_requests_none_resolved_body
                                RequestFilter.REJECTED ->
                                    R.string.admin_requests_none_rejected to R.string.admin_requests_none_resolved_body
                            }
                        EmptyState(title = stringResource(title), body = stringResource(body))
                    }
                ListStatus.READY ->
                    items(state.items, key = { it.id }) { request ->
                        RequestCard(
                            request = request,
                            busy = request.id in state.busy,
                            onApprove = { onApprove(request.id) },
                            onReject = { onReject(request.id) },
                        )
                    }
            }
        }
    }
    state.resolving?.let { ResolveDialog(it, onReason, onSubmit, onCancel) }
}

@Composable
private fun RequestFilter.label(): String =
    stringResource(
        when (this) {
            RequestFilter.PENDING -> R.string.admin_request_pending
            RequestFilter.APPROVED -> R.string.admin_request_approved
            RequestFilter.REJECTED -> R.string.admin_request_rejected
        },
    )

@Composable
private fun requestMessageText(message: RequestMessage): String =
    when (message) {
        is RequestMessage.Resolved ->
            if (message.approved) {
                stringResource(R.string.admin_request_approved_done, message.username)
            } else {
                stringResource(R.string.admin_request_rejected_done, message.username)
            }
        is RequestMessage.Failed ->
            message.error
                .message(
                    stringResource(
                        // A 400 means it was answered meanwhile (the list reloads).
                        if ((message.error as? AdminError.Refused)?.status == 400) {
                            R.string.admin_request_not_pending
                        } else {
                            R.string.admin_request_failed
                        },
                    ),
                ).let { reason ->
                    stringResource(R.string.admin_request_failed_for, message.username) + " " + reason
                }
    }

@Composable
private fun RequestCard(
    request: WriterRequestDto,
    busy: Boolean,
    onApprove: () -> Unit,
    onReject: () -> Unit,
) {
    val who = request.name ?: request.username
    Card(modifier = Modifier.fillMaxWidth().testTag(WriterRequestsTags.REQUEST)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(who, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (who != request.username) {
                Text(
                    request.username,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            BadgeRow {
                ToneBadge(stringResource(R.string.role_editor), BadgeTone.NEUTRAL)
                when (request.status) {
                    RoleRequestStatus.APPROVED ->
                        ToneBadge(stringResource(R.string.admin_request_approved), BadgeTone.GOOD)
                    RoleRequestStatus.REJECTED ->
                        ToneBadge(stringResource(R.string.admin_request_rejected), BadgeTone.BAD)
                    else -> ToneBadge(stringResource(R.string.admin_request_pending), BadgeTone.WARNING)
                }
            }
            request.evidence?.takeIf { it.isNotBlank() }?.let {
                Text(it.trim(), style = MaterialTheme.typography.bodyMedium)
            }
            adminDateTime(request.createdTime)?.let {
                Text(
                    stringResource(R.string.admin_request_sent, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (request.status == RoleRequestStatus.PENDING) {
                val approveLabel = stringResource(R.string.admin_request_approve_for, request.username)
                val rejectLabel = stringResource(R.string.admin_request_reject_for, request.username)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onReject,
                        enabled = !busy,
                        modifier =
                            Modifier.testTag(WriterRequestsTags.REJECT).semantics {
                                contentDescription =
                                    rejectLabel
                            },
                    ) { Text(stringResource(R.string.admin_request_reject)) }
                    Button(
                        onClick = onApprove,
                        enabled = !busy,
                        modifier =
                            Modifier
                                .testTag(
                                    WriterRequestsTags.APPROVE,
                                ).semantics { contentDescription = approveLabel },
                    ) { Text(stringResource(if (busy) R.string.admin_saving else R.string.admin_request_approve)) }
                }
            } else {
                val resolved =
                    listOfNotNull(
                        adminDateTime(request.resolvedAt),
                        request.resolvedBy?.takeIf { it.isNotBlank() }?.let {
                            stringResource(R.string.admin_request_resolved_by, it)
                        },
                    ).joinToString(" · ")
                if (resolved.isNotEmpty()) {
                    Text(
                        stringResource(R.string.admin_request_resolved, resolved),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                request.resolutionReason?.takeIf { it.isNotBlank() }?.let {
                    Detail(stringResource(R.string.admin_request_reason), it.trim())
                }
            }
        }
    }
}

@Composable
private fun ResolveDialog(
    resolution: Resolution,
    onReason: (String) -> Unit,
    onSubmit: () -> Unit,
    onCancel: () -> Unit,
) {
    val username = resolution.request.username
    val tooLong =
        if (resolution.reasonTooLong) {
            pluralStringResource(
                R.plurals.error_too_long,
                AdminRules.MAX_RESOLUTION_REASON,
                AdminRules.MAX_RESOLUTION_REASON,
            )
        } else {
            null
        }
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(
                stringResource(
                    when (resolution.approve) {
                        true -> R.string.admin_request_approve_title
                        false -> R.string.admin_request_reject_title
                    },
                    username,
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(
                        when (resolution.approve) {
                            true -> R.string.admin_request_approve_body
                            false -> R.string.admin_request_reject_body
                        },
                    ),
                )
                OutlinedTextField(
                    value = resolution.reason,
                    onValueChange = onReason,
                    label = { Text(stringResource(R.string.admin_request_reason_optional)) },
                    isError = tooLong != null,
                    supportingText = {
                        Text(
                            tooLong
                                ?: stringResource(
                                    R.string.admin_count_of,
                                    AdminRules.length(resolution.reason.trim()),
                                    AdminRules.MAX_RESOLUTION_REASON,
                                ),
                        )
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag(WriterRequestsTags.REASON)
                            .then(if (tooLong != null) Modifier.semantics { error(tooLong) } else Modifier),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onSubmit,
                enabled = !resolution.reasonTooLong,
                modifier = Modifier.testTag(WriterRequestsTags.SUBMIT),
            ) {
                Text(
                    stringResource(
                        if (resolution.approve) R.string.admin_request_approve else R.string.admin_request_reject,
                    ),
                )
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) } },
    )
}
