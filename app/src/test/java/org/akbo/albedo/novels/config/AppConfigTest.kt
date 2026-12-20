package org.akbo.albedo.novels.config

import org.junit.Assert.assertEquals
import org.junit.Test

class AppConfigTest {
    @Test
    fun `debug build points at the local stack through the emulator host alias`() {
        val config = AppConfig.fromBuildConfig()

        assertEquals("http://10.0.2.2:8080", config.authBaseUrl)
        assertEquals("http://10.0.2.2:8000", config.novelsBaseUrl)
    }

    @Test
    fun `uses the public mobile client and its custom-scheme redirect`() {
        val config = AppConfig.fromBuildConfig()

        assertEquals("albedo-mobile", config.oauthClientId)
        assertEquals("org.akbo.albedo.novels:/oauth2redirect", config.oauthRedirectUri)
    }
}
