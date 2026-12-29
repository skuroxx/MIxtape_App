# MIxtape_App — Mixtape (Beta)

> **Status: Public Beta**
> **Mixtape (Beta)** (`MIxtape_App`) is currently in **beta**. Some hardware paths and edge cases (such as USB DAC quirks, low-memory process-death recovery, and upstream metadata/artwork providers) are still being actively tested.
> When installed on Android, the app label appears as **`Mixtape (Beta)`**, and distributed multi-ABI APKs are named **`Mixtape-beta(<version>)universal.apk`** (for example, `Mixtape-beta(1.5.0)universal.apk`).

Mixtape is a native Android music player built with Kotlin, Jetpack Compose, AndroidX Media3, and custom C++ audio DSP/DSD engines, licensed under the **GNU General Public License v3.0 (`GPL-3.0`)**.

## Screenshots
> Screenshots can be added under `docs/screenshots/` before cutting a public GitHub Release.

## Key Features
- **Playback & Transport:** Dual-deck Media3 (`ExoPlayer`) playback with crossfade, gapless playback, smart stream caching, and background `MediaSessionService`
- **Native C++ DSP (`mixtape_dsp`):** ReplayGain/preamp staging, parametric EQ, AutoEq headphone correction, look-ahead limiter, and spatial/fluid audio effects
- **DSD & USB DAC:** Native 1-bit DSD-to-PCM decimator (`mixtape_dsd`) and direct USB DAC isochronous output (`:audio:decent-usb-audio-driver`, Android 10+)
- **UI & Lyrics:** Fluid Obsidian Glass UI (`Haze`), synced lyrics, and optional motion artwork / Spotify Canvas
- **In-App Updates:** Throttled stable GitHub Releases checks (`WorkManager` + Settings > Updates), SHA-256 + signing certificate verification, and Android system installer handoff without disrupting playback
- **Optional Discord Rich Presence:** Local RPC integration via the Discord Social SDK (see below)

---

## Supported Android Versions & Architectures

- **Android versions:** `minSdk 24` (Android 7.0) through `targetSdk 37` (`compileSdk 37`, `minorApiLevel = 1`); Direct USB DAC output requires Android 10 (`API 29+`)
- **ABIs (default builds):** `armeabi-v7a`, `arm64-v8a`
- **Emulator ABIs (optional):** Pass `-PincludeEmulatorAbis=true` to include `x86` and `x86_64`

---

## Prerequisites

- **JDK:** 21 or newer (Temurin recommended; `compileOptions` targets Java 11 bytecode)
- **Android SDK:** `platforms;android-37`
- **Android NDK (pinned):** `28.2.13676358`
- **CMake:** `3.22.1`
- **Gradle:** `9.6.1` (included via `./gradlew` / `gradlew.bat`)

---

## Fresh-Clone Setup

1. **Android SDK location (`local.properties`):**
   `settings.gradle.kts` automatically creates `local.properties` from `ANDROID_HOME`, `ANDROID_SDK_ROOT`, or your OS default SDK path (`~/AppData/Local/Android/Sdk` on Windows, `~/Library/Android/sdk` on macOS, `~/Android/Sdk` on Linux). You can also create `local.properties` manually:
   ```properties
   sdk.dir=/path/to/Android/Sdk
   ```

2. **Generate `debug.keystore` (for `debug` and `minified` local builds):**
   `debug.keystore` is gitignored and excluded from source releases. Generate the standard debug keystore at the repository root:
   ```bash
   keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
     -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
     -dname "CN=Android Debug,O=Android,C=US"
   ```

3. **Optional `.env` configuration:**
   Copy `.env.example` to `.env` (gitignored) if you want to configure optional build-time identifiers:
   ```properties
   DISCORD_APPLICATION_ID=
   SENTRY_DSN=
   GITHUB_UPDATE_REPO=
   ```
   Leave them blank (or omit `.env`) to build with crash reporting inactive, Discord Rich Presence unavailable, and the default `skuroxx/MIxtape_App` GitHub Releases feed.

4. **Optional Proprietary Discord Social SDK (`discord_partner_sdk.aar`):**
   Because `discord_partner_sdk.aar` is proprietary closed-source software incompatible with GPL-3.0 redistribution, it is **not bundled** in the public Mixtape repository.
   - **Standard open-source build:** Works out of the box (`MIXTAPE_WITH_DISCORD=OFF`, `BuildConfig.DISCORD_SDK_BUNDLED=false`, and Discord Rich Presence cleanly marked unavailable).
   - **Personal build with Discord Rich Presence:** If you separately obtain `discord_partner_sdk.aar` from the Discord Developer Portal under Discord's terms, place it at `app/libs/discord_partner_sdk.aar` (gitignored) and set `DISCORD_APPLICATION_ID` in `.env`. Gradle and CMake detect it automatically and build `mixtape_discord`. Do not redistribute combined binaries unless permitted by all applicable licenses.

---

## Building

