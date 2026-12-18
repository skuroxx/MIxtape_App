# Mixtape (Beta) v1.5.1 — Latest Engineering & Security Release Report

## 1. Files Created
- **Repository & release governance:**
  - `.gitignore`
  - `.gitattributes`
  - `.env.example`
  - `CONTRIBUTING.md`
  - `SECURITY.md`
  - `THIRD_PARTY_NOTICES.md`
  - `CHANGELOG_V86_TASK_REMOVED.md`
  - `.github/workflows/build.yml`
  - `.github/workflows/release.yml`
- **Third-party licenses & notices (`third_party_licenses/`):**
  - `Inter-OFL.txt`
  - `Montserrat-OFL.txt`
  - `RobotoFlex-OFL.txt`
  - `Sentry-MIT.txt`
  - `Apache-2.0.txt`
- **In-App Update engine & Patch Notes UI:**
  - `app/src/main/java/com/example/update/SemVer.kt`
  - `app/src/main/java/com/example/update/UpdateState.kt`
  - `app/src/main/java/com/example/update/UpdateStore.kt`
  - `app/src/main/java/com/example/update/UpdateVerifier.kt`
  - `app/src/main/java/com/example/update/UpdateClient.kt`
  - `app/src/main/java/com/example/update/UpdateInstaller.kt`
  - `app/src/main/java/com/example/update/UpdateNotificationManager.kt`
  - `app/src/main/java/com/example/update/UpdateManager.kt`
  - `app/src/main/java/com/example/update/UpdateWorker.kt`
  - `app/src/main/java/com/example/update/PatchNotes.kt`
  - `app/src/main/java/com/example/ui/components/UpdateDialog.kt`
  - `app/src/main/java/com/example/ui/settings/UpdatesSettingsScreen.kt`
- **Verification tests:**
  - `app/src/test/java/com/example/integrations/discord/DiscordOptionalSdkTest.kt`
  - `app/src/test/java/com/example/update/UpdateSystemTest.kt`

## 2. Files Modified
- `gradle/libs.versions.toml` (pinned `androidNdk = "28.2.13676358"`, added `workRuntime = "2.7.1"` / `androidx-work-runtime-ktx`)
- `settings.gradle.kts`, `app/src/main/res/values/strings.xml`, `app/src/test/java/com/example/ExampleRobolectricTest.kt` (`rootProject.name = "MIxtape_App"`, installed app label `Mixtape (Beta)`)
- `app/build.gradle.kts` (`GITHUB_UPDATE_REPO`, `work-runtime-ktx`, `signing.properties` fallback + fail-closed release signing guard, optional `discord_partner_sdk.aar` detection + `BuildConfig.DISCORD_SDK_BUNDLED`, merged `META-INF/{LICENSE*,NOTICE*,AL2.0,LGPL2.1}`, bundled `third_party_licenses/` assets, and `Mixtape-beta(<versionName>)universal.apk` output naming)
- `app/.gitignore` (excludes `libs/*.aar`)
- `audio/decent-usb-audio-driver/build.gradle.kts` (pinned NDK version)
- `README.md` (replaced template instructions with Mixtape build/test/update/signing documentation)
- `gradlew.bat` (CRLF normalization)
- `app/src/main/cpp/CMakeLists.txt` (`MIXTAPE_WITH_DISCORD` optional native target gating)
- `app/src/main/cpp/dsd/{DsdDecimator.h,DsdDecimator.cpp,DsdJniBridge.cpp}` & `audio/decent-usb-audio-driver/src/main/jni/{usb-audio-output.h,usb-audio-output.cpp}` & `UsbAudioDevice.kt` & `innertune/.../{InnerTube.kt,YouTube.kt,InnerTubeNetwork.kt}` (SPDX/copyright headers restored)
- `app/src/main/java/com/example/integrations/discord/{SocialSdkNativeBridge.kt,SocialSdkPresenceBackend.kt}` (reflection-based optional activity binding)
- `app/src/main/java/com/example/player/MusicPlaybackService.kt`, `PlaybackTuning.kt`, `app/src/test/java/com/example/player/WarmAheadAndLifecycleTest.kt` (v86 task-removed fix: swiping away from Recents always stops playback, pauses both decks, abandons audio focus, and stops service)
- `app/src/main/java/com/example/ui/components/LiquidGlassMiniPlayer.kt`, `app/src/main/java/com/example/viewmodel/PulseViewModel.kt`, `app/src/test/java/com/example/player/AudioVisualizerBusTest.kt` (v85 compile fixes)
- `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/file_paths.xml`, `app/src/main/res/values/strings.xml`, `app/src/main/java/com/example/MainActivity.kt`, `MixtapeApplication.kt`, `app/src/main/java/com/example/ui/PulseTubeApp.kt`, `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`, `app/src/main/java/com/example/ui/settings/{SettingsNavigation.kt,SettingsSearchIndex.kt,AboutSettingsScreen.kt}` (Settings Updates section, in-app update dialog + patch notes, notification channel + deep-link, WorkManager scheduling, Open Source Licenses dialog asset loader)
- `third_party_licenses/{AutoEq-NOTICE.txt,THIRD_PARTY_NOTICES.md}`, `ENGINEERING_REPORT_V55.md` (complete font/AutoEq texts, attribution history audit, personal path sanitization)

