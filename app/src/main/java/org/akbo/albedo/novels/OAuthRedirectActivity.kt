package org.akbo.albedo.novels

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Receives the OAuth redirect (`org.akbo.albedo.novels:/oauth2redirect`) from the browser and hands
 * it to [MainActivity]. `CLEAR_TOP` closes the Custom Tab, which sits above [MainActivity] in the
 * task. Kept apart from [MainActivity] so the app's main entry point is not reachable through the
 * custom scheme; it has no UI.
 */
class OAuthRedirectActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val forward =
            Intent(this, MainActivity::class.java)
                .setAction(ACTION_OAUTH_REDIRECT)
                .setData(intent?.data)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(forward)
        finish()
    }

    companion object {
        const val ACTION_OAUTH_REDIRECT = "org.akbo.albedo.novels.action.OAUTH_REDIRECT"
    }
}
