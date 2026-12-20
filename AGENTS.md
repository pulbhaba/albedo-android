# Albedo Android agent instructions

- Follow the shared Albedo guidance from the workspace root
  (`.agents/guidance/albedo/dispatcher.md`). This file is authoritative for
  Android-specific rules.
- Pull requests target `dev`. Branches: `feat/ISSUE_NUMBER-short-description`
  (or `fix/`, `docs/`, `chore/`).
- Sign in only through OAuth 2.0 Authorization Code + PKCE with the public
  mobile client. Never embed a client secret or use the password grant.
- Store tokens only in Keystore-backed encrypted storage. Never log tokens.
- Request `scope=read write` only; never `openid`. Refresh tokens rotate:
  refresh only through `SessionManager`, which stores the new one.
- Keep protocol, session and validation code in `data/` and `domain/` free
  of Android imports so it stays JVM-testable.
- Allow cleartext HTTP only in the debug network security config.
- Keep base URLs and the OAuth client ID in build configuration, not code.
- Keep user-facing strings in `strings.xml` with English and Sinhala
  (`values-si`) translations.
- Do not add dependencies without a clear need stated in the issue or PR.
- Validation (once scaffolded):
  `./gradlew ktlintCheck lint testDebugUnitTest assembleDebug`.
- Include emulator screenshots for UI changes in pull requests.
