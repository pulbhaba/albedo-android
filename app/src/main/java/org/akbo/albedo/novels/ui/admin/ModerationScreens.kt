package org.akbo.albedo.novels.ui.admin

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.annotation.PluralsRes
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.admin.ModeratedChapterDto
import org.akbo.albedo.novels.data.admin.ModeratedNovelDto
import org.akbo.albedo.novels.data.admin.NovelFilters
import org.akbo.albedo.novels.data.admin.NovelModerationDto
import org.akbo.albedo.novels.domain.admin.AdminError
import org.akbo.albedo.novels.domain.admin.AdminRules
import org.akbo.albedo.novels.domain.admin.ModeratedChapterState
import org.akbo.albedo.novels.domain.admin.ModeratedNovelState
import org.akbo.albedo.novels.domain.admin.ModerationDialog
import org.akbo.albedo.novels.domain.admin.ModerationDone
import org.akbo.albedo.novels.domain.admin.ModerationProblem
import org.akbo.albedo.novels.domain.admin.ModerationRules
import org.akbo.albedo.novels.domain.admin.PagedListState
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.akbo.albedo.novels.domain.novels.NovelFormat
import org.akbo.albedo.novels.domain.novels.Reader
import org.akbo.albedo.novels.domain.writer.PageStatus
import org.akbo.albedo.novels.ui.components.EmptyState
import org.akbo.albedo.novels.ui.components.ErrorState
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone
import org.akbo.albedo.novels.ui.novels.NovelCover
import org.akbo.albedo.novels.ui.novels.label
import org.akbo.albedo.novels.ui.novels.relativeTime
import org.akbo.albedo.novels.ui.novels.shortDate

object ModerationTags {
    const val LIST = "moderation-list"
    const val SEARCH = "moderation-search"
    const val NOVEL = "moderation-novel"
    const val COUNT = "moderation-count"
    const val LOAD_MORE = "moderation-load-more"
    const val CLEAR_FILTERS = "moderation-clear-filters"
    const val REFRESH_FAILED = "moderation-refresh-failed"
    const val TAKE_DOWN = "moderation-take-down"
    const val RESTORE = "moderation-restore"
    const val CHANGE_REASON = "moderation-change-reason"
    const val REASON = "moderation-reason"
    const val CONFIRM = "moderation-confirm"
    const val ACTION_ERROR = "moderation-action-error"
    const val CHAPTER = "moderation-chapter"
    const val PREVIOUS = "moderation-previous"
    const val NEXT = "moderation-next"
    const val DETAIL = "moderation-detail"
}

private const val SEARCH_DEBOUNCE_MS = 300L

