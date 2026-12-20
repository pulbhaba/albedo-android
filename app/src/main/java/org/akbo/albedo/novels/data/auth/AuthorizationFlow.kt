package org.akbo.albedo.novels.data.auth

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.URI
import java.net.URLDecoder

/** The public mobile client and the auth service it talks to. */
data class OAuthConfig(
    val authBaseUrl: String,
    val clientId: String,
    val redirectUri: String,
) {
    private val base: HttpUrl = authBaseUrl.toHttpUrl()

    // Built from the base URL, not discovery: the server metadata advertises `localhost`, which the
    // emulator cannot reach.
    val authorizeEndpoint: HttpUrl get() = endpoint("oauth2/authorize")
    val tokenEndpoint: HttpUrl get() = endpoint("oauth2/token")
    val revokeEndpoint: HttpUrl get() = endpoint("oauth2/revoke")
    val logoutEndpoint: HttpUrl get() = endpoint("user/logout")

    private fun endpoint(path: String): HttpUrl = base.newBuilder().addPathSegments(path).build()

    companion object {
        /**
         * The API scopes only. Never `openid`: OIDC is not enabled on the auth service and a session
         * granted `openid` cannot be refreshed.
         */
        const val SCOPE = "read write"
    }
}

/** A sign-in started in the browser and not yet completed; kept until the redirect arrives. */
@Serializable
data class PendingAuthorization(
    val state: String,
    val codeVerifier: String,
) {
    override fun toString(): String = "PendingAuthorization(state=<redacted>, codeVerifier=<redacted>)"
}

object AuthorizationRequests {
    fun newPending(): PendingAuthorization =
        PendingAuthorization(state = Pkce.newState(), codeVerifier = Pkce.newVerifier())

    /**
     * The `/oauth2/authorize` URL to open in the browser for [pending]. [forceLogin] adds
     * `prompt=login`, so the auth service shows its login form even when the browser is still
     * signed in to it (after a sign-out, to switch accounts).
     */
    fun authorizationUrl(
        config: OAuthConfig,
        pending: PendingAuthorization,
        forceLogin: Boolean = false,
    ): HttpUrl =
        config.authorizeEndpoint
            .newBuilder()
            .addQueryParameter("response_type", "code")
            .addQueryParameter("client_id", config.clientId)
            .addQueryParameter("redirect_uri", config.redirectUri)
            .addQueryParameter("scope", OAuthConfig.SCOPE)
            .addQueryParameter("code_challenge", Pkce.challenge(pending.codeVerifier))
            .addQueryParameter("code_challenge_method", Pkce.METHOD)
            .addQueryParameter("state", pending.state)
            .apply { if (forceLogin) addQueryParameter("prompt", PROMPT_LOGIN) }
            .build()

    const val PROMPT_LOGIN = "login"
}

/** What the redirect back to the app carried. */
sealed interface AuthorizationCallback {
    data class Code(
        val code: String,
    ) : AuthorizationCallback {
        override fun toString(): String = "Code(<redacted>)"
    }

    /** The server refused, for example `access_denied`. */
    data class Error(
        val error: String,
        val description: String?,
    ) : AuthorizationCallback

    /** The state does not match the pending request: never exchange the code. */
    data object StateMismatch : AuthorizationCallback

    /** Not our redirect URI, or neither a code nor an error. */
    data object Invalid : AuthorizationCallback

    companion object {
        fun parse(
            callbackUri: String,
            redirectUri: String,
            expectedState: String,
        ): AuthorizationCallback {
            val uri = runCatching { URI(callbackUri) }.getOrNull() ?: return Invalid
            val expected = URI(redirectUri)
            if (!uri.scheme.equals(expected.scheme, ignoreCase = true) || uri.path != expected.path) {
                return Invalid
            }
            val params = queryParameters(uri.rawQuery)
            if (params["state"] != expectedState) {
                return StateMismatch
            }
            params["error"]?.let { return Error(it, params["error_description"]) }
            val code = params["code"]
            return if (code.isNullOrEmpty()) Invalid else Code(code)
        }

        private fun queryParameters(rawQuery: String?): Map<String, String> =
            rawQuery
                .orEmpty()
                .split('&')
                .filter { it.isNotEmpty() }
                .associate { pair ->
                    val name = pair.substringBefore('=')
                    val value = if ('=' in pair) pair.substringAfter('=') else ""
                    decode(name) to decode(value)
                }

        private fun decode(value: String): String = URLDecoder.decode(value, Charsets.UTF_8.name())
    }
}