## 3. Files Excluded / Removed from Public Distribution
- `upload-keystore.jks` & `signing.properties` (private release signing keystore & passwords generated locally; gitignored and excluded from `MIxtape_App.zip` and `main`; stored encrypted in GitHub Actions secrets `SIGNING_KEY`, `KEY_STORE_PASSWORD`, `KEY_PASSWORD`, `EXPECTED_CERT_SHA256`)
- `app/libs/discord_partner_sdk.aar` (proprietary SDK incompatible with GPL-3.0 source redistribution; kept optional via `MIXTAPE_WITH_DISCORD` / `BuildConfig.DISCORD_SDK_BUNDLED`)
- `.env` (local developer build configuration; ignored via `.gitignore` and excluded from `MIxtape_App.zip`)
- `debug.keystore` (local debug signing keystore; ignored via `.gitignore` and excluded from `MIxtape_App.zip`)
- `local.properties` (machine-local Android SDK path; auto-generated by `settings.gradle.kts` or user)
- Generated/cache build directories (`.gradle/`, `.kotlin/`, `build/`, `.cxx/`, `captures/`, `out/`)
- `signing.properties`, `*.jks`, `*.keystore`, `*.p12`, `*.pem` (release signing artifacts never included)

## 4. Dependencies Preserved
All core dependencies and modules remain intact and building:
- Kotlin / Jetpack Compose BOM (`2026.11.01`), Navigation Compose, Lifecycle, Material3
- AndroidX Media3 (`1.11.1`) (`ExoPlayer`, `MediaSessionService`, WorkManager `2.7.1`)
- Native C++ DSP (`mixtape_dsp`), native DSD decimator (`mixtape_dsd`), `:audio:decent-usb-audio-driver` (`libdecent_usb_audio.so`), `:innertune`, `quackjs`, `PipePipeExtractor`
- Sentry Android SDK (active only when `SENTRY_DSN` is provided at build time)
- Optional Discord Social SDK (`discord_partner_sdk.aar` detected automatically at build time if placed at `app/libs/discord_partner_sdk.aar`)

## 5. Credential & Configuration Audit (Classified)
> Real secret values are intentionally omitted from this report.

