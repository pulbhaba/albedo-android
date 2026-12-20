package org.akbo.albedo.novels.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorizationFlowTest {
    private val config = OAuthConfig("http://10.0.2.2:8080", "albedo-mobile", "org.akbo.albedo.novels:/oauth2redirect")
    private val pending =
        PendingAuthorization(state = "state-1", codeVerifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")

    @Test
    fun `builds the authorize URL with PKCE S256 and the API scopes only`() {
        val url = AuthorizationRequests.authorizationUrl(config, pending)

        assertEquals(
            "http://10.0.2.2:8080/oauth2/authorize",
            url
                .newBuilder()
                .query(null)
                .build()
                .toString(),
        )
        assertEquals("code", url.queryParameter("response_type"))
        assertEquals("albedo-mobile", url.queryParameter("client_id"))
        assertEquals("org.akbo.albedo.novels:/oauth2redirect", url.queryParameter("redirect_uri"))
        assertEquals("read write", url.queryParameter("scope"))
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", url.queryParameter("code_challenge"))
        assertEquals("S256", url.queryParameter("code_challenge_method"))
        assertEquals("state-1", url.queryParameter("state"))
        assertTrue("scope=read%20write" in url.toString())
    }

    @Test
    fun `never requests openid, a secret, the password grant or the plain verifier`() {
        val url = AuthorizationRequests.authorizationUrl(config, pending).toString()

        assertFalse("openid" in url)
        assertFalse("client_secret" in url)
        assertFalse("password" in url)
        assertFalse(pending.codeVerifier in url)
    }

    @Test
    fun `asks for the login form only when forced`() {
        val normal = AuthorizationRequests.authorizationUrl(config, pending)
        val forced = AuthorizationRequests.authorizationUrl(config, pending, forceLogin = true)

        assertNull(normal.queryParameter("prompt"))
        assertEquals("login", forced.queryParameter("prompt"))
        assertEquals(listOf("login"), forced.queryParameterValues("prompt"))
        assertTrue(forced.toString().endsWith("&prompt=login"))
        // Everything else stays the same.
        assertEquals(
            normal.queryParameterNames,
            forced.queryParameterNames - "prompt",
        )
        normal.queryParameterNames.forEach { assertEquals(normal.queryParameter(it), forced.queryParameter(it)) }
    }

    @Test
    fun `endpoints keep a path prefix of the base URL`() {
        val prefixed =
            OAuthConfig("https://example.org/auth/", "albedo-mobile", "org.akbo.albedo.novels:/oauth2redirect")

        assertEquals("https://example.org/auth/oauth2/token", prefixed.tokenEndpoint.toString())
        assertEquals("https://example.org/auth/oauth2/revoke", prefixed.revokeEndpoint.toString())
        assertEquals("https://example.org/auth/user/logout", prefixed.logoutEndpoint.toString())
    }

    @Test
    fun `reads the code from a redirect with the expected state`() {
        val callback =
            AuthorizationCallback.parse(
                "org.akbo.albedo.novels:/oauth2redirect?code=abc%2B1&state=state-1",
                config.redirectUri,
                "state-1",
            )

        assertEquals(AuthorizationCallback.Code("abc+1"), callback)
    }

    @Test
    fun `refuses a redirect with another state`() {
        val callback =
            AuthorizationCallback.parse(
                "org.akbo.albedo.novels:/oauth2redirect?code=abc&state=other",
                config.redirectUri,
                "state-1",
            )

        assertEquals(AuthorizationCallback.StateMismatch, callback)
    }

    @Test
    fun `refuses a redirect without state`() {
        val callback =
            AuthorizationCallback.parse(
                "org.akbo.albedo.novels:/oauth2redirect?code=abc",
                config.redirectUri,
                "state-1",
            )

        assertEquals(AuthorizationCallback.StateMismatch, callback)
    }

    @Test
    fun `reports a server error from the redirect`() {
        val callback =
            AuthorizationCallback.parse(
                "org.akbo.albedo.novels:/oauth2redirect?error=invalid_scope&error_description=OAuth%202.0&state=state-1",
                config.redirectUri,
                "state-1",
            )

        assertEquals(AuthorizationCallback.Error("invalid_scope", "OAuth 2.0"), callback)
    }

    @Test
    fun `ignores other URIs`() {
        assertEquals(
            AuthorizationCallback.Invalid,
            AuthorizationCallback.parse(
                "org.akbo.albedo.novels:/other?code=a&state=state-1",
                config.redirectUri,
                "state-1",
            ),
        )
        assertEquals(
            AuthorizationCallback.Invalid,
            AuthorizationCallback.parse(
                "https://evil.example/oauth2redirect?code=a&state=state-1",
                config.redirectUri,
                "state-1",
            ),
        )
        assertEquals(
            AuthorizationCallback.Invalid,
            AuthorizationCallback.parse(
                "org.akbo.albedo.novels:/oauth2redirect?state=state-1",
                config.redirectUri,
                "state-1",
            ),
        )
    }

    @Test
    fun `token response keeps a missing refresh token null`() {
        val response =
            org.akbo.albedo.novels.data.api.ApiClients.json
                .decodeFromString(
                    TokenResponse.serializer(),
                    """{"access_token":"a","token_type":"Bearer","expires_in":3599}""",
                )

        assertEquals("a", response.accessToken)
        assertNull(response.refreshToken)
        assertEquals(3599L, response.expiresIn)
    }
}
