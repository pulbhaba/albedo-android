package org.akbo.albedo.novels.data.api

import okhttp3.RequestBody
import okhttp3.ResponseBody
import org.akbo.albedo.novels.data.auth.SessionScope
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Tag

/**
 * The writer's endpoints on the novels service (`ROLE_EDITOR`, own novels only; any other novel is
 * `404`). Every call returns the raw body, which `ManuscriptsRepository` reads strictly, and carries
 * the [SessionScope] of the screen that sent it, so it is never sent with a later session's token.
 */
interface ManuscriptsApi {
    /** `{items: [manuscript novel], total, limit, offset}`. */
    @GET("manuscripts")
    suspend fun novels(
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** `201` manuscript novel; `400` with `field`, `409` ISBN used by another novel. */
    @POST("manuscripts")
    suspend fun create(
        @Body body: RequestBody,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    @GET("manuscripts/{novelId}")
    suspend fun novel(
        @Path("novelId") novelId: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** Changed fields only; `null` clears `synopsis`, `coverUrl` and `isbn`. */
    @PATCH("manuscripts/{novelId}")
    suspend fun update(
        @Path("novelId") novelId: String,
        @Body body: RequestBody,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** `204`. */
    @DELETE("manuscripts/{novelId}")
    suspend fun delete(
        @Path("novelId") novelId: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** `{items: [chapter model]}` in display order, drafts included. */
    @GET("manuscripts/{novelId}/chapters")
    suspend fun chapters(
        @Path("novelId") novelId: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** `201` chapter model, appended at the end. */
    @POST("manuscripts/{novelId}/chapters")
    suspend fun createChapter(
        @Path("novelId") novelId: String,
        @Body body: RequestBody,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** `{"chapterIds": [every id once]}`; `{items}` in the new order. */
    @PUT("manuscripts/{novelId}/chapters/order")
    suspend fun reorder(
        @Path("novelId") novelId: String,
        @Body body: RequestBody,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** The working draft: chapter model plus `body` and `version`. */
    @GET("manuscripts/{novelId}/chapters/{chapterId}")
    suspend fun chapter(
        @Path("novelId") novelId: String,
        @Path("chapterId") chapterId: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** `{body, title?, baseUpdatedAt?}`; the working draft, or `409` when `baseUpdatedAt` is stale. */
    @PUT("manuscripts/{novelId}/chapters/{chapterId}")
    suspend fun saveChapter(
        @Path("novelId") novelId: String,
        @Path("chapterId") chapterId: String,
        @Body body: RequestBody,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** `204`. */
    @DELETE("manuscripts/{novelId}/chapters/{chapterId}")
    suspend fun deleteChapter(
        @Path("novelId") novelId: String,
        @Path("chapterId") chapterId: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** Chapter model; `400` blank title or body, `409` while the novel is taken down. */
    @POST("manuscripts/{novelId}/chapters/{chapterId}/publish")
    suspend fun publish(
        @Path("novelId") novelId: String,
        @Path("chapterId") chapterId: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** Chapter model. */
    @POST("manuscripts/{novelId}/chapters/{chapterId}/unpublish")
    suspend fun unpublish(
        @Path("novelId") novelId: String,
        @Path("chapterId") chapterId: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** Raw image body with its own `Content-Type`; `200` manuscript novel; `413`, `415`, `400`. */
    @PUT("manuscripts/{novelId}/cover")
    suspend fun uploadCover(
        @Path("novelId") novelId: String,
        @Body image: RequestBody,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** `204`, also when there is no cover. */
    @DELETE("manuscripts/{novelId}/cover")
    suspend fun removeCover(
        @Path("novelId") novelId: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** The author's uploaded cover as image bytes (bearer token); `404` without one. */
    @GET("manuscripts/{novelId}/cover")
    suspend fun cover(
        @Path("novelId") novelId: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>
}
