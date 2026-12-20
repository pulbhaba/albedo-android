package org.akbo.albedo.novels.domain

import org.akbo.albedo.novels.domain.AppArea.ACCOUNT
import org.akbo.albedo.novels.domain.AppArea.ADMIN
import org.akbo.albedo.novels.domain.AppArea.BECOME_WRITER
import org.akbo.albedo.novels.domain.AppArea.LIBRARY
import org.akbo.albedo.novels.domain.AppArea.MY_NOVELS
import org.akbo.albedo.novels.domain.AppArea.NOVELS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AppAreaTest {
    private val reader = setOf(Roles.USER)
    private val editor = setOf(Roles.EDITOR)
    private val admin = setOf(Roles.ADMIN)

    @Test
    fun `a reader gets the reader areas and lands on Novels`() {
        assertEquals(listOf(NOVELS, LIBRARY, BECOME_WRITER, ACCOUNT), AppArea.allowed(reader))
        assertEquals(NOVELS, AppArea.start(reader))
    }

    @Test
    fun `an editor-only account has no reader screens and lands on My novels`() {
        assertEquals(listOf(MY_NOVELS, ACCOUNT), AppArea.allowed(editor))
        assertEquals(MY_NOVELS, AppArea.start(editor))
    }

    @Test
    fun `an admin-only account sees only Admin and Account`() {
        assertEquals(listOf(ADMIN, ACCOUNT), AppArea.allowed(admin))
        assertEquals(ADMIN, AppArea.start(admin))
    }

    @Test
    fun `a reader who writes no longer sees Become a writer`() {
        assertEquals(listOf(NOVELS, LIBRARY, MY_NOVELS, ACCOUNT), AppArea.allowed(reader + editor))
        assertEquals(NOVELS, AppArea.start(reader + editor))
    }

    @Test
    fun `an editor and admin lands on My novels`() {
        assertEquals(MY_NOVELS, AppArea.start(editor + admin))
        assertFalse(NOVELS.isAllowed(editor + admin))
    }

    @Test
    fun `an account without roles has only Account`() {
        assertEquals(listOf(ACCOUNT), AppArea.allowed(emptySet()))
        assertEquals(ACCOUNT, AppArea.start(emptySet()))
    }

    @Test
    fun `unknown roles grant nothing`() {
        assertEquals(listOf(ACCOUNT), AppArea.allowed(setOf("ROLE_SUPERUSER", "read")))
    }
}