| Finding Location | Classification | Disposition | Status |
| :--- | :--- | :--- | :--- |
| `.env` (`DISCORD_APPLICATION_ID`) | **Public application configuration** (stored locally in `.env`) | Excluded from public zip; documented in `.env.example` | Safe for public release (excluded) |
| `AndroidManifest.xml` (`discord-1576237742906413127` OAuth redirect scheme) | **Public application configuration** | Retained on `MainActivity` (`SharedAudioIntent` filters non-audio schemes) | Safe for public release |
| `YouTubeClient.kt` (`:35`, `:42`, `:56`, `:64`, `:71`), `BotGuardTokenGenerator.kt` (`:363`), `WebViewBotGuardVm.kt` (`:128`) (`AIza...` Google client keys — GitHub Secret Scanning Alerts `#1`–`#6` on commit `18da735c`) | **Public application configuration** (Google/YouTube public first-party InnerTube & BotGuard `GenerateIT` client keys, NOT developer GCP secrets) | Retained so YouTube catalog/stream resolution and PO-token generation continue working; close GitHub alerts as `wont_fix` / public client ID rather than obfuscating or deleting | Safe for public release |
| `SpotifyCanvasProvider.kt` (Web Player `CLIENT_ID`), `TidalCanvasProvider.kt` (public embed token) | **Public application configuration** | Retained for Canvas/metadata resolution | Safe for public release |
| `BugReport.kt` (public Telegram bot link `@MixtapeSupportBot`) | **Non-sensitive constant** | Bug report generator strips tokens/URLs via `Redactor` | Safe for public release |
| `debug.keystore` (local debug signing certificate + standard `"android"` literals in `app/build.gradle.kts` fallback) | **Debug-only local artifact** | Gitignored; excluded from `MIxtape_App.zip`; `README.md` documents local generation | Safe for public release (excluded) |
| `signing.properties` / `upload-keystore.jks` / `KEYSTORE_PATH` / `STORE_PASSWORD` / `KEY_PASSWORD` | **Signing credential** | Generated private `upload-keystore.jks` (`alias=upload`); kept in gitignored local `signing.properties` and uploaded encrypted to GitHub Actions secrets (`SIGNING_KEY`, `KEY_STORE_PASSWORD`, `KEY_PASSWORD`, `EXPECTED_CERT_SHA256`) | Must remain private (configured) |
| `SENTRY_DSN` / `SENTRY_AUTH_TOKEN` | **Developer-only secret / config** | Optional env / `.env` / GitHub secret; inactive when omitted | Requires developer/CI configuration |
| `local.properties` | **Local machine config** | Gitignored and excluded | Safe for public release (excluded) |
| `ENGINEERING_REPORT_V55.md:73` (personal Windows path) | **Personal machine path** | Replaced with `<project-dir>` | Safe for public release (remediated) |

## 6. Credential Exposure Remediation & Security Recommendations
- Do not publish `.env`, `debug.keystore`, `local.properties`, `signing.properties`, or release keystores (`*.jks`).
- Store the production Android release keystore offline in an encrypted backup AND configure encrypted GitHub Actions secrets (`KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`, `KEY_ALIAS`) for `.github/workflows/release.yml`.
- Enable GitHub **Secret Scanning**, **Push Protection**, and **Dependabot Alerts** immediately upon creating the public repository.
- License note: Mixtape bundles GPL-3.0 copyleft components (`:innertune`, `quackjs`, `PipePipeExtractor`, `lastwave::dsd`, and SimpMusic ports) and therefore MUST remain licensed under **GPL-3.0** (`LICENSE`), rather than MIT, while excluding `discord_partner_sdk.aar`.

