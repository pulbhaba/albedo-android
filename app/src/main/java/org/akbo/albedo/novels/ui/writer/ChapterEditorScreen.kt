package org.akbo.albedo.novels.ui.writer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.domain.writer.ChapterState
import org.akbo.albedo.novels.domain.writer.Chapters
import org.akbo.albedo.novels.domain.writer.EditorConfirm
import org.akbo.albedo.novels.domain.writer.EditorMessage
import org.akbo.albedo.novels.domain.writer.EditorState
import org.akbo.albedo.novels.domain.writer.LeaveState
import org.akbo.albedo.novels.domain.writer.PageStatus
import org.akbo.albedo.novels.domain.writer.PublishAction
import org.akbo.albedo.novels.domain.writer.SaveState
import org.akbo.albedo.novels.domain.writer.SaveStatus
import org.akbo.albedo.novels.domain.writer.Words
import org.akbo.albedo.novels.ui.components.ErrorState
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone
import org.akbo.albedo.novels.ui.components.formatTime
import org.akbo.albedo.novels.ui.theme.Amber1
import org.akbo.albedo.novels.ui.theme.Literata

object EditorTags {
    const val TITLE = "editor-title"
    const val BODY = "editor-body"
    const val STATUS = "editor-status"
    const val PUBLISH = "editor-publish"
    const val UNPUBLISH = "editor-unpublish"
    const val CONFIRM = "editor-confirm"
    const val RESTORE = "editor-restore"
    const val DISCARD_COPY = "editor-discard-copy"
    const val KEEP_MINE = "editor-keep-mine"
    const val LOAD_SAVED = "editor-load-saved"
    const val LEAVE_ANYWAY = "editor-leave-anyway"
    const val RETRY = "editor-retry"
    const val COPY = "editor-copy"
}

