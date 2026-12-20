# Albedo Android

Native Android client for Albedo, the serial webnovel platform. It aims for
feature parity with the web frontend (`albedo-fe`): browsing and reading
novels, the personal library and reading progress, writing novels and
chapters, and administration.

> Status: scaffold. The app builds and opens on an empty signed-out screen.
> Features arrive through the open issues.

## Stack

- Kotlin, Jetpack Compose (Material 3), Navigation Compose, single activity
- Retrofit, OkHttp, kotlinx.serialization
- Gradle Kotlin DSL with the Gradle wrapper and a version catalog
  (`gradle/libs.versions.toml`), ktlint
- `minSdk 26`, `targetSdk 37`, application ID `org.akbo.albedo.novels`

## Setup

You need JDK 21 (17 or later works) and the Android SDK; Android Studio
installs it, otherwise set `ANDROID_HOME` or `sdk.dir` in `local.properties`.

```sh
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

Without a local SDK, use CI: every run uploads the debug APK as the
`albedo-android-debug` artifact. Download it from the run, unzip it and
install `app-debug.apk` with `adb install`.

## Configuration

Base URLs and the OAuth client come from build configuration
(`BuildConfig`), never from code:

| Field | Debug default | Release default | Gradle property |
| --- | --- | --- | --- |
| `AUTH_BASE_URL` | `http://10.0.2.2:8080` | `https://auth.albedo.invalid` | `albedo.debug.authBaseUrl`, `albedo.release.authBaseUrl` |
| `NOVELS_BASE_URL` | `http://10.0.2.2:8000` | `https://novels.albedo.invalid` | `albedo.debug.novelsBaseUrl`, `albedo.release.novelsBaseUrl` |
| `OAUTH_CLIENT_ID` | `albedo-mobile` | `albedo-mobile` | `albedo.oauthClientId` |
| `OAUTH_REDIRECT_URI` | `org.akbo.albedo.novels:/oauth2redirect` | same | — |

Override a value per build with `-P`, for example
`./gradlew assembleDebug -Palbedo.debug.novelsBaseUrl=http://10.0.2.2:8001`,
or in `~/.gradle/gradle.properties`. The release defaults are placeholders
until a production host exists.

Sign-in uses OAuth 2.0 Authorization Code + PKCE with the public
`albedo-mobile` client registered by `albedo-auth`; the app never holds a
client secret.

### Local stack

Run the stack from `albedo-infrastructure` (see its "Mobile development"
section). The emulator reaches the host through `10.0.2.2`:

| Service | Repository | URL from the emulator |
| --- | --- | --- |
| Auth | `albedo-auth` | `http://10.0.2.2:8080` |
| Novels | `albedo-novels` | `http://10.0.2.2:8000` |

Cleartext HTTP is allowed only in debug builds and only to `10.0.2.2`,
`localhost` and `127.0.0.1` (`app/src/debug/res/xml/network_security_config.xml`).
Release builds use HTTPS only: the Gradle configuration fails if
`albedo.release.authBaseUrl` or `albedo.release.novelsBaseUrl` is not an
`https://` URL.

On a physical device, do not point the app at the host's LAN address (the
debug config blocks cleartext to it). Forward the ports over USB instead and
use `localhost`:

```sh
adb reverse tcp:8080 tcp:8080
adb reverse tcp:8000 tcp:8000
./gradlew installDebug \
  -Palbedo.debug.authBaseUrl=http://localhost:8080 \
  -Palbedo.debug.novelsBaseUrl=http://localhost:8000
```

## Validation

```sh
./gradlew ktlintCheck lint testDebugUnitTest assembleDebug
```

With a device or emulator attached, `./gradlew connectedDebugAndroidTest`
runs the instrumented UI tests. `./gradlew ktlintFormat` fixes formatting.

GitHub Actions (`.github/workflows/ci.yml`) runs the validation command on
pull requests and on pushes to `dev` and `main`, and uploads the debug APK. A
second job boots an emulator, runs the instrumented tests and uploads a
screenshot of the launch screen (`emulator-screenshot`).

![Signed-out screen on the emulator](docs/screenshots/signed-out.png)

## Project layout

```text
app/src/main/java/org/akbo/albedo/novels/
  AlbedoApplication.kt, AppContainer.kt, MainActivity.kt
  config/       AppConfig from BuildConfig
  data/api/     OkHttp + Retrofit setup, NovelsApi
  ui/nav/       NavHost and routes
  ui/theme/     colours ported from albedo-fe tailwind.config.js
  ui/signedout/ the signed-out start screen
app/src/debug/res/xml/  debug-only network security config
```

## Workspace

This repository is checked out at `mobile/android` by the
`albedo-manifest` workspace manifest.
