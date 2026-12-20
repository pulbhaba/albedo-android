package org.akbo.albedo.novels.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.admin.AdminRepository
import org.akbo.albedo.novels.data.admin.AdminUserDto
import org.akbo.albedo.novels.data.admin.UserFilters
import org.akbo.albedo.novels.domain.admin.AdminUpdates
import org.akbo.albedo.novels.domain.admin.PagedListController
import org.akbo.albedo.novels.domain.admin.PagedListState
import org.akbo.albedo.novels.domain.admin.RequestFilter
import org.akbo.albedo.novels.domain.admin.UserChange
import org.akbo.albedo.novels.domain.admin.UserDetailController
import org.akbo.albedo.novels.domain.admin.UserDetailState
import org.akbo.albedo.novels.domain.admin.WriterRequestsController
import org.akbo.albedo.novels.domain.admin.WriterRequestsState

/** Users: search, role and enabled filters, paged. [admin] carries the session the screen was opened in. */
class AdminUsersViewModel(
    admin: AdminRepository,
    updates: AdminUpdates,
) : ViewModel() {
    private val controller =
        PagedListController<AdminUserDto, UserFilters>(
            scope = viewModelScope,
            initialFilters = UserFilters(),
            keyOf = { it.username },
        ) { filters, page -> admin.users(filters, page) }

    val state: StateFlow<PagedListState<AdminUserDto, UserFilters>> = controller.state

    init {
        controller.load()
        // An account changed on its screen updates its row; the list is not reloaded.
        viewModelScope.launch { updates.users.collect { controller.replace(it) } }
    }

    fun retry() = controller.load()

    fun refresh() = controller.refresh(userRefresh = true)

    /** Back from an account or another tab: a loaded list stays as it is (changes arrive by row). */
    fun onShown() = controller.resume()

    fun setFilters(filters: UserFilters) = controller.setFilters(filters)

    fun loadMore() = controller.loadMore()

    fun dismissRefreshError() = controller.dismissRefreshError()
}

/** One account: roles and enabled. */
class AdminUserViewModel(
    username: String,
    signedInUsername: String?,
    admin: AdminRepository,
    onChanged: (AdminUserDto) -> Unit = {},
) : ViewModel() {
    private val controller =
        UserDetailController(
            scope = viewModelScope,
            username = username,
            signedInUsername = signedInUsername,
            loadUser = admin::user,
            setRole = admin::setRole,
            setEnabled = admin::setEnabled,
            onChanged = onChanged,
        )

    val state: StateFlow<UserDetailState> = controller.state

    init {
        controller.load()
    }

    fun retry() = controller.load()

    fun refresh() = controller.refresh(userRefresh = true)

    fun onShown() = controller.refresh(userRefresh = false)

    fun request(change: UserChange) = controller.request(change)

    fun confirm() = controller.confirm()

    fun dismissConfirm() = controller.dismissConfirm()

    fun dismissRefreshError() = controller.dismissRefreshError()
}

/** Writer requests by status; resolutions update the Admin tab's pending count. */
class WriterRequestsViewModel(
    admin: AdminRepository,
    onPendingCount: (Int?) -> Unit,
) : ViewModel() {
    private val controller =
        WriterRequestsController(
            scope = viewModelScope,
            fetch = admin::writerRequests,
            resolve = admin::resolve,
            onPendingChanged = onPendingCount,
        )

    val state: StateFlow<WriterRequestsState> = controller.state

    init {
        controller.load()
    }

    fun retry() = controller.load()

    fun refresh() = controller.refresh(userRefresh = true)

    fun onShown() = controller.refresh(userRefresh = false)

    fun setFilter(filter: RequestFilter) = controller.setFilter(filter)

    fun approve(id: String) = controller.startResolution(id, approve = true)

    fun reject(id: String) = controller.startResolution(id, approve = false)

    fun editReason(reason: String) = controller.editReason(reason)

    fun submit() = controller.submitResolution()

    fun cancel() = controller.cancelResolution()

    fun dismissMessage() = controller.dismissMessage()

    fun dismissRefreshError() = controller.dismissRefreshError()
}
