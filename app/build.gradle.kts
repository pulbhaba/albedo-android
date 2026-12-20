plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktlint)
}

/**
 * Reads a build setting from a Gradle property (for example `-Palbedo.debug.authBaseUrl=...`
 * or `~/.gradle/gradle.properties`), falling back to [default].
 */
fun setting(
    name: String,
    default: String,
): String = providers.gradleProperty("albedo.$name").getOrElse(default)

fun quoted(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val oauthClientId = setting("oauthClientId", "albedo-mobile")
val oauthRedirectScheme = "org.akbo.albedo.novels"
val debugAuthBaseUrl = setting("debug.authBaseUrl", "http://10.0.2.2:8080")
val debugNovelsBaseUrl = setting("debug.novelsBaseUrl", "http://10.0.2.2:8000")
val releaseAuthBaseUrl = setting("release.authBaseUrl", "https://auth.albedo.invalid")
val releaseNovelsBaseUrl = setting("release.novelsBaseUrl", "https://novels.albedo.invalid")

android {
    namespace = "org.akbo.albedo.novels"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "org.akbo.albedo.novels"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"

        buildConfigField("String", "OAUTH_CLIENT_ID", quoted(oauthClientId))
        buildConfigField("String", "OAUTH_REDIRECT_URI", quoted("$oauthRedirectScheme:/oauth2redirect"))
    }

    buildTypes {
        debug {
            // The emulator reaches the host's local stack through 10.0.2.2.
            buildConfigField("String", "AUTH_BASE_URL", quoted(debugAuthBaseUrl))
            buildConfigField("String", "NOVELS_BASE_URL", quoted(debugNovelsBaseUrl))
        }
        release {
            // No production host exists yet; pass the real HTTPS URLs as Gradle properties.
            buildConfigField("String", "AUTH_BASE_URL", quoted(releaseAuthBaseUrl))
            buildConfigField("String", "NOVELS_BASE_URL", quoted(releaseNovelsBaseUrl))
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        // New library releases are tracked by hand, not by failing the build.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
}
