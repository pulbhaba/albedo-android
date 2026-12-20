package org.akbo.albedo.novels.domain

/** Account roles from the access token. They are independent: none implies another. */
object Roles {
    const val USER = "ROLE_USER"
    const val EDITOR = "ROLE_EDITOR"
    const val ADMIN = "ROLE_ADMIN"
}
