package org.akbo.albedo.novels.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.novels.LibraryItemDto
import org.akbo.albedo.novels.domain.novels.Library
import org.akbo.albedo.novels.domain.novels.LibraryMessage
import org.akbo.albedo.novels.domain.novels.LibraryProgress
import org.akbo.albedo.novels.domain.novels.LibraryReading
import org.akbo.albedo.novels.domain.novels.LibraryState
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.akbo.albedo.novels.domain.novels.NovelFormat
import org.akbo.albedo.novels.ui.components.EmptyState
import org.akbo.albedo.novels.ui.components.ErrorState
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone
import org.akbo.albedo.novels.ui.novels.CompletionBadge
import org.akbo.albedo.novels.ui.novels.NovelCover
import org.akbo.albedo.novels.ui.novels.authorLabel
import org.akbo.albedo.novels.ui.novels.message
import org.akbo.albedo.novels.ui.novels.relativeTime

object LibraryTags {
    const val LIST = "library-list"
    const val NOVEL = "library-novel"
    const val NEW_CHAPTER = "library-new-chapter"
    const val CONTINUE = "library-continue"
    const val START = "library-start"
    const val REMOVE = "library-remove"
    const val REFRESH_FAILED = "library-refresh-failed"
    const val BROWSE = "library-browse"
}

/**
 * The Library tab: the reader's saved novels with progress, unread count and latest chapter, pull to
 * refresh, and removal with Undo. Loading, empty and error states are distinct; a failed refresh
 * keeps the list with a notice.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LibraryState,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onOpenNovel: (String) -> Unit,
    onContinue: (LibraryItemDto, String) -> Unit,
    onStart: (String) -> Unit,
    onRemove: (String) -> Unit,
    onUndo: () -> Unit,
    onUndoDismissed: () -> Unit,
    onMessageShown: () -> Unit,
    onDismissRefreshError: () -> Unit,
    onBrowseNovels: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    LibrarySnackbars(state, snackbarHostState, onUndo, onUndoDismissed, onMessageShown)
    Box(modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag(LibraryTags.LIST),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "header") { LibraryHeader() }
                state.refreshError?.let { error ->
                    item(key = "refresh-failed") {
                        Notice(
                            title = stringResource(R.string.library_refresh_failed_title),
                            text = stringResource(R.string.library_refresh_failed_body, error.message()),
                            tone = NoticeTone.WARNING,
                            modifier = Modifier.testTag(LibraryTags.REFRESH_FAILED),
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = onRefresh) { Text(stringResource(R.string.action_try_again)) }
                                TextButton(onClick = onDismissRefreshError) {
                                    Text(stringResource(R.string.action_close))
                                }
                            }
                        }
                    }
                }
                when (state.status) {
                    ListStatus.LOADING ->
                        item(key = "loading") { LoadingState(stringResource(R.string.library_loading)) }
                    ListStatus.ERROR ->
                        item(key = "error") {
                            ErrorState(
                                title = stringResource(R.string.library_error_title),
                                message = state.error?.message().orEmpty(),
                                onRetry = onRetry,
                            )
                        }
                    ListStatus.EMPTY ->
                        item(key = "empty") {
                            EmptyState(
                                title = stringResource(R.string.library_empty_title),
                                body = stringResource(R.string.library_empty_body),
                            ) {
                                Button(onClick = onBrowseNovels, modifier = Modifier.testTag(LibraryTags.BROWSE)) {
                                    Text(stringResource(R.string.library_browse_novels))
                                }
                            }
                        }
                    ListStatus.READY ->
                        items(state.items, key = { "novel-${it.novel.id}" }) { item ->
                            LibraryRow(
                                item = item,
                                opening = state.opening == item.novel.id,
                                canStart = state.opening == null,
                                canRemove = item.novel.id !in state.restoring,
                                onOpen = { onOpenNovel(item.novel.id) },
                                onContinue = { onContinue(item, it) },
                                onStart = { onStart(item.novel.id) },
                                onRemove = { onRemove(item.novel.id) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                }
            }
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
    }
}

/** The Undo offer while it lasts, then failed actions, one at a time. */
@Composable
private fun LibrarySnackbars(
    state: LibraryState,
    host: SnackbarHostState,
    onUndo: () -> Unit,
    onUndoDismissed: () -> Unit,
    onMessageShown: () -> Unit,
) {
    val undo by rememberUpdatedState(onUndo)
    val undoDismissed by rememberUpdatedState(onUndoDismissed)
    val messageShown by rememberUpdatedState(onMessageShown)
    val removed = state.undo
    val removedText = removed?.let { stringResource(R.string.library_removed, it.item.novel.title) }
    val undoLabel = stringResource(R.string.action_undo)
    // A new removal or leaving the screen clears the offer; this effect then ends and the snackbar goes.
    LaunchedEffect(removed) {
        if (removed == null || removedText == null) return@LaunchedEffect
        val result = host.showSnackbar(removedText, actionLabel = undoLabel, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) undo() else undoDismissed()
    }
    val message = state.message
    val messageText = message?.text()
    LaunchedEffect(message) {
        if (message == null || messageText == null) return@LaunchedEffect
        host.showSnackbar(messageText, withDismissAction = true, duration = SnackbarDuration.Long)
        messageShown()
    }
}

