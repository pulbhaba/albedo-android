package org.akbo.albedo.novels

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import org.akbo.albedo.novels.config.AppConfig
import org.akbo.albedo.novels.data.account.AccountApi
import org.akbo.albedo.novels.data.account.PublicAccountApi
import org.akbo.albedo.novels.data.admin.AdminRepository
import org.akbo.albedo.novels.data.admin.ModerationRepository
import org.akbo.albedo.novels.data.api.AdminApi
import org.akbo.albedo.novels.data.api.ApiClients
import org.akbo.albedo.novels.data.api.ManuscriptsApi
import org.akbo.albedo.novels.data.api.ModerationApi
import org.akbo.albedo.novels.data.api.NovelsApi
import org.akbo.albedo.novels.data.auth.AuthService
import org.akbo.albedo.novels.data.auth.BearerTokenInterceptor
import org.akbo.albedo.novels.data.auth.OAuthConfig
import org.akbo.albedo.novels.data.auth.SessionManager
import org.akbo.albedo.novels.data.auth.SessionScope
import org.akbo.albedo.novels.data.auth.SessionState
import org.akbo.albedo.novels.data.auth.SignInCoordinator
import org.akbo.albedo.novels.data.auth.TokenRefreshAuthenticator
import org.akbo.albedo.novels.data.novels.GenreCache
import org.akbo.albedo.novels.data.novels.ManuscriptsRepository
import org.akbo.albedo.novels.data.novels.NovelsRepository
import org.akbo.albedo.novels.data.novels.ProgressSync
import org.akbo.albedo.novels.domain.writer.LocalCopies
import org.akbo.albedo.novels.platform.KeystoreDraftStore
import org.akbo.albedo.novels.platform.KeystorePendingAuthorizationStore
import org.akbo.albedo.novels.platform.KeystoreTokenStore
import org.akbo.albedo.novels.platform.LoginPromptPreferences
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

    /** Set when a session ends, so the next sign-in shows the login form (`prompt=login`). */
    private val loginPrompt by lazy { LoginPromptPreferences(appContext) }

    // Reads the small encrypted session file once, on first use.
    val session: SessionManager by lazy {
        SessionManager(
            KeystoreTokenStore(appContext),
            authService,
            onSessionEnded = { loginPrompt.setLoginRequired(true) },
        )
    }

    val signIn: SignInCoordinator by lazy {
        SignInCoordinator(
            oauthConfig,
            KeystorePendingAuthorizationStore(appContext),
            authService,
            session,
            applicationScope,
            loginPrompt = loginPrompt,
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

    private val manuscriptsApi: ManuscriptsApi by lazy {
        ApiClients.retrofit(config.novelsBaseUrl, authenticatedClient).create(ManuscriptsApi::class.java)
    }

    /**
     * The writer's calls for the current session: every request carries its generation, so one still
     * on its way after a sign-out is never sent with the next account's token. Without a session,
     * a generation no token has makes every request fail.
     */
    fun manuscripts(): ManuscriptsRepository =
        ManuscriptsRepository(manuscriptsApi, SessionScope(session.currentGeneration() ?: NO_SESSION))

    private val adminApi: AdminApi by lazy {
        ApiClients.retrofit(config.authBaseUrl, authenticatedClient).create(AdminApi::class.java)
    }

    /**
     * Administration calls (`ROLE_ADMIN`) for the current session; like [manuscripts], every request
     * carries the session's generation so it is never sent with a later session's token.
     */
    fun admin(): AdminRepository = AdminRepository(adminApi, SessionScope(session.currentGeneration() ?: NO_SESSION))

    private val moderationApi: ModerationApi by lazy {
        ApiClients.retrofit(config.novelsBaseUrl, authenticatedClient).create(ModerationApi::class.java)
    }

    /** Moderation and genres (`ROLE_ADMIN`) for the current session, tagged like [admin]. */
    fun moderation(): ModerationRepository =
        ModerationRepository(moderationApi, SessionScope(session.currentGeneration() ?: NO_SESSION))

    /**
     * Unsaved chapter text kept on the device (Keystore-encrypted, no backup) until a save succeeds.
     * Writes run on the application scope, so a copy written while the editor closes still lands.
     */
    val draftCopies: LocalCopies by lazy {
        LocalCopies(KeystoreDraftStore(appContext), applicationScope, Dispatchers.IO)
    }

    /** The signed-in account's username, which keys its local chapter copies; null when signed out. */
    fun username(): String? = (session.state.value as? SessionState.SignedIn)?.claims?.username

    /**
     * Reading progress saves; they finish even when the reader closes or the app goes to the
     * background, and failed ones are sent again on the next trigger.
     */
    val progressSync: ProgressSync by lazy {
        ProgressSync.with(novels, applicationScope) { session.currentGeneration() }
    }

    val readerSettings: ReaderSettingsStore by lazy { ReaderSettingsStore(appContext) }

    private companion object {
        const val NO_SESSION = -1L
    }
}
