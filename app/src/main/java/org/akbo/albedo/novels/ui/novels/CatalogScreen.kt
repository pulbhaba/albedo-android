package org.akbo.albedo.novels.ui.novels

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.novels.CompletionStatus
import org.akbo.albedo.novels.data.novels.NovelDto
import org.akbo.albedo.novels.domain.novels.CatalogSort
import org.akbo.albedo.novels.domain.novels.GenreChoices
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.akbo.albedo.novels.ui.components.EmptyState
import org.akbo.albedo.novels.ui.components.ErrorState
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.theme.Amber1

object CatalogTags {
    const val SEARCH = "catalog-search"
    const val GENRE = "catalog-genre"
    const val STATUS = "catalog-status"
    const val SORT = "catalog-sort"
    const val LIST = "catalog-list"
    const val LOAD_MORE = "catalog-load-more"
    const val NOVEL = "catalog-novel"
}

/** Starts loading the next page this many rows before the end. */
private const val PREFETCH_ROWS = 3

/** The Novels tab: search, genre, status and sort filters, and the catalog with "load more" paging. */
@Composable
fun CatalogScreen(
    state: CatalogState,
    onSearchChange: (String) -> Unit,
    onSearch: () -> Unit,
    onGenre: (String?) -> Unit,
    onStatus: (CompletionStatus?) -> Unit,
    onSort: (CatalogSort) -> Unit,
    onClearFilters: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onOpenNovel: (NovelDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val feed = state.feed
    val listState = rememberLazyListState()
    val loadMore by rememberUpdatedState(onLoadMore)
    val canLoadMore = feed.canLoadMore
    LaunchedEffect(listState, canLoadMore) {
        if (!canLoadMore) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && last >= info.totalItemsCount - PREFETCH_ROWS
        }.collect { nearEnd -> if (nearEnd) loadMore() }
    }
    // A new search or filter starts at the top.
    LaunchedEffect(feed.generation) { listState.scrollToItem(0) }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().testTag(CatalogTags.LIST),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            CatalogHeader(state, onSearchChange, onSearch, onGenre, onStatus, onSort)
        }
        item(key = "summary") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val summary =
                    if (feed.status == ListStatus.READY) {
                        pluralStringResource(R.plurals.catalog_result_count, feed.total, feed.total)
                    } else {
                        ""
                    }
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (feed.filters.isFiltered && feed.status != ListStatus.EMPTY) {
                    TextButton(onClick = onClearFilters) { Text(stringResource(R.string.clear_filters)) }
                }
            }
        }
        when (feed.status) {
            ListStatus.LOADING -> item(key = "loading") { LoadingState(stringResource(R.string.catalog_loading)) }
            ListStatus.ERROR ->
                item(key = "error") {
                    ErrorState(
                        title = stringResource(R.string.catalog_error_title),
                        message = feed.error?.message().orEmpty(),
                        onRetry = onRetry,
                    )
                }
            ListStatus.EMPTY ->
                item(key = "empty") {
                    if (feed.filters.isFiltered) {
                        EmptyState(
                            title = stringResource(R.string.catalog_no_match_title),
                            body = stringResource(R.string.catalog_no_match_body),
                        ) {
                            OutlinedButton(onClick = onClearFilters) { Text(stringResource(R.string.clear_filters)) }
                        }
                    } else {
                        EmptyState(
                            title = stringResource(R.string.catalog_empty_title),
                            body = stringResource(R.string.catalog_empty_body),
                        )
                    }
                }
            ListStatus.READY -> {
                items(feed.items, key = { "novel-${it.id}" }) { novel ->
                    NovelRow(novel, state.genres, onClick = { onOpenNovel(novel) })
                }
                item(key = "footer") { CatalogFooter(state, onLoadMore, onRetryLoadMore) }
            }
        }
    }
}