## 7. Discord OAuth & Integration Security Results
- **Current mechanism:** Mixtape uses local login-free Discord Rich Presence (`SocialSdkPresenceBackend`) via `discord_partner_sdk.aar` when supplied at build time; no Discord bot token or OAuth `client_secret` exists anywhere in Android source, C++, or assets.
- **Legacy token cleanup:** `MixtapeApplication` deletes legacy `mixtape_discord_vault` and `discord_rpc_prefs` at startup; `com.discord.socialsdk.ForegroundService` is removed via `tools:node="remove"` in `AndroidManifest.xml`.
- **Intent safety:** `discord-1576237742906413127` callback scheme on `MainActivity` is ignored by `SharedAudioIntent` / `playSharedAudio` so deep links do not hijack playback.
- **Public build behavior:** With `discord_partner_sdk.aar` omitted, `MIXTAPE_WITH_DISCORD=OFF` and `BuildConfig.DISCORD_SDK_BUNDLED=false`; Rich Presence degrades cleanly with zero crash (`DiscordOptionalSdkTest` passes).
- *Note on OAuth PKCE/S256 requirements:* Because Mixtape currently does not execute an in-app Discord OAuth user-token flow (`SocialSdkPresenceBackend` uses local SDK RPC only), no OAuth client secret or token vault is needed in the app. Should an interactive Discord login flow ever be added later, Authorization Code + PKCE (S256) with cryptographic state/redirect validation and `EncryptedSharedPreferences`/Keystore storage must be enforced.

## 8. Native DSP & JNI Packaging Results
- NDK pinned to `28.2.13676358`, CMake `3.22.1`, ABIs `arm64-v8a` and `armeabi-v7a` (optional `-PincludeEmulatorAbis=true`).
- Verified inside built release `Mixtape-beta(1.5.1)universal.apk` (`20` native `.so` files across both ABIs):
  - `lib/arm64-v8a/{libmixtape_dsp.so, libmixtape_dsd.so, libdecent_usb_audio.so, libmixtape_discord.so, libdiscord_partner_sdk.so, libc++_shared.so, libsentry.so, libsentry-android.so, libandroidx.graphics.path.so, libdatastore_shared_counter.so}`
  - `lib/armeabi-v7a/{libmixtape_dsp.so, libmixtape_dsd.so, libdecent_usb_audio.so, libmixtape_discord.so, libdiscord_partner_sdk.so, libc++_shared.so, libsentry.so, libsentry-android.so, libandroidx.graphics.path.so, libdatastore_shared_counter.so}`
- Native DSP, AutoEQ, ReplayGain, limiter, and DSD algorithms/routing were left untouched.

## 9. APK Verification Results
- **Inspected release binary:** `app/build/outputs/apk/release/Mixtape-beta(1.5.1)universal.apk` (`31,521,760` bytes; SHA-256: `72a0757ec807704c1f102e8e8353ea2f1b327dc383fc48b4e3a44ca89971dc96`)
- **`apksigner verify --print-certs`:** `Verifies` (APK Signature Scheme v2, `CN=Mixtape, O=Mixtape, C=US`, cert SHA-256 `20316ee983e6e951367fa08ac707a9858ed08b90b437002f9f12523ce2259efc` — matches GitHub secret `EXPECTED_CERT_SHA256`).
- **`aapt2 dump badging`:** `package: name='com.aistudio.pulsetube.xkrvnm' versionCode='8' versionName='1.5.1'`, `application-label:'Mixtape (Beta)'`, `native-code: 'arm64-v8a' 'armeabi-v7a'`. Permissions include `POST_NOTIFICATIONS` and `REQUEST_INSTALL_PACKAGES`.
- **License & Notice compliance inside APK:** `10` asset license/metadata files (`Inter-OFL.txt`, `Montserrat-OFL.txt`, `PlusJakartaSans-OFL.txt`, `RobotoFlex-OFL.txt`, `AutoEq-NOTICE.txt`, `Apache-2.0.txt`, `Sentry-MIT.txt`, `THIRD_PARTY_NOTICES.md`, Sentry meta) and `11` `META-INF/*LICENSE*` / `*NOTICE*` files verified present inside the APK.
- **Secret/path scan inside APK:** `0` secret files (`.env`, `.jks`, `.keystore`, `signing.properties`, `local.properties`) and `0` matches for personal paths (`Subhankar`), private keys, or CI/bot tokens.

