package org.akbo.albedo.novels.data.api

import okhttp3.RequestBody
import okhttp3.ResponseBody
import org.akbo.albedo.novels.data.auth.SessionScope
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.QueryMap
import retrofit2.http.Tag

/**
 * Administration on the auth service (`/admin/...`, `ROLE_ADMIN`). Every call returns the raw body,
 * which `AdminRepository` reads strictly, and carries the [SessionScope] of the screen that sent
 * it, so it is never sent with a later session's token.
 */
interface AdminApi {
    /** `{items: [admin user], total, page, size}`; `query`, `role`, `enabled`, `page` (0-based), `size`. */
    @GET("admin/users")
    suspend fun users(
        @QueryMap query: Map<String, String>,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    @GET("admin/users/{username}")
    suspend fun user(
        @Path("username") username: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** Grants the role; answers the user. */
    @PUT("admin/users/{username}/roles/{role}")
    suspend fun grantRole(
        @Path("username") username: String,
        @Path("role") role: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** Revokes the role; answers the user; `409` for the last enabled administrator. */
    @DELETE("admin/users/{username}/roles/{role}")
    suspend fun revokeRole(
        @Path("username") username: String,
        @Path("role") role: String,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** `{"enabled": true|false}`; answers the user; `409` for the last enabled administrator. */
    @PUT("admin/users/{username}/enabled")
    suspend fun setEnabled(
        @Path("username") username: String,
        @Body body: RequestBody,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** Writer requests: an array of role requests, filtered by `status`. */
    @GET("admin/promotions")
    suspend fun promotions(
        @QueryMap query: Map<String, String>,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** Optional `{"reason"}`; adds `ROLE_EDITOR` and keeps other roles; answers the request. */
    @POST("admin/promotions/{id}/approve")
    suspend fun approve(
        @Path("id") id: String,
        @Body body: RequestBody,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>

    /** Optional `{"reason"}`; roles unchanged; answers the request. */
    @POST("admin/promotions/{id}/reject")
    suspend fun reject(
        @Path("id") id: String,
        @Body body: RequestBody,
        @Tag session: SessionScope?,
    ): Response<ResponseBody>
}
