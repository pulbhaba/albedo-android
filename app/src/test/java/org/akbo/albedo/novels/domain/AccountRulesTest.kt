package org.akbo.albedo.novels.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountRulesTest {
    @Test
    fun `accepts usernames of 3 to 32 letters, digits, underscore, dash and dot`() {
        listOf("abc", "reader_1", "a.b-c", "A1", "x".repeat(32), "abc_", "abc-").forEach { name ->
            if (name.length >= 3) assertNull(name, AccountRules.validateUsername(name))
        }
    }

    @Test
    fun `rejects usernames outside the rule`() {
        listOf("ab", "x".repeat(33), "_abc", ".abc", "abc.", "a..b", "ab c", "අකුරු", "a@b").forEach { name ->
            assertEquals(name, Message.USERNAME_RULE, AccountRules.validateUsername(name))
        }
    }

    @Test
    fun `reserved usernames are not available, ignoring case`() {
        assertEquals(Message.USERNAME_NOT_AVAILABLE, AccountRules.validateUsername("Me"))
        assertEquals(Message.USERNAME_NOT_AVAILABLE, AccountRules.validateUsername("OAUTH2"))
    }

    @Test
    fun `an empty username is required`() {
        assertEquals(Message.USERNAME_REQUIRED, AccountRules.validateUsername(""))
    }

    @Test
    fun `passwords need 12 characters, both cases, a digit and a symbol, without spaces`() {
        assertNull(AccountRules.validatePassword("Correct-Horse-9"))
        listOf(
            "Short-1a",
            "alllowercase-1",
            "ALLUPPERCASE-1",
            "NoDigitsHere-x",
            "NoSymbols12345",
            "Has Space-123",
            "Has\u00A0Space-123",
        ).forEach {
            assertEquals(it, Message.PASSWORD_RULE, AccountRules.validatePassword(it))
        }
    }

    @Test
    fun `counts code points, not UTF-16 units`() {
        assertEquals(2, AccountRules.codePointLength("😀😀"))
    }

    @Test
    fun `refuses control, separator and invisible format characters`() {
        assertTrue(AccountRules.hasDisallowedCharacter("pen\nname"))
        assertTrue(AccountRules.hasDisallowedCharacter("pen\u2028name"))
        assertTrue(AccountRules.hasDisallowedCharacter("pen\u200Bname"))
        assertTrue(AccountRules.hasDisallowedCharacter("\u202Epen"))
        assertTrue(AccountRules.hasDisallowedCharacter("\uFEFFpen"))
        assertTrue(AccountRules.hasDisallowedCharacter("\uD800"))
    }

    @Test
    fun `follows the shared joiner rule`() {
        assertFalse(AccountRules.hasDisallowedCharacter("👩\u200D💻"))
        assertFalse(AccountRules.hasDisallowedCharacter("ශ්\u200Dරී"))
        assertFalse(AccountRules.hasDisallowedCharacter("අ\u200Cවන"))
        assertTrue(AccountRules.hasDisallowedCharacter("\u200Dpen"))
        assertTrue(AccountRules.hasDisallowedCharacter("pen\u200D"))
        assertTrue(AccountRules.hasDisallowedCharacter("pen \u200Dname"))
    }

    @Test
    fun `email addresses refuse every joiner`() {
        assertTrue(AccountRules.hasHiddenCharacter("rea\u200Dder@example.org"))
        assertFalse(AccountRules.hasHiddenCharacter("reader@example.org"))
    }

    @Test
    fun `checks email addresses loosely`() {
        assertTrue(AccountRules.isEmail("reader@example.org"))
        assertFalse(AccountRules.isEmail("reader@"))
        assertFalse(AccountRules.isEmail("re ader@example.org"))
    }
}
