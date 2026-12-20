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

/** Release builds must never ship a plain-HTTP endpoint: their network security config blocks cleartext. */
fun requireHttps(
    name: String,
    url: String,
): String {
    if (!url.startsWith("https://")) {
        throw GradleException("albedo.$name must be an https:// URL for release builds, got '$url'")
    }
    return url
}

fun quoted(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val oauthClientId = setting("oauthClientId", "albedo-mobile")
val oauthRedirectScheme = "org.akbo.albedo.novels"
val debugAuthBaseUrl = setting("debug.authBaseUrl", "http://10.0.2.2:8080")
val debugNovelsBaseUrl = setting("debug.novelsBaseUrl", "http://10.0.2.2:8000")
val releaseAuthBaseUrl =
    requireHttps("release.authBaseUrl", setting("release.authBaseUrl", "https://auth.albedo.invalid"))
val releaseNovelsBaseUrl =
    requireHttps("release.novelsBaseUrl", setting("release.novelsBaseUrl", "https://novels.albedo.invalid"))
val usesDefaultDebugEndpoints =
    listOf("debug.authBaseUrl", "debug.novelsBaseUrl", "oauthClientId")
        .none { providers.gradleProperty("albedo.$it").isPresent }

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
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "OAUTH_CLIENT_ID", quoted(oauthClientId))
        buildConfigField("String", "OAUTH_REDIRECT_URI", quoted("$oauthRedirectScheme:/oauth2redirect"))
        // The redirect activity's intent filter uses the same scheme.
        manifestPlaceholders["oauthRedirectScheme"] = oauthRedirectScheme
    }

    buildTypes {
        debug {
            // en-XA (accented, longer text) and ar-XB (mirrored) in the device language list find text that is not
            // translated or that does not fit.
            isPseudoLocalesEnabled = true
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

    androidResources {
        // Lists English and Sinhala under the system's per-app language setting (Android 13+). The app
        // otherwise follows the device language, falling back to English (`res/resources.properties`).
        generateLocaleConfig = true
        // Only the app's languages are packaged, so library strings (Material dialogs, sheets and
        // accessibility labels) fall back to English with the app's own instead of following a device
        // language the app does not have. The debug pseudo-locales stay for layout checks.
        localeFilters += setOf("en", "si", "en-rXA", "ar-rXB")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.all {
            // Lets AppConfigTest check the configured values, and the documented defaults only when nothing is overridden.
            it.systemProperty("albedo.test.debugAuthBaseUrl", debugAuthBaseUrl)
            it.systemProperty("albedo.test.debugNovelsBaseUrl", debugNovelsBaseUrl)
            it.systemProperty("albedo.test.oauthClientId", oauthClientId)
            it.systemProperty("albedo.test.defaultEndpoints", usesDefaultDebugEndpoints.toString())
        }
    }

    lint {
        abortOnError = true
        // New library releases are tracked by hand, not by failing the build.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
        // English and Sinhala stay complete and consistent: every string and plural in both, matching
        // placeholders, plural forms for counts. StringResourcesTest checks the rest.
        error +=
            setOf(
                "MissingTranslation",
                "ExtraTranslation",
                "MissingQuantity",
                "UnusedQuantity",
                "ImpliedQuantity",
                "StringFormatInvalid",
                "StringFormatMatches",
                "StringFormatCount",
                "PluralsCandidate",
            )
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.browser)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.navigation.compose)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
