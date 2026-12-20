package org.akbo.albedo.novels.data.novels

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import okhttp3.ResponseBody
import org.akbo.albedo.novels.data.api.ApiClients
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.api.NovelsApi
import org.akbo.albedo.novels.data.api.apiCall
import org.akbo.albedo.novels.data.api.successOrThrow
import org.akbo.albedo.novels.data.auth.SessionScope
import retrofit2.Response

/**
 * Reader calls to the novels service, with every failure mapped to an [ApiResult]. List bodies are
 * read strictly: a `204` or `{"items": []}` is an empty list, while any other body (an empty
 * `200`, `null`, HTML, another shape) is
 * [org.akbo.albedo.novels.data.api.ApiFailure.Malformed], so a broken answer shows the error state
 * and never claims the list is empty.
 */
class NovelsRepository(
    private val api: NovelsApi,
    private val json: Json = ApiClients.json,
) {
    /** One catalog page; [query] comes from `CatalogQuery.params`. */
    suspend fun catalog(query: Map<String, String>): ApiResult<NovelPage> =
        apiCall {
            val page = StrictBodies.page(bodyOf(api.novels(query)), NovelDto.serializer(), json)
            NovelPage(
                items = page.items,
                total = page.count("total") ?: page.items.size,
                limit = page.count("limit"),
                offset = page.count("offset"),
            )
        }

    suspend fun genres(): ApiResult<List<GenreDto>> =
        apiCall { StrictBodies.page(bodyOf(api.genres()), GenreDto.serializer(), json).items }

    suspend fun novel(novelId: String): ApiResult<NovelDto> = apiCall { api.novel(novelId) }

    suspend fun chapters(novelId: String): ApiResult<List<PublishedChapterDto>> =
        apiCall { StrictBodies.page(bodyOf(api.chapters(novelId)), PublishedChapterDto.serializer(), json).items }

    /** The reader's library, newest first as the service orders it; read strictly like every list. */
    suspend fun library(session: SessionScope? = null): ApiResult<List<LibraryItemDto>> =
        apiCall { StrictBodies.page(bodyOf(api.library(session)), LibraryItemDto.serializer(), json).items }

    suspend fun chapter(
        novelId: String,
        chapterId: String,
    ): ApiResult<ChapterContentDto> = apiCall { api.chapter(novelId, chapterId) }

    /**
     * The saved progress, or null when there is none: `204` with no body, or `404` from services
     * that predate the `204` answer. A `200` that is blank or not progress is malformed.
     */
    suspend fun progress(novelId: String): ApiResult<ReadingProgressDto?> =
        apiCall {
            val response = api.progress(novelId)
            if (response.code() == NOT_FOUND) {
                null
            } else {
                bodyOf(response)?.let { json.decodeFromString(ReadingProgressDto.serializer(), it) }
            }
        }

    /** [session] ties the request to the session that made the save (see [SessionScope]). */
    suspend fun saveProgress(
        novelId: String,
        chapterId: String,
        position: Double?,
        session: SessionScope? = null,
    ): ApiResult<Unit> =
        apiCall {
            api
                .saveProgress(novelId, SaveProgressRequest(chapterId, position), session)
                .successOrThrow()
                .body()
                ?.close()
            Unit
        }

    /**
     * Adds the novel to the library or removes it; both are idempotent. [session] ties the request
     * to the session that asked for it (see [SessionScope]).
     */
    suspend fun setInLibrary(
        novelId: String,
        inLibrary: Boolean,
        session: SessionScope? = null,
    ): ApiResult<Unit> =
        apiCall {
            val response =
                if (inLibrary) api.addToLibrary(novelId, session) else api.removeFromLibrary(novelId, session)
            response.successOrThrow().body()?.close()
            Unit
        }

    /**
     * The body text of a successful response. Only `204` has no body (null); any other success
     * with a blank body is malformed, like the web app's list readers. Error statuses throw.
     */
    private fun bodyOf(response: Response<ResponseBody>): String? {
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

    private companion object {
        const val NO_CONTENT = 204
        const val NOT_FOUND = 404
    }
}

/** A decoded `{items, ...}` body: the items and the other top-level fields. */
class StrictPage<T>(
    val items: List<T>,
    private val fields: JsonObject,
) {
    /** A non-negative whole number field, or null when it is missing or not one. */
    fun count(name: String): Int? =
        (fields[name] as? JsonPrimitive)
            ?.takeUnless { it.isString || it is JsonNull }
            ?.intOrNull
            ?.takeIf { it >= 0 }
}

/** Strict readers for list bodies, shared with the tests. */
object StrictBodies {
    /**
     * Reads `{"items": [...]}`. Null text (a `204`) is an empty page; any other body without an
     * `items` array (including `null`), or with an item that does not decode, throws
     * [SerializationException].
     */
    fun <T> page(
        text: String?,
        serializer: KSerializer<T>,
        json: Json = ApiClients.json,
    ): StrictPage<T> {
        if (text == null) {
            return StrictPage(emptyList(), JsonObject(emptyMap()))
        }
        val body = json.parseToJsonElement(text) as? JsonObject ?: throw SerializationException("Expected an object")
        val items = body["items"] as? JsonArray ?: throw SerializationException("Expected an items array")
        return StrictPage(json.decodeFromJsonElement(ListSerializer(serializer), items), body)
    }
}
