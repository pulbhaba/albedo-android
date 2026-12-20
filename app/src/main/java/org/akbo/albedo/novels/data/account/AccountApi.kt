package org.akbo.albedo.novels.data.account

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

/** The signed-in account on the auth service (`/user/...`); calls carry the session's bearer token. */
interface AccountApi {
    @GET("user/me")
    suspend fun me(): AccountDto

    /** Only the changed fields; a JSON `null` clears the pen name or a first or last name. */
    @PATCH("user/me")
    suspend fun updateMe(
        @Body update: JsonObject,
    ): AccountDto

    /** `204`; the service then revokes every refresh token of the account. */
    @PUT("user/me/password")
    suspend fun changePassword(
        @Body change: PasswordChangeRequest,
    ): Response<Unit>

    /** Newest first. A `204` or empty answer means no requests. */
    @GET("user/role-requests/me")
    suspend fun myRoleRequests(): Response<List<RoleRequestDto>>

    @POST("user/role-requests")
    suspend fun requestRole(
        @Body request: RoleRequestCreate,
    ): RoleRequestDto
}

/** Signed-out endpoints of the auth service (`/public/...`); no token. */
interface PublicAccountApi {
    /** Creates a reader account (`ROLE_USER`). */
    @POST("public/user/register")
    suspend fun register(
        @Body registration: RegistrationRequest,
    ): RegisteredUserDto

    /** Always answers the same way, whether or not the account exists. */
    @GET("public/user/{username}/reset-password")
    suspend fun requestPasswordReset(
        @Path("username") username: String,
    ): Response<Unit>
}

@Serializable
data class AccountDto(
    val username: String,
    val firstName: String? = null,
    val lastName: String? = null,
    val emailAddress: String? = null,
    /** The pen name shown to other users. */
    val displayName: String? = null,
    val roles: List<String> = emptyList(),
    /** Server local time without a zone, for example `2026-03-01T09:30:00`. */
    val createdTime: String? = null,
)

@Serializable
data class PasswordChangeRequest(
    val currentPassword: String,
    val newPassword: String,
) {
    override fun toString(): String = "PasswordChangeRequest(<redacted>)"
}

@Serializable
data class RoleRequestCreate(
    val requestedRole: String,
    val evidence: String,
)

@Serializable
data class RoleRequestDto(
    val requestedRole: String? = null,
    val status: String,
    val resolutionReason: String? = null,
)

@Serializable
data class RegistrationRequest(
    val username: String,
    val password: String,
    val emailAddress: String,
    /** Omitted when empty. */
    val displayName: String? = null,
) {
    override fun toString(): String =
        "RegistrationRequest(username=$username, emailAddress=$emailAddress, password=<redacted>)"
}

@Serializable
data class RegisteredUserDto(
    val username: String,
)

object RoleRequestStatus {
    const val PENDING = "PENDING"
    const val APPROVED = "APPROVED"
    const val REJECTED = "REJECTED"
}