/**
 * Novels for moderation: every novel published at least once, searchable by title, author or ID
 * and filtered by state, with the total. Loading, empty (with or without filters) and error states
 * are distinct; a failed refresh keeps the list.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ModeratedNovelsSection(
    state: PagedListState<ModeratedNovelDto, NovelFilters>,
    onFilters: (NovelFilters) -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onDismissRefreshError: () -> Unit,
    onOpenNovel: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf(state.filters.query) }
    val filters by rememberUpdatedState(state.filters)
    val sendFilters by rememberUpdatedState(onFilters)
    LaunchedEffect(query) {
        if (query.trim() == filters.query) return@LaunchedEffect
        delay(SEARCH_DEBOUNCE_MS)
        sendFilters(filters.copy(query = query.trim()))
    }
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag(ModerationTags.LIST),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                AdminHeader(
                    title = stringResource(R.string.admin_novels_title),
                    description = stringResource(R.string.admin_novels_intro),
                )
            }
            item(key = "filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(ModerationRules.MAX_NOVEL_QUERY) },
                        label = { Text(stringResource(R.string.admin_novels_search)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onFilters(filters.copy(query = query.trim())) }),
                        modifier = Modifier.fillMaxWidth().testTag(ModerationTags.SEARCH),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            null to R.string.admin_novels_all_states,
                            NovelModerationDto.PUBLISHED to R.string.admin_state_published,
                            NovelModerationDto.TAKEN_DOWN to R.string.admin_state_taken_down,
                        ).forEach { (value, label) ->
                            FilterChip(
                                selected = state.filters.state == value,
                                onClick = { onFilters(state.filters.copy(state = value)) },
                                label = { Text(stringResource(label)) },
                            )
                        }
                    }
                }
            }
            state.refreshError?.let { error ->
                item(key = "refresh-failed") {
                    Notice(
                        title = stringResource(R.string.admin_novels_refresh_failed),
                        text = error.adminMessage(),
                        tone = NoticeTone.WARNING,
                        modifier = Modifier.testTag(ModerationTags.REFRESH_FAILED),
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
                    item(key = "loading") { LoadingState(stringResource(R.string.admin_novels_loading)) }
                ListStatus.ERROR ->
                    item(key = "error") {
                        ErrorState(
                            title = stringResource(R.string.admin_novels_error),
                            message = state.error?.adminMessage().orEmpty(),
                            onRetry = onRetry,
                        )
                    }
                ListStatus.EMPTY ->
                    item(key = "empty") {
                        if (state.filters.isFiltered) {
                            EmptyState(
                                title = stringResource(R.string.admin_novels_no_match),
                                body = stringResource(R.string.admin_novels_no_match_body),
                            ) {
                                TextButton(
                                    onClick = {
                                        query = ""
                                        onFilters(NovelFilters())
                                    },
                                    modifier = Modifier.testTag(ModerationTags.CLEAR_FILTERS),
                                ) { Text(stringResource(R.string.admin_clear_filters)) }
                            }
                        } else {
                            EmptyState(
                                title = stringResource(R.string.admin_novels_empty),
                                body = stringResource(R.string.admin_novels_empty_body),
                            )
                        }
                    }
                ListStatus.READY -> {
                    item(key = "count") {
                        Text(
                            stringResource(R.string.admin_showing_of, state.items.size, state.total),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier =
                                Modifier
                                    .testTag(ModerationTags.COUNT)
                                    .semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    items(state.items, key = { it.id }) { novel ->
                        ModeratedNovelRow(novel, onOpen = { onOpenNovel(novel.id) })
                    }
                    if (state.hasMore || state.loadMoreError != null) {
                        item(key = "load-more") {
                            LoadMoreFooter(
                                loading = state.loadingMore,
                                error = state.loadMoreError?.adminMessage(),
                                onLoadMore = onLoadMore,
                                testTag = ModerationTags.LOAD_MORE,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeratedNovelRow(
    novel: ModeratedNovelDto,
    onOpen: () -> Unit,
) {
    val openLabel = stringResource(R.string.admin_novels_open, novel.title)
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(ModerationTags.NOVEL)
                .clickable(onClickLabel = openLabel, onClick = onOpen),
    ) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ModeratedCover(novel, Modifier.width(56.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    novel.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    novel.author ?: stringResource(R.string.unknown_author),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BadgeRow { ModerationBadge(novel.moderation) }
                Text(
                    listOfNotNull(
                        pluralStringResource(
                            R.plurals.chapter_count,
                            novel.publishedChapterCount,
                            novel.publishedChapterCount,
                        ),
                        pluralStringResource(R.plurals.admin_favorite_count, novel.favoriteCount, novel.favoriteCount),
                        relativeTime(NovelFormat.parseInstant(novel.updatedAt))?.let {
                            stringResource(R.string.novel_updated, it)
                        },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A taken-down novel's public cover answers `404`, so only its initials are shown. */
@Composable
private fun ModeratedCover(
    novel: ModeratedNovelDto,
    modifier: Modifier = Modifier,
) = NovelCover(
    id = novel.id,
    title = novel.title,
    coverImageUrl = novel.coverImageUrl.takeUnless { novel.isTakenDown },
    coverUrl = novel.coverUrl,
    modifier = modifier,
)

