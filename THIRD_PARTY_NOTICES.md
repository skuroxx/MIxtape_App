# Third-Party Open Source & SDK Notices (Mixtape)

Mixtape is licensed under the **GNU General Public License v3.0 (`GPL-3.0`)** — see the root [LICENSE](../LICENSE) file — matching the license used by **SimpMusic** and **LastWave**.

## Source-Attribution & Modification History Audit

| Upstream Project | Repository / Version | License & Copyright | Mixtape Target Files / Modules | Modifications Made in Mixtape |
|---|---|---|---|---|
| **InnerTune (`innertube`)** | `https://github.com/z-huang/InnerTune` (`dev` @ `bfba5ecb`, 13 Nov 2025) | **GPL-3.0** — Copyright (c) ZionHuang & InnerTune contributors (`innertune/LICENSE-InnerTune-GPL3`) | `:innertune` (`innertune/src/main/java/com/zionhuang/innertube/**`) | Ported HTTP client from Ktor 2.x to Ktor 3.x; removed Brotli content-encoder (gzip/deflate only); added `InnerTubeNetwork.kt` to share Mixtape's `OkHttpClient` (DNS fallback/retries); dropped upstream unit tests. |
| **LastWave (DSD Decimator)** | `https://github.com/Clash-Projects/LastWave-Native` (`lastwave::dsd`) | **GPL-3.0** — Copyright (c) LastWave contributors (`LICENSE`) | `app/src/main/cpp/dsd/` (`DsdDecimator.h`, `DsdDecimator.cpp`, `DsdJniBridge.cpp`, `tests/dsd_test.cpp`) | Adapted namespace `lastwave::dsd` into Mixtape's CMake build; added `DsdJniBridge.cpp` JNI wrapper and `-Wl,-z,max-page-size=16384` link flag for Android 15+ 16 KB pages. |
| **decent-usb-audio-driver** | Vendored via LastWave (`audio/decent-usb-audio-driver`) | **MIT** — Copyright (c) 2026 Marcelo Silva (`third_party_licenses/decent-usb-audio-driver-MIT.txt`, `audio/decent-usb-audio-driver/LICENSE`) | `:audio:decent-usb-audio-driver` (`audio/decent-usb-audio-driver/**`) | Kept driver source intact; pinned NDK `28.2.13676358` and added `-Wl,-z,max-page-size=16384` in `CMakeLists.txt`. Integrated via `app/.../player/usb/UsbDirectAudioSink.kt`. |
| **SimpMusic & `maxrave-dev/core`** | `https://github.com/maxrave-dev/SimpMusic` (`04b39c5` / `ec77542`), `https://github.com/maxrave-dev/core` (`418f5a4`) | **GPL-3.0** — Copyright (c) Nguyen Duc Tuan (maxrave-dev) & SimpMusic contributors (`LICENSE`) | `app/.../canvas/SpotifyCanvasProvider.kt`, `SpotifyTotp.kt`, `app/.../data/pipepipe/*`, `app/.../data/plugin/PipePipeResolverModule.kt`, `app/.../ui/components/AppleMusicMeshBackdrop.kt` | Ported Spotify TOTP/canvaz-cache flow with Android Keystore `SpDcCookie` encryption (`SpotifySession`), rate-limit throttling, quiet guest attempt, `PipePipeDownloader`/`PipePipeExtractor` (`REMOTE` decoder tier) on Mixtape's `NetworkResilience` client, and 6x6 smoothstep color-mesh backdrop. |
| **InnerTubeX** | `https://github.com/MetrolistGroup/innertubex` (`v0.14.0`) | **GPL-3.0** — MetrolistGroup contributors | Maven dependency (`com.github.MetrolistGroup.innertubex:innertubex-desktop`) | Unmodified dependency; excludes `quackjs` transitive artifact in favor of `quackjs-jvm` `0.1.4`. |
| **QuackJS** | `https://github.com/MetrolistGroup/quackjs` (`0.1.4`) | **GPL-3.0** — MetrolistGroup / Koushik Dutta | Maven dependency (`com.github.MetrolistGroup.quackjs:quackjs-jvm`) | Unmodified dependency used for JS signature evaluation. |
| **PipePipeExtractor** | `https://github.com/maxrave-dev/PipePipeExtractor` (`78e6f0d162`) | **GPL-3.0** — maxrave-dev / TeamNewPipe contributors | Maven dependency (`com.github.maxrave-dev:PipePipeExtractor`) | Unmodified dependency used as fallback stream resolver via `PipePipeResolverModule.kt`. |

---

