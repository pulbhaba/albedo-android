package org.akbo.albedo.novels

import org.akbo.albedo.novels.data.account.AccountDto
import org.akbo.albedo.novels.data.account.RoleRequestDto
import org.akbo.albedo.novels.data.account.RoleRequestStatus
import org.akbo.albedo.novels.domain.ProfileForm
import org.akbo.albedo.novels.domain.Roles
import org.akbo.albedo.novels.ui.account.AccountState
import org.akbo.albedo.novels.ui.writer.BecomeWriterState

/** Screen states for UI tests and screenshots; no server involved. */
object Fixtures {
    val reader = setOf(Roles.USER)
    val editor = setOf(Roles.EDITOR)

    val account =
        AccountDto(
            username = "nimali_reads",
            firstName = "Nimali",
            lastName = "Perera",
            emailAddress = "nimali@example.org",
            displayName = "Nimali P.",
            roles = listOf(Roles.USER),
            createdTime = "2026-03-01T09:30:00",
        )

    val accountState = AccountState(loading = false, account = account, profile = ProfileForm.from(account))

    val pendingWriterRequest =
        BecomeWriterState(
            loading = false,
            latest = RoleRequestDto(requestedRole = Roles.EDITOR, status = RoleRequestStatus.PENDING),
        )
}
