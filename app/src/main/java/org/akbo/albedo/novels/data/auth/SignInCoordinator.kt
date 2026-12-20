package org.akbo.albedo.novels.data.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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
) {
    private val mutableState = MutableStateFlow<SignInState>(SignInState.Idle)
    val state: StateFlow<SignInState> = mutableState.asStateFlow()

    /** Starts a new sign-in and returns the authorize URL; any earlier pending request is replaced. */
    fun begin(): String {
        val pending = AuthorizationRequests.newPending()
        pendingStore.save(pending)
        mutableState.value = SignInState.InBrowser
        return AuthorizationRequests.authorizationUrl(config, pending).toString()
    }

    /** The browser could not be opened. */
    fun browserUnavailable() {
        pendingStore.clear()
        mutableState.value = SignInState.Failed(SignInError.NO_BROWSER)
    }

    /** The user came back from the browser without a redirect (closed the tab or pressed back). */
    fun cancelIfInBrowser() {
        if (mutableState.value == SignInState.InBrowser) {
            pendingStore.clear()
            mutableState.value = SignInState.Idle
        }
    }

    fun dismissError() {
        if (mutableState.value is SignInState.Failed) {
            mutableState.value = SignInState.Idle
        }
    }

    /** True when [uri] is the OAuth redirect, which [complete] handles. */
    fun isRedirect(uri: String): Boolean = uri.substringBefore('?') == config.redirectUri

    /** Completes the flow from the redirect [callbackUri] in the background. */
    fun complete(callbackUri: String) {
        val pending = pendingStore.load()
        pendingStore.clear()
        if (pending == null) {
            // A redirect delivered twice (for example to a recreated activity) is ignored; any other
            // redirect without a pending request is stale or forged.
            val alreadyHandled =
                mutableState.value == SignInState.Completing || session.state.value is SessionState.SignedIn
            if (!alreadyHandled) {
                mutableState.value = SignInState.Failed(SignInError.FAILED)
            }
            return
        }
        mutableState.value = SignInState.Completing
        scope.launch {
            mutableState.value = exchange(callbackUri, pending)
        }
    }

    private fun exchange(
        callbackUri: String,
        pending: PendingAuthorization,
    ): SignInState =
        when (val callback = AuthorizationCallback.parse(callbackUri, config.redirectUri, pending.state)) {
            is AuthorizationCallback.Code ->
                when (val result = authService.exchangeCode(callback.code, pending.codeVerifier)) {
                    is TokenResult.Success ->
                        if (session.signIn(result.tokens) != null) {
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
}
