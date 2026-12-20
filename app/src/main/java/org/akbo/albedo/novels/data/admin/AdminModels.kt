package org.akbo.albedo.novels.data.admin

import kotlinx.serialization.Serializable
import org.akbo.albedo.novels.data.novels.FlexibleIdSerializer

/** An account as administrators see it (`/admin/users`). Times are server local time without a zone. */
@Serializable
data class AdminUserDto(
    val username: String,
    val firstName: String? = null,
    val lastName: String? = null,
    val emailAddress: String? = null,
    /** The pen name. */
    val displayName: String? = null,
    /** Sorted role names; independent, none implies another. */
    val roles: List<String>,
    val enabled: Boolean,
    /** Sign-in is temporarily locked after repeated failed attempts. */
    val locked: Boolean = false,
    val createdTime: String? = null,
    val lastUpdatedTime: String? = null,
) {
    /** The pen name, else first and last name; null when the account has none. */
    val name: String?
        get() =
            displayName?.trim()?.takeIf { it.isNotEmpty() }
                ?: listOfNotNull(firstName?.trim(), lastName?.trim())
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
                    .takeIf { it.isNotEmpty() }
}

/** One page of an administration list; [total] counts matches across all pages. */
data class Paged<T>(
    val items: List<T>,
    val total: Int,
)

/** A writer request (a role request on the auth service, `/admin/promotions`). */
@Serializable
data class WriterRequestDto(
    @Serializable(with = FlexibleIdSerializer::class)
    val id: String,
    val username: String,
    val firstName: String? = null,
    val lastName: String? = null,
    val requestedRole: String? = null,
    val evidence: String? = null,
    /** `PENDING`, `APPROVED` or `REJECTED`. */
    val status: String,
    val resolvedBy: String? = null,
    val resolvedAt: String? = null,
    val resolutionReason: String? = null,
    val createdTime: String? = null,
) {
    /** First and last name; null when neither is set. */
    val name: String?
        get() =
            listOfNotNull(firstName?.trim(), lastName?.trim())
                .filter { it.isNotEmpty() }
                .joinToString(" ")
                .takeIf { it.isNotEmpty() }
}
