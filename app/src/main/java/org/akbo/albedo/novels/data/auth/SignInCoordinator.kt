package org.akbo.albedo.novels.data.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

enum class SignInError {
    /** No browser can open the sign-in page. */
    NO_BROWSER,

    /** The server refused the request (for example `access_denied`). */
    DENIED,

    /** The redirect did not belong to the pending request, or the code was refused. */
    FAILED,

    /** The token endpoint could not be reached. */
    NETWORK,
}

sealed interface SignInState {
    data object Idle : SignInState

    /** The sign-in page is open in the browser. */
    data object InBrowser : SignInState

    /** The code is being exchanged for tokens. */
    data object Completing : SignInState

    data class Failed(
        val error: SignInError,
    ) : SignInState
}

/**
 * Runs the Authorization Code + PKCE flow: [begin] stores a pending request and returns the URL
 * to open, [complete] checks the redirect against it and exchanges the code. The platform opens
 * the browser and delivers the redirect.
 */
class SignInCoordinator(
    private val config: OAuthConfig,
    private val pendingStore: PendingAuthorizationStore,
    private val authService: AuthService,
    private val session: SessionManager,
    private val scope: CoroutineScope,
    /** Where the pending request is written and cleared; one at a time, off the main thread. */
    private val storeContext: CoroutineContext = Dispatchers.IO.limitedParallelism(1),
    /** Whether the next sign-in must show the login form; cleared once a sign-in succeeds. */
    private val loginPrompt: LoginPromptStore = InMemoryLoginPromptStore(),
) {
    private val mutableState = MutableStateFlow<SignInState>(SignInState.Idle)
    val state: StateFlow<SignInState> = mutableState.asStateFlow()

    /** The request waiting for its redirect; also persisted so it survives process death. */
    @Volatile
    private var pending: PendingAuthorization? = null

    /** The store is read at most once per process, so a request consumed here cannot come back from it. */
    @Volatile
    private var storeRead = false

    /**
     * Starts a new sign-in and returns the authorize URL; any earlier pending request is replaced.
     * After a session ended the URL asks for the login form (`prompt=login`) until a sign-in succeeds.
     */
    fun begin(): String {
        val next = AuthorizationRequests.newPending()
        storeRead = true
        pending = next
        persist { pendingStore.save(next) }
        mutableState.value = SignInState.InBrowser
        val forceLogin = runCatching { loginPrompt.isLoginRequired() }.getOrDefault(true)
        return AuthorizationRequests.authorizationUrl(config, next, forceLogin).toString()
    }

    /** The browser could not be opened. */
    fun browserUnavailable() {
        forgetPending()
        mutableState.value = SignInState.Failed(SignInError.NO_BROWSER)
    }

    /** The user came back from the browser without a redirect (closed the tab or pressed back). */
    fun cancelIfInBrowser() {
        if (mutableState.value == SignInState.InBrowser) {
            forgetPending()
            mutableState.value = SignInState.Idle
        }
    }

    fun dismissError() {
        if (mutableState.value is SignInState.Failed) {
            mutableState.value = SignInState.Idle
        }
    }

    /**
     * Completes the flow from the redirect [callbackUri] and returns whether it was accepted. Only a
     * redirect to our redirect URI whose state matches the pending request consumes that request;
     * anything else (another app or page opening the custom scheme, a replay) is ignored and the
     * sign-in in progress continues.
     */
    fun complete(callbackUri: String): Boolean {
        val request = pending ?: loadPending() ?: return false
        val callback = AuthorizationCallback.parse(callbackUri, config.redirectUri, request.state)
        if (callback == AuthorizationCallback.StateMismatch || callback == AuthorizationCallback.Invalid) {
            return false
        }
        forgetPending()
        mutableState.value = SignInState.Completing
        scope.launch {
            mutableState.value = exchange(callback, request)
        }
        return true
    }

    private fun exchange(
        callback: AuthorizationCallback,
        request: PendingAuthorization,
    ): SignInState =
        when (callback) {
            is AuthorizationCallback.Code ->
                when (val result = authService.exchangeCode(callback.code, request.codeVerifier)) {
                    is TokenResult.Success ->
                        if (session.signIn(result.tokens) != null) {
                            runCatching { loginPrompt.setLoginRequired(false) }
                            SignInState.Idle
                        } else {
                            SignInState.Failed(SignInError.FAILED)
                        }
                    is TokenResult.Rejected -> SignInState.Failed(SignInError.FAILED)
                    is TokenResult.Unavailable -> SignInState.Failed(SignInError.NETWORK)
                }
            is AuthorizationCallback.Error -> SignInState.Failed(SignInError.DENIED)
            AuthorizationCallback.StateMismatch, AuthorizationCallback.Invalid -> SignInState.Failed(SignInError.FAILED)
        }

    /** After process death the in-memory request is gone; read it back. A storage failure reads as none. */
    private fun loadPending(): PendingAuthorization? {
        if (storeRead) return null
        storeRead = true
        return runCatching { pendingStore.load() }.getOrNull()?.also { pending = it }
    }

    private fun forgetPending() {
        pending = null
        persist { pendingStore.clear() }
    }

    private fun persist(block: () -> Unit) {
        scope.launch(storeContext) { runCatching(block) }
    }
}