## Permissive Open-Source Libraries & Modules
- **decent-usb-audio-driver** (Copyright (c) 2026 Marcelo Silva, vendored via LastWave) — MIT License (`third_party_licenses/decent-usb-audio-driver-MIT.txt`, `audio/decent-usb-audio-driver/LICENSE`)
- **AutoEq** (`https://github.com/jaakkopasanen/AutoEq`, Copyright (c) 2018-2026 Jaakko Pasanen) — MIT License (`third_party_licenses/AutoEq-NOTICE.txt`). Profiles are fetched on demand (not bundled), derived from measurements by oratory1990, crinacle, Rtings, Innerfidelity, Headphone.com Legacy, Kuulokenurkka, HypetheSonics, Super Review, and contributors.
- **Sentry Android SDK** (`https://github.com/getsentry/sentry-java`, `io.sentry:sentry-android`) — MIT License (`third_party_licenses/Sentry-MIT.txt`)
- **AndroidX & Jetpack** (`Media3 / ExoPlayer`, `Compose UI / Material 3`, `Navigation`, `Room`, `DataStore`, `Lifecycle`, `Core KTX`, `Palette`, `ProfileInstaller`) — Apache License 2.0 (`third_party_licenses/Apache-2.0.txt`)
- **Kotlin, Kotlinx Coroutines & Kotlinx Serialization** (`org.jetbrains.kotlin*`) — Apache License 2.0 (`third_party_licenses/Apache-2.0.txt`)
- **Ktor Client** (`io.ktor:ktor-client-*`) — Apache License 2.0 (`third_party_licenses/Apache-2.0.txt`)
- **OkHttp & Okio** (`com.squareup.okhttp3`, `com.squareup.okio`) — Apache License 2.0 (`third_party_licenses/Apache-2.0.txt`)
- **Coil** (`io.coil-kt:coil-compose`) — Apache License 2.0 (`third_party_licenses/Apache-2.0.txt`)
- **Haze** (`https://github.com/chrisbanes/haze`, `haze`, `haze-glass`) — Apache License 2.0 (`third_party_licenses/Apache-2.0.txt`)
- **AMLyrics / LyricsPlus (`KPoe`) / LRCLIB** (`LyricsEngine.kt`, `LyricsNormalizer.kt`, `MultiSourceLyricsProvider.kt`) — Open lyrics animation curve specification (`AMLyrics`) and public lyrics metadata/LRC endpoints
- **OpenTune / Vivi Music** (`AppleMusicCanvasProvider.kt`, `TidalCanvasProvider.kt`) — Public read-only Apple Music & Tidal Web Player embed token pattern for unauthenticated animated album artwork
- **Android Core Library Desugaring** (`desugar_jdk_libs_nio`) — GNU GPL v2 with Classpath Exception

---

## Fonts (SIL Open Font License 1.1)
Complete copyright notices and full SIL OFL 1.1 license texts for every bundled font family (`app/src/main/res/font/`) are included in `third_party_licenses/` and packaged into the APK's `assets/`:
- **Plus Jakarta Sans** — Copyright 2020 The Plus Jakarta Sans Project Authors (`https://github.com/tokotype/PlusJakartaSans`), SIL OFL 1.1 (`third_party_licenses/PlusJakartaSans-OFL.txt`)
- **Inter** — Copyright 2016 The Inter Project Authors (`https://github.com/rsms/inter`), SIL OFL 1.1 (`third_party_licenses/Inter-OFL.txt`)
- **Montserrat** — Copyright 2011 The Montserrat Project Authors (`https://github.com/JulietaUla/Montserrat`), Reserved Font Name `"Montserrat"`, SIL OFL 1.1 (`third_party_licenses/Montserrat-OFL.txt`)
- **Roboto Flex** — Copyright 2017 The Roboto Flex Project Authors (`https://github.com/TypeNetwork/Roboto-Flex`), Reserved Font Name `"Roboto"`, SIL OFL 1.1 (`third_party_licenses/RobotoFlex-OFL.txt`)

---

## Optional Proprietary SDK (Not Redistributed in GPL-3.0 Source)
- **Discord Social SDK** (`app/libs/discord_partner_sdk.aar`) — Proprietary License (Discord Inc.).
  - **GPL-3.0 compatibility & redistribution:** Because `discord_partner_sdk.aar` is proprietary closed-source software whose license is incompatible with GPL-3.0 redistribution, it is **not bundled** in the public Mixtape source archive.
  - **Optional separate obtainment:** Mixtape builds and runs cleanly without `discord_partner_sdk.aar` (`BuildConfig.DISCORD_SDK_BUNDLED == false`, `MIXTAPE_WITH_DISCORD=OFF`, and Discord Rich Presence cleanly marked unavailable). Builders who wish to compile a personal build with local Discord Rich Presence may obtain `discord_partner_sdk.aar` directly from the Discord Developer Portal under Discord's terms and place it at `app/libs/discord_partner_sdk.aar` (gitignored); Gradle and CMake will detect it automatically. Do not redistribute combined binaries unless permitted by both licenses.
