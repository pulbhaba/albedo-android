package org.akbo.albedo.novels

import org.akbo.albedo.novels.data.admin.AdminUserDto
import org.akbo.albedo.novels.data.admin.UserFilters
import org.akbo.albedo.novels.data.admin.WriterRequestDto
import org.akbo.albedo.novels.domain.Roles
import org.akbo.albedo.novels.domain.admin.AdminError
import org.akbo.albedo.novels.domain.admin.AdminRole
import org.akbo.albedo.novels.domain.admin.PagedListState
import org.akbo.albedo.novels.domain.admin.RequestFilter
import org.akbo.albedo.novels.domain.admin.RequestMessage
import org.akbo.albedo.novels.domain.admin.Resolution
import org.akbo.albedo.novels.domain.admin.UserChange
import org.akbo.albedo.novels.domain.admin.UserChangeError
import org.akbo.albedo.novels.domain.admin.UserDetailState
import org.akbo.albedo.novels.domain.admin.WriterRequestsState
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.akbo.albedo.novels.domain.writer.PageStatus

/** Administration screen states for UI tests and screenshots; no server involved. */
object AdminFixtures {
    val admin = setOf(Roles.ADMIN)

    val nimali =
        AdminUserDto(
            username = "nimali_reads",
            firstName = "Nimali",
            lastName = "Perera",
            emailAddress = "nimali@example.org",
            displayName = "Nimali P.",
            roles = listOf(Roles.USER),
            enabled = true,
            createdTime = "2026-03-01T09:30:00",
            lastUpdatedTime = "2026-12-18T14:05:00",
        )

    val users =
        listOf(
            AdminUserDto(
                username = "admin",
                emailAddress = "admin@example.org",
                roles = listOf(Roles.ADMIN),
                enabled = true,
            ),
            AdminUserDto(
                username = "kasun_writes",
                displayName = "Kasun",
                emailAddress = "kasun@example.org",
                roles = listOf(Roles.EDITOR, Roles.USER),
                enabled = true,
            ),
            nimali,
            AdminUserDto(
                username = "old_account",
                roles = emptyList(),
                enabled = false,
                locked = true,
            ),
        )

    val usersState =
        PagedListState(
            filters = UserFilters(),
            status = ListStatus.READY,
            items = users,
            total = 42,
            pages = 1,
        )

    val usersNoMatch =
        PagedListState<AdminUserDto, UserFilters>(
            filters = UserFilters(query = "zzz", role = Roles.ADMIN),
            status = ListStatus.EMPTY,
        )

    val lastAdmin = AdminUserDto(username = "admin", roles = listOf(Roles.ADMIN), enabled = true)

    val userState = UserDetailState(status = PageStatus.READY, user = nimali)

    val ownAccountRefused =
        UserDetailState(
            status = PageStatus.READY,
            user = lastAdmin,
            ownAccount = true,
            changeError =
                UserChangeError(
                    UserChange.Role(AdminRole.ADMINISTRATOR, granted = false),
                    AdminError.Refused(409, "The last enabled administrator cannot lose ROLE_ADMIN."),
                ),
        )

    val savingWriter =
        UserDetailState(
            status = PageStatus.READY,
            user = nimali,
            saving = UserChange.Role(AdminRole.WRITER, granted = true),
        )

    val confirmDisable =
        UserDetailState(status = PageStatus.READY, user = nimali, confirming = UserChange.Enabled(false))

    val requests =
        listOf(
            WriterRequestDto(
                id = "7",
                username = "nimali_reads",
                firstName = "Nimali",
                lastName = "Perera",
                requestedRole = Roles.EDITOR,
                evidence = "I have written short stories for the school magazine and want to publish a novel here.",
                status = "PENDING",
                createdTime = "2026-12-19T08:00:00",
            ),
            WriterRequestDto(
                id = "8",
                username = "ruwan",
                requestedRole = Roles.EDITOR,
                evidence = "Poetry and serial fiction.",
                status = "PENDING",
                createdTime = "2026-12-20T07:45:00",
            ),
        )

    val requestsState = WriterRequestsState(status = ListStatus.READY, items = requests)

    val requestsBusy = requestsState.copy(busy = setOf("8"))

    val rejectDialog =
        requestsState.copy(
            resolving = Resolution(requests[0], approve = false, reason = "Please add a writing sample."),
        )

    val rejected =
        WriterRequestsState(
            status = ListStatus.READY,
            items =
                listOf(
                    requests[1].copy(
                        status = "REJECTED",
                        resolvedBy = "admin",
                        resolvedAt = "2026-12-20T09:10:00",
                        resolutionReason = "Please add a writing sample.",
                    ),
                ),
            message = RequestMessage.Resolved("ruwan", approved = false),
        ).copy(filter = RequestFilter.REJECTED)
}