@Composable
private fun CatalogHeader(
    state: CatalogState,
    onSearchChange: (String) -> Unit,
    onSearch: () -> Unit,
    onGenre: (String?) -> Unit,
    onStatus: (CompletionStatus?) -> Unit,
    onSort: (CatalogSort) -> Unit,
) {
    val focus = LocalFocusManager.current
    val filters = state.filters
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.area_novels),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        OutlinedTextField(
            value = state.searchText,
            onValueChange = onSearchChange,
            modifier = Modifier.fillMaxWidth().testTag(CatalogTags.SEARCH),
            label = { Text(stringResource(R.string.catalog_search_label)) },
            singleLine = true,
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
            trailingIcon =
                if (state.searchText.isNotEmpty()) {
                    {
                        IconButton(onClick = {
                            onSearchChange("")
                            onSearch()
                        }) {
                            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_search))
                        }
                    }
                } else {
                    null
                },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions =
                KeyboardActions(onSearch = {
                    onSearch()
                    focus.clearFocus()
                }),
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Hidden when the genres failed to load (Try again loads them again) or none exist.
            if (state.genres.showFilter(filters.genre)) {
                GenreFilter(state.genres, filters.genre, onGenre)
            }
            val statusOptions = listOf<CompletionStatus?>(null) + CompletionStatus.entries
            FilterDropdown(
                selectedLabel = filters.status?.label() ?: stringResource(R.string.filter_any_status),
                selected = filters.status != null,
                description = stringResource(R.string.filter_status),
                options = statusOptions.map { it to (it?.label() ?: stringResource(R.string.filter_any_status)) },
                onSelect = onStatus,
                tag = CatalogTags.STATUS,
            )
            FilterDropdown(
                selectedLabel = filters.sort.label(),
                selected = filters.sort != CatalogSort.UPDATED,
                description = stringResource(R.string.filter_sort),
                options = CatalogSort.entries.map { it to it.label() },
                onSelect = onSort,
                tag = CatalogTags.SORT,
            )
        }
    }
}

@Composable
private fun GenreFilter(
    genres: GenreChoices,
    selected: String?,
    onGenre: (String?) -> Unit,
) {
    val all = stringResource(R.string.filter_all_genres)
    val options =
        buildList<Pair<String?, String>> {
            add(null to all)
            if (selected != null && genres.items.none { it.slug == selected }) add(selected to genres.nameFor(selected))
            genres.items.forEach { add(it.slug to it.name) }
        }
    FilterDropdown(
        selectedLabel = selected?.let(genres::nameFor) ?: all,
        selected = selected != null,
        description = stringResource(R.string.filter_genre),
        options = options,
        onSelect = onGenre,
        tag = CatalogTags.GENRE,
    )
}

@Composable
private fun <T> FilterDropdown(
    selectedLabel: String,
    selected: Boolean,
    description: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    tag: String,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected,
            onClick = { expanded = true },
            label = { Text(stringResource(R.string.filter_chip_label, description, selectedLabel), maxLines = 1) },
            trailingIcon = { Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null) },
            modifier = Modifier.testTag(tag),
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}

@Composable
private fun CatalogFooter(
    state: CatalogState,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
) {
    val feed = state.feed
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        when {
            feed.loadingMore -> CircularProgressIndicator(Modifier.size(28.dp))
            feed.loadMoreError != null ->
                ErrorState(
                    title = stringResource(R.string.catalog_load_more_failed),
                    message = feed.loadMoreError.message(),
                    onRetry = onRetryLoadMore,
                )
            feed.endReached ->
                Text(
                    stringResource(R.string.catalog_end),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            feed.canLoadMore ->
                OutlinedButton(onClick = onLoadMore, modifier = Modifier.testTag(CatalogTags.LOAD_MORE)) {
                    Text(stringResource(R.string.load_more))
                }
        }
    }
}

/** A catalog row: cover, title, author, genres, completion status, chapter count and last update. */
@Composable
fun NovelRow(
    novel: NovelDto,
    genres: GenreChoices,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick).testTag(CatalogTags.NOVEL),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NovelCover(novel, modifier = Modifier.width(72.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                if (novel.genres.isNotEmpty()) {
                    Text(
                        novel.genres.joinToString(" · ") { genres.nameFor(it) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompletionBadge(novel.completion)
                    Text(
                        pluralStringResource(
                            R.plurals.chapter_count,
                            novel.publishedChapterCount,
                            novel.publishedChapterCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                novel.updatedLabel()?.let {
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

/** The author-set status as a small coloured label. */
@Composable
fun CompletionBadge(
    status: CompletionStatus,
    modifier: Modifier = Modifier,
) {
    val color =
        when (status) {
            CompletionStatus.ONGOING -> MaterialTheme.colorScheme.secondary
            CompletionStatus.COMPLETED -> MaterialTheme.colorScheme.tertiary
            CompletionStatus.HIATUS -> Amber1
        }
    Text(
        status.label(),
        style = MaterialTheme.typography.labelMedium,
        color = color,
        modifier = modifier,
    )
}
