package org.akbo.albedo.novels.ui.writer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.akbo.albedo.novels.data.account.AccountApi
import org.akbo.albedo.novels.data.account.RoleRequestCreate
import org.akbo.albedo.novels.data.account.RoleRequestDto
import org.akbo.albedo.novels.data.account.RoleRequestStatus
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.api.apiCall
import org.akbo.albedo.novels.data.api.successOrThrow
import org.akbo.albedo.novels.data.auth.RefreshOutcome
import org.akbo.albedo.novels.data.auth.SessionManager
import org.akbo.albedo.novels.data.auth.SessionState
import org.akbo.albedo.novels.domain.Roles

sealed interface WriterNotice {
    data object Sent : WriterNotice

    /** [message] is the service's explanation, or null for the generic one. */
    data class SendFailed(
        val message: String?,
    ) : WriterNotice

    data object NotActiveYet : WriterNotice

    data object RefreshFailed : WriterNotice
}

data class BecomeWriterState(
    val loading: Boolean = true,
    val statusError: Boolean = false,
    /** The newest request; the service lists them newest first. */
    val latest: RoleRequestDto? = null,
    val submitting: Boolean = false,
    val refreshing: Boolean = false,
    val notice: WriterNotice? = null,
) {
    val isPending: Boolean get() = latest?.status == RoleRequestStatus.PENDING
    val isApproved: Boolean get() = latest?.status == RoleRequestStatus.APPROVED
    val isRejected: Boolean get() = latest?.status == RoleRequestStatus.REJECTED

    /** A new request can go out only when the status is known and none is pending. */
    val canRequest: Boolean get() = !loading && !statusError && !isPending && !isApproved
}

class BecomeWriterViewModel(
    private val api: AccountApi,
    private val session: SessionManager,
) : ViewModel() {
    private val mutableState = MutableStateFlow(BecomeWriterState())
    val state: StateFlow<BecomeWriterState> = mutableState.asStateFlow()

    init {
        load()
    }

    fun load() {
        mutableState.update { it.copy(loading = true, statusError = false) }
        viewModelScope.launch {
            // No body (`204`) means no requests; any other body that is not a list is an error, not "none".
            when (
                val result =
                    apiCall {
                        api
                            .myRoleRequests()
                            .successOrThrow()
                            .body()
                            .orEmpty()
                    }
            ) {
                is ApiResult.Success ->
                    mutableState.update {
                        it.copy(
                            loading = false,
                            latest = result.value.firstOrNull(),
                        )
                    }
                is ApiResult.Failure ->
                    mutableState.update {
                        it.copy(
                            loading = false,
                            statusError = true,
                            latest = null,
                        )
                    }
            }
        }
    }

    fun requestWriterAccess() {
        val current = mutableState.value
        if (!current.canRequest || current.submitting) return
        mutableState.update { it.copy(submitting = true, notice = null) }
        viewModelScope.launch {
            val request = RoleRequestCreate(requestedRole = Roles.EDITOR, evidence = EVIDENCE)
            when (val result = apiCall { api.requestRole(request) }) {
                is ApiResult.Success ->
                    mutableState.update {
                        it.copy(
                            submitting = false,
                            latest = result.value,
                            notice = WriterNotice.Sent,
                        )
                    }
                is ApiResult.Failure ->
                    mutableState.update {
                        val message =
                            (result.failure as? ApiFailure.Http)?.message?.takeIf { text ->
                                text.isNotEmpty()
                            }
                        it.copy(submitting = false, notice = WriterNotice.SendFailed(message))
                    }
            }
        }
    }

    /**
     * A token refresh loads the account's current roles, including an approved writer role. With the
     * writer role the signed-in shell is rebuilt for the new roles, so this screen goes away.
     */
    fun refreshAccess() {
        if (mutableState.value.refreshing) return
        mutableState.update { it.copy(refreshing = true, notice = null) }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) { session.refreshNow() }
            val isWriter = (session.state.value as? SessionState.SignedIn)?.claims?.hasRole(Roles.EDITOR) == true
            mutableState.update {
                it.copy(
                    refreshing = false,
                    notice =
                        when {
                            isWriter -> null
                            outcome == RefreshOutcome.REFRESHED -> WriterNotice.NotActiveYet
                            else -> WriterNotice.RefreshFailed
                        },
                )
            }
        }
    }

    private companion object {
        /** The web app sends a fixed text too; administrators see who asked and when. */
        const val EVIDENCE = "Requested writer access from the Become a writer screen of the Android app."
    }
}
