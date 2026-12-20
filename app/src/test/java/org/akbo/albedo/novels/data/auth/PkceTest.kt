package org.akbo.albedo.novels.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceTest {
    @Test
    fun `computes the RFC 7636 appendix B challenge`() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }

    @Test
    fun `verifiers are 43 unreserved characters and differ every time`() {
        val first = Pkce.newVerifier()
        val second = Pkce.newVerifier()

        assertEquals(43, first.length)
        assertTrue(first.matches(Regex("^[A-Za-z0-9_-]+$")))
        assertNotEquals(first, second)
    }

    @Test
    fun `challenges have no padding`() {
        assertTrue('=' !in Pkce.challenge(Pkce.newVerifier()))
    }

    @Test
    fun `states are random`() {
        assertNotEquals(Pkce.newState(), Pkce.newState())
    }
}
