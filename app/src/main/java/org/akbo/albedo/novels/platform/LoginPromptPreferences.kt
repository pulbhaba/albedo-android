package org.akbo.albedo.novels.platform

import android.content.Context
import androidx.core.content.edit
import org.akbo.albedo.novels.data.auth.LoginPromptStore

/** The "show the login form next time" flag in private app preferences; it holds no secret. */
class LoginPromptPreferences(
    context: Context,
) : LoginPromptStore {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    override fun isLoginRequired(): Boolean = preferences.getBoolean(KEY_LOGIN_REQUIRED, false)

    // Written at once: the session may end just before the process is killed.
    override fun setLoginRequired(required: Boolean) {
        preferences.edit(commit = true) { putBoolean(KEY_LOGIN_REQUIRED, required) }
    }

    private companion object {
        const val FILE_NAME = "sign_in"
        const val KEY_LOGIN_REQUIRED = "login_required"
    }
}
