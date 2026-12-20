package org.akbo.albedo.novels.data.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** The outcome of a token endpoint call. */
sealed interface TokenResult {
    data class Success(
        val tokens: TokenResponse,
    ) : TokenResult

    /** The server refused the grant (`400`/`401`, for example `invalid_grant`): the session cannot continue. */
    data class Rejected(
        val status: Int,
        val error: String?,
    ) : TokenResult

    /** Network failure or a server error: the grant may still be valid, so keep the session. */
    data class Unavailable(
        val status: Int?,
    ) : TokenResult
}

enum class LogoutResult { SIGNED_OUT, UNAUTHORIZED, FAILED }

/**
 * Talks to the token, revocation and logout endpoints as the public client: `client_id` in the
 * form, never a secret or Basic authentication. Calls block; use them off the main thread.
 *
 * [client] must not carry the session's interceptor or authenticator, so these calls never
 * trigger a refresh themselves.
 */
class AuthService(
    private val config: OAuthConfig,
    private val client: OkHttpClient,
    private val json: Json,
) {
    fun exchangeCode(
        code: String,
        codeVerifier: String,
    ): TokenResult =
        tokenRequest(
            "grant_type" to "authorization_code",
            "code" to code,
            "redirect_uri" to config.redirectUri,
            "code_verifier" to codeVerifier,
        )

    fun refresh(refreshToken: String): TokenResult =
        tokenRequest(
            "grant_type" to "refresh_token",
            "refresh_token" to refreshToken,
        )

    /** `POST /user/logout` revokes the access token and [refreshToken] together. */
    fun logout(
        accessToken: String,
        refreshToken: String?,
    ): LogoutResult {
        val body =
            buildJsonObject { refreshToken?.let { put("refreshToken", JsonPrimitive(it)) } }
                .toString()
                .toRequestBody(JSON)
        val request =
            Request
                .Builder()
                .url(config.logoutEndpoint)
                .header("Authorization", "Bearer $accessToken")
                .post(body)
                .build()
        return try {
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> LogoutResult.SIGNED_OUT
                    response.code == UNAUTHORIZED -> LogoutResult.UNAUTHORIZED
                    else -> LogoutResult.FAILED
                }
            }
        } catch (_: IOException) {
            LogoutResult.FAILED
        }
    }

    /** RFC 7009 revocation; used when the access token has expired and logout cannot authenticate. */
    fun revokeRefreshToken(refreshToken: String): Boolean {
        val form =
            FormBody
                .Builder()
                .add("token", refreshToken)
                .add("token_type_hint", "refresh_token")
                .add("client_id", config.clientId)
                .build()
        val request =
            Request
                .Builder()
                .url(config.revokeEndpoint)
                .post(form)
                .build()
        return try {
            client.newCall(request).execute().use { it.isSuccessful }
        } catch (_: IOException) {
            false
        }
    }

    private fun tokenRequest(vararg params: Pair<String, String>): TokenResult {
        val form = FormBody.Builder()
        params.forEach { (name, value) -> form.add(name, value) }
        form.add("client_id", config.clientId)
        val request =
            Request
                .Builder()
                .url(config.tokenEndpoint)
                .header("Accept", "application/json")
                .post(form.build())
                .build()
        return try {
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                when {
                    response.isSuccessful ->
                        runCatching { json.decodeFromString(TokenResponse.serializer(), text) }
                            .fold(
                                onSuccess = { TokenResult.Success(it) },
                                onFailure = { TokenResult.Unavailable(response.code) },
                            )
                    response.code == BAD_REQUEST || response.code == UNAUTHORIZED ->
                        TokenResult.Rejected(response.code, oauthError(text))
                    else -> TokenResult.Unavailable(response.code)
                }
            }
        } catch (_: IOException) {
            TokenResult.Unavailable(null)
        }
    }

    private fun oauthError(body: String): String? =
        runCatching {
            (json.parseToJsonElement(body).jsonObject["error"] as? JsonPrimitive)?.contentOrNull
        }.getOrNull()

    private companion object {
        const val BAD_REQUEST = 400
        const val UNAUTHORIZED = 401
        val JSON = "application/json".toMediaType()
    }
}
