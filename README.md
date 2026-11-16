# Albedo Android

Native Android client for Albedo. It provides the same features as the web
frontend (`albedo-fe`): browsing and reading novels, the personal library,
manuscript editing, editor role requests, and admin promotion approvals.

> Status: planning. The app has not been scaffolded yet. See the open issues
> for the implementation roadmap.

## Planned stack

- Kotlin, Jetpack Compose (Material 3), Navigation Compose
- Retrofit, OkHttp, kotlinx.serialization
- AppAuth-Android for OAuth 2.0 Authorization Code + PKCE
- Gradle Kotlin DSL with the Gradle wrapper, JDK 21, `minSdk 26`

## Backend services

| Service | Repository | Local URL from the emulator |
| --- | --- | --- |
| Auth | `albedo-auth` | `http://10.0.2.2:8080` |
| Novels | `albedo-novels` | `http://10.0.2.2:8000` |

Run the local stack from `albedo-infrastructure`.

## Workspace

This repository is checked out at `mobile/android` by the
`albedo-manifest` workspace manifest.
