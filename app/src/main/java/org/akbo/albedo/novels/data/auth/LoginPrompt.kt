package org.akbo.albedo.novels.data.auth

/**
 * Remembers that the next sign-in must show the hosted login form. Set when a session ends
 * (sign-out, expiry, password change) and cleared by the next successful sign-in, so it survives
 * the process being killed in between. Not a secret: plain app storage is enough.
 *
 * The browser keeps the auth site's login cookie, so without this the next authorization could
 * complete as the previous account without asking; `prompt=login` makes the auth service show the
 * form (and lets the user switch accounts).
 */
interface LoginPromptStore {
    fun isLoginRequired(): Boolean

    fun setLoginRequired(required: Boolean)
}

/** Keeps the flag in memory only: for tests and previews. */
class InMemoryLoginPromptStore(
    @Volatile private var required: Boolean = false,
) : LoginPromptStore {
    override fun isLoginRequired(): Boolean = required

    override fun setLoginRequired(required: Boolean) {
        this.required = required
    }
}
