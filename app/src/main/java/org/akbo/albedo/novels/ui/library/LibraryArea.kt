package org.akbo.albedo.novels.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.serialization.Serializable
import org.akbo.albedo.novels.AppContainer
import org.akbo.albedo.novels.domain.novels.LibraryNavigation
import org.akbo.albedo.novels.ui.novels.LocalNovelsBaseUrl
import org.akbo.albedo.novels.ui.novels.NovelRoute
import org.akbo.albedo.novels.ui.novels.ReaderRoute
import org.akbo.albedo.novels.ui.novels.novelPageAndReader

@Serializable
object LibraryRoute

/**
 * The Library area: the library list, and the novel page and reader opened from it on the area's
 * own back stack. Like the Novels area it lives inside the area the shell guards (`ROLE_USER`).
 */
@Composable
fun LibraryArea(
    container: AppContainer,
    onBrowseNovels: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    CompositionLocalProvider(LocalNovelsBaseUrl provides container.config.novelsBaseUrl) {
        NavHost(navController = navController, startDestination = LibraryRoute, modifier = modifier) {
            composable<LibraryRoute> {
                val viewModel =
                    viewModel { LibraryViewModel(container.novels, container.session.currentGeneration()) }
                val state by viewModel.state.collectAsStateWithLifecycle()
                // Back from the novel page or another tab, changes made there (or on another device) show.
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onShown() }
                // Leaving ends the Undo offer, so a removed novel never comes back later on its own.
                LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onLeft() }
                LaunchedEffect(state.navigation) {
                    val target = state.navigation ?: return@LaunchedEffect
                    viewModel.navigationHandled()
                    when (target) {
                        is LibraryNavigation.OpenReader ->
                            navController.navigate(ReaderRoute(target.novelId, target.chapterId))
                        is LibraryNavigation.OpenNovel -> navController.navigate(NovelRoute(target.novelId))
                    }
                }
                LibraryScreen(
                    state = state,
                    onRetry = viewModel::retry,
                    onRefresh = viewModel::refresh,
                    onOpenNovel = { navController.navigate(NovelRoute(it)) },
                    onContinue = { item, chapterId ->
                        // A place this device saved that has not reached the server yet is newer.
                        val unsent = container.progressSync.unsent(item.novel.id)?.chapterId
                        navController.navigate(ReaderRoute(item.novel.id, unsent ?: chapterId))
                    },
                    onStart = viewModel::startReading,
                    onRemove = viewModel::remove,
                    onUndo = viewModel::undo,
                    onUndoDismissed = viewModel::dismissUndo,
                    onMessageShown = viewModel::dismissMessage,
                    onDismissRefreshError = viewModel::dismissRefreshError,
                    onBrowseNovels = onBrowseNovels,
                )
            }
            novelPageAndReader(container, navController)
        }
    }
}
