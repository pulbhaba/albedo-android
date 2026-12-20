package org.akbo.albedo.novels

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
        setContent {
            AlbedoTheme {
                AlbedoNavHost(container = container, onSignIn = ::startSignIn)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Back in the foreground: send reading progress that did not reach the server.
        container.progressSync.retry()
    }

    override fun onResume() {
        super.onResume()
        // OAuthRedirectActivity completes an accepted redirect before bringing this activity back;
        // resuming while the sign-in page is still marked open means the user closed the browser.
        container.signIn.cancelIfInBrowser()
    }

    private fun startSignIn() {
        val url = container.signIn.begin()
        if (!CustomTabsSignIn.open(this, url)) {
            container.signIn.browserUnavailable()
        }
    }
}
