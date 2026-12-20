package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.domain.novels.ContentError

/** An image the writer picked, as the platform read it. */
sealed interface PickedImage {
    /** Read and decoded: ready to check and upload. */
    data class Ready(
        val bytes: ByteArray,
        val mediaType: String?,
        val width: Int,
        val height: Int,
    ) : PickedImage {
        override fun equals(other: Any?): Boolean = this === other

        override fun hashCode(): Int = System.identityHashCode(this)
    }

    /** Larger than the limit: not read in full. */
    data class TooLarge(
        val size: Long,
        val mediaType: String?,
    ) : PickedImage

    /** It could not be read or decoded. */
    data object Unreadable : PickedImage
}

enum class CoverPhase { IDLE, CHECKING, UPLOADING, REMOVING }

sealed interface CoverMessage {
    data object Uploaded : CoverMessage

    data object Removed : CoverMessage

    data object Cancelled : CoverMessage
}

data class CoverState(
    val phase: CoverPhase = CoverPhase.IDLE,
    /** Upload progress 0–1 while [CoverPhase.UPLOADING]. */
    val progress: Float = 0f,
    val problem: CoverProblem? = null,
    /** The last upload was not 2:3, so its edges are cropped. */
    val cropped: Boolean = false,
    /** The author's uploaded cover, fetched with their token, while the public URL cannot serve it. */
    val ownerImage: ByteArray? = null,
    val ownerImageFailed: Boolean = false,
    val message: CoverMessage? = null,
    val removeError: ContentError? = null,
)

/**
 * Cover upload and removal for one novel, free of Android. A picked image is checked first (type,
 * 2 MiB, 200–4000 px per side, like the web app), then sent as the raw body with progress; [cancel]
 * stops the upload. The novel the service answers replaces the shown one through [onNovel]. Only a
 * confirmed upload or removal is reported as done.
 */
class CoverController(
    private val scope: CoroutineScope,
    private val upload: suspend (
        bytes: ByteArray,
        mediaType: String,
        onProgress: (Float) -> Unit,
    ) -> ApiResult<ManuscriptDto>,
    private val remove: suspend () -> ApiResult<Unit>,
    private val reloadNovel: suspend () -> ApiResult<ManuscriptDto>,
    private val ownerCover: suspend () -> ApiResult<ByteArray?>,
    private val onNovel: (ManuscriptDto) -> Unit,
) {
    private val mutableState = MutableStateFlow(CoverState())
    val state: StateFlow<CoverState> = mutableState.asStateFlow()

    private var uploadJob: Job? = null
    private var previewFor: String? = null

    /** The platform is reading the picked image. */
    fun checking() {
        mutableState.update { it.copy(phase = CoverPhase.CHECKING, problem = null, message = null) }
    }

    fun picked(image: PickedImage) {
        if (mutableState.value.phase == CoverPhase.UPLOADING) return
        val problem =
            when (image) {
                PickedImage.Unreadable -> CoverProblem.Unreadable
                is PickedImage.TooLarge ->
                    CoverRules.checkFile(image.mediaType, image.size)
                        ?: CoverProblem.TooLarge(image.size)
                is PickedImage.Ready ->
                    CoverRules.checkFile(image.mediaType, image.bytes.size.toLong())
                        ?: CoverRules.checkDimensions(image.width, image.height)
            }
        if (problem != null || image !is PickedImage.Ready) {
            mutableState.update { it.copy(phase = CoverPhase.IDLE, problem = problem) }
            return
        }
        val mediaType = CoverRules.mediaType(image.mediaType) ?: return
        mutableState.update {
            it.copy(
                phase = CoverPhase.UPLOADING,
                progress = 0f,
                problem = null,
                message = null,
                cropped = !CoverRules.isPortrait(image.width, image.height),
            )
        }
        uploadJob =
            scope.launch {
                val result =
                    upload(image.bytes, mediaType) { fraction ->
                        mutableState.update { it.copy(progress = fraction.coerceIn(0f, 1f)) }
                    }
                when (result) {
                    is ApiResult.Success -> {
                        mutableState.update { it.copy(phase = CoverPhase.IDLE, message = CoverMessage.Uploaded) }
                        onNovel(result.value)
                        // The new cover is the one to preview.
                        previewFor = null
                        refreshPreview(result.value)
                    }
                    is ApiResult.Failure ->
                        mutableState.update {
                            it.copy(phase = CoverPhase.IDLE, problem = CoverRules.problemOf(result.failure))
                        }
                }
            }
    }

    /** "Cancel upload": the request stops and nothing changes on the server. */
    fun cancel() {
        val job = uploadJob ?: return
        if (!job.isActive) return
        job.cancel()
        uploadJob = null
        mutableState.update { it.copy(phase = CoverPhase.IDLE, progress = 0f, message = CoverMessage.Cancelled) }
        // The whole image may have reached the service before the cancel: show what it has now.
        scope.launch {
            val novel = reloadNovel()
            if (novel is ApiResult.Success) {
                onNovel(novel.value)
                refreshPreview(novel.value)
            }
        }
    }

    /** "Remove uploaded cover", after the writer confirmed. */
    fun removeCover() {
        if (mutableState.value.phase != CoverPhase.IDLE) return
        mutableState.update { it.copy(phase = CoverPhase.REMOVING, removeError = null, message = null) }
        scope.launch {
            val result =
                try {
                    remove()
                } finally {
                    mutableState.update { it.copy(phase = CoverPhase.IDLE) }
                }
            when (result) {
                is ApiResult.Failure -> mutableState.update { it.copy(removeError = ContentError.of(result.failure)) }
                is ApiResult.Success -> {
                    mutableState.update { it.copy(message = CoverMessage.Removed, ownerImage = null) }
                    previewFor = null
                    when (val novel = reloadNovel()) {
                        is ApiResult.Success -> onNovel(novel.value)
                        // The cover is gone either way; the novel shows the generated cover or its URL.
                        is ApiResult.Failure -> Unit
                    }
                }
            }
        }
    }

    /**
     * Loads the author's cover through the bearer route when the novel has an uploaded cover that the
     * public URL cannot serve yet (a draft or taken-down novel). Public covers load from their URL.
     */
    fun refreshPreview(novel: ManuscriptDto) {
        val path = novel.coverImageUrl
        if (path == null || novel.coverIsPublic) {
            previewFor = null
            mutableState.update { it.copy(ownerImage = null, ownerImageFailed = false) }
            return
        }
        if (previewFor == path) return
        previewFor = path
        scope.launch {
            val result = ownerCover()
            if (previewFor != path) return@launch
            mutableState.update {
                when (result) {
                    is ApiResult.Success -> it.copy(ownerImage = result.value, ownerImageFailed = false)
                    is ApiResult.Failure -> it.copy(ownerImage = null, ownerImageFailed = true)
                }
            }
            if (result is ApiResult.Failure) previewFor = null
        }
    }

    fun dismissProblem() {
        mutableState.update { it.copy(problem = null, removeError = null) }
    }

    fun dismissMessage() {
        mutableState.update { it.copy(message = null) }
    }
}
