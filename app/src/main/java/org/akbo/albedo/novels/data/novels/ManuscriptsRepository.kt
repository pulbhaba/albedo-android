package org.akbo.albedo.novels.data.novels

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.akbo.albedo.novels.data.api.ApiClients
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.api.ManuscriptsApi
import org.akbo.albedo.novels.data.api.apiCall
import org.akbo.albedo.novels.data.api.successOrThrow
import org.akbo.albedo.novels.data.auth.SessionScope
import retrofit2.Response

/**
 * The writer's calls to the novels service, with every failure mapped to an [ApiResult]. Every
 * request carries [session], so a request still on its way after a sign-out is never sent with the
 * next account's token.
 *
 * Bodies are read strictly: a list is empty only for a `204` or an explicit `{"items": []}`, and an
 * object answer must be a JSON object that decodes; anything else (an empty `200`, `null`, HTML,
 * another shape) is [org.akbo.albedo.novels.data.api.ApiFailure.Malformed], so a broken answer is
 * an error and never an empty list or a write that looks done.
 */
class ManuscriptsRepository(
    private val api: ManuscriptsApi,
    private val session: SessionScope?,
    private val json: Json = ApiClients.json,
) {
    /** One page of the writer's own novels, drafts included. */
    suspend fun novels(
        offset: Int,
        limit: Int = PAGE_SIZE,
    ): ApiResult<ManuscriptPage> =
        apiCall {
            val page = StrictBodies.page(listBody(api.novels(limit, offset, session)), ManuscriptDto.serializer(), json)
            ManuscriptPage(page.items, page.count("total") ?: (offset + page.items.size))
        }

    suspend fun novel(novelId: String): ApiResult<ManuscriptDto> =
        apiCall { decode(api.novel(novelId, session), ManuscriptDto.serializer()) }

    /** `POST /manuscripts` with a body from `NovelForms.createPayload`. */
    suspend fun create(payload: JsonObject): ApiResult<ManuscriptDto> =
        apiCall { decode(api.create(payload.asBody(), session), ManuscriptDto.serializer()) }

    /** `PATCH /manuscripts/{id}` with only the changed fields (`NovelForms.updatePayload`). */
    suspend fun update(
        novelId: String,
        payload: JsonObject,
    ): ApiResult<ManuscriptDto> =
        apiCall { decode(api.update(novelId, payload.asBody(), session), ManuscriptDto.serializer()) }

    suspend fun delete(novelId: String): ApiResult<Unit> = apiCall { done(api.delete(novelId, session)) }

    suspend fun chapters(novelId: String): ApiResult<List<ManuscriptChapterDto>> =
        apiCall {
            StrictBodies.page(listBody(api.chapters(novelId, session)), ManuscriptChapterDto.serializer(), json).items
        }

    /** Appends an empty chapter; the service names it "Untitled chapter" unless [title] is given. */
    suspend fun createChapter(
        novelId: String,
        title: String? = null,
    ): ApiResult<ManuscriptChapterDto> =
        apiCall {
            val body = buildJsonObject { title?.let { put("title", it) } }
            decode(api.createChapter(novelId, body.asBody(), session), ManuscriptChapterDto.serializer())
        }

    /** Saves the order; [chapterIds] lists every chapter once. Answers the chapters in their new order. */
    suspend fun reorder(
        novelId: String,
        chapterIds: List<String>,
    ): ApiResult<List<ManuscriptChapterDto>> =
        apiCall {
            val body = JsonObject(mapOf("chapterIds" to JsonArray(chapterIds.map(::JsonPrimitive))))
            val response = api.reorder(novelId, body.asBody(), session)
            StrictBodies.page(listBody(response), ManuscriptChapterDto.serializer(), json).items
        }

    suspend fun chapter(
        novelId: String,
        chapterId: String,
    ): ApiResult<ChapterDraftDto> =
        apiCall { decode(api.chapter(novelId, chapterId, session), ChapterDraftDto.serializer()) }

    /**
     * Saves the working draft: the whole [body], the [title] when it changed, and [baseUpdatedAt]
     * (the `updatedAt` of the last load or save) unless the writer chose to keep their text over a
     * newer version. A stale [baseUpdatedAt] answers `409` without saving.
     */
    suspend fun saveChapter(
        novelId: String,
        chapterId: String,
        body: String,
        title: String?,
        baseUpdatedAt: String?,
    ): ApiResult<ChapterDraftDto> =
        apiCall {
            val payload =
                buildJsonObject {
                    put("body", body)
                    title?.let { put("title", it) }
                    baseUpdatedAt?.let { put("baseUpdatedAt", it) }
                }
            decode(api.saveChapter(novelId, chapterId, payload.asBody(), session), ChapterDraftDto.serializer())
        }

    suspend fun deleteChapter(
        novelId: String,
        chapterId: String,
    ): ApiResult<Unit> = apiCall { done(api.deleteChapter(novelId, chapterId, session)) }

    /** Publishes the working draft ("Publish" or "Publish changes"). */
    suspend fun publish(
        novelId: String,
        chapterId: String,
    ): ApiResult<ManuscriptChapterDto> =
        apiCall { decode(api.publish(novelId, chapterId, session), ManuscriptChapterDto.serializer()) }

    /** Hides the chapter from readers; its text and history are kept. */
    suspend fun unpublish(
        novelId: String,
        chapterId: String,
    ): ApiResult<ManuscriptChapterDto> =
        apiCall { decode(api.unpublish(novelId, chapterId, session), ManuscriptChapterDto.serializer()) }

    /**
     * Uploads a cover as the raw request body with its own media type (JPEG, PNG or WebP, at most
     * 2 MiB). [onProgress] gets the fraction sent, 0 to 1. Cancelling the calling coroutine cancels
     * the upload. Answers the novel with its new `coverImageUrl`.
     */
    suspend fun uploadCover(
        novelId: String,
        image: ByteArray,
        mediaType: String,
        onProgress: (Float) -> Unit = {},
    ): ApiResult<ManuscriptDto> =
        apiCall {
            val body = ProgressBody(image, mediaType.toMediaType(), onProgress)
            decode(api.uploadCover(novelId, body, session), ManuscriptDto.serializer())
        }

    /** Removes the uploaded cover; the novel falls back to its cover URL. */
    suspend fun removeCover(novelId: String): ApiResult<Unit> = apiCall { done(api.removeCover(novelId, session)) }

    /**
     * The author's uploaded cover as bytes, or null without one (`404`). Only the author's own
     * route carries the token; public cover URLs never do.
     */
    suspend fun ownerCover(novelId: String): ApiResult<ByteArray?> =
        apiCall {
            val response = api.cover(novelId, session)
            if (response.code() == NOT_FOUND) {
                response.errorBody()?.close()
                null
            } else {
                val bytes = response.successOrThrow().body()?.use { it.bytes() }
                if (bytes == null || bytes.isEmpty()) throw SerializationException("Empty cover")
                bytes
            }
        }

    private fun JsonObject.asBody(): RequestBody =
        json.encodeToString(JsonObject.serializer(), this).toRequestBody(JSON_MEDIA_TYPE)

    /** A list body: null for `204`; any other success must have text. Error statuses throw. */
    private fun listBody(response: Response<ResponseBody>): String? {
        val success = response.successOrThrow()
        val text = success.body()?.use { it.string() }
        if (success.code() == NO_CONTENT) {
            return null
        }
        if (text.isNullOrBlank()) {
            throw SerializationException("Empty response body")
        }
        return text
    }

    /** An object body: it must be a JSON object that decodes; `204` or a blank body is malformed. */
    private fun <T> decode(
        response: Response<ResponseBody>,
        serializer: KSerializer<T>,
    ): T {
        val text = response.successOrThrow().body()?.use { it.string() }
        if (text.isNullOrBlank()) {
            throw SerializationException("Empty response body")
        }
        val element = json.parseToJsonElement(text) as? JsonObject ?: throw SerializationException("Expected an object")
        return json.decodeFromJsonElement(serializer, element)
    }

    /** A write without a body: any success status; the body, if any, is ignored. */
    private fun done(response: Response<ResponseBody>) {
        response.successOrThrow().body()?.close()
    }

    companion object {
        const val PAGE_SIZE = 50
        private const val NO_CONTENT = 204
        private const val NOT_FOUND = 404
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

/** A request body of [bytes] that reports the fraction written, in chunks. */
private class ProgressBody(
    private val bytes: ByteArray,
    private val type: okhttp3.MediaType,
    private val onProgress: (Float) -> Unit,
) : RequestBody() {
    override fun contentType(): okhttp3.MediaType = type

    override fun contentLength(): Long = bytes.size.toLong()

    override fun writeTo(sink: okio.BufferedSink) {
        var written = 0
        onProgress(0f)
        while (written < bytes.size) {
            val count = minOf(CHUNK, bytes.size - written)
            sink.write(bytes, written, count)
            written += count
            sink.flush()
            onProgress(written.toFloat() / bytes.size)
        }
    }

    private companion object {
        const val CHUNK = 16 * 1024
    }
}
