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

/**
 * An access token and the session it belongs to. [generation] changes on every sign-in and
 * sign-out, so a request built for one session is never retried with another session's token.
 */
class IssuedToken(
    val accessToken: String,
    val generation: Long,
) {
    override fun toString(): String = "IssuedToken(accessToken=<redacted>, generation=$generation)"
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
    /**
     * Told when a session ends (sign-out, a refused refresh, unusable stored tokens), so the next
     * sign-in can ask for the login form. Called while the session lock is held.
     */
    private val onSessionEnded: () -> Unit = {},
) {
    private val lock = ReentrantLock()

    @Volatile
    private var tokens: StoredTokens? = loadUsable()

    /** Identifies the current session; bumped by [signIn] and [end], never by a refresh. */
    @Volatile
    private var generation: Long = 0

    private val mutableState = MutableStateFlow(stateOf(tokens, reason = null))
    val state: StateFlow<SessionState> = mutableState.asStateFlow()

    /** The current session's generation, or null when signed out. */
    fun currentGeneration(): Long? = lock.withLock { tokens?.let { generation } }

    /** Stores the tokens from a completed sign-in. */
    fun signIn(response: TokenResponse): TokenClaims? =
        lock.withLock {
            val next = toStored(response, previousRefreshToken = null)
            val claims = TokenClaims.decode(next.accessToken) ?: return null
            generation++
            replace(next)
            claims
        }

    /**
     * The access token to send now. Refreshes first when it expires within [EXPIRY_SKEW_SECONDS];
     * when that refresh cannot reach the server the current token is sent and the `401` path
     * decides. Never returns a token of a session that started after this call began.
     */
    fun accessTokenForRequest(): IssuedToken? {
        val (current, session) =
            lock.withLock { (tokens ?: return null) to generation }
        if (!current.expiresSoon()) {
            return IssuedToken(current.accessToken, session)
        }
        refresh(staleAccessToken = current.accessToken, session = session, force = false)?.let {
            return IssuedToken(it, session)
        }
        return lock.withLock {
            tokens?.takeIf { generation == session }?.let { IssuedToken(it.accessToken, session) }
        }
    }

    /**
     * Called after the server answered `401` to [rejected]. Returns the token to retry with, or null
     * when the request should fail: no session, refresh refused or unreachable, or the session that
     * issued [rejected] has ended (a later sign-in's token is never used for it).
     */
    fun refreshAfterUnauthorized(rejected: IssuedToken): String? =
        refresh(staleAccessToken = rejected.accessToken, session = rejected.generation, force = true)

    /** Fetches new tokens now, so new roles and the pen name show without signing in again. */
    fun refreshNow(): RefreshOutcome {
        val (before, session) = lock.withLock { (tokens ?: return RefreshOutcome.SIGNED_OUT) to generation }
        refresh(staleAccessToken = before.accessToken, session = session, force = true)
        val after = lock.withLock { tokens.takeIf { generation == session } }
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
        session: Long,
        force: Boolean,
    ): String? =
        lock.withLock {
            if (generation != session) {
                // Signed out (and maybe signed in again) since the caller got its token.
                return null
            }
            val current = tokens ?: return null
            if (current.accessToken != staleAccessToken) {
                // Another caller of the same session refreshed while this one waited.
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
        // Flag first: if the process dies in between, the next sign-in still asks for the form.
        runCatching(onSessionEnded)
        store.clear()
        generation++
        tokens = null
        mutableState.value = SessionState.SignedOut(reason)
    }

    /** An expired access token without a refresh token cannot be renewed: drop it at startup. */
    private fun loadUsable(): StoredTokens? {
        val loaded = runCatching { store.load() }
        val stored =
            loaded.getOrElse {
                // A stored session that cannot be read (for example after a Keystore reset) has ended.
                runCatching(onSessionEnded)
                runCatching { store.clear() }
                return null
            } ?: return null
        val usable =
            TokenClaims.decode(stored.accessToken) != null && (stored.refreshToken != null || !stored.isExpired())
        if (!usable) {
            runCatching(onSessionEnded)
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
