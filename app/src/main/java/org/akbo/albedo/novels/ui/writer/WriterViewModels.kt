package org.akbo.albedo.novels.ui.writer

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.novels.GenreCache
import org.akbo.albedo.novels.data.novels.ManuscriptsRepository
import org.akbo.albedo.novels.domain.writer.ChapterAction
import org.akbo.albedo.novels.domain.writer.ChapterEditorController
import org.akbo.albedo.novels.domain.writer.CoverController
import org.akbo.albedo.novels.domain.writer.CoverPhase
import org.akbo.albedo.novels.domain.writer.CoverState
import org.akbo.albedo.novels.domain.writer.DashboardState
import org.akbo.albedo.novels.domain.writer.DraftKeys
import org.akbo.albedo.novels.domain.writer.EditorState
import org.akbo.albedo.novels.domain.writer.LocalCopies
import org.akbo.albedo.novels.domain.writer.MyNovelsController
import org.akbo.albedo.novels.domain.writer.MyNovelsState
import org.akbo.albedo.novels.domain.writer.NovelDashboardController
import org.akbo.albedo.novels.domain.writer.NovelForm
import org.akbo.albedo.novels.domain.writer.NovelFormController
import org.akbo.albedo.novels.domain.writer.NovelFormState
import org.akbo.albedo.novels.domain.writer.PickedImage

/** My novels. [manuscripts] carries the session the screen was opened in. */
class MyNovelsViewModel(
    manuscripts: ManuscriptsRepository,
) : ViewModel() {
    private val controller = MyNovelsController(viewModelScope) { offset -> manuscripts.novels(offset) }

    val state: StateFlow<MyNovelsState> = controller.state

    init {
        controller.load()
    }

    fun retry() = controller.load()

    fun refresh() = controller.refresh(userRefresh = true)

    /** Back from a novel or another tab: changes made there show. */
    fun onShown() = controller.refresh(userRefresh = false)

    fun loadMore() = controller.loadMore()

    fun dismissRefreshError() = controller.dismissRefreshError()
}

/** One novel's page for its author: details and chapters. */
class NovelDashboardViewModel(
    novelId: String,
    manuscripts: ManuscriptsRepository,
    copies: LocalCopies? = null,
    username: String? = null,
) : ViewModel() {
    private val controller =
        NovelDashboardController(
            scope = viewModelScope,
            novelId = novelId,
            loadNovel = manuscripts::novel,
            loadChapters = manuscripts::chapters,
            createChapter = { id -> manuscripts.createChapter(id) },
            reorder = manuscripts::reorder,
            publish = manuscripts::publish,
            unpublish = manuscripts::unpublish,
            deleteChapter = manuscripts::deleteChapter,
            onChapterDeleted = { chapterId ->
                if (copies != null && username != null) copies.clearChapter(DraftKeys.of(username, novelId, chapterId))
            },
        )

    val state: StateFlow<DashboardState> = controller.state

    /** Only for the author's cover preview of an unpublished novel (bearer route). */
    private val covers =
        CoverController(
            scope = viewModelScope,
            upload = { _, _, _ -> error("The novel page does not upload covers") },
            remove = { error("The novel page does not remove covers") },
            reloadNovel = { manuscripts.novel(novelId) },
            ownerCover = { manuscripts.ownerCover(novelId) },
            onNovel = {},
        )

    val cover: StateFlow<CoverState> = covers.state

    init {
        controller.load()
        viewModelScope.launch {
            controller.state.map { it.novel }.distinctUntilChanged().collect { novel ->
                novel?.let(covers::refreshPreview)
            }
        }
    }

    fun retry() = controller.load()

    fun refresh() = controller.refresh(userRefresh = true)

    fun onShown() = controller.refresh(userRefresh = false)

    fun newChapter() = controller.newChapter()

    fun chapterOpened() = controller.chapterOpened()

    fun move(
        chapterId: String,
        delta: Int,
    ) = controller.move(chapterId, delta)

    fun act(
        chapterId: String,
        action: ChapterAction,
    ) = controller.act(chapterId, action)

    fun dismissMessage() = controller.dismissMessage()

    fun dismissRefreshError() = controller.dismissRefreshError()
}

