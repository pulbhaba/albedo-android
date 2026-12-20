package org.akbo.albedo.novels.domain.admin

import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.domain.Roles

/** The roles an administrator can grant, in the order the screens list them. */
enum class AdminRole(
    val wire: String,
) {
    READER(Roles.USER),
    WRITER(Roles.EDITOR),
    ADMINISTRATOR(Roles.ADMIN),
    ;

    companion object {
        fun of(wire: String): AdminRole? = entries.firstOrNull { it.wire == wire }
    }
}

/** A change to one account from its detail screen. */
sealed interface UserChange {
    data class Role(
        val role: AdminRole,
        val granted: Boolean,
    ) : UserChange

    data class Enabled(
        val enabled: Boolean,
    ) : UserChange

    /** Removing the administrator role and disabling an account ask first; the rest apply at once. */
    val needsConfirmation: Boolean
        get() =
            when (this) {
                is Role -> role == AdminRole.ADMINISTRATOR && !granted
                is Enabled -> !enabled
            }
}

/** Why a change to an account or a request was refused, in the terms the screens need. */
sealed interface AdminError {
    /** `404`: the account or request no longer exists. */
    data object NotFound : AdminError

    /** `403`: this account is no longer an administrator (the role was revoked). */
    data object Forbidden : AdminError

    data object Unreachable : AdminError

    data object Malformed : AdminError

    /**
     * Any other refusal, such as `409` for the last enabled administrator; [message] is the
     * service's explanation, possibly empty.
     */
    data class Refused(
        val status: Int,
        val message: String,
    ) : AdminError

    companion object {
        private const val FORBIDDEN = 403
        private const val NOT_FOUND = 404

        fun of(failure: ApiFailure): AdminError =
            when (failure) {
                ApiFailure.Network -> Unreachable
                ApiFailure.Malformed -> Malformed
                is ApiFailure.Http ->
                    when (failure.status) {
                        NOT_FOUND -> NotFound
                        FORBIDDEN -> Forbidden
                        else -> Refused(failure.status, failure.message)
                    }
            }
    }
}

/** Shared limits and checks of the administration screens. */
object AdminRules {
    /** The auth service stores at most 1024 characters of a resolution reason. */
    const val MAX_RESOLUTION_REASON = 1024

    /** The search text the user list sends, trimmed. */
    const val MAX_USER_QUERY = 100

    /** True when the account on screen is the signed-in administrator's own. */
    fun isOwnAccount(
        username: String,
        signedIn: String?,
    ): Boolean = signedIn != null && username.equals(signedIn, ignoreCase = true)

    /** The `409` the service answers when the change would leave no enabled administrator. */
    fun isLastAdmin(error: AdminError): Boolean = error is AdminError.Refused && error.status == CONFLICT

    /** Length in code points, as the services count. */
    fun length(text: String): Int = text.codePointCount(0, text.length)

    private const val CONFLICT = 409
}
