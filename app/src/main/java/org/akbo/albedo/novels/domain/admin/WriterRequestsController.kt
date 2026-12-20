package org.akbo.albedo.novels.domain.admin

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.account.RoleRequestStatus
import org.akbo.albedo.novels.data.admin.WriterRequestDto
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.ListStatus

/** The request status a list shows. */
enum class RequestFilter(
    val wire: String,
) {
    PENDING(RoleRequestStatus.PENDING),
    APPROVED(RoleRequestStatus.APPROVED),
    REJECTED(RoleRequestStatus.REJECTED),
}

/** Approve or reject one request, with an optional reason the requester sees. */
data class Resolution(
    val request: WriterRequestDto,
    val approve: Boolean,
    val reason: String = "",
) {
    val reasonTooLong: Boolean get() = AdminRules.length(reason.trim()) > AdminRules.MAX_RESOLUTION_REASON
}

/** The result of a resolution, shown once. */
sealed interface RequestMessage {
    data class Resolved(
        val username: String,
        val approved: Boolean,
    ) : RequestMessage

    data class Failed(
        val username: String,
        val approve: Boolean,
        val error: AdminError,
    ) : RequestMessage
}

data class WriterRequestsState(
    val filter: RequestFilter = RequestFilter.PENDING,
    val status: ListStatus = ListStatus.LOADING,
    val items: List<WriterRequestDto> = emptyList(),
    val error: ContentError? = null,
    val refreshing: Boolean = false,
    val refreshError: ContentError? = null,
    /** The dialog asking for a reason before approving or rejecting. */
    val resolving: Resolution? = null,
    /** Requests with a resolution on its way; their buttons are disabled. */
    val busy: Set<String> = emptySet(),
    val message: RequestMessage? = null,
)

/**
 * Writer requests (`/admin/promotions`) for one status at a time, pending first. Free of Android so
 * it runs in unit tests.
 *
 * - The list is empty only when the service answers `204` or an explicit `[]`.
 * - A refresh keeps the list; answers to an older load or another filter are dropped.
 * - A resolution is applied only when the service confirms it: the request then shows its new
 *   status (or leaves the Pending list); a refusal is reported and the request stays as it was.
 *   A second tap while one is on its way is ignored.
 * - [onPendingChanged] runs after every confirmed resolution and every Pending list loaded, so the
 *   Admin tab's count follows.
 * - Coroutine cancellation (the screen closing) is silent.
 */
