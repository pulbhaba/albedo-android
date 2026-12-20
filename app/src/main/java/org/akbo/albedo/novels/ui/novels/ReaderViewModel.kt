package org.akbo.albedo.novels.ui.novels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.ChapterContentDto
import org.akbo.albedo.novels.data.novels.NovelDto
import org.akbo.albedo.novels.data.novels.NovelsRepository
import org.akbo.albedo.novels.data.novels.ProgressSync
import org.akbo.albedo.novels.data.novels.PublishedChapterDto
import org.akbo.albedo.novels.data.novels.ReadingProgressDto
import org.akbo.albedo.novels.domain.novels.Cancellable
import org.akbo.albedo.novels.domain.novels.ChapterNavigation
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.ProgressSaver
import org.akbo.albedo.novels.domain.novels.Reader
import org.akbo.albedo.novels.domain.novels.ReaderSettings
import org.akbo.albedo.novels.domain.novels.SavedProgress
import org.akbo.albedo.novels.platform.ReaderSettingsStore

/** Where the reader scrolls when a chapter has opened: [fraction] of the chapter, null for the top. */
data class ScrollTarget(
    /** Changes on every opened chapter, so the same target applies again after a retry. */
    val token: Int,
    val fraction: Double?,
)

data class ReaderState(
    val chapterId: String,
    val loading: Boolean = true,
    val error: ContentError? = null,
    val content: ChapterContentDto? = null,
    val paragraphs: List<String> = emptyList(),
    val navigation: ChapterNavigation? = null,
    val scrollTarget: ScrollTarget? = null,
    /** The novel and its table of contents, for the contents sheet and the end message. */
    val novel: NovelDto? = null,
    val chapters: List<PublishedChapterDto> = emptyList(),
    val tocLoading: Boolean = false,
    val tocFailed: Boolean = false,
    val settings: ReaderSettings = ReaderSettings(),
    /** False until the stored settings are read, so the chapter does not flash in the default theme. */
    val settingsLoaded: Boolean = true,
) {
    val novelTitle: String get() = novel?.title ?: content?.novelTitle.orEmpty()
}

/**
 * One novel's reader: loads chapters, moves between them in place, and saves the reading position
 * through [ProgressSaver] (see the web reader's rules). Only [onUserScrolled] saves positions, so
 * restoring the saved place never overwrites it.
 */
class ReaderViewModel(
    private val novelId: String,
    chapterId: String,
    private val novels: NovelsRepository,
    private val progressSync: ProgressSync,
    private val settingsStore: ReaderSettingsStore?,
) : ViewModel() {
    private val mutableState =
        MutableStateFlow(
            ReaderState(chapterId = chapterId, settingsLoaded = settingsStore == null),
        )
    val state: StateFlow<ReaderState> = mutableState.asStateFlow()

    private val saver =
        ProgressSaver(
            sink = progressSync,
            scheduler = { delayMillis, action ->
                val job =
                    viewModelScope.launch {
                        delay(delayMillis)
                        action()
                    }
                Cancellable { job.cancel() }
            },
            now = System::currentTimeMillis,
        )

    private var chapterJob: Job? = null
    private var tocJob: Job? = null
    private var openCount = 0

    /** True while the shown chapter is followed by the saver. */
    private var tracking = false

    init {
        settingsStore?.let { store ->
            // Reads the small settings file off the main thread.
            viewModelScope.launch {
                val stored = withContext(Dispatchers.IO) { store.load() }
                mutableState.update { it.copy(settings = stored, settingsLoaded = true) }
            }
        }
        loadContents()
        open(chapterId)
    }

    /** Opens a chapter in place (previous, next, the contents sheet, or a retry). */
    fun open(chapterId: String) {
        // Keep the place in the chapter being left before the next one loads.
        tracking = false
        saver.flush()
        chapterJob?.cancel()
        mutableState.update { it.copy(chapterId = chapterId, loading = true, error = null) }
        if (mutableState.value.novel == null && tocJob?.isActive != true) {
            loadContents()
        }
        chapterJob =
            viewModelScope.launch {
                val content = async { novels.chapter(novelId, chapterId) }
                val saved = async { savedProgress() }
                when (val result = content.await()) {
                    is ApiResult.Failure ->
                        mutableState.update {
                            it.copy(loading = false, error = ContentError.of(result.failure), content = null)
                        }
                    is ApiResult.Success -> {
                        val loaded = result.value
                        val plan = Reader.openingPlan(saved.await(), loaded.chapterId)
                        openCount += 1
                        mutableState.update {
                            it.copy(
                                chapterId = loaded.chapterId,
                                loading = false,
                                error = null,
                                content = loaded,
                                paragraphs = Reader.paragraphs(loaded.body),
                                navigation = Reader.navigation(loaded),
                                scrollTarget = ScrollTarget(openCount, plan.restore),
                            )
                        }
                        saver.open(novelId, loaded.chapterId, if (plan.save) 0.0 else plan.restore, plan.save)
                        tracking = true
                    }
                }
            }
    }

    fun retry() = open(mutableState.value.chapterId)

    /** The reader scrolled the chapter themselves; [fraction] is 0 at the top and 1 at the end. */
    fun onUserScrolled(fraction: Double) {
        if (tracking) {
            saver.scrolled(fraction)
        }
    }

    /** The app went to the background: send the last position now. */
    fun onBackground() {
        if (tracking) {
            saver.flush()
        }
    }

    fun loadContents() {
        tocJob?.cancel()
        mutableState.update { it.copy(tocLoading = true, tocFailed = false) }
        tocJob =
            viewModelScope.launch {
                val novel = async { novels.novel(novelId) }
                val chapters = async { novels.chapters(novelId) }
                val novelResult = novel.await()
                val chaptersResult = chapters.await()
                mutableState.update {
                    if (novelResult is ApiResult.Success && chaptersResult is ApiResult.Success) {
                        it.copy(tocLoading = false, novel = novelResult.value, chapters = chaptersResult.value)
                    } else {
                        it.copy(tocLoading = false, tocFailed = true)
                    }
                }
            }
    }

    fun updateSettings(settings: ReaderSettings) {
        mutableState.update { it.copy(settings = settings) }
        settingsStore?.let { store -> viewModelScope.launch(Dispatchers.IO) { store.save(settings) } }
    }

    override fun onCleared() {
        if (tracking) {
            tracking = false
            saver.flush()
        }
        saver.close()
    }

    /**
     * The saved place, read fresh from the server so progress from another device is used. A save
     * from this device the server has not accepted yet is newer and wins. A failure other than
     * "none" leaves it unknown, so nothing overwrites it.
     */
    private suspend fun savedProgress(): SavedProgress {
        val server = novels.progress(novelId)
        progressSync.unsent(novelId)?.let {
            return SavedProgress.Known(ReadingProgressDto(chapterId = it.chapterId, position = it.position))
        }
        return when (server) {
            is ApiResult.Success -> SavedProgress.Known(server.value)
            is ApiResult.Failure -> SavedProgress.Unknown
        }
    }
}
