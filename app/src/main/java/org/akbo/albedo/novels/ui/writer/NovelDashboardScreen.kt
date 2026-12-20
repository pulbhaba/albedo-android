package org.akbo.albedo.novels.ui.writer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.novels.ManuscriptChapterDto
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.NovelFormat
import org.akbo.albedo.novels.domain.writer.ChapterAction
import org.akbo.albedo.novels.domain.writer.ChapterState
import org.akbo.albedo.novels.domain.writer.Chapters
import org.akbo.albedo.novels.domain.writer.DashboardMessage
import org.akbo.albedo.novels.domain.writer.DashboardState
import org.akbo.albedo.novels.domain.writer.PageStatus
import org.akbo.albedo.novels.domain.writer.PublishAction
import org.akbo.albedo.novels.ui.components.BusyButton
import org.akbo.albedo.novels.ui.components.EmptyState
import org.akbo.albedo.novels.ui.components.ErrorState
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone
import org.akbo.albedo.novels.ui.novels.CompletionBadge
import org.akbo.albedo.novels.ui.novels.relativeTime
import org.akbo.albedo.novels.ui.novels.shortDate

object DashboardTags {
    const val LIST = "dashboard-list"
    const val CHAPTER = "dashboard-chapter"
    const val NEW_CHAPTER = "dashboard-new-chapter"
    const val SETTINGS = "dashboard-settings"
    const val PUBLISH = "dashboard-publish"
    const val UNPUBLISH = "dashboard-unpublish"
    const val DELETE = "dashboard-delete"
    const val EDIT = "dashboard-edit"
    const val MOVE_UP = "dashboard-move-up"
    const val MOVE_DOWN = "dashboard-move-down"
    const val CONFIRM = "dashboard-confirm"
    const val REFRESH_FAILED = "dashboard-refresh-failed"
}

