package org.akbo.albedo.novels.domain.admin

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.ChapterContentDto
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.writer.PageStatus

data class ModeratedChapterState(
    val chapterId: String,
    val status: PageStatus = PageStatus.LOADING,
    val chapter: ChapterContentDto? = null,
    val error: ContentError? = null,
)

/**
 * A published chapter as an administrator reads it, with Previous and Next. Only published text is
 * served. Opening another chapter drops the answer for the one before; cancellation is silent.
 */
class ModeratedChapterController(
    private val scope: CoroutineScope,
    private val novelId: String,
    chapterId: String,
    private val loadChapter: suspend (String, String) -> ApiResult<ChapterContentDto>,
) {
    private val mutableState = MutableStateFlow(ModeratedChapterState(chapterId))
    val state: StateFlow<ModeratedChapterState> = mutableState.asStateFlow()

    private var job: Job? = null
    private var sequence = 0L

    fun load() = open(mutableState.value.chapterId)

    fun open(chapterId: String) {
        job?.cancel()
        val current = ++sequence
        mutableState.value = ModeratedChapterState(chapterId)
        job =
            scope.launch {
                val result = loadChapter(novelId, chapterId)
                if (current != sequence) return@launch
                mutableState.update {
                    when (result) {
                        is ApiResult.Success -> it.copy(status = PageStatus.READY, chapter = result.value)
                        is ApiResult.Failure ->
                            it.copy(status = PageStatus.ERROR, error = ContentError.of(result.failure))
                    }
                }
            }
    }

    fun previous() {
        mutableState.value.chapter
            ?.previousChapterId
            ?.let(::open)
    }

    fun next() {
        mutableState.value.chapter
            ?.nextChapterId
            ?.let(::open)
    }
}