class WriterRequestsController(
    private val scope: CoroutineScope,
    private val fetch: suspend (String) -> ApiResult<List<WriterRequestDto>>,
    private val resolve: suspend (id: String, approve: Boolean, reason: String?) -> ApiResult<WriterRequestDto>,
    private val onPendingChanged: (count: Int?) -> Unit = {},
) {
    private val mutableState = MutableStateFlow(WriterRequestsState())
    val state: StateFlow<WriterRequestsState> = mutableState.asStateFlow()

    private var loadJob: Job? = null
    private var sequence = 0L
    private var writes = 0L

    private val loaded: Boolean
        get() = mutableState.value.status == ListStatus.READY || mutableState.value.status == ListStatus.EMPTY

    fun load() {
        mutableState.update { it.copy(status = ListStatus.LOADING, error = null, refreshError = null) }
        start()
    }

    fun setFilter(filter: RequestFilter) {
        if (filter == mutableState.value.filter) return
        mutableState.update {
            it.copy(
                filter = filter,
                status = ListStatus.LOADING,
                items = emptyList(),
                error = null,
                refreshError = null,
            )
        }
        start()
    }

    fun refresh(userRefresh: Boolean) {
        if (!loaded) {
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
        val filter = mutableState.value.filter
        loadJob =
            scope.launch {
                var result: ApiResult<List<WriterRequestDto>>
                do {
                    val writesBefore = writes
                    result = fetch(filter.wire)
                    if (current != sequence) return@launch
                } while (writesBefore != writes)
                mutableState.update { state ->
                    when (result) {
                        is ApiResult.Success -> {
                            val items = result.value.distinctBy { it.id }
                            state.copy(
                                status = if (items.isEmpty()) ListStatus.EMPTY else ListStatus.READY,
                                items = items,
                                error = null,
                                refreshing = false,
                                refreshError = null,
                            )
                        }
                        is ApiResult.Failure -> {
                            val error = ContentError.of(result.failure)
                            if (state.status == ListStatus.READY || state.status == ListStatus.EMPTY) {
                                state.copy(refreshing = false, refreshError = error)
                            } else {
                                state.copy(
                                    status = ListStatus.ERROR,
                                    error = error,
                                    items = emptyList(),
                                    refreshing = false,
                                )
                            }
                        }
                    }
                }
                if (filter == RequestFilter.PENDING && result is ApiResult.Success) {
                    onPendingChanged(mutableState.value.items.size)
                }
            }
    }

    /** Opens the reason dialog for a pending request. */
    fun startResolution(
        requestId: String,
        approve: Boolean,
    ) {
        val state = mutableState.value
        val request = state.items.firstOrNull { it.id == requestId } ?: return
        if (request.status != RoleRequestStatus.PENDING || requestId in state.busy || state.resolving != null) return
        mutableState.update { it.copy(resolving = Resolution(request, approve), message = null) }
    }

    fun editReason(reason: String) {
        mutableState.update { state -> state.copy(resolving = state.resolving?.copy(reason = reason)) }
    }

    fun cancelResolution() {
        mutableState.update { it.copy(resolving = null) }
    }

    /** Sends the open resolution; a reason over the limit keeps the dialog open. */
    fun submitResolution() {
        val resolution = mutableState.value.resolving ?: return
        if (resolution.reasonTooLong) return
        val id = resolution.request.id
        if (id in mutableState.value.busy) return
        mutableState.update { it.copy(resolving = null, busy = it.busy + id, message = null) }
        scope.launch {
            val result =
                try {
                    resolve(id, resolution.approve, resolution.reason.trim().ifEmpty { null })
                } finally {
                    writes++
                    mutableState.update { it.copy(busy = it.busy - id) }
                }
            val username = resolution.request.username
            when (result) {
                is ApiResult.Success -> {
                    mutableState.update { state ->
                        val answer = result.value
                        val items =
                            if (answer.status != state.filter.wire) {
                                state.items.filterNot { it.id == id }
                            } else {
                                state.items.map { if (it.id == id) answer else it }
                            }
                        state.copy(
                            items = items,
                            status = if (items.isEmpty()) ListStatus.EMPTY else ListStatus.READY,
                            message = RequestMessage.Resolved(username, answer.status == RoleRequestStatus.APPROVED),
                        )
                    }
                    onPendingChanged(null)
                }
                is ApiResult.Failure -> {
                    val error = AdminError.of(result.failure)
                    mutableState.update {
                        it.copy(message = RequestMessage.Failed(username, resolution.approve, error))
                    }
                    // Resolved or removed elsewhere: show what the service has now.
                    if (error is AdminError.NotFound || (error as? AdminError.Refused)?.status == BAD_REQUEST) {
                        refresh(userRefresh = false)
                        onPendingChanged(null)
                    }
                }
            }
        }
    }

    fun dismissMessage() {
        mutableState.update { it.copy(message = null) }
    }

    fun dismissRefreshError() {
        mutableState.update { it.copy(refreshError = null) }
    }

    private companion object {
        const val BAD_REQUEST = 400
    }
}

/**
 * The number of pending writer requests on the Admin tab. Null until known or when it could not be
 * loaded (the tab then shows no number rather than a wrong one). Only the newest answer counts.
 */
class PendingRequestsCounter(
    private val scope: CoroutineScope,
    private val fetch: suspend () -> ApiResult<List<WriterRequestDto>>,
) {
    private val mutableCount = MutableStateFlow<Int?>(null)
    val count: StateFlow<Int?> = mutableCount.asStateFlow()

    private var job: Job? = null
    private var sequence = 0L

    fun load() {
        job?.cancel()
        val current = ++sequence
        job =
            scope.launch {
                val result = fetch()
                if (current != sequence) return@launch
                // A failed count keeps the last known one.
                if (result is ApiResult.Success) {
                    mutableCount.value =
                        result.value.count { it.status == RoleRequestStatus.PENDING }
                }
            }
    }

    /** The Pending list just loaded with [value] requests: newer than any count on its way. */
    fun set(value: Int) {
        job?.cancel()
        sequence++
        mutableCount.value = value
    }
}
