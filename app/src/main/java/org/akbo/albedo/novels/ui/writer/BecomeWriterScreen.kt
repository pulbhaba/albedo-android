package org.akbo.albedo.novels.ui.writer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.ui.components.BusyButton
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone

/** For readers without the writer role: ask for it and follow the request. */
@Composable
fun BecomeWriterScreen(
    state: BecomeWriterState,
    onRetry: () -> Unit,
    onRequest: () -> Unit,
    onRefreshAccess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.writer_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.writer_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when {
            state.loading ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.writer_checking), modifier = Modifier.padding(top = 8.dp))
                }
            state.statusError ->
                Notice(
                    title = stringResource(R.string.writer_status_error_title),
                    text = stringResource(R.string.writer_status_error_body),
                    tone = NoticeTone.ERROR,
                ) {
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.action_try_again)) }
                }
            else ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            stringResource(R.string.writer_request_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(R.string.writer_request_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        StatusNotice(state)
                        NoticeFor(state.notice)
                        when {
                            state.isApproved ->
                                BusyButton(
                                    label = stringResource(R.string.writer_refresh_action),
                                    busyLabel = stringResource(R.string.writer_refreshing),
                                    busy = state.refreshing,
                                    onClick = onRefreshAccess,
                                )
                            state.canRequest ->
                                BusyButton(
                                    label = stringResource(R.string.writer_request_action),
                                    busyLabel = stringResource(R.string.writer_sending),
                                    busy = state.submitting,
                                    onClick = onRequest,
                                )
                        }
                    }
                }
        }
    }
}

@Composable
private fun StatusNotice(state: BecomeWriterState) {
    when {
        state.isPending ->
            Notice(
                title = stringResource(R.string.writer_pending_title),
                text = stringResource(R.string.writer_pending_body),
            )
        state.isApproved ->
            Notice(
                title = stringResource(R.string.writer_approved_title),
                text = stringResource(R.string.writer_approved_body),
                tone = NoticeTone.SUCCESS,
            )
        state.isRejected -> {
            val reason =
                state.latest
                    ?.resolutionReason
                    ?.trim()
                    .orEmpty()
            Notice(
                title = stringResource(R.string.writer_rejected_title),
                text =
                    if (reason.isEmpty()) {
                        stringResource(R.string.writer_rejected_body)
                    } else {
                        stringResource(R.string.writer_rejected_reason, reason) + "\n" +
                            stringResource(R.string.writer_rejected_body)
                    },
                tone = NoticeTone.WARNING,
            )
        }
    }
}

@Composable
private fun NoticeFor(notice: WriterNotice?) {
    when (notice) {
        WriterNotice.Sent -> Notice(text = stringResource(R.string.writer_sent), tone = NoticeTone.SUCCESS)
        is WriterNotice.SendFailed ->
            Notice(text = notice.message ?: stringResource(R.string.writer_send_failed), tone = NoticeTone.ERROR)
        WriterNotice.NotActiveYet -> Notice(text = stringResource(R.string.writer_not_active), tone = NoticeTone.ERROR)
        WriterNotice.RefreshFailed ->
            Notice(
                text = stringResource(R.string.writer_refresh_failed),
                tone = NoticeTone.ERROR,
            )
        null -> Unit
    }
}
