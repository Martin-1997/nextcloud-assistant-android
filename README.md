# Nextcloud Assistant for Android

An Android client for the [Nextcloud Assistant](https://github.com/nextcloud/assistant) app.
All AI processing happens on your own Nextcloud server, using the providers your administrator configured.

<p>
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/chat.png" width="200">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/task.png" width="200">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/login.png" width="200">
</p>

## Features

- **Chat with AI**: conversations, history, regenerate, rename/delete, generated titles,
  Markdown answers, **memories** ("Remember this" per conversation), confirm/reject Context
  Agent actions and example requests when the Context Agent is installed
- **Every task type the server offers** (generate text, summarize, headline, topics, reformulate,
  translate, context write, image and sticker generation, speech-to-text, …). Forms are built from
  the server's task type shapes (text, number, enum, files, images, audio, lists), so new types
  work without an app update
- File/image upload, audio recording, import text from documents
- Results: copy, share, open, save to Nextcloud, public share link
- Task types grouped by category, with the provider that processes them
- History per task type, cancel, "notify me when ready" (Nextcloud notification, can be withdrawn)
- "Share → Nextcloud Assistant" from any app
- App shortcuts (long press on the icon): new conversation and your most used task types
- Home-screen widget (new conversation, record and transcribe) and a Quick Settings tile that starts a recording
- Login like the Nextcloud Files app: **Login Flow v2** or **SSO with the Files app account**
- Server theming color
- Several accounts, switched in the navigation drawer
- Offline: conversations and results that were loaded before stay readable

Requirements: a Nextcloud that is still in maintenance — **Nextcloud 33 to 35** — with the
Assistant app, and at least one TaskProcessing provider. Older servers get a warning banner.

The app reads the server major and the Assistant version after login and only shows what that
pair supports (for example streaming, stopping a reply and deleting several conversations need
Assistant 4.1 on Nextcloud 35). See [docs/compatibility.md](docs/compatibility.md) for the
feature matrix.

## Architecture

Kotlin, Jetpack Compose (Material 3), MVVM, Hilt, Retrofit/OkHttp, kotlinx.serialization.

```
data/api        Retrofit API (core TaskProcessing, Assistant OCS API, chat API) + DTOs
data/auth       Login Flow v2, Files-app SSO, credential storage (encrypted with an Android Keystore key)
data/network    AuthInterceptor (server URL + Basic auth), SSO request relay
data/repository TaskRepository, ChatRepository, CapabilitiesRepository (theming colors, server features)
data/cache      Offline copy of sessions, messages, task history (Room)
domain          Task types/shapes, dynamic form model, chat models
ui              Compose screens (login, main drawer, task, chat, about)
```

## Development

Requires **JDK 21** (the Markdown renderer is compiled for Java 21, which the JVM unit tests need).

```bash
./gradlew assembleDebug          # build
./gradlew ktlintCheck detekt lintDebug
./gradlew testDebugUnitTest      # unit + Robolectric UI tests
./gradlew koverHtmlReportDebug   # their code coverage (app/build/reports/kover)
```

### Local Nextcloud test instance

`docker/` runs one of the maintained Nextcloud majors (`NC_VERSION`, default 35) with the
Assistant app and a patched `testing` app that provides fake AI providers (text, chat, summary,
headline, topics, reformulate, translate, image, speech-to-text), so no real LLM is needed.
The testing app is vendored per major by `docker/vendor-testing-app.sh`.

```bash
NC_VERSION=33 docker compose -f docker/docker-compose.yml up -d --wait   # 33, 34 or 35
# http://localhost:18081 (emulator: http://10.0.2.2:18081)
# users: admin/admin, testuser/Assistant-Test-2026!

# Live API tests against it
NC_TEST_URL=http://localhost:18081 NC_TEST_USER=testuser NC_TEST_PASSWORD='Assistant-Test-2026!' \
  ./gradlew testDebugUnitTest --tests '*LiveServerTest*'

# Instrumented end-to-end tests (emulator/device)
./gradlew connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.ncUrl=http://10.0.2.2:18081 \
  -Pandroid.testInstrumentationRunnerArguments.ncUser=testuser \
  -Pandroid.testInstrumentationRunnerArguments.ncPassword='Assistant-Test-2026!'

# Screenshots (build/screenshots)
SCREENSHOTS=true ./gradlew testDebugUnitTest --tests '*ScreenshotTest*'
```

### CI

`.github/workflows/ci.yml` runs on every push and PR:
lint/detekt/Android lint, unit + Robolectric tests, live API tests against Nextcloud 33, 34 and 35 in Docker,
and instrumented end-to-end tests on an emulator against each of those versions.

## Translations

The app is available in English, German, French, Spanish, Italian, Portuguese (Brazil), Dutch,
Russian, Chinese (Simplified) and Polish. It follows the device language; on Android 13+ users
can also pick the app's language in the system settings (the list is generated from the
`values-*` folders).

- Strings live in `app/src/main/res/values/strings.xml` (English source) and
  `app/src/main/res/values-<lang>/strings.xml`. Keep the same names in every file.
- Where a string already exists in Nextcloud (the Assistant web app or the Files app for
  Android), reuse its translation so the wording matches the rest of Nextcloud.
- Keep the placeholders (`%1$s`, `%1$d`, …) and give plurals every quantity the language
  needs (Android lint reports missing or misleading ones).
- Store texts are in `fastlane/metadata/android/<locale>/`. Changelogs are required for
  `en-US` and `de-DE`; other languages fall back to English.

**Adding or updating a language:** edit or create the `strings.xml`, then run
`./gradlew lintDebug testDebugUnitTest --tests '*LocalizationTest*'`. The test fails if a
language misses a string or a placeholder doesn't format. Add the new language to
`LANGUAGES` in `LocalizationTest`. To check layouts, render the screens in that language:
`SCREENSHOTS=true SCREENSHOT_LOCALE=ru ./gradlew testDebugUnitTest --tests '*ScreenshotTest*'`
(images in `app/build/screenshots/`).

A translation platform (Transifex or Weblate, like the Nextcloud Files app) is planned, so
translators won't need to open pull requests.

## Versioning & releases

[Semantic Versioning](https://semver.org). `versionCode = MAJOR*10000 + MINOR*100 + PATCH`.

```bash
./scripts/bump-version.sh 0.2.0   # sets version, creates changelog stubs, commits, tags v0.2.0
# edit fastlane/metadata/android/*/changelogs/<versionCode>.txt, amend, move tag
git push && git push origin v0.2.0
```

Pushing a `v*` tag runs `.github/workflows/release.yml`: checks, signed APK + AAB, GitHub Release.
Required repository secrets: `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`,
`RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` (see `keystore.properties.example`).
Optional Play Store upload: set repo variable `PLAY_PUBLISHING_ENABLED=true` and secret
`PLAY_SERVICE_ACCOUNT_JSON`. F-Droid builds from the tag using the `fastlane/` metadata.

## License

[AGPL-3.0-or-later](LICENSE)
