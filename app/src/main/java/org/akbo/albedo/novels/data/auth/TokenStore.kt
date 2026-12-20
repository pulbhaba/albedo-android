package org.akbo.albedo.novels.data.auth

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The token endpoint response (RFC 6749 section 5.1). */
@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
)

/** The session as persisted. */
@Serializable
data class StoredTokens(
    val accessToken: String,
    val refreshToken: String?,
    /** Epoch seconds; from the `exp` claim, else from `expires_in`. */
    val expiresAt: Long?,
)

/**
 * Persists the session. The production store encrypts with a Keystore key; the contents must never
 * be logged.
 */
interface TokenStore {
    fun load(): StoredTokens?

    fun save(tokens: StoredTokens)

    fun clear()
}

/** Persists the sign-in waiting for its redirect, so it survives the app process being killed. */
interface PendingAuthorizationStore {
    fun load(): PendingAuthorization?

    fun save(pending: PendingAuthorization)

    fun clear()
}
