package org.akbo.albedo.novels

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.akbo.albedo.novels.platform.CustomTabsSignIn
import org.akbo.albedo.novels.ui.nav.AlbedoNavHost
import org.akbo.albedo.novels.ui.theme.AlbedoTheme

class MainActivity : ComponentActivity() {
    private val container: AppContainer get() = (application as AlbedoApplication).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After a configuration change the redirect in the launch intent was already handled.
        if (savedInstanceState == null) {
            handleRedirect(intent)
        }
        setContent {
            AlbedoTheme {
                AlbedoNavHost(container = container, onSignIn = ::startSignIn)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleRedirect(intent)
    }

    override fun onResume() {
        super.onResume()
        // A redirect arrives through onNewIntent before onResume; resuming while the sign-in page
        // is still marked open means the user closed the browser.
        container.signIn.cancelIfInBrowser()
    }

    private fun startSignIn() {
        val url = container.signIn.begin()
        if (!CustomTabsSignIn.open(this, url)) {
            container.signIn.browserUnavailable()
        }
    }

    private fun handleRedirect(intent: Intent?) {
        val data = intent?.data ?: return
        if (intent.action != OAuthRedirectActivity.ACTION_OAUTH_REDIRECT) return
        val uri = data.toString()
        if (container.signIn.isRedirect(uri)) {
            container.signIn.complete(uri)
        }
        // Never handle the same redirect twice, for example when the activity is recreated.
        intent.data = null
    }
}
