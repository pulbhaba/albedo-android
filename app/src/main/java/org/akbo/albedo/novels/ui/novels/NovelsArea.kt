package org.akbo.albedo.novels.ui.novels

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable
import org.akbo.albedo.novels.AppContainer

@Serializable
object CatalogRoute

@Serializable
data class NovelRoute(
    val novelId: String,
)

@Serializable
data class ReaderRoute(
    val novelId: String,
    val chapterId: String,
)

/**
 * The Novels area: catalog, novel page and reader. It lives inside the area the shell guards, so
 * accounts without `ROLE_USER` never reach any of these screens.
 */
@Composable
fun NovelsArea(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    CompositionLocalProvider(LocalNovelsBaseUrl provides container.config.novelsBaseUrl) {
        NavHost(navController = navController, startDestination = CatalogRoute, modifier = modifier) {
            composable<CatalogRoute> {
                val viewModel = viewModel { CatalogViewModel(container.novels, container.genres) }
                val state by viewModel.state.collectAsStateWithLifecycle()
                CatalogScreen(
                    state = state,
                    onSearchChange = viewModel::updateSearch,
                    onSearch = viewModel::applySearch,
                    onGenre = viewModel::setGenre,
                    onStatus = viewModel::setStatus,
                    onSort = viewModel::setSort,
                    onClearFilters = viewModel::clearFilters,
                    onRetry = viewModel::retry,
                    onLoadMore = viewModel::loadMore,
                    onRetryLoadMore = viewModel::retryLoadMore,
                    onOpenNovel = { navController.navigate(NovelRoute(it.id)) },
                )
            }
            novelPageAndReader(container, navController)
        }
    }
}

/**
 * The novel page and the reader, shared by the Novels and Library areas so each keeps its own back
 * stack.
 */
fun NavGraphBuilder.novelPageAndReader(
    container: AppContainer,
    navController: NavHostController,
) {
    composable<NovelRoute> { entry ->
        val route = entry.toRoute<NovelRoute>()
        val viewModel =
            viewModel {
                NovelViewModel(
                    route.novelId,
                    container.novels,
                    container.genres,
                    container.progressSync,
                    container.session.currentGeneration(),
                )
            }
        val state by viewModel.state.collectAsStateWithLifecycle()
        // Back from the reader, "Continue reading" follows the place just read.
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshProgress() }
        NovelScreen(
            state = state,
            onBack = { navController.popBackStack() },
            onRetry = viewModel::load,
            onOpenChapter = { navController.navigate(ReaderRoute(route.novelId, it)) },
            onToggleLibrary = viewModel::toggleLibrary,
        )
    }
    composable<ReaderRoute> { entry ->
        val route = entry.toRoute<ReaderRoute>()
        val viewModel =
            viewModel {
                ReaderViewModel(
                    route.novelId,
                    route.chapterId,
                    container.novels,
                    container.progressSync,
                    container.readerSettings,
                )
            }
        val state by viewModel.state.collectAsStateWithLifecycle()
        ReaderScreen(
            state = state,
            onBack = { navController.popBackStack() },
            onOpenChapter = viewModel::open,
            onRetry = viewModel::retry,
            onRetryContents = viewModel::loadContents,
            onUserScrolled = viewModel::onUserScrolled,
            onBackground = viewModel::onBackground,
            onSettingsChange = viewModel::updateSettings,
        )
    }
}
