package org.akbo.albedo.novels.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.admin.AdminUserDto
import org.akbo.albedo.novels.domain.admin.AdminError
import org.akbo.albedo.novels.domain.admin.AdminRole
import org.akbo.albedo.novels.domain.admin.UserChange
import org.akbo.albedo.novels.domain.admin.UserDetailState
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.writer.PageStatus
import org.akbo.albedo.novels.ui.components.EmptyState
import org.akbo.albedo.novels.ui.components.ErrorState
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone

object AdminUserTags {
    const val OWN_ACCOUNT = "admin-user-own"
    const val ENABLED = "admin-user-enabled"
    const val CHANGE_ERROR = "admin-user-change-error"
    const val CONFIRM = "admin-user-confirm"
    const val REFRESH_FAILED = "admin-user-refresh-failed"

    fun role(role: AdminRole) = "admin-user-role-${role.name.lowercase()}"
}

/**
 * One account: a switch per role and Account enabled. Each switch shows the service's answer, not
 * an optimistic change; while one change is saving every switch waits. Removing the administrator
 * role and disabling ask first. A refused change shows the service's message under its switch.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminUserScreen(
    username: String,
    state: UserDetailState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onChange: (UserChange) -> Unit,
    onConfirm: () -> Unit,
    onDismissConfirm: () -> Unit,
    onDismissRefreshError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(username, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.admin_all_users))
                    }
                },
            )
        },
    ) { padding ->
        val user = state.user
        when {
            state.status == PageStatus.LOADING ->
                LoadingState(stringResource(R.string.admin_user_loading), Modifier.padding(padding))
            state.status == PageStatus.ERROR || user == null ->
                Column(Modifier.padding(padding).padding(16.dp)) {
                    if (state.error == ContentError.NotFound) {
                        EmptyState(
                            title = stringResource(R.string.admin_user_not_found),
                            body = stringResource(R.string.admin_user_not_found_body, username),
                        ) { Button(onClick = onBack) { Text(stringResource(R.string.admin_back_to_users)) } }
                    } else {
                        ErrorState(
                            title = stringResource(R.string.admin_user_error),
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
                    UserDetail(state, user, onChange, onRefresh, onDismissRefreshError)
                }
        }
    }
    val confirming = state.confirming
    val user = state.user
    if (confirming != null && user != null) {
        ConfirmUserChange(user.username, confirming, onConfirm, onDismissConfirm)
    }
}

@Composable
private fun UserDetail(
    state: UserDetailState,
    user: AdminUserDto,
    onChange: (UserChange) -> Unit,
    onRefresh: () -> Unit,
    onDismissRefreshError: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                user.username,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            user.name?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            UserBadges(user)
        }
        state.refreshError?.let { error ->
            Notice(
                title = stringResource(R.string.admin_user_refresh_failed),
                text = error.adminMessage(),
                tone = NoticeTone.WARNING,
                modifier = Modifier.testTag(AdminUserTags.REFRESH_FAILED),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onRefresh) { Text(stringResource(R.string.action_try_again)) }
                    TextButton(onClick = onDismissRefreshError) { Text(stringResource(R.string.action_close)) }
                }
            }
        }
        if (state.ownAccount) {
            Notice(
                title = stringResource(R.string.admin_own_account_title),
                text = stringResource(R.string.admin_own_account_body),
                tone = NoticeTone.WARNING,
                modifier = Modifier.testTag(AdminUserTags.OWN_ACCOUNT),
            )
        }
        SectionCard(
            title = stringResource(R.string.admin_roles_title),
            subtitle = stringResource(R.string.admin_roles_subtitle),
        ) {
            AdminRole.entries.forEach { role ->
                val change = UserChange.Role(role, granted = !state.hasRole(role))
                ChangeSwitch(
                    label = role.label(),
                    detail = role.grants(),
                    accessibilityLabel = stringResource(R.string.admin_role_switch, role.label(), user.username),
                    checked = state.hasRole(role),
                    saving = (state.saving as? UserChange.Role)?.role == role,
                    enabled = state.saving == null && state.confirming == null,
                    error = state.changeError?.takeIf { (it.change as? UserChange.Role)?.role == role }?.error,
                    onToggle = { onChange(change) },
                    testTag = AdminUserTags.role(role),
                )
            }
        }
        SectionCard(
            title = stringResource(R.string.admin_enabled_title),
            subtitle =
                listOfNotNull(
                    stringResource(R.string.admin_enabled_subtitle),
                    if (user.locked) stringResource(R.string.admin_locked_note) else null,
                ).joinToString(" "),
        ) {
            ChangeSwitch(
                label = stringResource(R.string.admin_enabled_title),
                detail = null,
                accessibilityLabel = stringResource(R.string.admin_enabled_switch, user.username),
                checked = user.enabled,
                saving = state.saving is UserChange.Enabled,
                enabled = state.saving == null && state.confirming == null,
                error = state.changeError?.takeIf { it.change is UserChange.Enabled }?.error,
                onToggle = { onChange(UserChange.Enabled(!user.enabled)) },
                testTag = AdminUserTags.ENABLED,
            )
        }
        Notice(text = stringResource(R.string.admin_changes_apply_later))
        SectionCard(title = stringResource(R.string.admin_details_title), subtitle = null) {
            val none = stringResource(R.string.admin_none)
            Detail(stringResource(R.string.admin_detail_email), user.emailAddress?.takeIf { it.isNotBlank() } ?: none)
            Detail(stringResource(R.string.admin_detail_name), user.name ?: none)
            Detail(stringResource(R.string.admin_detail_created), adminDateTime(user.createdTime) ?: none)
            Detail(stringResource(R.string.admin_detail_updated), adminDateTime(user.lastUpdatedTime) ?: none)
        }
    }
}

@Composable
fun SectionCard(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

@Composable
fun Detail(
    label: String,
    value: String,
) {
    Column(modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * A switch row that only reflects [checked] from the service. The whole row toggles; TalkBack reads
 * [accessibilityLabel], which names the account.
 */
@Composable
private fun ChangeSwitch(
    label: String,
    detail: String?,
    accessibilityLabel: String,
    checked: Boolean,
    saving: Boolean,
    enabled: Boolean,
    error: AdminError?,
    onToggle: () -> Unit,
    testTag: String,
) {
    val savingText = stringResource(R.string.admin_saving)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(testTag)
                    .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = { onToggle() })
                    .semantics {
                        contentDescription = accessibilityLabel
                        if (saving) stateDescription = savingText
                    }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                detail?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (saving) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            // The row handles the tap, so the switch itself is display only.
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
        error?.let {
            Text(
                it.message(stringResource(R.string.admin_change_failed)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier =
                    Modifier
                        .testTag(AdminUserTags.CHANGE_ERROR)
                        .semantics { liveRegion = LiveRegionMode.Assertive },
            )
        }
    }
}

@Composable
private fun ConfirmUserChange(
    username: String,
    change: UserChange,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val (title, body, action) =
        when (change) {
            is UserChange.Role ->
                Triple(
                    stringResource(R.string.admin_confirm_remove_admin_title),
                    stringResource(R.string.admin_confirm_remove_admin_body, username),
                    stringResource(R.string.admin_confirm_remove_admin_action),
                )
            is UserChange.Enabled ->
                Triple(
                    stringResource(R.string.admin_confirm_disable_title),
                    stringResource(R.string.admin_confirm_disable_body, username),
                    stringResource(R.string.admin_confirm_disable_action),
                )
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag(AdminUserTags.CONFIRM)) {
                Text(action, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
