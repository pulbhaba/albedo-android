package org.akbo.albedo.novels.data.auth

import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException

private const val AUTHORIZATION = "Authorization"
private const val BEARER = "Bearer "

/**
 * Marks a request that belongs to one session (for example a queued progress save): it is sent
 * only with that session's token and fails instead of using a later session's.
 */
data class SessionScope(
    val generation: Long,
)

/** The request's session ended before it could be sent. */
class SessionChangedException : IOException("The session that made this request has ended")

/** Adds the session's bearer token to every request of the authenticated client. */
class BearerTokenInterceptor(
    private val session: SessionManager,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header(AUTHORIZATION) != null) {
            return chain.proceed(request)
        }
        val scope = request.tag(SessionScope::class.java)
        val token =
            session.accessTokenForRequest()
                ?: if (scope != null) throw SessionChangedException() else return chain.proceed(request)
        if (scope != null && scope.generation != token.generation) {
            throw SessionChangedException()
        }
        // The tag ties the request to the session that issued its token.
        val tagged =
            request
                .newBuilder()
                .header(AUTHORIZATION, BEARER + token.accessToken)
                .tag(IssuedToken::class.java, token)
                .build()
        return chain.proceed(tagged)
    }
}

/**
 * Answers a `401` by refreshing once and retrying with the new token. Concurrent `401`s share one
 * refresh (see [SessionManager]). A second `401` for the same request, or a failed refresh, gives
 * up; a refused refresh has already signed the user out. A request whose session ended while it
 * was in flight is never retried, even when another account has signed in since.
 */
class TokenRefreshAuthenticator(
    private val session: SessionManager,
) : Authenticator {
    override fun authenticate(
        route: Route?,
        response: Response,
    ): Request? {
        if (response.priorResponse != null) {
            return null
        }
        // Only requests the interceptor authorised can be retried, and only within their own session.
        val rejected = response.request.tag(IssuedToken::class.java) ?: return null
        val token = session.refreshAfterUnauthorized(rejected) ?: return null
        return response.request.withBearer(token)
    }
}

private fun Request.withBearer(token: String): Request =
    newBuilder()
        .header(AUTHORIZATION, BEARER + token)
        .build()
