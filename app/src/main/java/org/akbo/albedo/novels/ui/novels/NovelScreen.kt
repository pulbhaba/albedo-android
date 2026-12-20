package org.akbo.albedo.novels.ui.novels

import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.novels.NovelDto
import org.akbo.albedo.novels.data.novels.PublishedChapterDto
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.ui.components.EmptyState
import org.akbo.albedo.novels.ui.components.ErrorState
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone
import org.akbo.albedo.novels.ui.components.formatCount

object NovelTags {
    const val PRIMARY_ACTION = "novel-primary-action"
    const val LIBRARY_TOGGLE = "novel-library-toggle"
    const val CHAPTER = "novel-chapter"
    const val NOT_FOUND = "novel-not-found"
    const val LIST = "novel-list"
}

/** The novel page: cover, metadata, Start/Continue reading, the library toggle and the table of contents. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovelScreen(
    state: NovelState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenChapter: (String) -> Unit,
    onToggleLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.novel?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        val novel = state.novel
        Column(Modifier.padding(padding).fillMaxSize()) {
            when {
                state.loading && novel == null -> LoadingState(stringResource(R.string.novel_loading))
                state.error == ContentError.NotFound ->
                    EmptyState(
                        title = stringResource(R.string.novel_not_found_title),
                        body = stringResource(R.string.novel_not_found_body),
                        modifier = Modifier.testTag(NovelTags.NOT_FOUND),
                    ) {
                        Button(onClick = onBack) { Text(stringResource(R.string.browse_novels)) }
                    }
                state.error != null ->
                    ErrorState(
                        title = stringResource(R.string.novel_error_title),
                        message = state.error.message(),
                        onRetry = onRetry,
                        modifier = Modifier.padding(16.dp),
                    )
                novel != null -> NovelContent(state, novel, onOpenChapter, onToggleLibrary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NovelContent(
    state: NovelState,
    novel: NovelDto,
    onOpenChapter: (String) -> Unit,
    onToggleLibrary: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag(NovelTags.LIST),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "header") {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                NovelCover(novel, large = true, described = true, modifier = Modifier.width(112.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompletionBadge(novel.completion)
                    Text(
                        novel.title,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        stringResource(R.string.by_author, novel.authorLabel()),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item(key = "stats") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NovelStats(state, novel)
                if (novel.genres.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        novel.genres.forEach { slug ->
                            // A label, not a control: genres are not links on mobile.
                            Text(
                                state.genres.nameFor(slug),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier =
                                    Modifier
                                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
        item(key = "actions") { NovelActions(state, onOpenChapter, onToggleLibrary) }
        item(key = "synopsis") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.synopsis_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                val synopsis = novel.synopsis?.trim().orEmpty()
                if (synopsis.isNotEmpty()) {
                    // Plain text: line breaks are kept, nothing is parsed as markup.
                    Text(synopsis, style = MaterialTheme.typography.bodyLarge)
                } else {
                    Text(
                        stringResource(R.string.synopsis_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (novel.tags.isNotEmpty()) {
            item(key = "tags") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    novel.tags.forEach { tag ->
                        Text(
                            stringResource(R.string.tag_label, tag),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
            }
        }
        item(key = "toc-header") {
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        stringResource(R.string.toc_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        pluralStringResource(R.plurals.chapter_count, state.chapters.size, state.chapters.size),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(Modifier.padding(top = 8.dp))
            }
        }
        if (state.chapters.isEmpty()) {
            item(key = "toc-empty") {
                EmptyState(
                    title = stringResource(R.string.toc_empty_title),
                    body =
                        stringResource(
                            if (state.inLibrary) R.string.toc_empty_in_library else R.string.toc_empty_not_in_library,
                        ),
                )
            }
        } else {
            items(state.chapters, key = { "chapter-${it.chapterId}" }) { chapter ->
                ChapterRow(
                    chapter = chapter,
                    lastRead = chapter.chapterId == state.progress?.chapterId,
                    current = false,
                    onClick = { onOpenChapter(chapter.chapterId) },
                )
            }
        }
    }
}

@Composable
private fun NovelStats(
    state: NovelState,
    novel: NovelDto,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Stat(
            stringResource(R.string.novel_stat_chapters),
            formatCount(state.chapters.size.takeIf { it > 0 } ?: novel.publishedChapterCount),
        )
        Stat(stringResource(R.string.novel_stat_libraries), formatCount(state.favoriteCount))
        novel.updatedLabel()?.let { Stat(stringResource(R.string.novel_stat_updated), it) }
    }
}

@Composable
private fun Stat(
    label: String,
    value: String,
) {
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun NovelActions(
    state: NovelState,
    onOpenChapter: (String) -> Unit,
    onToggleLibrary: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.target?.let { target ->
            Button(
                onClick = { onOpenChapter(target.chapter.chapterId) },
                modifier = Modifier.fillMaxWidth().testTag(NovelTags.PRIMARY_ACTION),
            ) {
                Text(
                    if (target.resume) {
                        stringResource(R.string.continue_reading, target.chapter.number)
                    } else {
                        stringResource(R.string.start_reading)
                    },
                )
            }
        }
        OutlinedButton(
            onClick = onToggleLibrary,
            enabled = !state.libraryBusy,
            modifier = Modifier.fillMaxWidth().testTag(NovelTags.LIBRARY_TOGGLE),
        ) {
            when {
                state.libraryBusy ->
                    CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
                state.inLibrary ->
                    Icon(painterResource(R.drawable.ic_check), null, Modifier.padding(end = 8.dp).size(18.dp))
            }
            Text(stringResource(if (state.inLibrary) R.string.in_library else R.string.add_to_library))
        }
        if (state.inLibrary && !state.libraryBusy) {
            Text(
                stringResource(R.string.in_library_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.libraryFailedAdding?.let { adding ->
            Notice(
                text = stringResource(if (adding) R.string.library_add_failed else R.string.library_remove_failed),
                tone = NoticeTone.ERROR,
            )
        }
    }
}

/** A table-of-contents row: number, title, "Last read" marker and publication date. */
@Composable
fun ChapterRow(
    chapter: PublishedChapterDto,
    lastRead: Boolean,
    current: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    mutedColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 12.dp, horizontal = 4.dp)
                .testTag(NovelTags.CHAPTER),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            chapter.number.toString(),
            style = MaterialTheme.typography.bodyMedium,
            color = mutedColor,
            modifier = Modifier.widthIn(min = 32.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                chapter.title.ifBlank { stringResource(R.string.untitled_chapter) },
                style = if (current) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge,
                color = if (current) MaterialTheme.colorScheme.primary else contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (lastRead && !current) {
                Text(stringResource(R.string.last_read), style = MaterialTheme.typography.bodySmall, color = mutedColor)
            }
        }
        shortDate(chapter.publishedAt)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = mutedColor)
        }
    }
}
