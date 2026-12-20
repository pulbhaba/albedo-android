# Albedo Android

Native Android client for Albedo, the serial webnovel platform. It aims for
feature parity with the web frontend (`albedo-fe`): browsing and reading
novels, the personal library and reading progress, writing novels and
chapters, and administration.

> Status: sign-in, session, account and role-based navigation. Reader,
> writer and admin screens arrive through the open issues.

## Stack

- Kotlin, Jetpack Compose (Material 3), Navigation Compose, single activity
- Retrofit, OkHttp, kotlinx.serialization
- Custom Tabs (`androidx.browser`) for sign-in, Lifecycle ViewModels for screen state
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

## Sign-in and session

- **Flow:** the app opens `<auth>/oauth2/authorize` in a Custom Tab with
  `scope=read write` (never `openid`: OIDC is off and an `openid` session
  cannot refresh), PKCE `S256` and a random `state`. The endpoints are built
  from `AUTH_BASE_URL`, not discovery, because the server metadata advertises
  `localhost`. The redirect `org.akbo.albedo.novels:/oauth2redirect` lands on
  `OAuthRedirectActivity`, which hands it to the sign-in coordinator
  in-process. Only a redirect to that path whose `state` matches the pending
  sign-in is accepted (then the tab closes); anything else opening the scheme
  is ignored and the sign-in continues. The code is exchanged at
  `/oauth2/token` with the verifier and `client_id` only. Closing the tab
  without signing in cancels the attempt.
- **Why no AppAuth:** AppAuth-Android has had no release since 2021, refuses
  `http://` endpoints without a custom connection builder, and would run
  token requests outside OkHttp, where refresh must be single-flight. The
  remaining protocol code is small and unit-tested
  (`data/auth/`).
- **Storage:** tokens are encrypted with an AES-256-GCM key held in the
  Android Keystore and written to `noBackupFilesDir` (`platform/KeystoreSecureStore.kt`).
  The pending sign-in (state and verifier) is stored the same way, so the flow
  survives the process being killed while the browser is open. Tokens are
  never logged.
- **Refresh:** `BearerTokenInterceptor` refreshes a token that expires within
  60 seconds, and `TokenRefreshAuthenticator` refreshes once after a `401`.
  `SessionManager` serialises refreshes: a request whose token was already
  replaced retries with the new one, so concurrent `401`s cause one refresh.
  Refresh tokens rotate and the new one is stored at once. Each sign-in and
  sign-out starts a new session generation; a request is retried only within
  the session that issued its token, never with a later account's token. A refused refresh
  signs out with "Your session has ended"; an unreachable server keeps the
  session.
- **Sign-out:** `POST /user/logout` with the bearer token and the refresh
  token revokes both; with an expired access token the app revokes the
  refresh token at `/oauth2/revoke`. Local tokens are cleared either way.
- **Browser session cookie:** the hosted login page keeps its own session
  cookie, and the auth service ignores `prompt=login` and `max_age`. The app
  opens an ephemeral Custom Tab when the browser supports it (recent Chrome
  releases), so the cookie is discarded and every sign-in shows the form. With
  other browsers the Custom Tab shares the browser's cookies: after signing
  out, the next sign-in may complete without the form as the same user. To
  switch accounts there, sign out of the auth site in the browser (or clear
  its cookies for the auth host) first.

## Roles and areas

Roles come from the access token's `roles` claim and are independent.
`ROLE_USER` shows Novels, Library and Become a writer (until the account is a
writer); `ROLE_EDITOR` shows My novels; `ROLE_ADMIN` shows Admin; every
account has Account. The start screen is the first allowed of Novels, My
novels and Admin. Navigating to an area the roles do not allow shows a
forbidden state. New roles and the pen name arrive with the next token
refresh; Become a writer offers "Refresh access" once a request is approved.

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

Protocol, session and validation logic lives in `data/` and `domain/` without
Android imports and is covered by JVM unit tests (`testDebugUnitTest`),
including the single-flight refresh against a `MockWebServer`.

GitHub Actions (`.github/workflows/ci.yml`) runs the validation command on
pull requests and on pushes to `dev` and `main`, and uploads the debug APK. A
second job boots an emulator, runs the instrumented tests, renders the main
screens with fixture data (`ScreenshotCapture`) and uploads the PNGs and a
screenshot of the launch screen (`emulator-screenshots`).

![Signed-out screen on the emulator](docs/screenshots/signed-out.png)

## Project layout

```text
app/src/main/java/org/akbo/albedo/novels/
  AlbedoApplication.kt, AppContainer.kt, MainActivity.kt
  OAuthRedirectActivity.kt  receives the OAuth redirect, forwards it
  config/       AppConfig from BuildConfig
  data/api/     OkHttp + Retrofit setup, error mapping, NovelsApi
  data/auth/    PKCE, authorize URL and redirect, token client, JWT claims,
                SessionManager, interceptor and authenticator, sign-in flow
  data/account/ account, role request, registration and reset endpoints
  domain/       roles, areas, account validation and error messages
  platform/     Keystore-encrypted storage, Custom Tabs launcher
  ui/nav/       top-level navigation (signed out / signed in)
  ui/signedout/ start, create account and forgot password screens
  ui/signedin/  area tabs, forbidden state, placeholders
  ui/account/   Account screen
  ui/writer/    Become a writer screen
  ui/components/ form fields and notices
  ui/theme/     colours ported from albedo-fe tailwind.config.js
app/src/debug/res/xml/  debug-only network security config
```

## Workspace

This repository is checked out at `mobile/android` by the
`albedo-manifest` workspace manifest.