@Composable
fun ModerationBadge(moderation: NovelModerationDto) {
    if (moderation.isTakenDown) {
        ToneBadge(stringResource(R.string.admin_state_taken_down), BadgeTone.BAD)
    } else {
        ToneBadge(stringResource(R.string.admin_state_published), BadgeTone.GOOD)
    }
}

/**
 * One novel for moderation: the moderation state with reason, time and acting administrator; Take
 * down, Change reason or Restore, each confirmed; the published chapters (never drafts); details.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModeratedNovelScreen(
    state: ModeratedNovelState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onTakedown: () -> Unit,
    onRestore: () -> Unit,
    onReason: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismissDialog: () -> Unit,
    onDoneShown: () -> Unit,
    onDismissRefreshError: () -> Unit,
    onOpenChapter: (String) -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val doneText = state.done?.let { doneText(it) }
    LaunchedEffect(state.done) {
        if (doneText == null) return@LaunchedEffect
        try {
            snackbarHostState.showSnackbar(doneText, withDismissAction = true)
        } finally {
            onDoneShown()
        }
    }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(state.novel?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.admin_all_novels))
                    }
                },
            )
        },
    ) { padding ->
        val novel = state.novel
        when {
            state.status == PageStatus.LOADING ->
                LoadingState(stringResource(R.string.admin_novel_loading), Modifier.padding(padding))
            state.status == PageStatus.ERROR || novel == null ->
                Column(Modifier.padding(padding).padding(16.dp)) {
                    if (state.error == ContentError.NotFound) {
                        EmptyState(
                            title = stringResource(R.string.admin_novel_not_found),
                            body = stringResource(R.string.admin_novel_not_found_body),
                        ) { Button(onClick = onBack) { Text(stringResource(R.string.admin_back_to_novels)) } }
                    } else {
                        ErrorState(
                            title = stringResource(R.string.admin_novel_error),
                            message = state.error?.adminMessage().orEmpty(),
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
                    NovelDetail(state, novel, onTakedown, onRestore, onRefresh, onDismissRefreshError, onOpenChapter)
                }
        }
    }
    val novel = state.novel
    when (val dialog = state.dialog) {
        null -> Unit
        is ModerationDialog.Takedown ->
            if (novel != null) TakedownDialog(novel, dialog, state, onReason, onConfirm, onDismissDialog)
        ModerationDialog.Restore ->
            if (novel != null) RestoreDialog(novel, state, onConfirm, onDismissDialog)
    }
}

@Composable
private fun doneText(done: ModerationDone): String =
    stringResource(
        when (done) {
            ModerationDone.TAKEN_DOWN -> R.string.admin_novel_taken_down_done
            ModerationDone.REASON_CHANGED -> R.string.admin_novel_reason_changed_done
            ModerationDone.RESTORED -> R.string.admin_novel_restored_done
        },
    )

@Composable
private fun NovelDetail(
    state: ModeratedNovelState,
    novel: ModeratedNovelDto,
    onTakedown: () -> Unit,
    onRestore: () -> Unit,
    onRefresh: () -> Unit,
    onDismissRefreshError: () -> Unit,
    onOpenChapter: (String) -> Unit,
) {
    val chapters = novel.chapters.orEmpty()
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag(ModerationTags.DETAIL),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "header") {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ModeratedCover(novel, Modifier.width(72.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        novel.title,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        stringResource(
                            R.string.admin_novel_by,
                            novel.author ?: stringResource(R.string.unknown_author),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    BadgeRow {
                        ModerationBadge(novel.moderation)
                        ToneBadge(novel.completion.label(), BadgeTone.NEUTRAL)
                    }
                }
            }
        }
        state.refreshError?.let { error ->
            item(key = "refresh-failed") {
                Notice(
                    title = stringResource(R.string.admin_novel_refresh_failed),
                    text = error.adminMessage(),
                    tone = NoticeTone.WARNING,
                    modifier = Modifier.testTag(ModerationTags.REFRESH_FAILED),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onRefresh) { Text(stringResource(R.string.action_try_again)) }
                        TextButton(onClick = onDismissRefreshError) { Text(stringResource(R.string.action_close)) }
                    }
                }
            }
        }
        item(key = "moderation") { ModerationCard(novel, state, onTakedown, onRestore) }
        item(key = "chapters-title") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.admin_novel_chapters),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(R.string.admin_novel_chapters_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (chapters.isEmpty()) {
            item(key = "no-chapters") {
                EmptyState(
                    title = stringResource(R.string.admin_novel_no_chapters),
                    body = stringResource(R.string.admin_novel_no_chapters_body),
                )
            }
        } else {
            items(chapters, key = { "chapter-${it.chapterId}" }) { chapter ->
                ChapterRow(chapter, onOpen = { onOpenChapter(chapter.chapterId) })
            }
        }
        item(key = "details") { NovelDetails(novel) }
    }
}

@Composable
private fun ModerationCard(
    novel: ModeratedNovelDto,
    state: ModeratedNovelState,
    onTakedown: () -> Unit,
    onRestore: () -> Unit,
) {
    val moderation = novel.moderation
    val by = moderation.by?.takeIf { it.isNotBlank() }
    val at = adminDateTime(moderation.at)
    val summary =
        when {
            moderation.isTakenDown && by != null && at != null ->
                stringResource(R.string.admin_moderation_taken_down_by, by, at)
            moderation.isTakenDown -> stringResource(R.string.admin_moderation_taken_down)
            by != null && at != null -> stringResource(R.string.admin_moderation_restored_by, by, at)
            else -> stringResource(R.string.admin_moderation_never)
        }
    val busy = state.acting || state.dialog != null
    SectionCard(title = stringResource(R.string.admin_moderation_title), subtitle = null) {
        Text(summary, style = MaterialTheme.typography.bodyMedium)
        if (moderation.isTakenDown) {
            moderation.reason?.takeIf { it.isNotBlank() }?.let {
                Notice(title = stringResource(R.string.admin_moderation_reason), text = it, tone = NoticeTone.ERROR)
            }
        }
        Text(
            stringResource(
                when (moderation.isTakenDown) {
                    true -> R.string.admin_moderation_taken_down_help
                    false -> R.string.admin_moderation_published_help
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (moderation.isTakenDown) {
            val restoreLabel = stringResource(R.string.admin_novel_restore_for, novel.title)
            val changeLabel = stringResource(R.string.admin_novel_change_reason_for, novel.title)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onRestore,
                    enabled = !busy,
                    modifier = Modifier.testTag(ModerationTags.RESTORE).semantics { contentDescription = restoreLabel },
                ) { Text(stringResource(R.string.admin_novel_restore)) }
                OutlinedButton(
                    onClick = onTakedown,
                    enabled = !busy,
                    modifier =
                        Modifier.testTag(ModerationTags.CHANGE_REASON).semantics { contentDescription = changeLabel },
                ) { Text(stringResource(R.string.admin_novel_change_reason)) }
            }
        } else {
            val takeDownLabel = stringResource(R.string.admin_novel_take_down_for, novel.title)
            Button(
                onClick = onTakedown,
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag(ModerationTags.TAKE_DOWN).semantics { contentDescription = takeDownLabel },
            ) { Text(stringResource(R.string.admin_novel_take_down)) }
        }
    }
}

@Composable
private fun ChapterRow(
    chapter: ModeratedChapterDto,
    onOpen: () -> Unit,
) {
    val title = chapter.title.ifBlank { stringResource(R.string.chapter_untitled) }
    val openLabel = stringResource(R.string.admin_chapter_open, chapter.number, title)
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(ModerationTags.CHAPTER)
                .clickable(onClickLabel = openLabel, onClick = onOpen),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(R.string.admin_chapter_title, chapter.number, title),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            shortDate(chapter.publishedAt)?.let {
                Text(
                    stringResource(R.string.dashboard_published_on, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NovelDetails(novel: ModeratedNovelDto) {
    val none = stringResource(R.string.admin_none)
    SectionCard(title = stringResource(R.string.admin_details_title), subtitle = null) {
        Detail(stringResource(R.string.admin_detail_novel_id), novel.id)
        Detail(stringResource(R.string.admin_detail_author_id), novel.authorId ?: none)
        Detail(stringResource(R.string.admin_detail_isbn), novel.isbn?.takeIf { it.isNotBlank() } ?: none)
        Detail(
            stringResource(R.string.admin_detail_genres),
            novel.genres.joinToString(", ") { NovelFormat.slugInWords(it) }.ifEmpty { none },
        )
        Detail(stringResource(R.string.admin_detail_tags), novel.tags.joinToString(", ").ifEmpty { none })
        Detail(
            stringResource(R.string.admin_detail_counts),
            listOf(
                pluralStringResource(R.plurals.chapter_count, novel.publishedChapterCount, novel.publishedChapterCount),
                pluralStringResource(R.plurals.admin_favorite_count, novel.favoriteCount, novel.favoriteCount),
            ).joinToString(" · "),
        )
        Detail(
            stringResource(R.string.admin_detail_latest_chapter),
            adminDateTime(novel.latestChapterPublishedAt) ?: none,
        )
        Detail(stringResource(R.string.admin_detail_created), adminDateTime(novel.createdAt) ?: none)
        Detail(stringResource(R.string.admin_detail_updated), adminDateTime(novel.updatedAt) ?: none)
        Detail(stringResource(R.string.admin_detail_synopsis), novel.synopsis?.takeIf { it.isNotBlank() } ?: none)
    }
}

@Composable
private fun ModerationProblem.text(): String =
    when (this) {
        ModerationProblem.REASON_REQUIRED -> stringResource(R.string.admin_reason_required)
        ModerationProblem.REASON_TOO_LONG -> limitText(R.plurals.admin_reason_too_long, ModerationRules.MAX_REASON)
        ModerationProblem.REASON_INVISIBLE -> stringResource(R.string.admin_reason_invisible)
        ModerationProblem.NAME_REQUIRED -> stringResource(R.string.admin_genre_name_required)
        ModerationProblem.NAME_TOO_LONG ->
            limitText(R.plurals.admin_genre_name_too_long, ModerationRules.MAX_GENRE_NAME)
        ModerationProblem.NAME_INVISIBLE -> stringResource(R.string.admin_genre_name_invisible)
        ModerationProblem.SLUG_REQUIRED -> stringResource(R.string.admin_genre_slug_required)
        ModerationProblem.SLUG_TOO_LONG -> limitText(R.plurals.admin_genre_slug_too_long, ModerationRules.MAX_SLUG)
        ModerationProblem.SLUG_FORMAT -> stringResource(R.string.admin_genre_slug_format)
    }

/** A limit message such as "Keep the name to 60 characters or fewer", in the plural form of [limit]. */
@Composable
private fun limitText(
    @PluralsRes id: Int,
    limit: Int,
): String = pluralStringResource(id, limit, limit)

