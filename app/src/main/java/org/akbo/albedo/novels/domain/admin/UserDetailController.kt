package org.akbo.albedo.novels.domain.admin

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.admin.AdminUserDto
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.writer.PageStatus

/** A change the service refused, shown under the control it belongs to. */
data class UserChangeError(
    val change: UserChange,
    val error: AdminError,
)

data class UserDetailState(
    val status: PageStatus = PageStatus.LOADING,
    val user: AdminUserDto? = null,
    val error: ContentError? = null,
    val refreshing: Boolean = false,
    val refreshError: ContentError? = null,
    /** The change on its way; every switch waits until it answers. */
    val saving: UserChange? = null,
    /** A change waiting for the administrator to confirm it. */
    val confirming: UserChange? = null,
    val changeError: UserChangeError? = null,
    /** The account is the signed-in administrator's own. */
    val ownAccount: Boolean = false,
) {
    fun hasRole(role: AdminRole): Boolean = user?.roles?.contains(role.wire) == true
}

/**
 * One account for administrators: its roles (one switch each) and whether it is enabled. Free of
 * Android so it runs in unit tests.
 *
 * - The screen shows the service's answer, never an optimistic change: a switch moves only when the
 *   service confirms, so a refused change (such as `409` for the last enabled administrator) leaves
 *   the account as it was and shows the service's message under that control.
 * - Removing the administrator role and disabling ask first.
 * - One change at a time: a second tap or another switch while one is saving is ignored.
 * - A refresh keeps the account shown; answers to an older load are dropped, and a load that
 *   overlapped a finished change is sent again so it cannot undo the change on screen.
 * - A change that failed without a clear answer (offline, unreadable) may still have been applied,
 *   so the account is loaded again; the error stays shown.
 * - Coroutine cancellation (the screen closing) is silent.
 */
class UserDetailController(
    private val scope: CoroutineScope,
    private val username: String,
    signedInUsername: String?,
    private val loadUser: suspend (String) -> ApiResult<AdminUserDto>,
    private val setRole: suspend (String, String, Boolean) -> ApiResult<AdminUserDto>,
    private val setEnabled: suspend (String, Boolean) -> ApiResult<AdminUserDto>,
    /** The service confirmed a change; lists showing this account can update. */
    private val onChanged: (AdminUserDto) -> Unit = {},
) {
    private val mutableState =
        MutableStateFlow(UserDetailState(ownAccount = AdminRules.isOwnAccount(username, signedInUsername)))
    val state: StateFlow<UserDetailState> = mutableState.asStateFlow()

    private var loadJob: Job? = null
    private var sequence = 0L
    private var writes = 0L

    fun load() {
        mutableState.update { it.copy(status = PageStatus.LOADING, error = null, refreshError = null) }
        start()
    }

    fun refresh(userRefresh: Boolean) {
        if (mutableState.value.status != PageStatus.READY) {
            if (loadJob?.isActive != true) load()
            return
        }
        if (!userRefresh && loadJob?.isActive == true) return
        mutableState.update { it.copy(refreshing = userRefresh || it.refreshing) }
        start()
    }

    private fun start() {
        loadJob?.cancel()
        val current = ++sequence
        loadJob =
            scope.launch {
                var result: ApiResult<AdminUserDto>
                do {
                    val writesBefore = writes
                    result = loadUser(username)
                    if (current != sequence) return@launch
                } while (writesBefore != writes)
                mutableState.update { state ->
                    when (result) {
                        is ApiResult.Success ->
                            state.copy(
                                status = PageStatus.READY,
                                user = result.value,
                                error = null,
                                refreshing = false,
                                refreshError = null,
                            )
                        is ApiResult.Failure -> {
                            val error = ContentError.of(result.failure)
                            if (state.status == PageStatus.READY && error != ContentError.NotFound) {
                                state.copy(refreshing = false, refreshError = error)
                            } else {
                                state.copy(status = PageStatus.ERROR, error = error, refreshing = false)
                            }
                        }
                    }
                }
            }
    }

    /** A switch was flipped: confirmed changes ask first, the rest are sent at once. */
    fun request(change: UserChange) {
        val state = mutableState.value
        val user = state.user ?: return
        if (state.saving != null || state.confirming != null || state.status != PageStatus.READY) return
        if (!changes(user, change)) return
        if (change.needsConfirmation) {
            mutableState.update { it.copy(confirming = change, changeError = null) }
        } else {
            send(change)
        }
    }

    fun confirm() {
        val change = mutableState.value.confirming ?: return
        mutableState.update { it.copy(confirming = null) }
        send(change)
    }

    fun dismissConfirm() {
        mutableState.update { it.copy(confirming = null) }
    }

    fun dismissRefreshError() {
        mutableState.update { it.copy(refreshError = null) }
    }

    private fun changes(
        user: AdminUserDto,
        change: UserChange,
    ): Boolean =
        when (change) {
            is UserChange.Role -> (change.role.wire in user.roles) != change.granted
            is UserChange.Enabled -> user.enabled != change.enabled
        }

    private fun send(change: UserChange) {
        if (mutableState.value.saving != null) return
        mutableState.update { it.copy(saving = change, changeError = null) }
        scope.launch {
            val result =
                try {
                    when (change) {
                        is UserChange.Role -> setRole(username, change.role.wire, change.granted)
                        is UserChange.Enabled -> setEnabled(username, change.enabled)
                    }
                } finally {
                    writes++
                    mutableState.update { it.copy(saving = null) }
                }
            when (result) {
                is ApiResult.Success -> {
                    mutableState.update { it.copy(user = result.value) }
                    onChanged(result.value)
                }
                is ApiResult.Failure -> {
                    val error = AdminError.of(result.failure)
                    mutableState.update { it.copy(changeError = UserChangeError(change, error)) }
                    // The change may have been applied (a timeout after it was saved, an unreadable
                    // answer): show what the service has now.
                    if (error == AdminError.Unreachable || error == AdminError.Malformed) refresh(userRefresh = false)
                }
            }
        }
    }
}