/**
 * A novel's page for its author: the details, the takedown notice, and the chapters with New
 * chapter, reorder, Publish / Publish changes, Unpublish and Delete. Every publishing action asks
 * first with a sentence saying what readers will see. [onOpenChapter] opens the chapter editor.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovelDashboardScreen(
    state: DashboardState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    onNewChapter: () -> Unit,
    onMove: (chapterId: String, delta: Int) -> Unit,
    onAction: (chapterId: String, action: ChapterAction) -> Unit,
    onMessageShown: () -> Unit,
    onDismissRefreshError: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenChapter: ((String) -> Unit)? = null,
    ownerCover: Any? = null,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    var pendingId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingAction by rememberSaveable { mutableStateOf<ChapterAction?>(null) }
    DashboardSnackbar(state.message, snackbarHostState, onMessageShown)
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(state.novel?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (state.novel != null) {
                        TextButton(onClick = onSettings, modifier = Modifier.testTag(DashboardTags.SETTINGS)) {
                            Text(stringResource(R.string.dashboard_settings))
                        }
                    }
                },
            )
        },
    ) { padding ->
        val novel = state.novel
        when {
            state.status == PageStatus.LOADING ->
                LoadingState(stringResource(R.string.dashboard_loading), Modifier.padding(padding))
            state.status == PageStatus.ERROR || novel == null ->
                Column(Modifier.padding(padding).padding(16.dp)) {
                    if (state.error == ContentError.NotFound) {
                        EmptyState(
                            title = stringResource(R.string.writer_error_not_found),
                            body = stringResource(R.string.dashboard_not_found_body),
                        ) { Button(onClick = onBack) { Text(stringResource(R.string.area_my_novels)) } }
                    } else {
                        ErrorState(
                            title = stringResource(R.string.dashboard_error_title),
                            message = state.error?.writerMessage().orEmpty(),
                            onRetry = onRetry,
                        )
                    }
                }
            else ->
                PullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier.padding(padding).fillMaxSize(),
                ) {
                    DashboardList(
                        state = state,
                        novel = novel,
                        ownerCover = ownerCover,
                        onRefresh = onRefresh,
                        onDismissRefreshError = onDismissRefreshError,
                        onNewChapter = onNewChapter,
                        onMove = onMove,
                        onOpenChapter = onOpenChapter,
                        onAsk = { id, action ->
                            pendingId = id
                            pendingAction = action
                        },
                    )
                }
        }
    }
    val chapter = state.chapters.firstOrNull { it.chapterId == pendingId }
    val action = pendingAction
    val pendingNovel = state.novel
    if (chapter != null && action != null && pendingNovel != null) {
        ConfirmChapterAction(
            chapter = chapter,
            action = action,
            novelPublished = pendingNovel.isPublished,
            onConfirm = {
                onAction(chapter.chapterId, action)
                pendingId = null
                pendingAction = null
            },
            onDismiss = {
                pendingId = null
                pendingAction = null
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DashboardList(
    state: DashboardState,
    novel: ManuscriptDto,
    ownerCover: Any?,
    onRefresh: () -> Unit,
    onDismissRefreshError: () -> Unit,
    onNewChapter: () -> Unit,
    onMove: (String, Int) -> Unit,
    onOpenChapter: ((String) -> Unit)?,
    onAsk: (String, ChapterAction) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag(DashboardTags.LIST),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "novel") { NovelHeader(novel, ownerCover) }
        if (novel.isTakenDown) {
            item(key = "takedown") { TakedownNotice(novel) }
        }
        state.refreshError?.let { error ->
            item(key = "refresh-failed") {
                Notice(
                    title = stringResource(R.string.dashboard_refresh_failed_title),
                    text = error.writerMessage(),
                    tone = NoticeTone.WARNING,
                    modifier = Modifier.testTag(DashboardTags.REFRESH_FAILED),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onRefresh) { Text(stringResource(R.string.action_try_again)) }
                        TextButton(onClick = onDismissRefreshError) { Text(stringResource(R.string.action_close)) }
                    }
                }
            }
        }
        item(key = "chapters-heading") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.dashboard_chapters),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(R.string.dashboard_chapters_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.chapters.isNotEmpty()) {
                    BusyButton(
                        label = stringResource(R.string.dashboard_new_chapter),
                        busyLabel = stringResource(R.string.dashboard_creating_chapter),
                        busy = state.creating,
                        enabled = !state.reordering,
                        onClick = onNewChapter,
                        modifier = Modifier.testTag(DashboardTags.NEW_CHAPTER),
                    )
                }
            }
        }
        if (state.chapters.isEmpty()) {
            item(key = "no-chapters") {
                EmptyState(
                    title = stringResource(R.string.dashboard_no_chapters_title),
                    body = stringResource(R.string.dashboard_no_chapters_body),
                ) {
                    BusyButton(
                        label = stringResource(R.string.dashboard_first_chapter),
                        busyLabel = stringResource(R.string.dashboard_creating_chapter),
                        busy = state.creating,
                        enabled = !state.reordering,
                        onClick = onNewChapter,
                        modifier = Modifier.testTag(DashboardTags.NEW_CHAPTER),
                    )
                }
            }
        }
        itemsIndexed(state.chapters, key = { _, chapter -> chapter.chapterId }) { index, chapter ->
            ChapterRow(
                chapter = chapter,
                number = index + 1,
                isFirst = index == 0,
                isLast = index == state.chapters.lastIndex,
                busy = chapter.chapterId in state.busy || state.reordering,
                // The saved order lists every chapter, so moving waits for actions and new chapters.
                reordering = state.reordering || state.busy.isNotEmpty() || state.creating,
                takenDown = novel.isTakenDown,
                onMove = { delta -> onMove(chapter.chapterId, delta) },
                onOpen = onOpenChapter?.let { open -> { open(chapter.chapterId) } },
                onAsk = { action -> onAsk(chapter.chapterId, action) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NovelHeader(
    novel: ManuscriptDto,
    ownerCover: Any?,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        ManuscriptCover(
            novel,
            large = true,
            described = true,
            ownerImage = ownerCover,
            modifier = Modifier.width(104.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                novel.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NovelStatusBadges(novel)
                CompletionBadge(novel.completion)
            }
            Text(
                listOf(
                    pluralStringResource(
                        R.plurals.writer_published_count,
                        novel.publishedChapterCount,
                        novel.publishedChapterCount,
                    ),
                    pluralStringResource(
                        R.plurals.writer_draft_count,
                        novel.draftChapterCount,
                        novel.draftChapterCount,
                    ),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!novel.isPublished) {
                Text(
                    stringResource(R.string.dashboard_draft_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChapterRow(
    chapter: ManuscriptChapterDto,
    number: Int,
    isFirst: Boolean,
    isLast: Boolean,
    busy: Boolean,
    reordering: Boolean,
    takenDown: Boolean,
    onMove: (Int) -> Unit,
    onOpen: (() -> Unit)?,
    onAsk: (ChapterAction) -> Unit,
) {
    val chapterState = Chapters.state(chapter)
    val title = chapter.title.ifBlank { stringResource(R.string.chapter_untitled) }
    Card(modifier = Modifier.fillMaxWidth().testTag(DashboardTags.CHAPTER)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.dashboard_chapter_number, number),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ChapterStateBadge(chapterState)
                    Text(
                        chapterDetails(chapter),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column {
                    IconButton(
                        onClick = { onMove(-1) },
                        enabled = !isFirst && !reordering,
                        modifier = Modifier.testTag(DashboardTags.MOVE_UP),
                    ) {
                        Icon(painterResource(R.drawable.ic_arrow_up), stringResource(R.string.dashboard_move_up, title))
                    }
                    IconButton(
                        onClick = { onMove(1) },
                        enabled = !isLast && !reordering,
                        modifier = Modifier.testTag(DashboardTags.MOVE_DOWN),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_down),
                            stringResource(R.string.dashboard_move_down, title),
                        )
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                onOpen?.let { open ->
                    val label = stringResource(R.string.dashboard_edit_chapter, title)
                    OutlinedButton(
                        onClick = open,
                        modifier = Modifier.testTag(DashboardTags.EDIT).semantics { contentDescription = label },
                    ) { Text(stringResource(R.string.action_edit)) }
                }
                Chapters.publishAction(chapterState)?.let { publish ->
                    val text =
                        stringResource(
                            if (publish ==
                                PublishAction.PUBLISH
                            ) {
                                R.string.action_publish
                            } else {
                                R.string.action_publish_changes
                            },
                        )
                    val label =
                        if (takenDown) {
                            stringResource(R.string.publish_disabled_taken_down)
                        } else {
                            stringResource(R.string.dashboard_action_label, text, title)
                        }
                    Button(
                        onClick = { onAsk(ChapterAction.PUBLISH) },
                        enabled = !busy && !takenDown,
                        modifier = Modifier.testTag(DashboardTags.PUBLISH).semantics { contentDescription = label },
                    ) { Text(text) }
                }
                if (chapter.isPublished) {
                    val text = stringResource(R.string.action_unpublish)
                    val label = stringResource(R.string.dashboard_action_label, text, title)
                    TextButton(
                        onClick = { onAsk(ChapterAction.UNPUBLISH) },
                        enabled = !busy,
                        modifier = Modifier.testTag(DashboardTags.UNPUBLISH).semantics { contentDescription = label },
                    ) { Text(text) }
                }
                val deleteText = stringResource(R.string.action_delete)
                val deleteLabel = stringResource(R.string.dashboard_action_label, deleteText, title)
                TextButton(
                    onClick = { onAsk(ChapterAction.DELETE) },
                    enabled = !busy,
                    modifier = Modifier.testTag(DashboardTags.DELETE).semantics { contentDescription = deleteLabel },
                ) { Text(deleteText, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

/** "1,234 words · Updated 2 hours ago · Published Dec 20, 2026". */
@Composable
private fun chapterDetails(chapter: ManuscriptChapterDto): String =
    listOfNotNull(
        pluralStringResource(R.plurals.writer_word_count, chapter.wordCount, chapter.wordCount),
        relativeTime(NovelFormat.parseInstant(chapter.updatedAt))?.let { stringResource(R.string.novel_updated, it) },
        shortDate(chapter.lastPublishedAt ?: chapter.publishedAt)
            ?.takeIf { chapter.isPublished }
            ?.let { stringResource(R.string.dashboard_published_on, it) },
    ).joinToString(" · ")

