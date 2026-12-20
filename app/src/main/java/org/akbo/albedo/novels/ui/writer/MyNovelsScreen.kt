package org.akbo.albedo.novels.ui.writer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.akbo.albedo.novels.domain.novels.NovelFormat
import org.akbo.albedo.novels.domain.writer.MyNovelsState
import org.akbo.albedo.novels.ui.components.EmptyState
import org.akbo.albedo.novels.ui.components.ErrorState
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone
import org.akbo.albedo.novels.ui.novels.relativeTime

object MyNovelsTags {
    const val LIST = "my-novels-list"
    const val NOVEL = "my-novels-novel"
    const val NEW_NOVEL = "my-novels-new"
    const val REFRESH_FAILED = "my-novels-refresh-failed"
    const val LOAD_MORE = "my-novels-load-more"
}

/**
 * My novels: the writer's own novels with Draft/Published, chapter counts, last update and the
 * Taken down badge. Loading, empty (with how writing works) and error states are distinct; a failed
 * refresh keeps the list with a notice.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyNovelsScreen(
    state: MyNovelsState,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onDismissRefreshError: () -> Unit,
    onNewNovel: () -> Unit,
    onOpenNovel: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag(MyNovelsTags.LIST),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") { Header(showNew = state.status == ListStatus.READY, onNewNovel = onNewNovel) }
            state.refreshError?.let { error ->
                item(key = "refresh-failed") {
                    Notice(
                        title = stringResource(R.string.my_novels_refresh_failed_title),
                        text = error.writerMessage(),
                        tone = NoticeTone.WARNING,
                        modifier = Modifier.testTag(MyNovelsTags.REFRESH_FAILED),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = onRefresh) { Text(stringResource(R.string.action_try_again)) }
                            TextButton(onClick = onDismissRefreshError) { Text(stringResource(R.string.action_close)) }
                        }
                    }
                }
            }
            when (state.status) {
                ListStatus.LOADING -> item(key = "loading") { LoadingState(stringResource(R.string.my_novels_loading)) }
                ListStatus.ERROR ->
                    item(key = "error") {
                        ErrorState(
                            title = stringResource(R.string.my_novels_error_title),
                            message = state.error?.writerMessage().orEmpty(),
                            onRetry = onRetry,
                        )
                    }
                ListStatus.EMPTY -> item(key = "empty") { FirstNovel(onNewNovel) }
                ListStatus.READY -> {
                    items(state.items, key = { it.id }) { novel -> NovelRow(novel, onOpen = { onOpenNovel(novel.id) }) }
                    if (state.items.size < state.total || state.loadMoreError != null) {
                        item(key = "load-more") { LoadMore(state, onLoadMore) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(
    showNew: Boolean,
    onNewNovel: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.area_my_novels),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(R.string.my_novels_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (showNew) {
            Button(onClick = onNewNovel, modifier = Modifier.testTag(MyNovelsTags.NEW_NOVEL)) {
                Text(stringResource(R.string.my_novels_new))
            }
        }
    }
}

/** The empty state explains how writing works. */
@Composable
private fun FirstNovel(onNewNovel: () -> Unit) {
    EmptyState(
        title = stringResource(R.string.my_novels_empty_title),
        body =
            listOf(
                stringResource(R.string.my_novels_empty_step_setup),
                stringResource(R.string.my_novels_empty_step_write),
                stringResource(R.string.my_novels_empty_step_publish),
            ).joinToString("\n\n"),
    ) {
        Button(onClick = onNewNovel, modifier = Modifier.testTag(MyNovelsTags.NEW_NOVEL)) {
            Text(stringResource(R.string.my_novels_empty_action))
        }
    }
}

@Composable
private fun NovelRow(
    novel: ManuscriptDto,
    onOpen: () -> Unit,
) {
    val openLabel = stringResource(R.string.my_novels_open, novel.title)
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(MyNovelsTags.NOVEL)
                .clickable(onClickLabel = openLabel, onClick = onOpen),
    ) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ManuscriptCover(novel, modifier = Modifier.width(64.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    novel.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                NovelStatusBadges(novel)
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
                relativeTime(NovelFormat.parseInstant(novel.updatedAt))?.let {
                    Text(
                        stringResource(R.string.novel_updated, it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun LoadMore(
    state: MyNovelsState,
    onLoadMore: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.loadMoreError?.let {
            Text(
                it.writerMessage(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (state.loadingMore) {
            CircularProgressIndicator()
        } else {
            OutlinedButton(onClick = onLoadMore, modifier = Modifier.testTag(MyNovelsTags.LOAD_MORE)) {
                Text(stringResource(if (state.loadMoreError != null) R.string.action_try_again else R.string.load_more))
            }
        }
    }
}
