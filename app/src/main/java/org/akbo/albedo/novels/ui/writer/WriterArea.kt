package org.akbo.albedo.novels.ui.writer

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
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
import org.akbo.albedo.novels.domain.writer.NovelFormDone
import org.akbo.albedo.novels.ui.novels.LocalNovelsBaseUrl

@Serializable
object MyNovelsRoute

@Serializable
object NewManuscriptRoute

@Serializable
data class ManuscriptRoute(
    val novelId: String,
)

@Serializable
data class ManuscriptSettingsRoute(
    val novelId: String,
)

/**
 * The My novels area (`ROLE_EDITOR`): the writer's novels, the new novel form, each novel's page and
 * its settings, on the area's own back stack. It lives inside the area the shell guards, so reader-
 * and admin-only accounts never reach it. Every request carries the session the screen was opened in.
 */
@Composable
fun WriterArea(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    CompositionLocalProvider(LocalNovelsBaseUrl provides container.config.novelsBaseUrl) {
        NavHost(navController = navController, startDestination = MyNovelsRoute, modifier = modifier) {
            composable<MyNovelsRoute> {
                val viewModel = viewModel { MyNovelsViewModel(container.manuscripts()) }
                val state by viewModel.state.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onShown() }
                MyNovelsScreen(
                    state = state,
                    onRetry = viewModel::retry,
                    onRefresh = viewModel::refresh,
                    onLoadMore = viewModel::loadMore,
                    onDismissRefreshError = viewModel::dismissRefreshError,
                    onNewNovel = { navController.navigate(NewManuscriptRoute) },
                    onOpenNovel = { navController.navigate(ManuscriptRoute(it)) },
                )
            }
            composable<NewManuscriptRoute> { NovelForm(container, navController, novelId = null) }
            composable<ManuscriptRoute> { entry ->
                val novelId = entry.toRoute<ManuscriptRoute>().novelId
                val viewModel = viewModel { NovelDashboardViewModel(novelId, container.manuscripts()) }
                val state by viewModel.state.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onShown() }
                LaunchedEffect(state.openChapter) {
                    // The chapter editor arrives with the next change; the new chapter shows in the list.
                    if (state.openChapter != null) viewModel.chapterOpened()
                }
                NovelDashboardScreen(
                    state = state,
                    onBack = { navController.popBackStack() },
                    onRetry = viewModel::retry,
                    onRefresh = viewModel::refresh,
                    onSettings = { navController.navigate(ManuscriptSettingsRoute(novelId)) },
                    onNewChapter = viewModel::newChapter,
                    onMove = viewModel::move,
                    onAction = viewModel::act,
                    onMessageShown = viewModel::dismissMessage,
                    onDismissRefreshError = viewModel::dismissRefreshError,
                )
            }
            composable<ManuscriptSettingsRoute> { entry ->
                NovelForm(container, navController, novelId = entry.toRoute<ManuscriptSettingsRoute>().novelId)
            }
        }
    }
}

@Composable
private fun NovelForm(
    container: AppContainer,
    navController: NavHostController,
    novelId: String?,
) {
    val viewModel = viewModel { NovelFormViewModel(novelId, container.manuscripts(), container.genres) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val savedText = stringResource(R.string.novel_form_saved)
    LaunchedEffect(state.done) {
        when (val done = state.done) {
            null -> Unit
            is NovelFormDone.Created ->
                navController.navigate(ManuscriptRoute(done.novelId)) {
                    popUpTo<NewManuscriptRoute> { inclusive = true }
                }
            NovelFormDone.Deleted -> navController.popBackStack<MyNovelsRoute>(inclusive = false)
            NovelFormDone.Saved -> {
                viewModel.doneHandled()
                snackbar.showSnackbar(savedText, withDismissAction = true)
            }
        }
    }
    NovelFormScreen(
        state = state,
        onBack = { navController.popBackStack() },
        onRetry = viewModel::retry,
        onRetryGenres = viewModel::retryGenres,
        onEdit = viewModel::edit,
        onSubmit = viewModel::submit,
        onTagInput = viewModel::editTagInput,
        onCommitTags = viewModel::commitTags,
        confirmsDelete = viewModel::confirmsDelete,
        onDelete = viewModel::delete,
        onDismissDeleteError = viewModel::dismissDeleteError,
        snackbarHostState = snackbar,
    )
}
