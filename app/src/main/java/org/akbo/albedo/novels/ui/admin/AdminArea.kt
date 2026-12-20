package org.akbo.albedo.novels.ui.admin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable
import org.akbo.albedo.novels.AppContainer
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.domain.admin.AdminUpdates
import org.akbo.albedo.novels.domain.admin.PendingRequestsCounter
import org.akbo.albedo.novels.ui.novels.LocalNovelsBaseUrl

@Serializable
object AdminHomeRoute

@Serializable
data class AdminUserRoute(
    val username: String,
)

@Serializable
data class ModeratedNovelRoute(
    val novelId: String,
)

@Serializable
data class ModeratedChapterRoute(
    val novelId: String,
    val chapterId: String,
)

/** The sections of the Admin area, in tab order. */
enum class AdminSection {
    USERS,
    REQUESTS,
    NOVELS,
    GENRES,
}

object AdminTags {
    fun section(section: AdminSection) = "admin-section-${section.name.lowercase()}"
}

/**
 * The Admin area (`ROLE_ADMIN`): Users, Writer requests, Novels (moderation) and Genres on the area's
 * own back stack. It lives
 * inside the area the shell guards, so accounts without the administrator role never reach it, and
 * it shows no reader or writer content. Every request carries the session the screen was opened in.
 * [pending] is the shell's pending writer request count, kept in step with resolutions here.
 */
@Composable
fun AdminArea(
    container: AppContainer,
    pending: PendingRequestsCounter,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val pendingCount by pending.count.collectAsStateWithLifecycle()
    val updates = remember { AdminUpdates() }
    // New writer requests arrive while the app is open: count them again whenever Admin shows.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { pending.load() }
    CompositionLocalProvider(LocalNovelsBaseUrl provides container.config.novelsBaseUrl) {
        NavHost(navController = navController, startDestination = AdminHomeRoute, modifier = modifier) {
            composable<AdminHomeRoute> {
                var section by rememberSaveable { mutableStateOf(AdminSection.USERS) }
                AdminHome(section = section, pendingCount = pendingCount, onSection = { section = it }) { current ->
                    when (current) {
                        AdminSection.USERS -> {
                            val viewModel = viewModel { AdminUsersViewModel(container.admin(), updates) }
                            val state by viewModel.state.collectAsStateWithLifecycle()
                            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onShown() }
                            AdminUsersSection(
                                state = state,
                                onFilters = viewModel::setFilters,
                                onRetry = viewModel::retry,
                                onRefresh = viewModel::refresh,
                                onLoadMore = viewModel::loadMore,
                                onDismissRefreshError = viewModel::dismissRefreshError,
                                onOpenUser = { navController.navigate(AdminUserRoute(it)) },
                            )
                        }
                        AdminSection.REQUESTS -> {
                            val viewModel =
                                viewModel {
                                    WriterRequestsViewModel(container.admin()) { count ->
                                        if (count != null) pending.set(count) else pending.load()
                                    }
                                }
                            val state by viewModel.state.collectAsStateWithLifecycle()
                            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onShown() }
                            WriterRequestsSection(
                                state = state,
                                pendingCount = pendingCount,
                                onFilter = viewModel::setFilter,
                                onRetry = viewModel::retry,
                                onRefresh = viewModel::refresh,
                                onApprove = viewModel::approve,
                                onReject = viewModel::reject,
                                onReason = viewModel::editReason,
                                onSubmit = viewModel::submit,
                                onCancel = viewModel::cancel,
                                onDismissMessage = viewModel::dismissMessage,
                                onDismissRefreshError = viewModel::dismissRefreshError,
                            )
                        }
                        AdminSection.NOVELS -> {
                            val viewModel = viewModel { ModeratedNovelsViewModel(container.moderation(), updates) }
                            val state by viewModel.state.collectAsStateWithLifecycle()
                            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onShown() }
                            ModeratedNovelsSection(
                                state = state,
                                onFilters = viewModel::setFilters,
                                onRetry = viewModel::retry,
                                onRefresh = viewModel::refresh,
                                onLoadMore = viewModel::loadMore,
                                onDismissRefreshError = viewModel::dismissRefreshError,
                                onOpenNovel = { navController.navigate(ModeratedNovelRoute(it)) },
                            )
                        }
                        AdminSection.GENRES -> {
                            val viewModel = viewModel { GenresViewModel(container.moderation()) }
                            val state by viewModel.state.collectAsStateWithLifecycle()
                            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onShown() }
                            GenresSection(
                                state = state,
                                onName = viewModel::editName,
                                onSlug = viewModel::editSlug,
                                onAdd = viewModel::add,
                                onStartRename = viewModel::startRename,
                                onRename = viewModel::editRename,
                                onSaveRename = viewModel::saveRename,
                                onCancelRename = viewModel::cancelRename,
                                onRetired = viewModel::setRetired,
                                onConfirmRetire = viewModel::confirmRetire,
                                onDismissRetire = viewModel::dismissRetire,
                                onRetry = viewModel::retry,
                                onRefresh = viewModel::refresh,
                                onDismissDone = viewModel::doneShown,
                                onDismissRowError = viewModel::dismissRowError,
                                onDismissRefreshError = viewModel::dismissRefreshError,
                            )
                        }
                    }
                }
            }
            composable<AdminUserRoute> { entry ->
                val username = entry.toRoute<AdminUserRoute>().username
                val viewModel =
                    viewModel {
                        AdminUserViewModel(username, container.username(), container.admin()) { user ->
                            updates.userChanged(user)
                            // Granting Writer approves the account's pending writer request on the service.
                            pending.load()
                        }
                    }
                val state by viewModel.state.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onShown() }
                AdminUserScreen(
                    username = username,
                    state = state,
                    onBack = { navController.popBackStack() },
                    onRetry = viewModel::retry,
                    onRefresh = viewModel::refresh,
                    onChange = viewModel::request,
                    onConfirm = viewModel::confirm,
                    onDismissConfirm = viewModel::dismissConfirm,
                    onDismissRefreshError = viewModel::dismissRefreshError,
                )
            }
            composable<ModeratedNovelRoute> { entry ->
                val novelId = entry.toRoute<ModeratedNovelRoute>().novelId
                val viewModel =
                    viewModel { ModeratedNovelViewModel(novelId, container.moderation(), updates::novelChanged) }
                val state by viewModel.state.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onShown() }
                ModeratedNovelScreen(
                    state = state,
                    onBack = { navController.popBackStack() },
                    onRetry = viewModel::retry,
                    onRefresh = viewModel::refresh,
                    onTakedown = viewModel::openTakedown,
                    onRestore = viewModel::openRestore,
                    onReason = viewModel::editReason,
                    onConfirm = viewModel::confirm,
                    onDismissDialog = viewModel::dismissDialog,
                    onDoneShown = viewModel::doneShown,
                    onDismissRefreshError = viewModel::dismissRefreshError,
                    onOpenChapter = { navController.navigate(ModeratedChapterRoute(novelId, it)) },
                )
            }
            composable<ModeratedChapterRoute> { entry ->
                val route = entry.toRoute<ModeratedChapterRoute>()
                val viewModel =
                    viewModel { ModeratedChapterViewModel(route.novelId, route.chapterId, container.moderation()) }
                val state by viewModel.state.collectAsStateWithLifecycle()
                ModeratedChapterScreen(
                    state = state,
                    onBack = { navController.popBackStack() },
                    onRetry = viewModel::retry,
                    // The route names the chapter shown, so it is restored after process death.
                    onPrevious = {
                        state.chapter?.previousChapterId?.let { navController.openChapter(route.novelId, it) }
                    },
                    onNext = { state.chapter?.nextChapterId?.let { navController.openChapter(route.novelId, it) } },
                )
            }
        }
    }
}

