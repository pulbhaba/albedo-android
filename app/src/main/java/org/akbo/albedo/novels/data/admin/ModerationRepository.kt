package org.akbo.albedo.novels.data.admin

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.akbo.albedo.novels.data.api.ApiClients
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.api.ModerationApi
import org.akbo.albedo.novels.data.api.StrictResponses
import org.akbo.albedo.novels.data.api.StrictResponses.asBody
import org.akbo.albedo.novels.data.api.apiCall
import org.akbo.albedo.novels.data.auth.SessionScope
import org.akbo.albedo.novels.data.novels.ChapterContentDto
import org.akbo.albedo.novels.data.novels.StrictBodies

/** Filters of the moderated novel list; a null [state] means any. */
data class NovelFilters(
    val query: String = "",
    /** `published` or `taken_down`. */
    val state: String? = null,
) {
    val isFiltered: Boolean get() = query.isNotBlank() || state != null
}

/**
 * Moderation and genre calls to the novels service, with every failure mapped to an [ApiResult].
 * Every request carries [session]. Bodies are read strictly: a list is empty only for a `204` or an
 * explicit `{"items": []}`, and a write's answer must be the changed object, so a broken answer is
 * never an empty list or a write that looks done.
 */
class ModerationRepository(
    private val api: ModerationApi,
    private val session: SessionScope?,
    private val json: Json = ApiClients.json,
) {
    /** One page (0-based [page]) of novels matching [filters], most recently updated first. */
    suspend fun novels(
        filters: NovelFilters,
        page: Int,
        size: Int = PAGE_SIZE,
    ): ApiResult<Paged<ModeratedNovelDto>> =
        apiCall {
            val query =
                buildMap {
                    filters.query
                        .trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let { put("q", it) }
                    filters.state?.let { put("state", it) }
                    put("limit", size.toString())
                    put("offset", (page * size).toString())
                }
            val text = StrictResponses.listText(api.novels(query, session))
            val body = StrictBodies.page(text, ModeratedNovelDto.serializer(), json)
            Paged(body.items, body.count("total") ?: (page * size + body.items.size))
        }

    /** The novel with its published chapters; an answer without `chapters` is malformed. */
    suspend fun novel(novelId: String): ApiResult<ModeratedNovelDto> =
        apiCall {
            val novel = StrictResponses.decode(api.novel(novelId, session), ModeratedNovelDto.serializer(), json)
            if (novel.chapters == null) throw SerializationException("Expected chapters")
            novel
        }

    suspend fun chapter(
        novelId: String,
        chapterId: String,
    ): ApiResult<ChapterContentDto> =
        apiCall {
            StrictResponses.decode(
                api.chapter(novelId, chapterId, session),
                ChapterContentDto.serializer(),
                json,
            )
        }

    /** Takes the novel down (or replaces the reason) with the trimmed [reason]. */
    suspend fun takedown(
        novelId: String,
        reason: String,
    ): ApiResult<ModeratedNovelDto> =
        apiCall {
            val body = buildJsonObject { put("reason", reason.trim()) }.asBody(json)
            StrictResponses.decode(api.takedown(novelId, body, session), ModeratedNovelDto.serializer(), json)
        }

    suspend fun restore(novelId: String): ApiResult<ModeratedNovelDto> =
        apiCall { StrictResponses.decode(api.restore(novelId, session), ModeratedNovelDto.serializer(), json) }

    suspend fun genres(): ApiResult<List<ModerationGenreDto>> =
        apiCall {
            StrictBodies
                .page(StrictResponses.listText(api.genres(session)), ModerationGenreDto.serializer(), json)
                .items
        }

    suspend fun createGenre(
        slug: String,
        name: String,
    ): ApiResult<ModerationGenreDto> =
        apiCall {
            val body =
                buildJsonObject {
                    put("slug", slug)
                    put("name", name)
                }.asBody(json)
            StrictResponses.decode(api.createGenre(body, session), ModerationGenreDto.serializer(), json)
        }

    /** Renames the genre, retires it or brings it back; only the given fields are sent. */
    suspend fun updateGenre(
        slug: String,
        name: String? = null,
        retired: Boolean? = null,
    ): ApiResult<ModerationGenreDto> =
        apiCall {
            val body =
                buildJsonObject {
                    name?.let { put("name", it) }
                    retired?.let { put("retired", it) }
                }.asBody(json)
            StrictResponses.decode(api.updateGenre(slug, body, session), ModerationGenreDto.serializer(), json)
        }

    companion object {
        const val PAGE_SIZE = 20
    }
}
