package org.akbo.albedo.novels.config

import org.akbo.albedo.novels.BuildConfig

/** Environment settings, taken from the build type's `buildConfigField` values. */
data class AppConfig(
    val authBaseUrl: String,
    val novelsBaseUrl: String,
    val oauthClientId: String,
    val oauthRedirectUri: String,
) {
    companion object {
        fun fromBuildConfig(): AppConfig =
            AppConfig(
                authBaseUrl = BuildConfig.AUTH_BASE_URL,
                novelsBaseUrl = BuildConfig.NOVELS_BASE_URL,
                oauthClientId = BuildConfig.OAUTH_CLIENT_ID,
                oauthRedirectUri = BuildConfig.OAUTH_REDIRECT_URI,
            )
    }
}