/** Replaces the chapter on screen with another one of the same novel (Previous, Next). */
private fun NavHostController.openChapter(
    novelId: String,
    chapterId: String,
) = navigate(ModeratedChapterRoute(novelId, chapterId)) {
    popUpTo<ModeratedChapterRoute> { inclusive = true }
}

/** The section tabs over the selected section. Writer requests shows the pending count. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminHome(
    section: AdminSection,
    pendingCount: Int?,
    onSection: (AdminSection) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (AdminSection) -> Unit,
) {
    Column(modifier = modifier.fillMaxSize()) {
        PrimaryScrollableTabRow(selectedTabIndex = section.ordinal, edgePadding = 0.dp) {
            AdminSection.entries.forEach { entry ->
                val label = entry.label()
                val count = pendingCount?.takeIf { entry == AdminSection.REQUESTS && it > 0 }
                val description =
                    count?.let { label + ", " + pluralStringResource(R.plurals.admin_pending_count, it, it) }
                Tab(
                    selected = section == entry,
                    onClick = { onSection(entry) },
                    modifier =
                        Modifier
                            .testTag(AdminTags.section(entry))
                            .then(
                                if (description !=
                                    null
                                ) {
                                    Modifier.semantics { contentDescription = description }
                                } else {
                                    Modifier
                                },
                            ),
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, maxLines = 1)
                            // Beside the label, not over it, so the label stays readable.
                            if (count !=
                                null
                            ) {
                                Badge(modifier = Modifier.padding(start = 6.dp)) { Text(count.toString()) }
                            }
                        }
                    },
                )
            }
        }
        content(section)
    }
}

@Composable
fun AdminSection.label(): String =
    stringResource(
        when (this) {
            AdminSection.USERS -> R.string.admin_users_title
            AdminSection.REQUESTS -> R.string.admin_requests_title
            AdminSection.NOVELS -> R.string.admin_novels_title
            AdminSection.GENRES -> R.string.admin_genres_title
        },
    )
