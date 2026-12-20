package org.akbo.albedo.novels.config

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

class AppConfigTest {
    private val config = AppConfig.fromBuildConfig()

    @Test
    fun `reads the endpoints and client configured for the build`() {
        assertEquals(System.getProperty("albedo.test.debugAuthBaseUrl"), config.authBaseUrl)
        assertEquals(System.getProperty("albedo.test.debugNovelsBaseUrl"), config.novelsBaseUrl)
        assertEquals(System.getProperty("albedo.test.oauthClientId"), config.oauthClientId)
    }

    @Test
    fun `defaults point at the local stack through the emulator host alias`() {
        // A developer may override the endpoints in ~/.gradle/gradle.properties; the defaults are checked only without.
        assumeTrue(System.getProperty("albedo.test.defaultEndpoints") == "true")

        assertEquals("http://10.0.2.2:8080", config.authBaseUrl)
        assertEquals("http://10.0.2.2:8000", config.novelsBaseUrl)
        assertEquals("albedo-mobile", config.oauthClientId)
    }

    @Test
    fun `redirects to the custom scheme registered for the mobile client`() {
        assertEquals("org.akbo.albedo.novels:/oauth2redirect", config.oauthRedirectUri)
    }
}
