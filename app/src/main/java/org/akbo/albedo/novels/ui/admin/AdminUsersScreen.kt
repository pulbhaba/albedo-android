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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.admin.AdminUserDto
import org.akbo.albedo.novels.data.admin.UserFilters
import org.akbo.albedo.novels.domain.admin.AdminRole
import org.akbo.albedo.novels.domain.admin.AdminRules
import org.akbo.albedo.novels.domain.admin.PagedListState
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.akbo.albedo.novels.ui.components.EmptyState
import org.akbo.albedo.novels.ui.components.ErrorState
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone

object AdminUsersTags {
    const val LIST = "admin-users-list"
    const val SEARCH = "admin-users-search"
    const val USER = "admin-users-user"
    const val COUNT = "admin-users-count"
    const val REFRESH_FAILED = "admin-users-refresh-failed"
    const val LOAD_MORE = "admin-users-load-more"
    const val CLEAR_FILTERS = "admin-users-clear-filters"
}

private const val SEARCH_DEBOUNCE_MS = 300L

/**
 * Users: search by username, name or email, filter by role and enabled, and open an account.
 * Loading, empty (with or without filters) and error states are distinct; a failed refresh keeps the
 * list with a notice. The list shows how many accounts match in all.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AdminUsersSection(
    state: PagedListState<AdminUserDto, UserFilters>,
    onFilters: (UserFilters) -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onDismissRefreshError: () -> Unit,
    onOpenUser: (String) -> Unit,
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
            modifier = Modifier.fillMaxSize().testTag(AdminUsersTags.LIST),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                AdminHeader(
                    title = stringResource(R.string.admin_users_title),
                    description = stringResource(R.string.admin_users_intro),
                )
            }
            item(key = "filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(AdminRules.MAX_USER_QUERY) },
                        label = { Text(stringResource(R.string.admin_users_search)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onFilters(filters.copy(query = query.trim())) }),
                        modifier = Modifier.fillMaxWidth().testTag(AdminUsersTags.SEARCH),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = state.filters.role == null,
                            onClick = { onFilters(state.filters.copy(role = null)) },
                            label = { Text(stringResource(R.string.admin_users_all_roles)) },
                        )
                        AdminRole.entries.forEach { role ->
                            FilterChip(
                                selected = state.filters.role == role.wire,
                                onClick = { onFilters(state.filters.copy(role = role.wire)) },
                                label = { Text(role.label()) },
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            null to R.string.admin_users_any_enabled,
                            true to R.string.admin_users_enabled_only,
                            false to R.string.admin_users_disabled_only,
                        ).forEach { (value, label) ->
                            FilterChip(
                                selected = state.filters.enabled == value,
                                onClick = { onFilters(state.filters.copy(enabled = value)) },
                                label = { Text(stringResource(label)) },
                            )
                        }
                    }
                }
            }
            state.refreshError?.let { error ->
                item(key = "refresh-failed") {
                    Notice(
                        title = stringResource(R.string.admin_users_refresh_failed),
                        text = error.adminMessage(),
                        tone = NoticeTone.WARNING,
                        modifier = Modifier.testTag(AdminUsersTags.REFRESH_FAILED),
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
                    item(key = "loading") { LoadingState(stringResource(R.string.admin_users_loading)) }
                ListStatus.ERROR ->
                    item(key = "error") {
                        ErrorState(
                            title = stringResource(R.string.admin_users_error),
                            message = state.error?.adminMessage().orEmpty(),
                            onRetry = onRetry,
                        )
                    }
                ListStatus.EMPTY ->
                    item(key = "empty") {
                        if (state.filters.isFiltered) {
                            EmptyState(
                                title = stringResource(R.string.admin_users_no_match),
                                body = stringResource(R.string.admin_users_no_match_body),
                            ) {
                                TextButton(
                                    onClick = {
                                        query = ""
                                        onFilters(UserFilters())
                                    },
                                    modifier = Modifier.testTag(AdminUsersTags.CLEAR_FILTERS),
                                ) { Text(stringResource(R.string.admin_clear_filters)) }
                            }
                        } else {
                            EmptyState(
                                title = stringResource(R.string.admin_users_empty),
                                body = stringResource(R.string.admin_users_empty_body),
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
                                    .testTag(AdminUsersTags.COUNT)
                                    .semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    items(state.items, key = { it.username }) { user ->
                        UserRow(user, onOpen = { onOpenUser(user.username) })
                    }
                    if (state.hasMore || state.loadMoreError != null) {
                        item(key = "load-more") {
                            LoadMoreFooter(
                                loading = state.loadingMore,
                                error = state.loadMoreError?.adminMessage(),
                                onLoadMore = onLoadMore,
                                testTag = AdminUsersTags.LOAD_MORE,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UserRow(
    user: AdminUserDto,
    onOpen: () -> Unit,
) {
    val openLabel = stringResource(R.string.admin_users_manage, user.username)
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(AdminUsersTags.USER)
                .clickable(onClickLabel = openLabel, onClick = onOpen),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                user.username,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            user.name?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                user.emailAddress?.takeIf { it.isNotBlank() } ?: stringResource(R.string.admin_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            UserBadges(user)
        }
    }
}

/** Role badges, or No roles; Enabled or Disabled; Locked. */
@Composable
fun UserBadges(user: AdminUserDto) {
    BadgeRow {
        val roles = AdminRole.entries.filter { it.wire in user.roles }
        if (roles.isEmpty()) {
            ToneBadge(stringResource(R.string.admin_no_roles), BadgeTone.WARNING)
        }
        roles.forEach { ToneBadge(it.label(), BadgeTone.NEUTRAL) }
        if (user.enabled) {
            ToneBadge(stringResource(R.string.admin_enabled), BadgeTone.GOOD)
        } else {
            ToneBadge(stringResource(R.string.admin_disabled), BadgeTone.BAD)
        }
        if (user.locked) ToneBadge(stringResource(R.string.admin_locked), BadgeTone.WARNING)
    }
}