/** The text of a moderation rule problem, shared with the genre screen. */
@Composable
fun moderationProblemText(problem: ModerationProblem): String = problem.text()

@Composable
private fun TakedownDialog(
    novel: ModeratedNovelDto,
    dialog: ModerationDialog.Takedown,
    state: ModeratedNovelState,
    onReason: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val problem = dialog.problem?.text()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (dialog.changing) {
                    stringResource(R.string.admin_takedown_change_title)
                } else {
                    stringResource(R.string.admin_takedown_title, novel.title)
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.admin_takedown_body))
                OutlinedTextField(
                    value = dialog.reason,
                    onValueChange = onReason,
                    label = { Text(stringResource(R.string.admin_moderation_reason)) },
                    placeholder = { Text(stringResource(R.string.admin_takedown_placeholder)) },
                    enabled = !state.acting,
                    isError = problem != null,
                    supportingText = {
                        Text(
                            problem
                                ?: stringResource(
                                    R.string.admin_count_of,
                                    AdminRules.length(dialog.reason.trim()),
                                    ModerationRules.MAX_REASON,
                                ),
                        )
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag(ModerationTags.REASON)
                            .then(if (problem != null) Modifier.semantics { error(problem) } else Modifier),
                )
                ActionError(state, R.string.admin_takedown_failed)
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !state.acting,
                modifier = Modifier.testTag(ModerationTags.CONFIRM),
            ) {
                Text(
                    stringResource(
                        when {
                            state.acting -> R.string.admin_saving
                            dialog.changing -> R.string.admin_takedown_save_reason
                            else -> R.string.admin_novel_take_down
                        },
                    ),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.acting) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun RestoreDialog(
    novel: ModeratedNovelDto,
    state: ModeratedNovelState,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.admin_restore_title, novel.title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.admin_restore_body))
                ActionError(state, R.string.admin_restore_failed)
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !state.acting,
                modifier = Modifier.testTag(ModerationTags.CONFIRM),
            ) {
                Text(stringResource(if (state.acting) R.string.admin_saving else R.string.admin_novel_restore))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.acting) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun ActionError(
    state: ModeratedNovelState,
    fallback: Int,
) {
    val error = state.actionError ?: return
    val text =
        when {
            error == AdminError.NotFound -> stringResource(R.string.admin_novel_gone)
            // The service refused the reason (length or characters); said in the app's language.
            (error as? AdminError.Refused)?.status == BAD_REQUEST -> stringResource(R.string.admin_reason_refused)
            else -> error.message(stringResource(fallback))
        }
    Text(
        text,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.testTag(ModerationTags.ACTION_ERROR).semantics { liveRegion = LiveRegionMode.Assertive },
    )
}