## 10. Git History & GitHub Secret Scanning Audit Results
- No prior multi-commit `.git` history exists locally (`Test-Path .git == False`); `skuroxx/MIxtape_App` (`main`) has root commit `18da735cae62484b7005022fb7ea107e8a5d60fe` followed by `e2d3f563314d4899f0ffbf0ffeaad9019e19b805` (`.github/workflows/build.yml`) and `1b85fc5591a921bc4f15f281b9a943b5f6b44b24` (`.github/workflows/release.yml`), containing `688` verified clean blobs (`0` `.env`, `0` `.keystore`/`.jks`, `0` `signing.properties`, `0` `local.properties`, `0` personal paths).
- Live GitHub repository settings (`gh api repos/skuroxx/MIxtape_App`): `secret_scanning: enabled`, `secret_scanning_push_protection: enabled`, `dependabot_security_updates: enabled` (vulnerability alerts + automated security fixes enabled).
- **GitHub Secret Scanning Alerts `#1`–`#6` (all `google_api_key`, `state: resolved`, `resolution: wont_fix`):**
  1. Alert `#1` -> `innertune/src/main/java/com/zionhuang/innertube/models/YouTubeClient.kt:35` (`ANDROID_MUSIC`)
  2. Alert `#2` -> `innertune/src/main/java/com/zionhuang/innertube/models/YouTubeClient.kt:42` (`ANDROID`)
  3. Alert `#3` -> `innertune/src/main/java/com/zionhuang/innertube/models/YouTubeClient.kt:56` + `app/src/main/java/com/example/data/music/potoken/BotGuardTokenGenerator.kt:363` (`WEB_REMIX`)
  4. Alert `#4` -> `innertune/src/main/java/com/zionhuang/innertube/models/YouTubeClient.kt:64` (`TVHTML5`)
  5. Alert `#5` -> `innertune/src/main/java/com/zionhuang/innertube/models/YouTubeClient.kt:71` (`IOS`)
  6. Alert `#6` -> `app/src/main/java/com/example/data/music/potoken/WebViewBotGuardVm.kt:128` (`GOOG_API_KEY` for `https://www.youtube.com/api/jnn/v1/GenerateIT`)
  - **Audit determination:** None of these 6 keys is a private developer/GCP secret; all 6 are Google/YouTube's public first-party client keys required for YouTube Music / BotGuard API requests. Closed as `resolved` (`wont_fix` — public YouTube client identifier) without removing functionality or applying cosmetic obfuscation.
- External local scanners (`gitleaks`, `trufflehog`) are not installed on this Windows host; local tree + APK scans found `0` exposed private secrets.

