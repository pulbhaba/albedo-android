package org.akbo.albedo.novels.ui.novels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.auth.SessionScope
import org.akbo.albedo.novels.data.novels.GenreCache
import org.akbo.albedo.novels.data.novels.NovelDto
import org.akbo.albedo.novels.data.novels.NovelsRepository
import org.akbo.albedo.novels.data.novels.ProgressSync
import org.akbo.albedo.novels.data.novels.PublishedChapterDto
import org.akbo.albedo.novels.data.novels.ReadingProgressDto
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.GenreChoices
import org.akbo.albedo.novels.domain.novels.Reader
import org.akbo.albedo.novels.domain.novels.ReadingTarget

data class NovelState(
    val loading: Boolean = true,
    val error: ContentError? = null,
    val novel: NovelDto? = null,
    val chapters: List<PublishedChapterDto> = emptyList(),
    val progress: ReadingProgressDto? = null,
    val inLibrary: Boolean = false,
    val favoriteCount: Int = 0,
    val libraryBusy: Boolean = false,
    /** The last library change failed; true when it was an add. */
    val libraryFailedAdding: Boolean? = null,
    val genres: GenreChoices = GenreChoices(),
) {
    /** "Start reading" (chapter 1) or "Continue reading · Chapter N"; null without chapters. */
    val target: ReadingTarget? get() = Reader.readingTarget(chapters, progress)
}

class NovelViewModel(
    private val novelId: String,
    private val novels: NovelsRepository,
    private val genreCache: GenreCache,
    private val progressSync: ProgressSync,
    /** The session the page was opened in; library changes are sent only with its token. */
    sessionGeneration: Long? = null,
) : ViewModel() {
    private val session = sessionGeneration?.let(::SessionScope)

    private val mutableState = MutableStateFlow(NovelState())
    val state: StateFlow<NovelState> = mutableState.asStateFlow()

    init {
        load()
        viewModelScope.launch {
            (genreCache.get() as? ApiResult.Success)?.let { result ->
                mutableState.update { it.copy(genres = GenreChoices(loaded = true, items = result.value)) }
            }
        }
    }

    fun load() {
        mutableState.update { it.copy(loading = true, error = null, libraryFailedAdding = null) }
        viewModelScope.launch {
            val novel = async { novels.novel(novelId) }
            val chapters = async { novels.chapters(novelId) }
            val novelResult = novel.await()
            val chaptersResult = chapters.await()
            mutableState.update { current ->
                when {
                    novelResult is ApiResult.Failure ->
                        current.copy(loading = false, error = ContentError.of(novelResult.failure), novel = null)
                    chaptersResult is ApiResult.Failure ->
                        current.copy(loading = false, error = ContentError.of(chaptersResult.failure), novel = null)
                    else -> {
                        val loaded = (novelResult as ApiResult.Success).value
                        current.copy(
                            loading = false,
                            error = null,
                            novel = loaded,
                            chapters = (chaptersResult as ApiResult.Success).value,
                            inLibrary = loaded.inLibrary,
                            favoriteCount = loaded.favoriteCount ?: 0,
                            progress = unsentProgress() ?: loaded.progress,
                        )
                    }
                }
            }
        }
    }

    /**
     * Back on the page (from the reader, or the app returning): reads the progress again, so a
     * place saved on another device shows. A save from this device the server has not accepted
     * yet is newer and wins.
     */
    fun refreshProgress() {
        if (mutableState.value.novel == null) return
        viewModelScope.launch {
            val fresh = novels.progress(novelId)
            mutableState.update { current ->
                val server = if (fresh is ApiResult.Success) fresh.value else current.progress
                current.copy(progress = unsentProgress() ?: server)
            }
        }
    }

    fun toggleLibrary() {
        val current = mutableState.value
        if (current.novel == null || current.libraryBusy) return
        val adding = !current.inLibrary
        mutableState.update { it.copy(libraryBusy = true, libraryFailedAdding = null) }
        viewModelScope.launch {
            when (val result = novels.setInLibrary(novelId, adding, session)) {
                is ApiResult.Failure ->
                    mutableState.update {
                        it.copy(
                            libraryBusy = false,
                            libraryFailedAdding = adding,
                        )
                    }
                is ApiResult.Success -> {
                    // The count comes from the server; if that fails it moves by one, since the change was real.
                    val count =
                        when (val fresh = novels.novel(novelId)) {
                            is ApiResult.Success -> fresh.value.favoriteCount
                            is ApiResult.Failure -> null
                        } ?: (mutableState.value.favoriteCount + if (adding) 1 else -1).coerceAtLeast(0)
                    mutableState.update { it.copy(libraryBusy = false, inLibrary = adding, favoriteCount = count) }
                }
            }
        }
    }

    private fun unsentProgress(): ReadingProgressDto? =
        progressSync.unsent(novelId)?.let { ReadingProgressDto(chapterId = it.chapterId, position = it.position) }
}