/**
 * The chapter editor: title and body with autosave and a status line, the restore offer for text
 * kept on the device, the conflict choice with both versions, Publish / Publish changes (saved
 * first, then confirmed) and Unpublish, and the leave guard.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChapterEditorScreen(
    state: EditorState,
    onBack: () -> Unit,
    onRetryLoad: () -> Unit,
    onTitle: (String) -> Unit,
    onTitleFocus: (Boolean) -> Unit,
    onBody: (String) -> Unit,
    onRetrySave: () -> Unit,
    onRestore: () -> Unit,
    onDiscardCopy: () -> Unit,
    onRetryCopies: () -> Unit,
    onKeepMine: () -> Unit,
    onLoadSaved: () -> Unit,
    onPublish: () -> Unit,
    onUnpublish: () -> Unit,
    onConfirm: () -> Unit,
    onDismissConfirm: () -> Unit,
    onLeaveAnyway: () -> Unit,
    onStay: () -> Unit,
    onMessageShown: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    BackHandler(enabled = state.leave != LeaveState.LEFT) { onBack() }
    EditorSnackbar(state.message, snackbarHostState, onMessageShown)
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        state.title.ifBlank { stringResource(R.string.chapter_untitled) },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.editor_back))
                    }
                },
            )
        },
    ) { padding ->
        when (state.status) {
            PageStatus.LOADING -> LoadingState(stringResource(R.string.editor_loading), Modifier.padding(padding))
            PageStatus.ERROR ->
                ErrorState(
                    title = stringResource(R.string.editor_error_title),
                    message = state.loadError?.writerMessage().orEmpty(),
                    onRetry = onRetryLoad,
                    modifier = Modifier.padding(padding).padding(16.dp),
                )
            PageStatus.READY ->
                EditorContent(
                    state = state,
                    modifier = Modifier.padding(padding),
                    onTitle = onTitle,
                    onTitleFocus = onTitleFocus,
                    onBody = onBody,
                    onRetrySave = onRetrySave,
                    onRestore = onRestore,
                    onDiscardCopy = onDiscardCopy,
                    onRetryCopies = onRetryCopies,
                    onPublish = onPublish,
                    onUnpublish = onUnpublish,
                )
        }
    }
    state.conflict?.let { ConflictDialog(state, onKeepMine, onLoadSaved) }
    state.confirm?.let { ConfirmDialog(state, it, onConfirm, onDismissConfirm) }
    when (state.leave) {
        LeaveState.ASK ->
            AlertDialog(
                onDismissRequest = onStay,
                title = { Text(stringResource(R.string.editor_leave_title)) },
                text = { Text(stringResource(R.string.editor_leave_body)) },
                confirmButton = {
                    TextButton(onClick = onLeaveAnyway, modifier = Modifier.testTag(EditorTags.LEAVE_ANYWAY)) {
                        Text(stringResource(R.string.editor_leave_anyway))
                    }
                },
                dismissButton = { TextButton(onClick = onStay) { Text(stringResource(R.string.action_keep_editing)) } },
            )
        else -> Unit
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorContent(
    state: EditorState,
    modifier: Modifier,
    onTitle: (String) -> Unit,
    onTitleFocus: (Boolean) -> Unit,
    onBody: (String) -> Unit,
    onRetrySave: () -> Unit,
    onRestore: () -> Unit,
    onDiscardCopy: () -> Unit,
    onRetryCopies: () -> Unit,
    onPublish: () -> Unit,
    onUnpublish: () -> Unit,
) {
    // The fields own their text, so typing and IME composition (Sinhala and other complex scripts)
    // never wait for a round trip through the view model; changes are reported to it as they happen.
    val titleState = rememberTextFieldState(state.title)
    val bodyState = rememberTextFieldState(state.body)
    LaunchedEffect(state.textVersion) {
        // The text was replaced from outside the fields (load, restore, the saved version).
        if (titleState.text.toString() != state.title) titleState.setTextAndPlaceCursorAtEnd(state.title)
        if (bodyState.text.toString() != state.body) bodyState.setTextAndPlaceCursorAtEnd(state.body)
    }
    LaunchedEffect(titleState) { snapshotFlow { titleState.text.toString() }.collect { onTitle(it) } }
    LaunchedEffect(bodyState) { snapshotFlow { bodyState.text.toString() }.collect { onBody(it) } }
    val words by produceState(Words.count(state.body), bodyState) {
        snapshotFlow { bodyState.text }.collectLatest { text ->
            // Counted after typing pauses, off the main thread.
            delay(WORD_COUNT_DELAY)
            val snapshot = text.toString()
            value = withContext(Dispatchers.Default) { Words.count(snapshot) }
        }
    }
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StatusLine(state, words, onRetrySave)
        val chapterState = state.chapterState
        if (chapterState != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChapterStateBadge(chapterState)
            }
            Text(
                stringResource(
                    when (chapterState) {
                        ChapterState.DRAFT -> R.string.editor_state_draft
                        ChapterState.PUBLISHED -> R.string.editor_state_published
                        ChapterState.CHANGES -> R.string.editor_state_changes
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.novel?.takeIf { it.isTakenDown }?.let { TakedownNotice(it) }
        state.offered?.let { copy ->
            val body = stringResource(R.string.editor_copy_body, clock(copy.storedAt))
            Notice(
                title = stringResource(R.string.editor_copy_title),
                text = if (state.offeredStale) body + "\n\n" + stringResource(R.string.editor_copy_stale) else body,
                tone = NoticeTone.WARNING,
                modifier = Modifier.testTag(EditorTags.COPY),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onRestore, modifier = Modifier.testTag(EditorTags.RESTORE)) {
                        Text(stringResource(R.string.editor_copy_restore))
                    }
                    TextButton(onClick = onDiscardCopy, modifier = Modifier.testTag(EditorTags.DISCARD_COPY)) {
                        Text(stringResource(R.string.editor_copy_discard))
                    }
                }
            }
        }
        if (state.copyUnreadable && state.offered == null) {
            Notice(
                title = stringResource(R.string.editor_copy_unreadable_title),
                text = stringResource(R.string.editor_copy_unreadable_body),
                tone = NoticeTone.WARNING,
            ) {
                TextButton(onClick = onRetryCopies) { Text(stringResource(R.string.action_try_again)) }
            }
        }
        val titleError =
            when {
                state.titleError != null -> state.titleError.ifBlank { stringResource(R.string.editor_title_refused) }
                state.titleBlank -> stringResource(R.string.editor_title_blank)
                else -> null
            }
        OutlinedTextField(
            state = titleState,
            label = { Text(stringResource(R.string.editor_title_label)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            inputTransformation = InputTransformation.maxLength(MAX_TITLE),
            isError = titleError != null,
            supportingText = {
                Text(
                    titleError ?: stringResource(R.string.editor_title_hint) + " " +
                        stringResource(R.string.novel_form_count, titleState.text.length, MAX_TITLE),
                )
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(EditorTags.TITLE)
                    .then(if (titleError != null) Modifier.semantics { error(titleError) } else Modifier)
                    .onFocusChanged { onTitleFocus(it.isFocused) },
        )
        OutlinedTextField(
            state = bodyState,
            label = { Text(stringResource(R.string.editor_body_label)) },
            placeholder = { Text(stringResource(R.string.editor_body_placeholder)) },
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 12),
            // Writers draft in the reader's default font, as on the web.
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = Literata),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp).testTag(EditorTags.BODY),
        )
        Actions(state, onPublish, onUnpublish)
    }
}

private const val MAX_TITLE = 255
private const val WORD_COUNT_DELAY = 300L

/** Saving…, Saved hh:mm, Offline – retrying, Conflict, Not saved; and the word count. */
@Composable
private fun StatusLine(
    state: EditorState,
    words: Int,
    onRetrySave: () -> Unit,
) {
    val save = state.save
    val label = saveLabel(save)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        if (save.status == SaveStatus.SAVING) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.padding(top = 2.dp).size(16.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color =
                when (save.status) {
                    SaveStatus.ERROR, SaveStatus.CONFLICT -> MaterialTheme.colorScheme.error
                    // A warning colour: green would read as "saved".
                    SaveStatus.OFFLINE -> Amber1
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            modifier =
                Modifier
                    .weight(1f)
                    .testTag(EditorTags.STATUS)
                    .semantics { liveRegion = LiveRegionMode.Polite },
        )
        Text(
            pluralStringResource(R.plurals.writer_word_count, words, words),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (save.status == SaveStatus.ERROR || save.status == SaveStatus.OFFLINE) {
        val detail = save.error?.writerMessage()
        Notice(
            text = listOfNotNull(detail, stringResource(R.string.editor_kept_on_device)).joinToString(" "),
            tone = if (save.status == SaveStatus.ERROR) NoticeTone.ERROR else NoticeTone.WARNING,
        ) {
            TextButton(onClick = onRetrySave, modifier = Modifier.testTag(EditorTags.RETRY)) {
                Text(stringResource(R.string.editor_save_now))
            }
        }
    }
}

@Composable
private fun saveLabel(save: SaveState): String =
    when (save.status) {
        SaveStatus.SAVING -> stringResource(R.string.editor_saving)
        SaveStatus.OFFLINE -> stringResource(R.string.editor_offline)
        SaveStatus.CONFLICT -> stringResource(R.string.editor_conflict)
        SaveStatus.ERROR -> stringResource(R.string.editor_not_saved)
        SaveStatus.IDLE, SaveStatus.SAVED ->
            when {
                save.dirty -> stringResource(R.string.editor_unsaved)
                save.status == SaveStatus.SAVED && save.savedAt != null ->
                    stringResource(R.string.editor_saved_at, clock(save.savedAt))
                else -> stringResource(R.string.editor_all_saved)
            }
    }

@Composable
private fun clock(millis: Long): String = formatTime(millis)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(
    state: EditorState,
    onPublish: () -> Unit,
    onUnpublish: () -> Unit,
) {
    val chapterState = state.chapterState ?: return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Chapters.publishAction(chapterState)?.let { action ->
            val text =
                stringResource(
                    if (action ==
                        PublishAction.PUBLISH
                    ) {
                        R.string.action_publish
                    } else {
                        R.string.action_publish_changes
                    },
                )
            val disabledLabel = stringResource(R.string.publish_disabled_taken_down)
            Button(
                onClick = onPublish,
                enabled = !state.busy && !state.takenDown,
                modifier =
                    Modifier
                        .testTag(EditorTags.PUBLISH)
                        .then(
                            if (state.takenDown) {
                                Modifier.semantics {
                                    contentDescription = disabledLabel
                                }
                            } else {
                                Modifier
                            },
                        ),
            ) { Text(text) }
        }
        if (chapterState != ChapterState.DRAFT) {
            TextButton(
                onClick = onUnpublish,
                enabled = !state.busy,
                modifier = Modifier.testTag(EditorTags.UNPUBLISH),
            ) {
                Text(stringResource(R.string.action_unpublish))
            }
        }
        if (state.busy) CircularProgressIndicator(modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun ConflictDialog(
    state: EditorState,
    onKeepMine: () -> Unit,
    onLoadSaved: () -> Unit,
) {
    val conflict = state.conflict ?: return
    AlertDialog(
        // The writer must choose; dismissing would leave the editor unable to save.
        onDismissRequest = {},
        title = { Text(stringResource(R.string.editor_conflict_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.editor_conflict_body))
                Text(
                    stringResource(R.string.editor_conflict_saved_elsewhere),
                    style = MaterialTheme.typography.titleSmall,
                )
                when {
                    conflict.loading -> CircularProgressIndicator()
                    conflict.server != null -> Excerpt(conflict.server.body)
                    else ->
                        Text(
                            stringResource(R.string.editor_conflict_unavailable),
                            color = MaterialTheme.colorScheme.error,
                        )
                }
                Text(stringResource(R.string.editor_conflict_yours), style = MaterialTheme.typography.titleSmall)
                Excerpt(state.body)
                Text(
                    stringResource(R.string.editor_conflict_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onKeepMine, modifier = Modifier.testTag(EditorTags.KEEP_MINE)) {
                Text(stringResource(R.string.editor_keep_mine))
            }
        },
        dismissButton = {
            TextButton(onClick = onLoadSaved, modifier = Modifier.testTag(EditorTags.LOAD_SAVED)) {
                Text(stringResource(R.string.editor_load_saved))
            }
        },
    )
}

@Composable
private fun Excerpt(text: String) {
    val shown = if (text.length > EXCERPT) text.take(EXCERPT).trimEnd() + "…" else text
    Text(
        shown.ifBlank { stringResource(R.string.editor_conflict_empty) },
        style = MaterialTheme.typography.bodySmall,
        maxLines = 8,
        overflow = TextOverflow.Ellipsis,
    )
}

private const val EXCERPT = 600

@Composable
private fun ConfirmDialog(
    state: EditorState,
    confirm: EditorConfirm,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val title = state.title.ifBlank { stringResource(R.string.chapter_untitled) }
    val changes = state.chapterState == ChapterState.CHANGES
    val (heading, body, action) =
        when (confirm) {
            EditorConfirm.PUBLISH ->
                if (changes) {
                    Triple(
                        stringResource(R.string.confirm_publish_changes_title, title),
                        stringResource(R.string.confirm_publish_changes_body),
                        stringResource(R.string.action_publish_changes),
                    )
                } else {
                    val first =
                        if (state.novel?.isPublished ==
                            false
                        ) {
                            "\n\n" + stringResource(R.string.confirm_publish_first)
                        } else {
                            ""
                        }
                    Triple(
                        stringResource(R.string.confirm_publish_title, title),
                        stringResource(R.string.confirm_publish_body) + first,
                        stringResource(R.string.action_publish),
                    )
                }
            EditorConfirm.UNPUBLISH ->
                Triple(
                    stringResource(R.string.confirm_unpublish_title, title),
                    stringResource(R.string.confirm_unpublish_body),
                    stringResource(R.string.action_unpublish),
                )
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(heading) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag(EditorTags.CONFIRM)) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun EditorSnackbar(
    message: EditorMessage?,
    hostState: SnackbarHostState,
    onShown: () -> Unit,
) {
    val text =
        when (message) {
            null -> null
            is EditorMessage.Published ->
                stringResource(if (message.changes) R.string.editor_published_changes else R.string.editor_published)
            EditorMessage.Unpublished -> stringResource(R.string.editor_unpublished)
            EditorMessage.SaveFirst -> stringResource(R.string.editor_save_first)
            EditorMessage.PublishBlocked -> stringResource(R.string.publish_blocked_taken_down)
            EditorMessage.TitleRequired -> stringResource(R.string.publish_needs_title)
            EditorMessage.BodyRequired -> stringResource(R.string.publish_needs_body)
            EditorMessage.LoadedSaved -> stringResource(R.string.editor_loaded_saved)
            is EditorMessage.ActionFailed ->
                stringResource(
                    if (message.action ==
                        EditorConfirm.PUBLISH
                    ) {
                        R.string.editor_publish_failed
                    } else {
                        R.string.editor_unpublish_failed
                    },
                ) + " " + message.error.writerMessage()
        }
    LaunchedEffect(message) {
        if (text == null) return@LaunchedEffect
        try {
            hostState.showSnackbar(text, withDismissAction = true)
        } finally {
            onShown()
        }
    }
}
