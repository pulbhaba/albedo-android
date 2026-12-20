package org.akbo.albedo.novels.domain.admin

import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.domain.AppArea
import org.akbo.albedo.novels.domain.Roles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminRulesTest {
    @Test
    fun `only administrators see the Admin area`() {
        assertTrue(AppArea.ADMIN.isAllowed(setOf(Roles.ADMIN)))
        for (roles in listOf(emptySet(), setOf(Roles.USER), setOf(Roles.EDITOR), setOf(Roles.USER, Roles.EDITOR))) {
            assertFalse(roles.toString(), AppArea.ADMIN.isAllowed(roles))
        }
    }

    @Test
    fun `an admin-only account sees only Admin and Account and starts on Admin`() {
        assertEquals(listOf(AppArea.ADMIN, AppArea.ACCOUNT), AppArea.allowed(setOf(Roles.ADMIN)))
        assertEquals(AppArea.ADMIN, AppArea.start(setOf(Roles.ADMIN)))
    }

    @Test
    fun `roles stay independent for administrators who also read or write`() {
        assertEquals(
            listOf(AppArea.NOVELS, AppArea.LIBRARY, AppArea.BECOME_WRITER, AppArea.ADMIN, AppArea.ACCOUNT),
            AppArea.allowed(setOf(Roles.ADMIN, Roles.USER)),
        )
        assertEquals(
            listOf(AppArea.MY_NOVELS, AppArea.ADMIN, AppArea.ACCOUNT),
            AppArea.allowed(setOf(Roles.ADMIN, Roles.EDITOR)),
        )
    }

    @Test
    fun `admin roles map to the wire names`() {
        assertEquals(listOf(Roles.USER, Roles.EDITOR, Roles.ADMIN), AdminRole.entries.map { it.wire })
        assertEquals(AdminRole.WRITER, AdminRole.of("ROLE_EDITOR"))
        assertEquals(null, AdminRole.of("ROLE_POWER_USER"))
    }

    @Test
    fun `removing the admin role and disabling ask first`() {
        assertTrue(UserChange.Role(AdminRole.ADMINISTRATOR, granted = false).needsConfirmation)
        assertTrue(UserChange.Enabled(false).needsConfirmation)
        assertFalse(UserChange.Role(AdminRole.ADMINISTRATOR, granted = true).needsConfirmation)
        assertFalse(UserChange.Role(AdminRole.WRITER, granted = false).needsConfirmation)
        assertFalse(UserChange.Role(AdminRole.READER, granted = false).needsConfirmation)
        assertFalse(UserChange.Enabled(true).needsConfirmation)
    }

    @Test
    fun `own account matches the signed-in username`() {
        assertTrue(AdminRules.isOwnAccount("admin", "admin"))
        assertTrue(AdminRules.isOwnAccount("Admin", "admin"))
        assertFalse(AdminRules.isOwnAccount("alice", "admin"))
        assertFalse(AdminRules.isOwnAccount("alice", null))
    }

    @Test
    fun `refusals keep the service message and 409 is the last-admin rule`() {
        val conflict = AdminError.of(ApiFailure.Http(409, "The last enabled administrator cannot be disabled."))
        assertEquals(AdminError.Refused(409, "The last enabled administrator cannot be disabled."), conflict)
        assertTrue(AdminRules.isLastAdmin(conflict))
        assertFalse(AdminRules.isLastAdmin(AdminError.of(ApiFailure.Http(400, "bad"))))
        assertEquals(AdminError.NotFound, AdminError.of(ApiFailure.Http(404, "")))
        assertEquals(AdminError.Forbidden, AdminError.of(ApiFailure.Http(403, "")))
        assertEquals(AdminError.Unreachable, AdminError.of(ApiFailure.Network))
        assertEquals(AdminError.Malformed, AdminError.of(ApiFailure.Malformed))
    }

    @Test
    fun `resolution reasons are optional and limited in code points`() {
        val request =
            org.akbo.albedo.novels.data.admin
                .WriterRequestDto(id = "1", username = "bob", status = "PENDING")
        assertFalse(Resolution(request, approve = true).reasonTooLong)
        assertFalse(Resolution(request, approve = true, reason = "a".repeat(1024)).reasonTooLong)
        assertTrue(Resolution(request, approve = true, reason = "a".repeat(1025)).reasonTooLong)
        // Surrogate pairs count once, as the service counts.
        assertFalse(Resolution(request, approve = false, reason = "\uD83D\uDE00".repeat(1024)).reasonTooLong)
        assertFalse(Resolution(request, approve = false, reason = "  " + "a".repeat(1024) + "  ").reasonTooLong)
    }
}
