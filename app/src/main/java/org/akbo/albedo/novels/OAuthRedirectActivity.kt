package org.akbo.albedo.novels

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Receives the OAuth redirect (`org.akbo.albedo.novels:/oauth2redirect`) from the browser and hands
 * it to the sign-in coordinator in-process. Only a redirect whose state matches the pending sign-in
 * is accepted; then [MainActivity] is brought back with `CLEAR_TOP`, which closes the Custom Tab.
 * Anything else that opens the custom scheme is ignored, and the browser stays where it was. It has
 * no UI, and [MainActivity] takes no redirect from intents, so other apps cannot feed it one.
 */
class OAuthRedirectActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data?.toString()
        val accepted = uri != null && (application as AlbedoApplication).container.signIn.complete(uri)
        if (accepted) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        finish()
    }
}
