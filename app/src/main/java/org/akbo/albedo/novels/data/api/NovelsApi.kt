package org.akbo.albedo.novels.data.api

import kotlinx.serialization.Serializable
import okhttp3.ResponseBody
import org.akbo.albedo.novels.data.auth.SessionScope
import org.akbo.albedo.novels.data.novels.ChapterContentDto
import org.akbo.albedo.novels.data.novels.NovelDto
import org.akbo.albedo.novels.data.novels.SaveProgressRequest
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.QueryMap
import retrofit2.http.Tag

/**
 * The novels service (reader endpoints need `ROLE_USER`). Lists and progress return the raw body:
 * `NovelsRepository` reads them strictly, so a `204` is empty but an unreadable body is an error.
 */
interface NovelsApi {
    /** Public liveness check; needs no token. */
    @GET("health")
    suspend fun health(): HealthResponse

    /** `{items, total, limit, offset}`; `400` with `field` for an invalid parameter. */
    @GET("novels")
    suspend fun novels(
        @QueryMap query: Map<String, String>,
    ): Response<ResponseBody>

    /** `{items: [{slug, name}]}`; any signed-in account. */
    @GET("genres")
    suspend fun genres(): Response<ResponseBody>

    /** The novel with `inLibrary` and `progress`; `404` when hidden or missing. */
    @GET("novels/{novelId}")
    suspend fun novel(
        @Path("novelId") novelId: String,
    ): NovelDto

    /** `{items: [published chapter]}` in reading order. */
    @GET("novels/{novelId}/chapters")
    suspend fun chapters(
        @Path("novelId") novelId: String,
    ): Response<ResponseBody>

    @GET("novels/{novelId}/chapters/{chapterId}")
    suspend fun chapter(
        @Path("novelId") novelId: String,
        @Path("chapterId") chapterId: String,
    ): ChapterContentDto

    /** `200` progress, or `204` with no body when there is none (older services: `404`). */
    @GET("novels/{novelId}/progress")
    suspend fun progress(
        @Path("novelId") novelId: String,
    ): Response<ResponseBody>

    /** Replaces the progress (last write wins); `404` for a draft or unknown chapter. */
    @PUT("novels/{novelId}/progress")
    suspend fun saveProgress(
        @Path("novelId") novelId: String,
        @Body progress: SaveProgressRequest,
        @Tag session: SessionScope? = null,
    ): Response<ResponseBody>

    /** `{items: [{novel, favoritedAt, progress, latestChapter, unreadChapterCount}]}`. */
    @GET("library")
    suspend fun library(
        @Tag session: SessionScope? = null,
    ): Response<ResponseBody>

    /** Idempotent `200`. */
    @PUT("library/{novelId}/favorite")
    suspend fun addToLibrary(
        @Path("novelId") novelId: String,
        @Tag session: SessionScope? = null,
    ): Response<ResponseBody>

    /** Idempotent `204`. */
    @DELETE("library/{novelId}/favorite")
    suspend fun removeFromLibrary(
        @Path("novelId") novelId: String,
        @Tag session: SessionScope? = null,
    ): Response<ResponseBody>
}

@Serializable
data class HealthResponse(
    val status: String,
    val service: String? = null,
)