/** New novel (no [novelId]) or novel settings, with the cover upload in settings. */
class NovelFormViewModel(
    novelId: String?,
    manuscripts: ManuscriptsRepository,
    genres: GenreCache,
    private val readImage: suspend (Uri) -> PickedImage,
) : ViewModel() {
    private val controller =
        NovelFormController(
            scope = viewModelScope,
            novelId = novelId,
            loadNovel = manuscripts::novel,
            loadGenres = genres::get,
            create = manuscripts::create,
            update = manuscripts::update,
            deleteNovel = manuscripts::delete,
        )

    val state: StateFlow<NovelFormState> = controller.state

    private val covers =
        CoverController(
            scope = viewModelScope,
            upload = { bytes, type, progress -> manuscripts.uploadCover(novelId.orEmpty(), bytes, type, progress) },
            remove = { manuscripts.removeCover(novelId.orEmpty()) },
            reloadNovel = { manuscripts.novel(novelId.orEmpty()) },
            ownerCover = { manuscripts.ownerCover(novelId.orEmpty()) },
            onNovel = controller::novelChanged,
        )

    val cover: StateFlow<CoverState> = covers.state

    init {
        controller.start()
        viewModelScope.launch {
            controller.state.map { it.novel }.distinctUntilChanged().collect { novel ->
                novel?.let(covers::refreshPreview)
            }
        }
    }

    fun pickCover(uri: Uri) {
        if (cover.value.phase != CoverPhase.IDLE) return
        covers.checking()
        viewModelScope.launch { covers.picked(readImage(uri)) }
    }

    fun cancelCover() = covers.cancel()

    fun removeCover() = covers.removeCover()

    fun coverMessageShown() = covers.dismissMessage()

    fun retry() = controller.load()

    fun retryGenres() = controller.loadGenreChoices()

    fun edit(change: (NovelForm) -> NovelForm) = controller.edit(change)

    fun submit() = controller.submit()

    fun editTagInput(text: String) = controller.editTagInput(text)

    fun commitTags() = controller.commitTags()

    fun confirmsDelete(typed: String): Boolean = controller.confirmsDelete(typed)

    fun delete(typed: String) = controller.delete(typed)

    fun dismissDeleteError() = controller.dismissDeleteError()

    fun doneHandled() = controller.doneHandled()
}

/** The chapter editor. Local copies are keyed by account, novel and chapter. */
class ChapterEditorViewModel(
    novelId: String,
    chapterId: String,
    manuscripts: ManuscriptsRepository,
    copies: LocalCopies,
    username: String,
) : ViewModel() {
    private val controller =
        ChapterEditorController(
            scope = viewModelScope,
            loadChapter = { manuscripts.chapter(novelId, chapterId) },
            onChapterGone = { copies.clearChapter(DraftKeys.of(username, novelId, chapterId)) },
            loadNovel = { manuscripts.novel(novelId) },
            save = { manuscripts.saveChapter(novelId, chapterId, it.body, it.title, it.baseUpdatedAt) },
            publishChapter = { manuscripts.publish(novelId, chapterId) },
            unpublishChapter = { manuscripts.unpublish(novelId, chapterId) },
            copies = copies,
            storageKey = DraftKeys.of(username, novelId, chapterId),
        )

    val state: StateFlow<EditorState> = controller.state

    init {
        controller.load()
    }

    fun retryLoad() = controller.load()

    fun editTitle(title: String) = controller.editTitle(title)

    fun editBody(body: String) = controller.editBody(body)

    fun titleFocus(focused: Boolean) = controller.titleFocus(focused)

    fun retrySave() = controller.retrySave()

    fun restore() = controller.restoreOffered()

    fun discardCopy() = controller.discardOffered()

    fun retryCopies() = controller.retryCopies()

    fun keepMine() = controller.keepMine()

    fun loadSaved() = controller.loadSaved()

    fun publish() = controller.publish()

    fun unpublish() = controller.unpublish()

    fun confirm() = controller.confirm()

    fun dismissConfirm() = controller.dismissConfirm()

    fun leave() = controller.leave()

    fun leaveAnyway() = controller.leaveAnyway()

    fun stay() = controller.stay()

    fun dismissMessage() = controller.dismissMessage()

    /** The app went to the background. */
    fun onBackground() = controller.onBackground()

    override fun onCleared() {
        controller.close()
    }
}