/** The confirmation for a chapter action, saying what readers will see. */
@Composable
private fun ConfirmChapterAction(
    chapter: ManuscriptChapterDto,
    action: ChapterAction,
    novelPublished: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val title = chapter.title.ifBlank { stringResource(R.string.chapter_untitled) }
    val changes = Chapters.state(chapter) == ChapterState.CHANGES
    val (heading, body, confirm) =
        when (action) {
            ChapterAction.PUBLISH ->
                if (changes) {
                    Triple(
                        stringResource(R.string.confirm_publish_changes_title, title),
                        stringResource(R.string.confirm_publish_changes_body),
                        stringResource(R.string.action_publish_changes),
                    )
                } else {
                    val first = if (novelPublished) "" else "\n\n" + stringResource(R.string.confirm_publish_first)
                    Triple(
                        stringResource(R.string.confirm_publish_title, title),
                        stringResource(R.string.confirm_publish_body) + first,
                        stringResource(R.string.action_publish),
                    )
                }
            ChapterAction.UNPUBLISH ->
                Triple(
                    stringResource(R.string.confirm_unpublish_title, title),
                    stringResource(R.string.confirm_unpublish_body),
                    stringResource(R.string.action_unpublish),
                )
            ChapterAction.DELETE -> {
                val readers = if (chapter.isPublished) " " + stringResource(R.string.confirm_delete_published) else ""
                Triple(
                    stringResource(R.string.confirm_delete_chapter_title, title),
                    stringResource(R.string.confirm_delete_chapter_body) + readers,
                    stringResource(R.string.action_delete),
                )
            }
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(heading) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag(DashboardTags.CONFIRM)) {
                Text(
                    confirm,
                    color =
                        if (action ==
                            ChapterAction.DELETE
                        ) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun DashboardSnackbar(
    message: DashboardMessage?,
    hostState: SnackbarHostState,
    onShown: () -> Unit,
) {
    val text = message?.let { dashboardMessageText(it) }
    LaunchedEffect(message) {
        if (message == null || text == null) return@LaunchedEffect
        try {
            hostState.showSnackbar(text, withDismissAction = true)
        } finally {
            onShown()
        }
    }
}

@Composable
private fun dashboardMessageText(message: DashboardMessage): String =
    when (message) {
        is DashboardMessage.Done ->
            when (message.action) {
                ChapterAction.PUBLISH ->
                    if (message.changes) {
                        stringResource(R.string.dashboard_published_changes, message.title)
                    } else {
                        stringResource(R.string.dashboard_published, message.title)
                    }
                ChapterAction.UNPUBLISH -> stringResource(R.string.dashboard_unpublished, message.title)
                ChapterAction.DELETE -> stringResource(R.string.dashboard_deleted, message.title)
            }
        is DashboardMessage.ActionFailed -> {
            val what =
                when (message.action) {
                    ChapterAction.PUBLISH -> stringResource(R.string.dashboard_publish_failed, message.title)
                    ChapterAction.UNPUBLISH -> stringResource(R.string.dashboard_unpublish_failed, message.title)
                    ChapterAction.DELETE -> stringResource(R.string.dashboard_delete_failed, message.title)
                }
            "$what ${message.error.writerMessage()}"
        }
        DashboardMessage.PublishBlocked -> stringResource(R.string.publish_blocked_taken_down)
        DashboardMessage.TitleRequired -> stringResource(R.string.publish_needs_title)
        DashboardMessage.BodyRequired -> stringResource(R.string.publish_needs_body)
        is DashboardMessage.CreateFailed ->
            stringResource(R.string.dashboard_create_failed) + " " + message.error.writerMessage()
        is DashboardMessage.ReorderFailed ->
            stringResource(R.string.dashboard_reorder_failed) + " " + message.error.writerMessage()
        is DashboardMessage.Moved -> stringResource(R.string.dashboard_moved, message.title, message.position)
    }
