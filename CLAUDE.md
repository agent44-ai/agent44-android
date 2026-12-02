# CLAUDE.md

Guidance for Claude (and humans) working in this repo. Keep it current: when a convention changes, update this file in the same change.

## What this is

agent44 for Android: the native Kotlin + Jetpack Compose SDK for [agent44](https://agent44.ai). It's a port of **agent44-flutter** (`agent44-ai/agent44-flutter`, `lib/src/`), and talks to the API documented in **agent44-nextjs** (`docs/sdk/*.md`, `docs/developers/api-*.md`, routes in `app/api/v1/**`).

**Keep in step with agent44-flutter and the server contracts.** Wire behaviour must match the Flutter SDK exactly: endpoints, headers (`Authorization: Bearer`, `X-A44-Anonymous-Id`, `X-A44-User-Id`, `X-A44-User-Hash`, and `X-A44-SDK` / `X-A44-SDK-Version` / `X-A44-Platform` naming the SDK, its version and the OS on every request), body fields, ETag caching, retries (GETs only), client ids and the outbox, polling and `X-A44-Poll-After`, the NDJSON Ask AI stream, identify semantics, device attribute keys, in-app message rules, push payload keys. When the Flutter SDK or the server changes one of these, change it here too. Where Flutter and the server disagree, the server's code wins. The only intended differences are platform ones: `User-Agent: agent44-android/<version>`, `sdk: android` in the device attributes and `X-A44-SDK: android`, Android storage and Keystore, FCM without a Firebase dependency, and Google Play as the fallback store page.

## Layout

| Path | What |
|---|---|
| `agent44/` | The library (namespace `ai.agent44`, published as `com.github.agent44-ai:agent44-android` through JitPack) |
| `agent44/src/main/java/ai/agent44/Agent44.kt` | The public facade (`Agent44` object): configure, users, screens, in-app messages, push |
| `…/Agent44Client.kt` | The headless client: every API, no UI (Flutter's `client.dart`) |
| `…/core/` | HTTP (`Agent44Http`, OkHttp), identity, storage (SharedPreferences, Keystore, `SecureIdentityStorage`), device context, links, JSON readers, logging |
| `…/api/` | One class per API area: conversations, help, engagement, devices, users |
| `…/model/` | Parsed API shapes, forgiving like Flutter's (a bad field is null, never a crash) |
| `…/messenger/Outbox.kt` | `MessageOutbox`: optimistic sends with client ids, persisted, retried only once the server dedupes |
| `…/engagement/` | `InAppMessageCoordinator` (once per launch, eligibility, force updates need a store page) and `resolveStoreLink` |
| `…/ui/` | Compose screens in `Agent44Activity` (a small back stack, `Navigator`), in-app messages in `Agent44OverlayActivity` or as a banner on the app's window, `Agent44Launcher`, the theme (`Theme.kt`, Flutter's `MessengerPalette`), `DocView`, strings |
| `agent44/src/main/res/values/strings.xml` | Every string the screens show (`a44_*`), overridable by apps |
| `agent44/src/test/` | JVM unit tests (MockWebServer) for the core, and Robolectric smoke tests that render the screens against a fake agent44 (`ScreensSmokeTest`) |
| `sample/` | An app that uses the SDK (`-Pagent44.key=a44_pub_…`) |

## Rules

- **Threads:** the SDK is a main-thread API like Flutter's single isolate. State in the client, outbox and screens lives on the main thread; network calls suspend (OkHttp's threads), body reads and storage happen off the main thread. `Agent44Client` takes a `CoroutineScope` so tests can drive it.
- **Core stays JVM-testable:** nothing under `core/`, `api/`, `model/`, `messenger/` or `engagement/` may need a real Android runtime (no `org.json`, no `android.net.Uri` in logic). Use `java.net.URI` and the helpers in `core/Json.kt`. `android.util.Log` is fine (stubbed in tests).
- **No new runtime dependencies** without a reason: the SDK has no image library (`ui/Images.kt`), no navigation library and no icon library (`ui/Glyphs.kt`). Versions live in `gradle/libs.versions.toml`. Compose and AndroidX versions must compile against **compileSdk 36** (newer ones may demand 37+, which would force it on every app).
- **Links:** open only what `isAllowedContentLink` allows; campaign links use `isAllowedCampaignLink`, store pages `isAllowedStoreLink`. The article web view keeps file and content access off and loads pages with `?a44_embed=sdk`.
- **Never log** message contents, push tokens or signatures; `sdkLog` prints only in debuggable builds and `sdkError` hands errors to `onError`.
- **Strings:** add user-visible text to `strings.xml` with an `a44_` name; never hard-code it in Compose.
- **Accessibility:** every icon button has a content description, touch targets are 44dp or more, text scales with the system, layouts work right to left.
- The SDK's version is `sdkVersion` in `agent44/build.gradle.kts` (BuildConfig `SDK_VERSION`); keep `CHANGELOG.md` in step.
- `README.md` describes the code as it is: when an API, a default or a behaviour changes, update it in the same change, and keep its "Not yet in this version" list (what Flutter has that this SDK doesn't) current.

## Commands

```sh
./gradlew :agent44:testDebugUnitTest          # unit tests
./gradlew :agent44:assembleRelease             # the library
./gradlew :sample:assembleDebug                # the sample app
./gradlew :agent44:publishReleasePublicationToMavenLocal   # what JitPack runs
```

Builds need JDK 17+ and an Android SDK with platform 36 (`local.properties` `sdk.dir=…` or `ANDROID_HOME`; `local.properties` is never committed). CI (`.github/workflows/ci.yml`) runs the three tasks above on every push and pull request.

## Working in this repo

- Before changing a behaviour, read the Flutter SDK's version of it and the server's route; add a unit test with every bug fix in the core.
- Commit messages: short imperative subject, body explaining why.

## Releasing

Trunk-based: `main` only, squash-merged PRs with Conventional Commit titles, and a `vX.Y.Z` tag runs `.github/workflows/release.yml`. The steps are in `RELEASING.md`; contributor rules in `CONTRIBUTING.md`.