Make sure the Gradle wrapper is executable on Linux/macOS (`chmod +x gradlew` if your archive tool stripped permissions):

- **Debug APK:**
  ```bash
  ./gradlew :app:assembleDebug
  ```

- **R8 Minified APK (debug-signed for local testing):**
  ```bash
  ./gradlew :app:assembleMinified
  ```
  Outputs: `app/build/outputs/apk/minified/app-minified.apk` and `app/build/outputs/apk/minified/Mixtape-beta(<version>)universal.apk`

- **Release APK (R8 + resource shrinking, release keystore required):**
  Release builds refuse `debug.keystore` and fail if signing credentials are missing. Provide them via environment variables (used by GitHub Actions) or an untracked `signing.properties` file:
  ```bash
  export KEYSTORE_PATH=/path/to/upload-keystore.jks
  export STORE_PASSWORD=...
  export KEY_PASSWORD=...
  ./gradlew :app:assembleRelease
  ```
  Or create an untracked `signing.properties` at the repository root:
  ```properties
  KEYSTORE_PATH=/path/to/upload-keystore.jks
  STORE_PASSWORD=...
  KEY_PASSWORD=...
  KEY_ALIAS=upload
  ```
  Outputs: `app/build/outputs/apk/release/app-release.apk` and `app/build/outputs/apk/release/Mixtape-beta(<version>)universal.apk` (also staged for GitHub Releases as `Mixtape-beta(<version>)universal.apk`).
  Back up your release keystore securely offline; losing it prevents publishing updates over existing installs.

---

## Running Tests

- **Android / JVM unit tests:**
  ```bash
  ./gradlew :app:testDebugUnitTest
  ```

- **Host-side C++ DSP & DSD tests (Linux/macOS with `g++`):**
  ```bash
  bash app/src/main/cpp/dsp/tests/run_tests.sh
  bash app/src/main/cpp/dsd/tests/run_tests.sh
  ```

---

## Current Limitations & Known Issues
- **On-device verification:** Native DSP/DSD host tests and JVM/Robolectric unit tests run in CI/offline suites, while physical-device edge cases (low-memory playback, process-death service recreation, Bluetooth reconnect, and USB DAC hardware compatibility) require ongoing on-device testing.
- **Optional Discord SDK:** Local Discord Rich Presence requires separately supplying `app/libs/discord_partner_sdk.aar` and a `DISCORD_APPLICATION_ID`.
- **Fallback extractor tier:** `PipePipeExtractor` uses the `REMOTE` decoder tier; tracks resolved through it lack YouTube loudness metadata and use Mixtape's fallback gain policy.
- **Third-party public client endpoints:** Music metadata/stream/canvas providers rely on upstream public endpoints and client identifiers that may rotate upstream.

---

## Reporting Bugs & Security Issues
- **Bugs:** Use **Settings > About > Report a bug** in the app (which strips tokens and stream URLs via `Redactor`) or open an issue on GitHub with device model, Android version, and reproduction steps.
- **Security vulnerabilities:** Follow [SECURITY.md](SECURITY.md) — do not open public issues for security vulnerabilities.

---

## Acknowledgments & Upstream Repositories

Mixtape is built on top of and inspired by several open-source projects. Each upstream project and open-source library is credited below for the exact feature or module it powers:

| Project / Library | Repository Link | Exact Role in Mixtape | License |
|---|---|---|---|
| **SimpMusic** & **`maxrave-dev/core`** | [maxrave-dev/SimpMusic](https://github.com/maxrave-dev/SimpMusic) · [maxrave-dev/core](https://github.com/maxrave-dev/core) | **Animated artwork & Spotify Canvas** (`SpotifyCanvasProvider.kt`, `SpotifyTotp.kt`, multi-source `CanvasArtworkResolver.kt`), `SOURCE_SIMPMUSIC` lyrics fallback, ReplayGain loudness delta normalization (`AudioFormatSelector.java`), 6x6 smoothstep gradient mesh backdrop (`AppleMusicMeshBackdrop.kt`), and `PipePipeExtractor` downloader/resolver integration (`PipePipeResolverModule.kt`) | GPL-3.0 |
| **PipePipeExtractor** | [maxrave-dev/PipePipeExtractor](https://github.com/maxrave-dev/PipePipeExtractor) | Fallback YouTube stream extraction (`REMOTE` decoder tier) behind InnerTubeX | GPL-3.0 |
| **InnerTune (`:innertune`)** | [z-huang/InnerTune](https://github.com/z-huang/InnerTune) | Vendored YouTube Music InnerTube Kotlin client (adapted for Ktor 3.x & shared `OkHttpClient`) used for search backup and stream resolution fallback | GPL-3.0 |
| **InnerTubeX** | [MetrolistGroup/innertubex](https://github.com/MetrolistGroup/innertubex) | Primary YouTube Music InnerTube client library for browsing, search, and audio stream resolution | GPL-3.0 |
| **QuackJS** | [MetrolistGroup/quackjs](https://github.com/MetrolistGroup/quackjs) | Embedded QuickJS runtime (`quackjs-jvm`) for YouTube signature / `n`-parameter JavaScript evaluation | GPL-3.0 |
| **LastWave Native** | [Clash-Projects/LastWave-Native](https://github.com/Clash-Projects/LastWave-Native) | Native C++ 1-bit **DSD-to-PCM decimator** (`lastwave::dsd` in `app/src/main/cpp/dsd/`) for DSD64/128/256 playback, and upstream source from which `decent-usb-audio-driver` is vendored | GPL-3.0 |
| **decent-usb-audio-driver** | Vendored via [Clash-Projects/LastWave-Native](https://github.com/Clash-Projects/LastWave-Native) (`audio/decent-usb-audio-driver`) | Direct isochronous `usbdevfs` **USB DAC** audio output (`libdecent_usb_audio.so` & `UsbDirectAudioSink.kt`) | MIT |
| **AutoEq** | [jaakkopasanen/AutoEq](https://github.com/jaakkopasanen/AutoEq) | On-demand headphone frequency-response **AutoEq** EQ profiles (`ParametricEQ.txt` PK/LSC/HSC filters & catalog index) | MIT |
| **Haze** | [chrisbanes/haze](https://github.com/chrisbanes/haze) | Real-time frosted blur & **Obsidian Glass UI** surfaces (`haze`, `haze-glass`) | Apache-2.0 |
| **AMLyrics / LyricsPlus / LRCLIB** | Open lyrics specs & public endpoints (`LyricsEngine.kt`, `MultiSourceLyricsProvider.kt`) | Word-by-word lyrics scroll physics and normalization (`AMLyrics` motion curves), word-synced Apple/Spotify/Musixmatch JSON (`LyricsPlus` / `KPoe` mirrors), and synced `.lrc` lyrics (`LRCLIB`) | Open specs / APIs |
| **OpenTune / Vivi Music** | Referenced in `AppleMusicCanvasProvider.kt` & `TidalCanvasProvider.kt` | Public read-only Apple Music & Tidal Web Player embed token pattern used for animated motion artwork without requiring a developer account | Public embed pattern |
| **AndroidX & Media3** | [androidx/media](https://github.com/androidx/media) · Android Jetpack | Dual-deck `ExoPlayer` / `MediaSessionService` playback, Compose Material 3 UI, Room, DataStore, Navigation, and WorkManager updates | Apache-2.0 |
| **OkHttp, Ktor & Coil** | [square/okhttp](https://github.com/square/okhttp) · [ktorio/ktor](https://github.com/ktorio/ktor) · [coil-kt/coil](https://github.com/coil-kt/coil) | Resumable HTTP networking, stream caching, and album artwork image loading | Apache-2.0 |
| **Sentry Android SDK** | [getsentry/sentry-java](https://github.com/getsentry/sentry-java) | Opt-in crash & performance telemetry (inactive unless `SENTRY_DSN` is configured) | MIT |
| **Font Families** | [Plus Jakarta Sans](https://github.com/tokotype/PlusJakartaSans) · [Inter](https://github.com/rsms/inter) · [Montserrat](https://github.com/JulietaUla/Montserrat) · [Roboto Flex](https://github.com/TypeNetwork/Roboto-Flex) | App typography bundled under `app/src/main/res/font/` | SIL OFL 1.1 |

- **Optional Proprietary Component (Excluded from Public Source):** [Discord Social SDK](https://discord.com/developers/docs/discord-social-sdk/overview) (`discord_partner_sdk.aar`, Proprietary License) may be obtained separately for personal builds with local Discord Rich Presence and is never bundled in Mixtape's public GPL-3.0 source repository.

---

## License & Third-Party Notices

- Mixtape is licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE).
- Complete source-attribution audit, modification history, and full third-party license texts (including complete **SIL Open Font License 1.1** texts for `Plus Jakarta Sans`, `Inter`, `Montserrat`, and `Roboto Flex`) are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and [third_party_licenses/](third_party_licenses/), and are preserved inside built APKs (`assets/` and `META-INF/`).

## Anonymous user count

If a build sets `INSTALL_COUNTER_URL`, the app sends a random install ID and the app version there at most once a day. No account, device identifier or listening data is sent. Server: `server/user-counter.js`.

---

## Disclaimer

Mixtape is an independent, non-commercial, open-source music client created for learning and research.

- **No Affiliation:** Mixtape is not connected to, sponsored by, endorsed by, or maintained by Google LLC, YouTube, YouTube Music, Spotify, Apple Inc., Last.fm, Discord Inc., or any related company.
- **No Hosted Media:** Mixtape does not host, mirror, or redistribute copyrighted audio on private servers. Playback streams and track metadata are retrieved directly from publicly accessible services at runtime.
- **Trademarks:** All brand names, icons, product names, and logos referenced in this project remain the property of their respective owners.
