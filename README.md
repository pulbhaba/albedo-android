# Albedo Android

Native Android client for Albedo, the serial webnovel platform. It aims for
feature parity with the web frontend (`albedo-fe`): browsing and reading
novels, the personal library and reading progress, writing novels and
chapters, and administration.

> Status: sign-in, session, account, role-based navigation, browsing and
> reading novels with server-side reading progress, the reader's library, and
> writing (novels, chapter editor with autosave, publishing, covers). Admin
> screens arrive through the open issues.

## Stack

- Kotlin, Jetpack Compose (Material 3), Navigation Compose, single activity
- Retrofit, OkHttp, kotlinx.serialization
- Coil 3 (`coil-compose`, `coil-network-okhttp`) for cover images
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
- **Switching accounts:** the hosted login page keeps its own session cookie
  in the browser, and `POST /user/logout` (a bearer API call) cannot end it.
  The app opens an ephemeral Custom Tab when the browser supports it (recent
  Chrome releases), so the cookie is discarded. With other browsers the Custom
  Tab shares the browser's cookies, so after a sign-out, an expired session or
  a password change the app adds `prompt=login` to the next authorization
  request: the auth service then
  ends its browser session and shows the login form, and another account can
  sign in. The "show the login form" flag is kept in private app preferences
  (`platform/LoginPromptPreferences.kt`; it is not a secret), survives the app
  being killed and is cleared by the next successful sign-in, so a normal
  sign-in after a cancelled one still asks for the form. Auth services without
  `prompt=login` support ignore it; there, sign out of the auth site in the
  browser (or clear its cookies for the auth host) to switch accounts.

## Browse and read

Readers (`ROLE_USER`) get the Novels tab: the catalog, a novel page and the
chapter reader. The screens live inside the guarded Novels area, so an
editor-only or admin-only account never reaches them.

- **Catalog:** `GET /novels` with search (`q`, trimmed, at most 100
  characters, applied after a short pause or the keyboard's search key),
  genre, status and sort, 20 per page, loading more near the end of the list.
  A `400` naming `genre` drops the genre and asks again; one naming `offset`
  stops paging. The genre filter is hidden when `GET /genres` fails or returns
  none. Loading, "No novels match", "No novels yet" and error (with Try again)
  are separate states.
- **Strict lists:** only a `204` or an explicit `{"items": []}` is an empty
  list; any other body (an empty `200`, `null`, an HTML proxy page, another
  shape) is an error with Try again, never an empty list. Progress `204` (or
  `404` from older services) means none; a blank or unreadable `200` is an
  error.
- **Covers:** `coverImageUrl` (`/covers/...`) is loaded from the novels base
  URL, else an `https` `coverUrl` (cleartext covers are skipped); otherwise, while loading or on
  failure, a generated cover with the title's initials (same hue as the web
  app). Images load through a client that never sends the session's token.
- **Novel page:** metadata, synopsis as plain text, tags, the table of
  contents, "Start reading" or "Continue reading · Chapter N", and the
  library toggle (`PUT`/`DELETE /library/{id}/favorite`, then the library count
  is read again). `404` shows "Novel not found".
- **Reader:** "Chapter N of M", the body split into plain-text paragraphs at
  blank lines (never HTML), previous/next, a contents sheet, the end message on
  the latest chapter, and reader settings (theme dark/light/sepia, text size,
  serif/sans, line spacing) stored on the device only.
- **Fonts:** bundled in `app/src/main/res/font/`, the same as the web app.
  Literata (400, 400 italic, 500, 600, 700) is the reader's Serif option (the
  default), the chapter heading and the chapter editor's body; Inter (400-700)
  is the reader's Sans option and every other text (`ui/theme/Type.kt`).
  Neither font has Sinhala glyphs, so Android draws Sinhala with the system
  Sinhala font, glyph by glyph. Both fonts use the SIL Open Font Licence; the
  licence texts ship in `app/src/main/assets/licenses/`.
- **Reading progress:** the reader restores the saved scroll position when it
  opens the saved chapter (`GET /novels/{id}/progress`; `204` or `404` mean
  none) and saves `{"chapterId", "position"}` with `PUT`: position 0 when
  another chapter opens, at most every 15 seconds while the reader scrolls,
  and when moving to another chapter, leaving the reader or sending the app to
  the background. Only the reader's own scrolling saves, so reopening a
  chapter never resets the saved place. An application-wide queue keeps the
  latest unsent place per novel until the server accepts it (last write wins)
  and sends it again on the next save, when the app returns to the foreground
  and when the network comes back. Saves belong to the session that made them:
  the request carries the session's generation and is never sent with a later
  session's token. The novel page and the reader read progress fresh from the
  server, so a place saved on another device shows; only a place from this
  device that the server has not accepted yet wins over it.

![Catalog](docs/screenshots/catalog.png)

## Library

Readers also get the Library tab (`GET /library`), with its own back stack for
the novel page and the reader. The UI says "Library"; the API calls the
relation a favorite.

