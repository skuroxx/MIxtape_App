# V81 pre-release audit

Classification: **NOT READY FOR RELEASE**. Not because of a known defect left open, but because the gates that decide
"release" were not executable here: no Gradle build, no lint baseline, no R8 run, no signing verification, no on-device test.

## Environment (verified by attempting it)
- `./gradlew --version` fails: the wrapper cannot download Gradle (services.gradle.org unreachable).
- Unreachable hosts: services.gradle.org, dl.google.com / maven.google.com, repo.maven.apache.org, plugins.gradle.org, jitpack.io.
- No Android SDK, no NDK, no device. Available: g++, a JDK 21 and Kotlin 2.5.0 compiler (installed here), JUnit 4.13.2 + Hamcrest (Ubuntu archive).

## Confirmed bugs fixed
| # | Defect | Root cause | Fix | Regression test | Result |
|---|---|---|---|---|---|
| 1 | Any installed app could pause, skip, go back or like tracks | `MixtapeWidgetProvider` was `exported="true"` and `onReceive` acts on four custom actions with no sender check | `exported="false"` (system UID and the widget's own PendingIntents still reach it) | `ManifestExposureTest` (5 tests): fails on the original manifest (2 failures), passes on the fix | PASS |
| 2 | A web page or app could stop the user's music | `playSharedAudio` played the data of ANY `ACTION_VIEW`; `MainActivity` also receives the BROWSABLE `discord-<id>:` redirect, which nothing consumes | Only `content:` / `file:` URIs (the schemes the audio filter declares) start playback (`SharedAudioIntent.kt`, `MainActivity.kt`) | `SharedAudioIntentTest` (3 tests) covers the helper only; the Activity wiring needs an instrumented test | PASS (helper) |
| 3 | Two native libs not 16 KB aligned | `max-page-size=16384` was set on `mixtape_dsp` and `mixtape_dsd` only | Added to `mixtape_discord` and `decent_usb_audio` | Host check: ELF LOAD alignment 0x1000 -> 0x4000 with the flag. NOT verified with the Android NDK | PARTIAL |

Files: `app/src/main/AndroidManifest.xml`, `app/src/main/java/com/example/MainActivity.kt`, `SharedAudioIntent.kt` (new),
`app/src/main/cpp/CMakeLists.txt`, `audio/decent-usb-audio-driver/src/main/jni/CMakeLists.txt`, tests `ManifestExposureTest.kt`, `SharedAudioIntentTest.kt`.
Also from the earlier performance pass (V80): see `ENGINEERING_REPORT_V80_GLASS_PERF.md` (never compiled).

## Tests actually executed (final tree)
- Native, the repo's own `dsp/tests/run_tests.sh`: ASan+UBSan 1529 checks / 0 failures; optimized 1529 / 0; JNI glue passed; TSan 2 / 0 (the TSan run only exercises the `mailbox` subset); `dsd/tests/run_tests.sh` exit 0.
- JVM (compiled with real javac/kotlinc, JUnit 4.13.2, run with JUnitCore, NOT through Gradle): Java audio/AutoEq/PCM/format/bypass 63 tests OK; `GainOwnershipTest` + `FallbackGainPlanTest` 26 OK; 14 further Android-free test classes 65 OK (StreamReusePolicy, BufferProfile, AudioFocusCoordinator, BoundedSingleFlight, Redactor, SignalPath, UsbIsoMath, SpotifyTotp, Fmp4AndAiffHeader, TidyArtist, CrashReportText, LogTail, Retention, NoMisleadingBypassText); new tests 8 OK. Total 162 JUnit tests, 0 failures.

## NOT executed, and why
- `clean`, `updateLintBaseline`, `testDebugUnitTest`, `assembleDebug`, `assembleRelease`: Gradle cannot start (no network).
- **Lint baseline**: `app/lint-baseline.xml` is referenced with `abortOnError = true` and does not exist. It cannot be generated without AGP lint. An empty file was deliberately NOT created. Run `./gradlew :app:updateLintBaseline`, then review every new entry before committing it.
- R8 / resource shrinking, APK signing and certificate continuity, the armeabi-v7a and arm64-v8a native builds, the Android NDK sanitizers: no toolchain.
- About 90 other JVM tests (Android, Media3, Compose or Robolectric in their dependency closure), including `NormalizationPolicyTest` (needs `SoundEngine`), `HeadroomPlannerTest` (Media3) and `PlaybackCandidateRaceTest` (needs kotlinx-coroutines-test).
- Anything on a device: Bluetooth, USB DAC, audio focus, interruptions, background playback, network switching, notification and MediaSession behaviour.
- versionCode against the published release: no Play access. It is 6 / 1.5.0, unchanged since V55, as the V79 audit found. If any 1.5.0 build was published with versionCode 6, bump it.

## Audited by reading (no defect found)
- Gain staging: `GainOwnership` is the single owner (native FRONT, player volume or platform enhancer, never two). Controller volume is master x sleep x per-track factor, computed once; direct and USB modes skip every stage. Covered by 26 executed tests.
- Native lifetime: `nativeDestroy` is a bare `delete`, safe because Media3 calls `onConfigure`/`queueInput`/`onReset` on the single playback thread. Input encoding is validated by `StreamFormat::valid()`. `nativeProcess` never calls into Java or throws.
- Signing guard in `app/build.gradle.kts` refuses missing credentials and the debug keystore for any release task. Certificate continuity itself cannot be checked here.
- Cleartext off; backup exclusions match the real prefs file names; PendingIntents are immutable; the receiver registration uses `RECEIVER_NOT_EXPORTED`; logs go through `Redactor`; no `google-services.json` is handled with a WARN strategy; Firebase, CameraX, Credentials, Retrofit and Moshi are commented out and unimported.
- JNI and R8: the Discord reflective callback and the USB driver are covered by keep rules; `NativeDspJni` and the DSD class rely on the standard `native <methods>` rule. Not confirmed by a real R8 run.

## Remaining risks (not changed)
1. `MusicPlaybackService` session `onConnect` accepts every controller with default commands (standard for an exported media service; consider restricting).
2. Ktor CIO engine is declared in the app but only a diagnostic test imports it; innertubex may rely on engine discovery, so do not remove it without a dependency report.
3. OkHttp 4.10.0 in the app vs 5.x declared by the extractors (V79); duplicate protobuf classes and R8 warnings only show in a real build.
4. Hard-coded public client identifiers (YouTube Music web API keys, a Tidal web token): not project secrets, but they are third-party terms and rotation risks.
5. The Discord application id is hard-coded in the manifest redirect scheme while BuildConfig reads `.env`; a fork changing `.env` would mismatch.
6. `isLegacyGpu()` likely always returns false (GL query with no GL context). Unverified, and fixing it changes which devices get blur.
7. media3 1.5.1, compose BOM 2025.09.00, lifecycle 2.8.7 are old for a December 2026 release. Android 15/16 behaviour is unverified.
8. `.env` and `debug.keystore` were in the supplied archive; the distribution archive from this audit excludes both (CI regenerates the debug key; local debug builds need it back).
