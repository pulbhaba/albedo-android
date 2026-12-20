package org.akbo.albedo.novels.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenClaimsTest {
    @Test
    fun `decodes username, pen name, roles and expiry`() {
        val claims =
            TokenClaims.decode(
                TestTokens.jwt(
                    """{"sub":"writer1","name":"Kalpana","roles":["ROLE_USER","ROLE_EDITOR"],"exp":1767225600,"scope":["read","write"]}""",
                ),
            )!!

        assertEquals("writer1", claims.username)
        assertEquals("Kalpana", claims.name)
        assertEquals(setOf("ROLE_USER", "ROLE_EDITOR"), claims.roles)
        assertEquals(1767225600L, claims.expiresAt)
    }

    @Test
    fun `falls back to the username without a pen name`() {
        assertEquals("reader", TokenClaims.decode(TestTokens.jwt("""{"sub":"reader","roles":[]}"""))!!.name)
        assertEquals("reader", TokenClaims.decode(TestTokens.jwt("""{"sub":"reader","name":"  "}"""))!!.name)
    }

    @Test
    fun `reads roles from a space or comma separated string`() {
        val spaced = TokenClaims.decode(TestTokens.jwt("""{"sub":"a","roles":"ROLE_USER ROLE_ADMIN"}"""))!!
        val commas = TokenClaims.decode(TestTokens.jwt("""{"sub":"a","roles":"ROLE_USER, ROLE_EDITOR,read"}"""))!!

        assertEquals(setOf("ROLE_USER", "ROLE_ADMIN"), spaced.roles)
        assertEquals(setOf("ROLE_USER", "ROLE_EDITOR"), commas.roles)
    }

    @Test
    fun `falls back to the authorities claim`() {
        val claims = TokenClaims.decode(TestTokens.jwt("""{"sub":"a","authorities":["ROLE_ADMIN"]}"""))!!

        assertEquals(setOf("ROLE_ADMIN"), claims.roles)
    }

    @Test
    fun `has no roles when the claim is missing or not text`() {
        assertTrue(TokenClaims.decode(TestTokens.jwt("""{"sub":"a"}"""))!!.roles.isEmpty())
        assertTrue(TokenClaims.decode(TestTokens.jwt("""{"sub":"a","roles":[1,null,""]}"""))!!.roles.isEmpty())
    }

    @Test
    fun `decodes non-ASCII pen names`() {
        assertEquals("සිත්තරා", TokenClaims.decode(TestTokens.jwt("""{"sub":"a","name":"සිත්තරා"}"""))!!.name)
    }

    @Test
    fun `rejects tokens that are not readable JWTs`() {
        assertNull(TokenClaims.decode("opaque"))
        assertNull(TokenClaims.decode("a.%%%.c"))
        assertNull(TokenClaims.decode(TestTokens.jwt("""["not an object"]""")))
        assertNull(TokenClaims.decode(TestTokens.jwt("""{"roles":["ROLE_USER"]}""")))
    }
}