@Composable
private fun LibraryMessage.text(): String =
    when (this) {
        is LibraryMessage.RemoveFailed -> stringResource(R.string.library_remove_failed_named, title, error.message())
        is LibraryMessage.UndoFailed -> stringResource(R.string.library_undo_failed, title, error.message())
        is LibraryMessage.StartFailed -> stringResource(R.string.library_start_failed, error.message())
    }.trim()

@Composable
private fun LibraryHeader() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.library_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(R.string.library_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One saved novel: tapping it opens the novel page; the buttons read on or remove it. */
@Composable
fun LibraryRow(
    item: LibraryItemDto,
    opening: Boolean,
    canStart: Boolean,
    canRemove: Boolean,
    onOpen: () -> Unit,
    onContinue: (chapterId: String) -> Unit,
    onStart: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val novel = item.novel
    val reading = remember(item) { Library.reading(item) }
    Card(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClickLabel = stringResource(R.string.library_open_novel), onClick = onOpen)
                .testTag(LibraryTags.NOVEL),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NovelCover(novel, modifier = Modifier.width(72.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (reading.hasNewChapter) NewChapterBadge()
                Text(
                    novel.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    novel.authorLabel(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompletionBadge(novel.completion)
                    reading.total?.let {
                        Text(
                            pluralStringResource(R.plurals.chapter_count, it, it),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                ReadingLine(reading)
                LatestLine(item)
                LibraryActions(item, reading, opening, canStart, canRemove, onContinue, onStart, onRemove)
            }
        }
    }
}

@Composable
private fun NewChapterBadge() {
    Text(
        stringResource(R.string.library_new_chapter),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier =
            Modifier
                .testTag(LibraryTags.NEW_CHAPTER)
                .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(50))
                .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun ReadingLine(reading: LibraryReading) {
    val place =
        when {
            reading.progress == LibraryProgress.NOT_STARTED -> stringResource(R.string.library_not_started)
            reading.readUpTo != null && reading.total != null ->
                stringResource(R.string.library_read_up_to, reading.readUpTo, reading.total)
            reading.readUpTo != null -> stringResource(R.string.library_read_up_to_no_total, reading.readUpTo)
            else -> stringResource(R.string.library_reading)
        }
    val extra =
        when (reading.progress) {
            LibraryProgress.NOT_STARTED -> null
            LibraryProgress.READING -> pluralStringResource(R.plurals.library_unread, reading.unread, reading.unread)
            LibraryProgress.CAUGHT_UP -> stringResource(R.string.library_caught_up)
        }
    val emphasised = reading.progress == LibraryProgress.READING && reading.unread > 0
    Text(
        listOfNotNull(place, extra).joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
        fontWeight = if (emphasised) FontWeight.SemiBold else null,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun LatestLine(item: LibraryItemDto) {
    val latest = item.latestChapter ?: return
    val title = latest.title.trim().ifEmpty { stringResource(R.string.untitled_chapter) }
    val time = relativeTime(NovelFormat.parseInstant(latest.publishedAt))
    Text(
        if (time != null) {
            stringResource(R.string.library_latest_with_time, latest.number, title, time)
        } else {
            stringResource(R.string.library_latest, latest.number, title)
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryActions(
    item: LibraryItemDto,
    reading: LibraryReading,
    opening: Boolean,
    canStart: Boolean,
    canRemove: Boolean,
    onContinue: (String) -> Unit,
    onStart: () -> Unit,
    onRemove: () -> Unit,
) {
    val title = item.novel.title
    val removeDescription = stringResource(R.string.library_remove_description, title)
    val continueDescription = stringResource(R.string.library_continue_description, title)
    val startDescription = stringResource(R.string.library_start_description, title)
    FlowRow(
        modifier = Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val continueId = reading.continueChapterId
        when {
            continueId != null ->
                Button(
                    onClick = { onContinue(continueId) },
                    modifier =
                        Modifier
                            .testTag(LibraryTags.CONTINUE)
                            .semantics { contentDescription = continueDescription },
                ) {
                    Text(stringResource(R.string.library_continue))
                }
            // Without published chapters there is nothing to start; the row opens the novel page.
            reading.total != null ->
                Button(
                    onClick = onStart,
                    enabled = canStart,
                    modifier =
                        Modifier
                            .testTag(LibraryTags.START)
                            .semantics { if (!opening) contentDescription = startDescription },
                ) {
                    if (opening) {
                        CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
                    }
                    Text(stringResource(if (opening) R.string.library_opening else R.string.start_reading))
                }
        }
        TextButton(
            onClick = onRemove,
            enabled = canRemove,
            modifier = Modifier.testTag(LibraryTags.REMOVE).semantics { contentDescription = removeDescription },
        ) {
            Text(stringResource(R.string.library_remove))
        }
    }
}
