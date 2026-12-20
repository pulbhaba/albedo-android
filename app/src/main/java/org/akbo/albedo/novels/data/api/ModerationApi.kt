package org.akbo.albedo.novels.data.api

import okhttp3.RequestBody
import okhttp3.ResponseBody
import org.akbo.albedo.novels.data.auth.SessionScope
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.QueryMap
import retrofit2.http.Tag

/**
 * Moderation and genres on the novels service (`/moderation/...`, `ROLE_ADMIN`). Only novels that
 * were published at least once are listed, and only published text is served: never drafts. Every
 * call returns the raw body, which `ModerationRepository` reads strictly, and carries the screen's
 * [SessionScope].
 */
interface ModerationApi {
    /** `{items: [moderated novel], total, limit, offset}`; `q`, `state`, `limit`, `offset`. */
    @GET("moderation/novels")
    suspend fun novels(
        @QueryMap query: Map<String, String>,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** The moderated novel plus `chapters` (published only); `404` for a never-published novel. */
    @GET("moderation/novels/{novelId}")
    suspend fun novel(
        @Path("novelId") novelId: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** Published chapter content, also while the novel is taken down. */
    @GET("moderation/novels/{novelId}/chapters/{chapterId}")
    suspend fun chapter(
        @Path("novelId") novelId: String,
        @Path("chapterId") chapterId: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** `{"reason": "1–500 characters"}`; the moderated novel. Again while taken down replaces the reason. */
    @POST("moderation/novels/{novelId}/takedown")
    suspend fun takedown(
        @Path("novelId") novelId: String,
        @Body body: RequestBody,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** The moderated novel. */
    @POST("moderation/novels/{novelId}/restore")
    suspend fun restore(
        @Path("novelId") novelId: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** `{items: [{slug, name, retired, novelCount}]}`, retired genres included. */
    @GET("moderation/genres")
    suspend fun genres(
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** `{slug, name}`; `201` genre; `409` when the slug exists. */
    @POST("moderation/genres")
    suspend fun createGenre(
        @Body body: RequestBody,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** `{name?, retired?}`; the genre. Slugs never change. */
    @PATCH("moderation/genres/{slug}")
    suspend fun updateGenre(
        @Path("slug") slug: String,
        @Body body: RequestBody,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>
}
