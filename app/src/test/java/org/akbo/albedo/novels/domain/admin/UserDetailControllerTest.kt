package org.akbo.albedo.novels.domain.admin

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.akbo.albedo.novels.data.admin.AdminUserDto
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.domain.Roles
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.writer.PageStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserDetailControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val loads = mutableListOf<CompletableDeferred<ApiResult<AdminUserDto>>>()
    private val writes = mutableListOf<Pair<String, CompletableDeferred<ApiResult<AdminUserDto>>>>()
    private val changed = mutableListOf<AdminUserDto>()

    private fun controller(signedIn: String? = "admin") =
        UserDetailController(
            scope = scope,
            username = "alice",
            signedInUsername = signedIn,
            loadUser = {
                val answer = CompletableDeferred<ApiResult<AdminUserDto>>()
                loads += answer
                answer.await()
            },
            setRole = { _, role, granted ->
                val answer = CompletableDeferred<ApiResult<AdminUserDto>>()
                writes += "${if (granted) "grant" else "revoke"} $role" to answer
                answer.await()
            },
            setEnabled = { _, enabled ->
                val answer = CompletableDeferred<ApiResult<AdminUserDto>>()
                writes += "enabled $enabled" to answer
                answer.await()
            },
            onChanged = { changed += it },
        )

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun user(
        vararg roles: String,
        enabled: Boolean = true,
    ) = AdminUserDto(username = "alice", roles = roles.toList(), enabled = enabled)

    private fun loaded(user: AdminUserDto = user(Roles.USER, Roles.ADMIN)): UserDetailController {
        val controller = controller()
        controller.load()
        loads.last().complete(ApiResult.Success(user))
        return controller
    }

    @Test
    fun `granting a role shows the service answer, not an optimistic change`() {
        val controller = loaded()
        controller.request(UserChange.Role(AdminRole.WRITER, granted = true))
        assertEquals("grant ROLE_EDITOR", writes.single().first)
        assertEquals(UserChange.Role(AdminRole.WRITER, granted = true), controller.state.value.saving)
        assertFalse(controller.state.value.hasRole(AdminRole.WRITER))

        writes.single().second.complete(ApiResult.Success(user(Roles.USER, Roles.EDITOR, Roles.ADMIN)))
        assertTrue(controller.state.value.hasRole(AdminRole.WRITER))
        assertNull(controller.state.value.saving)
        assertEquals(1, changed.size)
    }

    @Test
    fun `removing the admin role asks first and a 409 leaves the account as it was`() {
        val controller = loaded()
        controller.request(UserChange.Role(AdminRole.ADMINISTRATOR, granted = false))
        assertTrue(writes.isEmpty())
        assertEquals(UserChange.Role(AdminRole.ADMINISTRATOR, granted = false), controller.state.value.confirming)

        controller.confirm()
        assertEquals("revoke ROLE_ADMIN", writes.single().first)
        writes.single().second.complete(
            ApiResult.Failure(ApiFailure.Http(409, "The last enabled administrator cannot lose ROLE_ADMIN.")),
        )
        val state = controller.state.value
        assertTrue(state.hasRole(AdminRole.ADMINISTRATOR))
        assertEquals(
            UserChangeError(
                UserChange.Role(AdminRole.ADMINISTRATOR, granted = false),
                AdminError.Refused(409, "The last enabled administrator cannot lose ROLE_ADMIN."),
            ),
            state.changeError,
        )
        assertTrue(AdminRules.isLastAdmin(state.changeError!!.error))
        assertTrue(changed.isEmpty())
    }

    @Test
    fun `disabling asks first and can be dismissed`() {
        val controller = loaded()
        controller.request(UserChange.Enabled(false))
        assertEquals(UserChange.Enabled(false), controller.state.value.confirming)
        controller.dismissConfirm()
        assertNull(controller.state.value.confirming)
        assertTrue(writes.isEmpty())

        controller.request(UserChange.Enabled(false))
        controller.confirm()
        writes.single().second.complete(
            ApiResult.Failure(ApiFailure.Http(409, "The last enabled administrator cannot be disabled.")),
        )
        assertTrue(
            controller.state.value.user!!
                .enabled,
        )
        assertTrue(
            AdminRules.isLastAdmin(
                controller.state.value.changeError!!
                    .error,
            ),
        )
    }

    @Test
    fun `enabling applies at once`() {
        val controller = loaded(user(Roles.USER, enabled = false))
        controller.request(UserChange.Enabled(true))
        assertEquals("enabled true", writes.single().first)
        writes.single().second.complete(ApiResult.Success(user(Roles.USER, enabled = true)))
        assertTrue(
            controller.state.value.user!!
                .enabled,
        )
    }

    @Test
    fun `one change at a time and double taps are ignored`() {
        val controller = loaded()
        controller.request(UserChange.Role(AdminRole.WRITER, granted = true))
        controller.request(UserChange.Role(AdminRole.WRITER, granted = true))
        controller.request(UserChange.Role(AdminRole.READER, granted = false))
        controller.request(UserChange.Enabled(false))
        assertEquals(1, writes.size)
        assertNull(controller.state.value.confirming)
    }

    @Test
    fun `a change to the current value sends nothing`() {
        val controller = loaded()
        controller.request(UserChange.Role(AdminRole.READER, granted = true))
        controller.request(UserChange.Enabled(true))
        assertTrue(writes.isEmpty())
    }

    @Test
    fun `a failed write never looks done`() {
        val controller = loaded()
        controller.request(UserChange.Role(AdminRole.READER, granted = false))
        writes.single().second.complete(ApiResult.Failure(ApiFailure.Malformed))
        assertTrue(controller.state.value.hasRole(AdminRole.READER))
        assertEquals(
            AdminError.Malformed,
            controller.state.value.changeError!!
                .error,
        )
    }

    @Test
    fun `a load that overlapped a change is sent again`() {
        val controller = loaded()
        controller.refresh(userRefresh = true)
        controller.request(UserChange.Role(AdminRole.WRITER, granted = true))
        writes.single().second.complete(ApiResult.Success(user(Roles.USER, Roles.EDITOR, Roles.ADMIN)))
        // The refresh answers with the account from before the change: it is sent again, not shown.
        loads.last().complete(ApiResult.Success(user(Roles.USER, Roles.ADMIN)))
        assertTrue(controller.state.value.hasRole(AdminRole.WRITER))
        assertEquals(3, loads.size)
        loads.last().complete(ApiResult.Success(user(Roles.USER, Roles.EDITOR, Roles.ADMIN)))
        assertTrue(controller.state.value.hasRole(AdminRole.WRITER))
        assertFalse(controller.state.value.refreshing)
    }

    @Test
    fun `older loads are dropped and a failed refresh keeps the account`() {
        val controller = loaded()
        controller.refresh(userRefresh = true)
        val older = loads.last()
        controller.refresh(userRefresh = true)
        older.complete(ApiResult.Success(user()))
        assertTrue(controller.state.value.hasRole(AdminRole.ADMINISTRATOR))
        loads.last().complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(PageStatus.READY, controller.state.value.status)
        assertEquals(ContentError.Unreachable, controller.state.value.refreshError)
        assertTrue(controller.state.value.hasRole(AdminRole.ADMINISTRATOR))
    }

    @Test
    fun `a missing account is an error page`() {
        val controller = controller()
        controller.load()
        loads.last().complete(ApiResult.Failure(ApiFailure.Http(404, "")))
        assertEquals(PageStatus.ERROR, controller.state.value.status)
        assertEquals(ContentError.NotFound, controller.state.value.error)
    }

    @Test
    fun `editing your own account is flagged`() {
        assertFalse(controller(signedIn = "admin").state.value.ownAccount)
        assertTrue(controller(signedIn = "alice").state.value.ownAccount)
    }

    @Test
    fun `cancellation is silent`() {
        val controller = loaded()
        controller.request(UserChange.Role(AdminRole.WRITER, granted = true))
        scope.cancel()
        assertFalse(controller.state.value.hasRole(AdminRole.WRITER))
        assertNull(controller.state.value.changeError)
    }

    @Test
    fun `a write without a clear answer reloads the account, a refusal does not`() {
        val controller = loaded()
        controller.request(UserChange.Role(AdminRole.WRITER, granted = true))
        writes.last().second.complete(ApiResult.Failure(ApiFailure.Network))
        assertEquals(
            AdminError.Unreachable,
            controller.state.value.changeError!!
                .error,
        )
        assertEquals(2, loads.size)
        // The change had been saved before the connection dropped.
        loads.last().complete(ApiResult.Success(user(Roles.USER, Roles.EDITOR, Roles.ADMIN)))
        assertTrue(controller.state.value.hasRole(AdminRole.WRITER))

        controller.request(UserChange.Role(AdminRole.READER, granted = false))
        writes.last().second.complete(ApiResult.Failure(ApiFailure.Malformed))
        assertEquals(3, loads.size)
        loads.last().complete(ApiResult.Success(user(Roles.USER, Roles.EDITOR, Roles.ADMIN)))

        controller.request(UserChange.Role(AdminRole.WRITER, granted = false))
        writes.last().second.complete(ApiResult.Failure(ApiFailure.Http(409, "x")))
        assertEquals(3, loads.size)
    }
}