- **Rows:** cover, title, author, status and chapter count; "Read up to
  chapter N of M" (`progress.chapterNumber` and `novel.publishedChapterCount`,
  else the latest chapter's number) with the unread count or "Caught up", or
  "Not started"; the latest chapter's number, title and time; and a "New
  chapter" badge when a chapter is unread and the latest chapter was published
  after the progress was saved (unknown times never show it).
- **Actions:** "Continue reading" opens the progress chapter, and the reader
  restores the saved position (a place this device saved that has not reached
  the server yet wins); "Start reading" looks up chapter 1
  (`GET /novels/{id}/chapters`) and opens it, or the novel page when there are
  no chapters; tapping a row opens the novel page.
- **Remove and Undo:** the novel leaves the list at once and
  `DELETE /library/{id}/favorite` is sent; a failure puts it back at its place
  with a message. Undo is offered once the removal succeeded, works once, sends
  `PUT /library/{id}/favorite` and puts the novel back at its place (a failed
  Undo removes it again with a message). Leaving the screen ends the offer, so
  a removed novel never comes back on its own.
- **States and refresh:** loading, empty ("Your library is empty" with "Browse
  novels") and error (with Try again) are separate; only a `204` or
  `{"items": []}` is empty. Pull to refresh, and every return to the screen,
  loads the list again, so a change on the novel page shows. A failed refresh
  keeps the list with a notice. Older answers are dropped, an answer that
  started before a removal or Undo finished is loaded again, and library
  requests carry the session generation like progress saves.

![Library](docs/screenshots/library.png)

## Writing

Writers (`ROLE_EDITOR`) get the My novels tab. It lives inside the guarded
area, so reader-only and admin-only accounts never reach it, and an
editor-only account has My novels and Account but no reader screens. Every
`/manuscripts` request carries the session generation, like progress saves,
and the service answers `404` for another writer's novel.

- **My novels:** `GET /manuscripts` (50 per page, Load more): cover, title,
  Draft/Published, published and draft chapter counts, last update and a
  "Taken down" badge. Loading, empty (how writing works, with "Create your
  first novel") and error states are separate; only a `204` or
  `{"items": []}` is empty. Pull to refresh and every return to the screen load
  the list again; a failed refresh keeps the list with a notice.
- **New novel and settings:** one form (title required, synopsis up to 5000
  characters, cover URL, up to 3 genres from `GET /genres`, up to 10 tags,
  completion status, ISBN under More), checked with the service's rules before
  saving. Create sends `POST /manuscripts`; settings send `PATCH` with only the
  changed fields (`null` clears synopsis, cover URL and ISBN). A `400` naming a
  field shows its message under that field; `409` means another novel uses the
  ISBN. The Draft/Published state is not editable: a novel becomes Published
  with its first published chapter. Leaving with unsaved changes asks first.
  Delete (`DELETE /manuscripts/{id}`) needs the novel's title typed exactly.
- **Chapters:** `GET /manuscripts/{id}/chapters`: number, title, Draft,
  Published or "Changes not published", word count and dates. New chapter
  appends one (`POST .../chapters`). Up and down buttons reorder and save
  every chapter ID with `PUT .../chapters/order`; a refused order rolls back
  with a message. Publish, Publish changes, Unpublish and Delete each ask
  first with a sentence saying what readers will see, and show the result
  only after the service confirms it.
- **Takedown:** a taken-down novel shows the administrator's reason and time,
  and every Publish action is disabled; editing and unpublishing still work. A
  `409` on publish reloads the novel and explains why.
- **Chapter editor:** `GET .../chapters/{cid}` loads the working draft. The
  body autosaves 2 seconds after typing stops (`PUT` with the whole body and
  `baseUpdatedAt` from the last load or save); at most one save is in flight
  and later edits are merged into the next one. The title is sent with the
  next save when the title field loses focus (readers see titles at once),
  through the same queue rather than a separate `PATCH`, so a rename never
  makes the next body save stale; a blank title is not saved, titles stop at
  255 characters, and a refused title shows its message while the body is
  still saved. The fields keep their own text (`TextFieldState`), so typing
  and IME composition never wait on the view model. The status line shows Saving…, Saved hh:mm,
  Offline – retrying (2 s doubling to 30 s), Conflict or Not saved, with the
  word count. A `409` shows both versions: "Keep my text" saves again without
  `baseUpdatedAt`, "Load the saved version" keeps the writer's text as a copy
  to restore. Publish / Publish changes save first, then ask; Unpublish asks.
  Leaving with unsaved text saves first and asks only if that fails.
- **Local copies:** unsaved text is written to the device shortly after typing
  stops and at least every 2 seconds while it goes on, after every failed save, when the app goes to the background and when
  the editor closes; it is cleared once the server has everything. Copies are
  AES-GCM encrypted with a Keystore key in `noBackupFilesDir/drafts`, one file
  per account, novel and chapter (hashed names). After a restart the editor
  offers a copy that differs from the server ("Restore it" / "Discard copy").
  A copy made before the chapter was saved elsewhere carries a warning, and
  restoring it is saved against the version it came from, so the service
  answers `409` and the writer chooses; newer text is never overwritten
  silently. A copy the Keystore cannot open now is never deleted: it is set
  aside, reported, and tried again. Copies go only when the writer discards
  them, the server has the text, or the chapter or novel is deleted (or no
  longer found).
- **Covers:** in the novel settings, the Android photo picker chooses an image;
  JPEG, PNG or WebP, at most 2 MB, each side 200–4000 pixels are checked
  first. A larger JPEG, PNG or WebP, such as a phone photo, is scaled off the
  main thread to 1600 pixels on the long edge (the size the service keeps) and
  re-encoded as JPEG under 2 MB, stepping the quality down; other types and
  images under 200 pixels are still refused. Then
  `PUT /manuscripts/{id}/cover` sends the raw bytes with the image
  type, with progress and Cancel. `413`, `415` and `400` have their own
  messages. "Remove uploaded cover" asks, then sends `DELETE`. The public
  `/covers/...` URL answers `404` until the novel is publicly visible, so the
  author's preview of an unpublished or taken-down novel comes from
  `GET /manuscripts/{id}/cover` with the bearer token; public cover requests
  never carry it. An uploaded cover wins over the cover URL.

![My novels](docs/screenshots/editor-home.png)

## Administration

Administrators (`ROLE_ADMIN`) get the Admin tab. The role grants no reading or
writing: an admin-only account sees only Admin and Account, and never a draft.
The tab shows the number of pending writer requests. Every request carries the
session it was made in, lists are read strictly (only `204` or an explicit
empty list or page is empty), answers to older loads are dropped, a failed
refresh keeps what is shown, and a change is shown only once the service
confirms it.

- **Users** (auth `/admin/users`): search by username, name or email, filter by
  role and enabled, 20 per page with the total and Load more. An account shows
  a switch per role (Reader, Writer, Administrator) and Account enabled. A
  switch moves only with the service's answer; while one change is saving,
  every switch waits. Removing the administrator role and disabling ask first.
  The service refuses both for the last enabled administrator (`409`) and the
  screen shows its message. Your own account carries a warning. Changes apply
  at the person's next sign-in or token refresh.
- **Writer requests** (auth `/admin/promotions`): Pending, Approved and
  Rejected lists. Approve or Reject opens a dialog with an optional reason (at
  most 1024 characters) that the requester sees; the request leaves Pending
  only when the service confirms. Approval adds `ROLE_EDITOR` and keeps the
  other roles.
- **Novels** (novels `/moderation/novels`): every novel published at least
  once, searchable by title, author, or exact novel or author ID, filtered by
  state, 20 per page with the total. A novel shows its state with the reason,
  time and acting administrator, its published chapters (readable, with
  Previous and Next; drafts are never shown) and details. Take down asks for a
  reason (1–500 characters, line breaks allowed, other control or format
  characters refused, as the service does); Change reason and Restore are
  confirmed too. A refusal stays in the dialog with the service's message.
- **Genres** (novels `/moderation/genres`): retired genres included, with
  novel counts. Add a genre with a name (1–60 characters) and a permanent slug
  (lower-case words with single hyphens, at most 40) suggested from the name;
  an existing slug (`409`) is shown on the slug field. Rename in place; the
  Retired switch asks first when novels use the genre.

![Users](docs/screenshots/admin-users.png)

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
  data/api/     OkHttp + Retrofit setup, error mapping, strict body readers,
                NovelsApi, ManuscriptsApi, AdminApi, ModerationApi
  data/admin/   administration models, AdminRepository and ModerationRepository
                (strict bodies)
  data/auth/    PKCE, authorize URL and redirect, token client, JWT claims,
                SessionManager, interceptor and authenticator, sign-in flow
  data/account/ account, role request, registration and reset endpoints
  data/novels/  reader and writer models, NovelsRepository and
                ManuscriptsRepository (strict bodies), progress queue
  domain/       roles, areas, account validation and error messages
  domain/novels/ catalog paging, covers, reader rules, progress saver, library
  domain/admin/ admin and moderation rules, paged lists, controllers for users,
                writer requests, moderated novels and chapters, and genres
  domain/writer/ novel form and cover rules, chapter save queue and local copies,
                controllers for My novels, novel page, form, editor and covers
  platform/     Keystore-encrypted storage, Custom Tabs launcher, reader settings,
                login prompt flag
  ui/nav/       top-level navigation (signed out / signed in)
  ui/signedout/ start, create account and forgot password screens
  ui/signedin/  area tabs, forbidden state, placeholders
  ui/account/   Account screen
  ui/admin/     Admin area: users, account detail, writer requests, novel
                moderation, chapter reading and genres
  ui/writer/    Become a writer, My novels, novel page, novel form, cover upload
                and chapter editor screens
  ui/novels/    catalog, novel page, reader and their view models
  ui/library/   Library screen, its area and view model
  ui/components/ form fields, notices, loading/empty/error states
  ui/theme/     colours ported from albedo-fe tailwind.config.js, bundled fonts
                and the type scale
app/src/debug/res/xml/  debug-only network security config
```

## Workspace

This repository is checked out at `mobile/android` by the
`albedo-manifest` workspace manifest.
