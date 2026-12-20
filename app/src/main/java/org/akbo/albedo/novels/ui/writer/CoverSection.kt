package org.akbo.albedo.novels.ui.writer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.domain.writer.CoverMessage
import org.akbo.albedo.novels.domain.writer.CoverPhase
import org.akbo.albedo.novels.domain.writer.CoverProblem
import org.akbo.albedo.novels.domain.writer.CoverRules
import org.akbo.albedo.novels.domain.writer.CoverState
import kotlin.math.roundToInt

object CoverTags {
    const val UPLOAD = "cover-upload"
    const val CANCEL = "cover-cancel"
    const val REMOVE = "cover-remove"
    const val REMOVE_CONFIRM = "cover-remove-confirm"
    const val PROBLEM = "cover-problem"
    const val PROGRESS = "cover-progress"
}

/**
 * Cover upload in the novel settings: the photo picker, the checks the service applies, upload
 * progress with Cancel, and "Remove uploaded cover" after a confirmation. Unpublished novels preview
 * the uploaded cover fetched with the author's token ([CoverState.ownerImage]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoverSection(
    novel: ManuscriptDto,
    state: CoverState,
    onPick: (Uri) -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(onPick) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    val uploaded = novel.coverImageUrl != null
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.cover_title),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ManuscriptCover(novel, described = true, ownerImage = state.ownerImage, modifier = Modifier.width(80.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(if (uploaded) R.string.cover_uploaded_set else R.string.cover_none),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    pluralStringResource(
                        R.plurals.cover_rules,
                        CoverRules.MAX_SIDE,
                        CoverRules.formatSize(CoverRules.MAX_BYTES),
                        CoverRules.MIN_SIDE,
                        CoverRules.MAX_SIDE,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.ownerImageFailed && uploaded) {
                    Text(
                        stringResource(R.string.cover_preview_failed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        when (state.phase) {
            CoverPhase.CHECKING ->
                Text(
                    stringResource(R.string.cover_checking),
                    style = MaterialTheme.typography.bodySmall,
                )
            CoverPhase.UPLOADING -> {
                val percent = (state.progress * 100).roundToInt()
                // Screen readers hear the progress in steps of 25%, not on every chunk sent.
                val announced = stringResource(R.string.cover_uploading, percent / ANNOUNCE_STEP * ANNOUNCE_STEP)
                Text(
                    stringResource(R.string.cover_uploading, percent),
                    style = MaterialTheme.typography.bodySmall,
                    modifier =
                        Modifier.clearAndSetSemantics {
                            contentDescription = announced
                            liveRegion = LiveRegionMode.Polite
                        },
                )
                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier.fillMaxWidth().testTag(CoverTags.PROGRESS),
                )
                OutlinedButton(onClick = onCancel, modifier = Modifier.testTag(CoverTags.CANCEL)) {
                    Text(stringResource(R.string.cover_cancel))
                }
            }
            CoverPhase.REMOVING ->
                Text(
                    stringResource(R.string.cover_removing),
                    style = MaterialTheme.typography.bodySmall,
                )
            CoverPhase.IDLE -> Unit
        }
        state.problem?.let {
            Text(
                it.text(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag(CoverTags.PROBLEM).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        state.removeError?.let {
            Text(
                stringResource(R.string.cover_remove_failed) + " " + it.writerMessage(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (state.cropped && state.message == CoverMessage.Uploaded) {
            Text(stringResource(R.string.cover_cropped), style = MaterialTheme.typography.bodySmall)
        }
        if (state.phase == CoverPhase.IDLE) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.testTag(CoverTags.UPLOAD),
                ) { Text(stringResource(if (uploaded) R.string.cover_choose_another else R.string.cover_upload)) }
                if (uploaded) {
                    TextButton(onClick = { confirmRemove = true }, modifier = Modifier.testTag(CoverTags.REMOVE)) {
                        Text(stringResource(R.string.cover_remove), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.cover_remove_title)) },
            text = {
                val hasUrl = !novel.coverUrl.isNullOrBlank()
                val after = if (hasUrl) R.string.cover_remove_url else R.string.cover_remove_generated
                Text(stringResource(after))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = false
                        onRemove()
                    },
                    modifier = Modifier.testTag(CoverTags.REMOVE_CONFIRM),
                ) { Text(stringResource(R.string.cover_remove_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmRemove = false },
                ) { Text(stringResource(R.string.cover_keep)) }
            },
        )
    }
}

@Composable
fun CoverProblem.text(): String =
    when (this) {
        CoverProblem.WrongType -> stringResource(R.string.cover_wrong_type)
        CoverProblem.Empty -> stringResource(R.string.cover_empty)
        is CoverProblem.TooLarge ->
            stringResource(
                R.string.cover_too_large,
                CoverRules.formatSize(size),
                CoverRules.formatSize(CoverRules.MAX_BYTES),
            )
        is CoverProblem.TooSmall ->
            pluralStringResource(R.plurals.cover_too_small, CoverRules.MIN_SIDE, width, height, CoverRules.MIN_SIDE)
        is CoverProblem.TooBig ->
            pluralStringResource(R.plurals.cover_too_big, CoverRules.MAX_SIDE, width, height, CoverRules.MAX_SIDE)
        CoverProblem.Unreadable -> stringResource(R.string.cover_unreadable)
        is CoverProblem.Refused ->
            when (status) {
                PAYLOAD_TOO_LARGE ->
                    stringResource(
                        R.string.cover_refused_too_large,
                        CoverRules.formatSize(CoverRules.MAX_BYTES),
                    )
                else -> serverMessage.ifBlank { stringResource(R.string.cover_unreadable) }
            }
        is CoverProblem.Failed -> stringResource(R.string.cover_upload_failed) + " " + error.writerMessage()
    }

/** The snackbar text for a finished cover action. */
@Composable
fun CoverMessage.text(): String =
    stringResource(
        when (this) {
            CoverMessage.Uploaded -> R.string.cover_uploaded
            CoverMessage.Removed -> R.string.cover_removed
            CoverMessage.Cancelled -> R.string.cover_cancelled
        },
    )

private const val PAYLOAD_TOO_LARGE = 413
private const val ANNOUNCE_STEP = 25