## 11. Fresh-Clone Build & GitHub Publication Results
- **Public GitHub repository:** [skuroxx/MIxtape_App](https://github.com/skuroxx/MIxtape_App) (`PUBLIC`, `main` head `340808423381eec213f18714412439ff4006028f`, `688` verified tree blobs including `.github/workflows/build.yml` and `.github/workflows/release.yml`, with `100755` executable mode on `gradlew` and `*.sh`).
- **GitHub Update Release ([v1.5.1](https://github.com/skuroxx/MIxtape_App/releases/tag/v1.5.1)):** (`isPrerelease: false`, detects as an update on existing `1.5.0` installs) with verified uploaded assets:
  - `Mixtape-beta.1.5.1.universal.apk` (`31,521,760` bytes, `sha256:72a0757ec807704c1f102e8e8353ea2f1b327dc383fc48b4e3a44ca89971dc96`, release-signed with `CN=Mixtape, O=Mixtape, C=US`, cert SHA-256 `20316ee983e6e951367fa08ac707a9858ed08b90b437002f9f12523ce2259efc`; includes `discord_partner_sdk.aar` at user's explicit request while public source repo stays GPL-3.0 clean)
  - `MIxtape_App.zip` (`4,341,957` bytes, `sha256:187e77cd4615d979c2c528fd0aec659141d4f447cf456567ea1b025198f74ec7`; clean `688`-file GPL-3.0 archive excluding `.env`, keystores, and proprietary `discord_partner_sdk.aar`)
  - `SHA256SUMS.txt` (`280` bytes, `sha256:6ddd5fe0c26443651ab1d7ba5e03d9b79a0aa764a35c8351626a3f2ee8dbed8c`)
- **Simulated fresh-clone verification:** Ran on the prior `Mixtape_app_v85_release_ready.zip` snapshot in a clean temporary directory with fresh `debug.keystore` and no `.env` or `discord_partner_sdk.aar` -> `:app:assembleDebug` and `UpdateSystemTest` succeeded (`BUILD SUCCESSFUL`). After setting `GITHUB_UPDATE_REPO = "skuroxx/MIxtape_App"`, verified via `.\gradlew.bat :app:testDebugUnitTest :app:assembleMinified --stacktrace` (`BUILD SUCCESSFUL` in `4m 40s`).
- **Release signing guard verification:** Running `.\gradlew.bat :app:assembleRelease` without signing credentials failed cleanly as required:
  `Release signing is not configured. Missing KEYSTORE_PATH, STORE_PASSWORD, KEY_PASSWORD in environment variables or untracked signing.properties. Release builds are never signed with the debug keystore.`

## 12. Exact Tests Executed & Results
- **Full JVM + Robolectric + Compose UI unit test suite & Release APK build (`.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease --stacktrace`):**
  - **Result:** `BUILD SUCCESSFUL` (`3m 58s`, `lintVitalReportRelease`: 0 errors or warnings)
  - **XML test summary (`app/build/test-results/testDebugUnitTest/TEST-*.xml`):** **116** suites, **690** tests completed, **0** failures, **0** errors, **0** skipped.
  - **`UpdateSystemTest` (8/8 passed):**
    1. Open-app update popup display + persistent session/across-restart dismissal suppression
    2. Background notification posting (`"Mixtape update available"`, `"Version ... is ready to download."`, `"Open Mixtape"` & `"View Update"` actions), duplicate suppression per version, newer stable re-notification, prerelease/beta suppression, and graceful handling when `POST_NOTIFICATIONS` is denied
    3. Throttled automatic checks vs unthrottled manual checks
    4. Download + SHA-256 + signing-certificate verification + rejection of mismatched signer + `InstallPermissionRequired` -> `ReadyToInstall` -> explicit system installer handoff + cancellation recovery
    5. Stable GitHub release JSON parsing (ignoring beta/draft, extracting `SHA256SUMS.txt`)
    6. Notification tap `MainActivity` intent routing (`ACTION_OPEN_UPDATE` / `EXTRA_OPEN_UPDATE`) without disrupting `MusicPlaybackService`
    7. Structured `PatchNotesParser` (`Features`, `Fixes`, multi-version changelog aggregation)
    8. Compose UI rendering and clicks on `UpdateDialog` and `UpdatesSettingsScreen` (`What's New`, `Features`, `Fixes`, `Check for updates`, `Download Update`, `Install Update`, `Later`).
- **Host-side C++ test suites (`run_tests.sh`):** Not executed natively in this session because `g++` is not installed on Windows (NDK C++ cross-compilation for `arm64-v8a` & `armeabi-v7a` completed cleanly via CMake in Gradle).

## 13. Remaining Manual Configuration
- Back up [upload-keystore.jks](file:///C:/Users/Subhankar/.gemini/antigravity/scratch/Mixtape_app_v85/upload-keystore.jks) and [signing.properties](file:///C:/Users/Subhankar/.gemini/antigravity/scratch/Mixtape_app_v85/signing.properties) securely offline (`SIGNING_KEY`, `KEY_STORE_PASSWORD`, `KEY_PASSWORD`, and `EXPECTED_CERT_SHA256` are already configured as encrypted GitHub Actions secrets on `skuroxx/MIxtape_App`).
- All `688` repository files (including `.github/workflows/build.yml` & `release.yml`), Secret Scanning, Push Protection, Vulnerability Alerts, Dependabot Automated Security Updates, and Alerts `#1`–`#6` (`resolved` / `wont_fix`, `0` open alerts) are live on `skuroxx/MIxtape_App`.
