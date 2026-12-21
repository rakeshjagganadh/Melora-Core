# MELORA Core

Shared core foundation for [MELORA](https://github.com/rakeshjagganadh/Melora) — the domain,
data, service and media layers underneath the Android and Desktop applications.

This repository is **not** a standalone music player. It contains the reusable Kotlin
Multiplatform modules that the MELORA app includes as a Git submodule. There is no runnable
app, launcher entry point or UI in this repository.

## How it relates to the MELORA app

MELORA's superproject (`rakeshjagganadh/Melora`) includes this repository as the `core`
submodule and maps its modules into the build from `settings.gradle.kts`
(`:common`, `:data`, `:domain`, `:media-jvm`, `:media3`, services, …).
Changes land here first via pull request; the superproject then bumps the gitlink to the
merged Core commit.

## Module map

| Module | Purpose |
|---|---|
| `common` | Shared constants, configuration and small utilities used across layers. |
| `domain` | Models, repository interfaces and pure business logic (update selection, trust/manifest validation, listening analytics, AutoMix analysis). No Android or network dependencies. |
| `data` | Repository implementations, Room database, DataStore preferences, media-player handlers, downloads, lyrics providers and the update download/verify pipeline. |
| `service/kotlinYtmusicScraper` | YouTube / YouTube Music client (InnerTube), including the MELORA update-feed and trust-manifest fetches. |
| `service/lyricsService` | Lyrics fetching (LRCLIB, BetterLyrics, self-hosted database) and romanization. |
| `service/spotify` | Spotify account/API integration used by the Full build. |
| `service/listenTogether` | Phone ↔ desktop listen-together sessions (sealed WebSocket protocol). |
| `service/loginSync` | Transfer of sign-ins from phone to desktop over the local network. |
| `service/discord` | Discord OAuth Rich Presence for Full builds. |
| `service/kizzy` | Discord Rich Presence via user token for FOSS builds. |
| `service/autoEqService` / `aiService` | AutoEq profile catalogue parsing; AI taste-card generation. |
| `service/ktorExt` | Shared Ktor engine helpers for Android and JVM targets. |
| `media/media3` | Android playback based on Media3/ExoPlayer (crossfade, equalizer, effects, casting). |
| `media/media3-ui` | Android media UI helpers (player view, bundled lyrics rendering). |
| `media/media-jvm` | Desktop playback via libmpv (JNA binding, player adapter). |
| `media/media-jvm-ui` | Desktop media UI helpers (video frame surface for Compose). |

## Architecture and technologies

- **Kotlin Multiplatform** — `commonMain` with Android and JVM targets; platform code lives in
  `androidMain` / `jvmMain` source sets.
- **Clean Architecture, MVVM** — `domain` defines models and interfaces, `data` implements
  them, and the app layer (`composeApp` in the superproject) owns UI and ViewModels.
  Dependencies point inwards only.
- **Coroutines & Flow** throughout; **Koin** for dependency injection in the app layer.
- **Room + DataStore** for persistence; **Ktor** for HTTP; **Coil** for artwork.
- Playback is **Media3/ExoPlayer on Android** and **libmpv on Desktop/JVM**.

## Building and testing

This repository has no Gradle wrapper or root build of its own — it is built as part of the
MELORA superproject. Clone with submodules and run checks from the superproject root:

```bash
git clone --recurse-submodules https://github.com/rakeshjagganadh/Melora.git
cd Melora

./gradlew :domain:jvmTest   # pure-logic unit tests
./gradlew :data:jvmTest     # data-layer JVM tests
```

JDK 21 and the Android SDK are required (see the superproject README).
Within an existing superproject checkout, `git submodule update --init --recursive`
materialises this directory.

## Naming note

Some package names still carry upstream coordinates (`org.simpmusic.*`,
`com.maxrave.*`). They are retained deliberately: renaming packages would break persisted
data, deep links and update compatibility for existing installs. The product identity is
MELORA; the names are history, not branding.

## License and attribution

MELORA Core is derived from the core modules of
[SimpMusic](https://github.com/maxrave-dev/SimpMusic) and is distributed under the
[GNU General Public License v3.0](LICENSE), with original copyright notices preserved.
Third-party components retain their own licences; see the in-app *Third-party libraries*
screen in the MELORA app for the full list.
