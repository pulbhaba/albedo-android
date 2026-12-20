package org.akbo.albedo.novels

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import org.akbo.albedo.novels.config.AppConfig
import org.akbo.albedo.novels.data.account.AccountApi
import org.akbo.albedo.novels.data.account.PublicAccountApi
import org.akbo.albedo.novels.data.api.ApiClients
import org.akbo.albedo.novels.data.api.NovelsApi
import org.akbo.albedo.novels.data.auth.AuthService
import org.akbo.albedo.novels.data.auth.BearerTokenInterceptor
import org.akbo.albedo.novels.data.auth.OAuthConfig
import org.akbo.albedo.novels.data.auth.SessionManager
import org.akbo.albedo.novels.data.auth.SessionState
import org.akbo.albedo.novels.data.auth.SignInCoordinator
import org.akbo.albedo.novels.data.auth.TokenRefreshAuthenticator
import org.akbo.albedo.novels.data.novels.GenreCache
import org.akbo.albedo.novels.data.novels.NovelsRepository
import org.akbo.albedo.novels.data.novels.ProgressSync
import org.akbo.albedo.novels.platform.KeystorePendingAuthorizationStore
import org.akbo.albedo.novels.platform.KeystoreTokenStore
import org.akbo.albedo.novels.platform.ReaderSettingsStore

/** Manual dependency container: builds shared clients once and hands them to screens. */
class AppContainer(
    context: Context,
    val config: AppConfig,
) {
    private val appContext = context.applicationContext

    /** Work that must finish even when the screen that started it goes away, such as a code exchange. */
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val oauthConfig = OAuthConfig(config.authBaseUrl, config.oauthClientId, config.oauthRedirectUri)

    /** No token: public endpoints and the OAuth endpoints themselves. */
    private val plainClient: OkHttpClient by lazy { ApiClients.httpClient() }

    /**
     * Loads cover images. Never carries the session's token: uploaded covers are public
     * (`/covers/...`) and external cover URLs belong to other hosts.
     */
    val imageClient: OkHttpClient get() = plainClient

    private val authService by lazy { AuthService(oauthConfig, plainClient, ApiClients.json) }

    // Reads the small encrypted session file once, on first use.
    val session: SessionManager by lazy { SessionManager(KeystoreTokenStore(appContext), authService) }

    val signIn: SignInCoordinator by lazy {
        SignInCoordinator(
            oauthConfig,
            KeystorePendingAuthorizationStore(appContext),
            authService,
            session,
            applicationScope,
        )
    }

    /** Sends the session's bearer token, refreshing it before expiry or once after a `401`. */
    private val authenticatedClient: OkHttpClient by lazy {
        plainClient
            .newBuilder()
            .addInterceptor(BearerTokenInterceptor(session))
            .authenticator(TokenRefreshAuthenticator(session))
            .build()
    }

    val accountApi: AccountApi by lazy {
        ApiClients.retrofit(config.authBaseUrl, authenticatedClient).create(AccountApi::class.java)
    }

    val publicAccountApi: PublicAccountApi by lazy {
        ApiClients.retrofit(config.authBaseUrl, plainClient).create(PublicAccountApi::class.java)
    }

    val novelsApi: NovelsApi by lazy {
        ApiClients.retrofit(config.novelsBaseUrl, authenticatedClient).create(NovelsApi::class.java)
    }

    val novels: NovelsRepository by lazy { NovelsRepository(novelsApi) }

    val genres: GenreCache by lazy { GenreCache(novels::genres) }

    /** Reading progress saves; they finish even when the reader closes or the app goes to the background. */
    val progressSync: ProgressSync by lazy {
        ProgressSync.with(novels, applicationScope) {
            (session.state.value as? SessionState.SignedIn)?.claims?.username
        }
    }

    val readerSettings: ReaderSettingsStore by lazy { ReaderSettingsStore(appContext) }
}
