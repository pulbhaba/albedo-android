package org.akbo.albedo.novels.domain

/**
 * The signed-in areas, in menu order. Roles are independent, so each area names exactly what it
 * needs: an editor-only account has no reader screens and an admin-only account sees only Admin
 * and Account.
 */
enum class AppArea {
    NOVELS,
    LIBRARY,
    BECOME_WRITER,
    MY_NOVELS,
    ADMIN,
    ACCOUNT,
    ;

    fun isAllowed(roles: Set<String>): Boolean =
        when (this) {
            NOVELS, LIBRARY -> Roles.USER in roles
            // Only readers ask to write, and only until they can.
            BECOME_WRITER -> Roles.USER in roles && Roles.EDITOR !in roles
            MY_NOVELS -> Roles.EDITOR in roles
            ADMIN -> Roles.ADMIN in roles
            ACCOUNT -> true
        }

    companion object {
        /** The start screen candidates, in priority order. */
        private val startCandidates = listOf(NOVELS, MY_NOVELS, ADMIN)

        fun allowed(roles: Set<String>): List<AppArea> = entries.filter { it.isAllowed(roles) }

        /** The first allowed of Novels, My novels and Admin; Account for an account without those roles. */
        fun start(roles: Set<String>): AppArea = startCandidates.firstOrNull { it.isAllowed(roles) } ?: ACCOUNT
    }
}