/** A published chapter for an administrator, with Previous and Next; plain text, never HTML. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModeratedChapterScreen(
    state: ModeratedChapterState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chapter = state.chapter
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        chapter?.novelTitle ?: stringResource(R.string.admin_novel),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.admin_back_to_novel))
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.status == PageStatus.LOADING ->
                LoadingState(stringResource(R.string.admin_chapter_loading), Modifier.padding(padding))
            state.status == PageStatus.ERROR || chapter == null ->
                Column(Modifier.padding(padding).padding(16.dp)) {
                    if (state.error == ContentError.NotFound) {
                        EmptyState(
                            title = stringResource(R.string.admin_chapter_not_found),
                            body = stringResource(R.string.admin_chapter_not_found_body),
                        ) { Button(onClick = onBack) { Text(stringResource(R.string.admin_back_to_novel)) } }
                    } else {
                        ErrorState(
                            title = stringResource(R.string.admin_chapter_error),
                            message = state.error?.adminMessage().orEmpty(),
                            onRetry = onRetry,
                        )
                    }
                }
            else -> {
                val paragraphs = Reader.paragraphs(chapter.body)
                val title = chapter.title.ifBlank { stringResource(R.string.chapter_untitled) }
                LazyColumn(
                    modifier = Modifier.padding(padding).fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "title") {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                stringResource(R.string.admin_chapter_title, chapter.number, title),
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.semantics { heading() },
                            )
                            chapter.wordCount?.let {
                                Text(
                                    pluralStringResource(R.plurals.writer_word_count, it, it),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (paragraphs.isEmpty()) {
                        item(key = "empty") { Text(stringResource(R.string.admin_chapter_no_text)) }
                    } else {
                        items(paragraphs.size, key = { "p$it" }) { index ->
                            Text(paragraphs[index], style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    item(key = "navigation") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onPrevious,
                                enabled = chapter.previousChapterId != null,
                                modifier = Modifier.testTag(ModerationTags.PREVIOUS),
                            ) { Text(stringResource(R.string.admin_chapter_previous)) }
                            OutlinedButton(
                                onClick = onNext,
                                enabled = chapter.nextChapterId != null,
                                modifier = Modifier.testTag(ModerationTags.NEXT),
                            ) { Text(stringResource(R.string.admin_chapter_next)) }
                        }
                    }
                }
            }
        }
    }
}

private const val BAD_REQUEST = 400
