package org.akbo.albedo.novels.ui.writer

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import org.akbo.albedo.novels.domain.writer.LeaveState
import org.akbo.albedo.novels.domain.writer.NovelFormDone
import org.akbo.albedo.novels.platform.CoverImageReader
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

@Serializable
data class ChapterEditorRoute(
    val novelId: String,
    val chapterId: String,
)

/**
 * The My novels area (`ROLE_EDITOR`): the writer's novels, the new novel form, each novel's page and
 * its settings, and the chapter editor, on the area's own back stack. It lives inside the area the shell guards, so reader-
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
                val viewModel =
                    viewModel {
                        NovelDashboardViewModel(
                            novelId,
                            container.manuscripts(),
                            container.draftCopies,
                            container.username(),
                        )
                    }
                val state by viewModel.state.collectAsStateWithLifecycle()
                val cover by viewModel.cover.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onShown() }
                LaunchedEffect(state.openChapter) {
                    // A new chapter opens in the editor once.
                    val chapterId = state.openChapter ?: return@LaunchedEffect
                    viewModel.chapterOpened()
                    navController.navigate(ChapterEditorRoute(novelId, chapterId))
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
                    onOpenChapter = { navController.navigate(ChapterEditorRoute(novelId, it)) },
                    ownerCover = cover.ownerImage,
                )
            }
            composable<ManuscriptSettingsRoute> { entry ->
                NovelForm(container, navController, novelId = entry.toRoute<ManuscriptSettingsRoute>().novelId)
            }
            composable<ChapterEditorRoute> { entry ->
                val route = entry.toRoute<ChapterEditorRoute>()
                val viewModel =
                    viewModel {
                        ChapterEditorViewModel(
                            novelId = route.novelId,
                            chapterId = route.chapterId,
                            manuscripts = container.manuscripts(),
                            copies = container.draftCopies,
                            // Signed in to get here; an empty name only keys copies nobody else reads.
                            username = container.username().orEmpty(),
                        )
                    }
                val state by viewModel.state.collectAsStateWithLifecycle()
                // Backgrounding keeps a copy on the device and saves.
                LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onBackground() }
                LaunchedEffect(state.leave) {
                    if (state.leave == LeaveState.LEFT) navController.popBackStack()
                }
                ChapterEditorScreen(
                    state = state,
                    onBack = viewModel::leave,
                    onRetryLoad = viewModel::retryLoad,
                    onTitle = viewModel::editTitle,
                    onTitleFocus = viewModel::titleFocus,
                    onBody = viewModel::editBody,
                    onRetrySave = viewModel::retrySave,
                    onRestore = viewModel::restore,
                    onDiscardCopy = viewModel::discardCopy,
                    onRetryCopies = viewModel::retryCopies,
                    onKeepMine = viewModel::keepMine,
                    onLoadSaved = viewModel::loadSaved,
                    onPublish = viewModel::publish,
                    onUnpublish = viewModel::unpublish,
                    onConfirm = viewModel::confirm,
                    onDismissConfirm = viewModel::dismissConfirm,
                    onLeaveAnyway = viewModel::leaveAnyway,
                    onStay = viewModel::stay,
                    onMessageShown = viewModel::dismissMessage,
                )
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
    val context = LocalContext.current.applicationContext
    val viewModel =
        viewModel {
            NovelFormViewModel(
                novelId,
                container.manuscripts(),
                container.genres,
            ) { uri -> CoverImageReader.read(context, uri) }
        }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val cover by viewModel.cover.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val savedText = stringResource(R.string.novel_form_saved)
    val coverText = cover.message?.text()
    LaunchedEffect(cover.message) {
        if (coverText == null) return@LaunchedEffect
        try {
            snackbar.showSnackbar(coverText, withDismissAction = true)
        } finally {
            viewModel.coverMessageShown()
        }
    }
    LaunchedEffect(state.done) {
        when (val done = state.done) {
            null -> Unit
            is NovelFormDone.Created ->
                navController.navigate(ManuscriptRoute(done.novelId)) {
                    popUpTo<NewManuscriptRoute> { inclusive = true }
                }
            NovelFormDone.Deleted -> {
                // The novel is gone: so are its unsaved chapter copies on this device.
                val username = container.username()
                if (novelId != null && username != null) container.draftCopies.clearNovel(username, novelId)
                navController.popBackStack<MyNovelsRoute>(inclusive = false)
            }
            NovelFormDone.Saved -> {
                viewModel.doneHandled()
                snackbar.showSnackbar(savedText, withDismissAction = true)
            }
        }
    }
    val novel = state.novel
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
        coverSection =
            if (novel != null) {
                {
                    CoverSection(
                        novel = novel,
                        state = cover,
                        onPick = viewModel::pickCover,
                        onCancel = viewModel::cancelCover,
                        onRemove = viewModel::removeCover,
                    )
                }
            } else {
                null
            },
    )
}
