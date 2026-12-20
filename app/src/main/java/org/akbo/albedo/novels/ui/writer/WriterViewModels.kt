package org.akbo.albedo.novels.ui.writer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import org.akbo.albedo.novels.data.novels.GenreCache
import org.akbo.albedo.novels.data.novels.ManuscriptsRepository
import org.akbo.albedo.novels.domain.writer.ChapterAction
import org.akbo.albedo.novels.domain.writer.DashboardState
import org.akbo.albedo.novels.domain.writer.MyNovelsController
import org.akbo.albedo.novels.domain.writer.MyNovelsState
import org.akbo.albedo.novels.domain.writer.NovelDashboardController
import org.akbo.albedo.novels.domain.writer.NovelForm
import org.akbo.albedo.novels.domain.writer.NovelFormController
import org.akbo.albedo.novels.domain.writer.NovelFormState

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
        )

    val state: StateFlow<DashboardState> = controller.state

    init {
        controller.load()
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

/** New novel (no [novelId]) or novel settings. */
class NovelFormViewModel(
    novelId: String?,
    manuscripts: ManuscriptsRepository,
    genres: GenreCache,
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

    init {
        controller.start()
    }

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
