package org.akbo.albedo.novels.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri

/**
 * Opens the hosted sign-in page in a Custom Tab. When the browser supports it the tab is
 * ephemeral: it neither reads nor keeps the browser's cookies, so after sign-out the next sign-in
 * shows the form again instead of silently reusing the old login session. The auth service ignores
 * `prompt=login` and `max_age`, so this is the only way to get a fresh login from the app.
 */
object CustomTabsSignIn {
    /** Returns false when no browser can open [url]. */
    fun open(
        activity: Activity,
        url: String,
    ): Boolean {
        val builder = CustomTabsIntent.Builder().setShowTitle(true)
        val browser = CustomTabsClient.getPackageName(activity, null)
        if (browser != null && CustomTabsClient.isEphemeralBrowsingSupported(activity, browser)) {
            builder.setEphemeralBrowsingEnabled(true)
        }
        val intent = builder.build()
        browser?.let { intent.intent.setPackage(it) }
        return try {
            intent.launchUrl(activity, url.toUri())
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
