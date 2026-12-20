package org.akbo.albedo.novels.data.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Why the app is signed out, when the user should be told. */
enum class SignOutReason {
    /** The user signed out. */
    SIGNED_OUT,

    /** The refresh token was refused, for example after it expired or was revoked. */
    SESSION_EXPIRED,

    /** A password change revoked every refresh token. */
    PASSWORD_CHANGED,
}

sealed interface SessionState {
    data class SignedOut(
        val reason: SignOutReason? = null,
    ) : SessionState

    data class SignedIn(
        val claims: TokenClaims,
    ) : SessionState
}

/** The result of an explicit refresh, for screens that offer one. */
enum class RefreshOutcome { REFRESHED, UNAVAILABLE, SIGNED_OUT }

/**
 * Owns the tokens. Every method blocks (network calls run on the caller's thread), so call them from
 * OkHttp's threads or a background dispatcher.
 *
 * Refresh is single-flight: callers queue on one lock, and a caller whose token was already
 * replaced while it waited gets the new token instead of refreshing again. Refresh tokens rotate,
 * so the new one is stored before the lock is released.
 */
class SessionManager(
    private val store: TokenStore,
    private val authService: AuthService,
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / MILLIS_PER_SECOND },
) {
    private val lock = ReentrantLock()

    @Volatile
    private var tokens: StoredTokens? = loadUsable()

    private val mutableState = MutableStateFlow(stateOf(tokens, reason = null))
    val state: StateFlow<SessionState> = mutableState.asStateFlow()

    val currentAccessToken: String? get() = tokens?.accessToken

    /** Stores the tokens from a completed sign-in. */
    fun signIn(response: TokenResponse): TokenClaims? =
        lock.withLock {
            val next = toStored(response, previousRefreshToken = null)
            val claims = TokenClaims.decode(next.accessToken) ?: return null
            replace(next)
            claims
        }

    /**
     * The access token to send now. Refreshes first when it expires within [EXPIRY_SKEW_SECONDS];
     * when that refresh cannot reach the server the current token is sent and the `401` path
     * decides.
     */
    fun accessTokenForRequest(): String? {
        val current = tokens ?: return null
        if (!current.expiresSoon()) {
            return current.accessToken
        }
        return refresh(staleAccessToken = current.accessToken, force = false) ?: tokens?.accessToken
    }

    /**
     * Called after the server answered `401` to [rejectedAccessToken]. Returns the token to retry
     * with, or null when the request should fail (no session, refresh refused or unreachable).
     */
    fun refreshAfterUnauthorized(rejectedAccessToken: String): String? =
        refresh(staleAccessToken = rejectedAccessToken, force = true)

    /** Fetches new tokens now, so new roles and the pen name show without signing in again. */
    fun refreshNow(): RefreshOutcome {
        val before = tokens ?: return RefreshOutcome.SIGNED_OUT
        refresh(staleAccessToken = before.accessToken, force = true)
        val after = tokens
        return when {
            after == null -> RefreshOutcome.SIGNED_OUT
            after.accessToken != before.accessToken -> RefreshOutcome.REFRESHED
            else -> RefreshOutcome.UNAVAILABLE
        }
    }

    /**
     * Revokes the tokens on the server when it can be reached, then clears them locally whatever the
     * server answered. Logout needs a valid access token; with an expired one the refresh token is
     * revoked directly.
     */
    fun signOut(reason: SignOutReason = SignOutReason.SIGNED_OUT) {
        lock.withLock {
            val current = tokens
            if (current != null) {
                val loggedOut =
                    !current.isExpired() &&
                        authService.logout(current.accessToken, current.refreshToken) == LogoutResult.SIGNED_OUT
                if (!loggedOut) {
                    current.refreshToken?.let(authService::revokeRefreshToken)
                }
            }
            end(reason)
        }
    }

    private fun refresh(
        staleAccessToken: String,
        force: Boolean,
    ): String? =
        lock.withLock {
            val current = tokens ?: return null
            if (current.accessToken != staleAccessToken) {
                // Another caller refreshed while this one waited.
                return current.accessToken
            }
            if (!force && !current.expiresSoon()) {
                return current.accessToken
            }
            val refreshToken =
                current.refreshToken ?: run {
                    end(SignOutReason.SESSION_EXPIRED)
                    return null
                }
            when (val result = authService.refresh(refreshToken)) {
                is TokenResult.Success -> {
                    val next = toStored(result.tokens, previousRefreshToken = refreshToken)
                    if (TokenClaims.decode(next.accessToken) == null) {
                        end(SignOutReason.SESSION_EXPIRED)
                        return null
                    }
                    replace(next)
                    next.accessToken
                }
                is TokenResult.Rejected -> {
                    end(SignOutReason.SESSION_EXPIRED)
                    null
                }
                is TokenResult.Unavailable -> null
            }
        }

    private fun replace(next: StoredTokens) {
        store.save(next)
        tokens = next
        mutableState.value = stateOf(next, reason = null)
    }

    private fun end(reason: SignOutReason) {
        store.clear()
        tokens = null
        mutableState.value = SessionState.SignedOut(reason)
    }

    /** An expired access token without a refresh token cannot be renewed: drop it at startup. */
    private fun loadUsable(): StoredTokens? {
        val stored = runCatching { store.load() }.getOrNull() ?: return null
        val usable =
            TokenClaims.decode(stored.accessToken) != null && (stored.refreshToken != null || !stored.isExpired())
        if (!usable) {
            store.clear()
            return null
        }
        return stored
    }

    private fun toStored(
        response: TokenResponse,
        previousRefreshToken: String?,
    ): StoredTokens {
        val expiresAt =
            TokenClaims.decode(response.accessToken)?.expiresAt
                ?: response.expiresIn?.let { nowSeconds() + it }
        return StoredTokens(
            accessToken = response.accessToken,
            // A response without a refresh token keeps the current one.
            refreshToken = response.refreshToken ?: previousRefreshToken,
            expiresAt = expiresAt,
        )
    }

    private fun StoredTokens.expiresSoon(): Boolean =
        expiresAt != null && expiresAt - EXPIRY_SKEW_SECONDS <= nowSeconds()

    private fun StoredTokens.isExpired(): Boolean = expiresAt != null && expiresAt <= nowSeconds()

    private fun stateOf(
        tokens: StoredTokens?,
        reason: SignOutReason?,
    ): SessionState {
        val claims = tokens?.let { TokenClaims.decode(it.accessToken) }
        return if (claims == null) SessionState.SignedOut(reason) else SessionState.SignedIn(claims)
    }

    companion object {
        /** Refresh this long before the access token expires, to absorb clock skew and latency. */
        const val EXPIRY_SKEW_SECONDS = 60L
        private const val MILLIS_PER_SECOND = 1000L
    }
}
