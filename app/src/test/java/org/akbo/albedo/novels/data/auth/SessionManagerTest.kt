package org.akbo.albedo.novels.data.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okhttp3.Request
import org.akbo.albedo.novels.data.api.ApiClients
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SessionManagerTest {
    private val now = 1_800_000_000L
    private val server = MockWebServer()
    private val refreshCalls = AtomicInteger()
    private val resourceCalls = AtomicInteger()
    private val logoutCalls = mutableListOf<RecordedRequest>()
    private val revokeCalls = mutableListOf<RecordedRequest>()

    /** What the fake auth server accepts right now. */
    @Volatile private var validAccess = TestTokens.access(exp = now + 3600, jti = "a0")

    @Volatile private var validRefresh = "r0"

    @Volatile private var refreshStatus = 200

    @Volatile private var includeRefreshToken = true

    @Volatile private var refreshedName: String? = null

    private lateinit var store: InMemoryTokenStore
    private lateinit var config: OAuthConfig
    private lateinit var authService: AuthService

    @Before
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when (request.url.encodedPath) {
                        "/oauth2/token" -> token(request)
                        "/user/logout" ->
                            synchronized(
                                logoutCalls,
                            ) { logoutCalls += request }.let { MockResponse.Builder().code(204).build() }
                        "/oauth2/revoke" ->
                            synchronized(revokeCalls) {
                                revokeCalls += request
                            }.let { MockResponse.Builder().code(200).build() }
                        else -> resource(request)
                    }
            }
        server.start()
        config = OAuthConfig(server.url("/").toString(), "albedo-mobile", "org.akbo.albedo.novels:/oauth2redirect")
        authService = AuthService(config, OkHttpClient(), ApiClients.json)
        store = InMemoryTokenStore(StoredTokens(validAccess, validRefresh, now + 3600))
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun token(request: RecordedRequest): MockResponse {
        val form = request.body!!.utf8()
        if ("grant_type=refresh_token" !in
            form
        ) {
            return MockResponse
                .Builder()
                .code(400)
                .body("""{"error":"unsupported_grant_type"}""")
                .build()
        }
        refreshCalls.incrementAndGet()
        if (refreshStatus != 200) {
            return MockResponse
                .Builder()
                .code(refreshStatus)
                .body("""{"error":"invalid_grant"}""")
                .build()
        }
        synchronized(this) {
            if ("refresh_token=$validRefresh" !in form || "client_id=albedo-mobile" !in form) {
                return MockResponse
                    .Builder()
                    .code(400)
                    .body("""{"error":"invalid_grant"}""")
                    .build()
            }
            val generation = refreshCalls.get()
            validAccess = TestTokens.access(exp = now + 3600, jti = "a$generation", name = refreshedName)
            validRefresh = "r$generation"
            Thread.sleep(100)
            val refreshJson = if (includeRefreshToken) ""","refresh_token":"$validRefresh"""" else ""
            return MockResponse
                .Builder()
                .code(200)
                .body("""{"access_token":"$validAccess"$refreshJson,"token_type":"Bearer","expires_in":3599}""")
                .build()
        }
    }

    private fun resource(request: RecordedRequest): MockResponse {
        resourceCalls.incrementAndGet()
        return if (request.headers["Authorization"] == "Bearer $validAccess") {
            MockResponse
                .Builder()
                .code(200)
                .body("ok")
                .build()
        } else {
            MockResponse.Builder().code(401).build()
        }
    }

    private fun session(): SessionManager = SessionManager(store, authService, nowSeconds = { now })

    private fun authenticatedClient(session: SessionManager): OkHttpClient =
        OkHttpClient
            .Builder()
            .addInterceptor(BearerTokenInterceptor(session))
            .authenticator(TokenRefreshAuthenticator(session))
            .build()

    private fun get(client: OkHttpClient): Int =
        client
            .newCall(Request.Builder().url(server.url("/novels")).build())
            .execute()
            .use { it.code }

    /** The server revokes the app's access token, as when it expires early. */
    private fun expireAccessTokenOnServer() {
        validAccess = TestTokens.access(exp = now + 3600, jti = "server-side")
    }

    @Test
    fun `sends the stored token`() {
        val client = authenticatedClient(session())

        assertEquals(200, get(client))
        assertEquals(0, refreshCalls.get())
    }

    @Test
    fun `concurrent 401s trigger a single refresh and every request retries with the new token`() {
        val session = session()
        val client = authenticatedClient(session)
        expireAccessTokenOnServer()
        val workers = 8
        val pool = Executors.newFixedThreadPool(workers)
        val start = CountDownLatch(1)
        val results = (1..workers).map { pool.submit<Int> { start.await().let { get(client) } } }

        start.countDown()
        val codes = results.map { it.get(10, TimeUnit.SECONDS) }
        pool.shutdown()

        assertEquals(List(workers) { 200 }, codes)
        assertEquals(1, refreshCalls.get())
        assertEquals(validAccess, store.tokens!!.accessToken)
    }

    @Test
    fun `stores the rotated refresh token`() {
        val session = session()
        expireAccessTokenOnServer()

        assertEquals(200, get(authenticatedClient(session)))

        assertEquals("r1", store.tokens!!.refreshToken)
        // The old refresh token no longer works on the server; the next refresh must use the new one.
        expireAccessTokenOnServer()
        assertEquals(200, get(authenticatedClient(session)))
        assertEquals(2, refreshCalls.get())
    }

    @Test
    fun `keeps the refresh token when the response has none`() {
        includeRefreshToken = false
        expireAccessTokenOnServer()

        assertEquals(200, get(authenticatedClient(session())))

        assertEquals("r0", store.tokens!!.refreshToken)
    }

    @Test
    fun `a refused refresh signs out`() {
        val session = session()
        refreshStatus = 400
        expireAccessTokenOnServer()

        assertEquals(401, get(authenticatedClient(session)))

        assertEquals(1, refreshCalls.get())
        assertNull(store.tokens)
        assertEquals(SessionState.SignedOut(SignOutReason.SESSION_EXPIRED), session.state.value)
    }

    @Test
    fun `an unreachable token endpoint keeps the session`() {
        val session = session()
        refreshStatus = 503
        expireAccessTokenOnServer()

        assertEquals(401, get(authenticatedClient(session)))

        assertTrue(session.state.value is SessionState.SignedIn)
        assertEquals("r0", store.tokens!!.refreshToken)
    }

    @Test
    fun `gives up after one retry`() {
        val session = session()
        // Every token is refused, even fresh ones.
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.url.encodedPath == "/oauth2/token") {
                        token(request)
                    } else {
                        resourceCalls.incrementAndGet()
                        MockResponse.Builder().code(401).build()
                    }
            }

        assertEquals(401, get(authenticatedClient(session)))

        assertEquals(1, refreshCalls.get())
        assertEquals(2, resourceCalls.get())
    }

    @Test
    fun `refreshes before a request when the token is about to expire`() {
        store.tokens = StoredTokens(TestTokens.access(exp = now + 30, jti = "old"), "r0", now + 30)
        val session = session()

        assertEquals(200, get(authenticatedClient(session)))

        assertEquals(1, refreshCalls.get())
        assertEquals(1, resourceCalls.get())
    }

    @Test
    fun `refreshNow picks up a new pen name`() {
        val session = session()
        refreshedName = "Kalpana"

        assertEquals(RefreshOutcome.REFRESHED, session.refreshNow())

        assertEquals("Kalpana", (session.state.value as SessionState.SignedIn).claims.name)
    }

    @Test
    fun `sign-out logs out with the bearer token and the refresh token, then clears the session`() {
        val session = session()
        val access = store.tokens!!.accessToken

        session.signOut()

        val logout = logoutCalls.single()
        assertEquals("Bearer $access", logout.headers["Authorization"])
        assertEquals("""{"refreshToken":"r0"}""", logout.body!!.utf8())
        assertTrue(revokeCalls.isEmpty())
        assertNull(store.tokens)
        assertEquals(SessionState.SignedOut(SignOutReason.SIGNED_OUT), session.state.value)
    }

    @Test
    fun `sign-out with an expired access token revokes the refresh token`() {
        store.tokens = StoredTokens(TestTokens.access(exp = now - 10), "r0", now - 10)
        val session = session()

        session.signOut()

        assertTrue(logoutCalls.isEmpty())
        val form = revokeCalls.single().body!!.utf8()
        assertTrue("token=r0" in form)
        assertTrue("token_type_hint=refresh_token" in form)
        assertTrue("client_id=albedo-mobile" in form)
        assertNull(store.tokens)
    }

    @Test
    fun `sign-out clears the session even when the server cannot be reached`() {
        val session = session()
        server.close()

        session.signOut(SignOutReason.PASSWORD_CHANGED)

        assertNull(store.tokens)
        assertEquals(SessionState.SignedOut(SignOutReason.PASSWORD_CHANGED), session.state.value)
    }

    @Test
    fun `drops an expired session without a refresh token at startup`() {
        store.tokens = StoredTokens(TestTokens.access(exp = now - 10), null, now - 10)

        val session = session()

        assertEquals(SessionState.SignedOut(null), session.state.value)
        assertNull(store.tokens)
    }

    @Test
    fun `restores a stored session at startup`() {
        val state = session().state.value as SessionState.SignedIn

        assertEquals("reader", state.claims.username)
        assertEquals(setOf("ROLE_USER"), state.claims.roles)
    }

    @Test
    fun `sign-in exchanges the code with the verifier and stores the tokens`() {
        store.tokens = null
        val pendingStore = InMemoryPendingStore()
        val session = session()
        val coordinator =
            SignInCoordinator(config, pendingStore, authService, session, CoroutineScope(Dispatchers.Unconfined))
        val url = coordinator.begin()
        val state = pendingStore.pending!!.state
        // Keep a copy: the coordinator clears the pending request before exchanging.
        val verifier = pendingStore.pending!!.codeVerifier
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val form = request.body!!.utf8()
                    return if ("code=the-code" in form &&
                        "code_verifier=$verifier" in form &&
                        "client_secret" !in form
                    ) {
                        MockResponse
                            .Builder()
                            .body(
                                """{"access_token":"${TestTokens.access(name = "Pen")}","refresh_token":"r9"}""",
                            ).build()
                    } else {
                        MockResponse
                            .Builder()
                            .code(400)
                            .body("""{"error":"invalid_grant"}""")
                            .build()
                    }
                }
            }

        assertTrue(url.startsWith(config.authorizeEndpoint.toString()))
        coordinator.complete("org.akbo.albedo.novels:/oauth2redirect?code=the-code&state=$state")

        assertEquals(SignInState.Idle, coordinator.state.value)
        assertEquals("r9", store.tokens!!.refreshToken)
        assertEquals("Pen", (session.state.value as SessionState.SignedIn).claims.name)
        assertNull(pendingStore.pending)
    }

    @Test
    fun `sign-in never exchanges a code whose state does not match`() {
        store.tokens = null
        val pendingStore = InMemoryPendingStore()
        val coordinator =
            SignInCoordinator(config, pendingStore, authService, session(), CoroutineScope(Dispatchers.Unconfined))
        coordinator.begin()

        coordinator.complete("org.akbo.albedo.novels:/oauth2redirect?code=the-code&state=forged")

        assertEquals(SignInState.Failed(SignInError.FAILED), coordinator.state.value)
        assertEquals(0, server.requestCount)
        assertNull(store.tokens)
    }

    @Test
    fun `closing the browser cancels the pending sign-in`() {
        val pendingStore = InMemoryPendingStore()
        val coordinator =
            SignInCoordinator(config, pendingStore, authService, session(), CoroutineScope(Dispatchers.Unconfined))
        coordinator.begin()

        coordinator.cancelIfInBrowser()

        assertEquals(SignInState.Idle, coordinator.state.value)
        assertNull(pendingStore.pending)
        assertFalse(coordinator.isRedirect("org.akbo.albedo.novels:/other"))
        assertTrue(coordinator.isRedirect("org.akbo.albedo.novels:/oauth2redirect?code=a"))
    }
}
