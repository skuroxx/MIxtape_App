# V79 release audit (normalization, PipePipe, release config)

Status: **NOT READY** until `:app:testDebugUnitTest`, `:app:assembleDebug` and `:app:assembleRelease` have been run on a machine
with network access and the Android SDK. None of them could be run while producing this audit.

## Bugs found and fixed
| File (original line) | Bug | Fix |
|---|---|---|
| `AudioFormatSelector.java` 144-153 | `computeNormalizationGainDb` clamped, but never rejected, `abs(loudnessDb) > 20` (40 dB gave -10 dB, not 0). | Reject non-finite and `abs > 20` -> 0 dB; the +-10 dB clamp is unchanged. |
| `AudioFormatSelector.java` 125-128 | `computeNormalizedVolume` returned `0f` (silence) for bogus metadata; its own comment says "no gain". | Returns `1.0f`. (No production callers today.) |
| `PipePipeDownloader.kt` 68 | POST with `dataToSend() == null` passed a null body to OkHttp, which throws `IllegalArgumentException`. | `requestBodyBytes()`: empty body for POST/PUT/PATCH, none for GET/HEAD. |
| `PipePipeExtractor.kt` 60 | Only `startsWith("https://")` was checked. SABR entries (`isUrl=false`, SABR server URL) and HLS/DASH entries passed and could burn the 2 probes. | Require `isUrl && deliveryMethod == PROGRESSIVE_HTTP`. |
| `PipePipeExtractor.kt` 64 | Mime was `audio/webm`/`audio/mp4` without codec, so the Opus/AAC scoring bonuses never applied. | Mime carries `codecs="..."`. |
| `PipePipeDownloader.kt` (execute) | No way to abort in-flight HTTP when the caller was cancelled (hedge loser, skipped track). | `PipePipeCallScope` tracks calls per extraction; resolver aborts them on cancel. Aborted work ends as a cancellation, not a failure. |
| `ModuleManager.kt` ~160-175 | When the primary FAILED and the hedged backup rescued the song, the primary's failure was never counted. The existing test `moduleManager_routesByPriorityAndFallsBackWithHealthTracking` failed (expected 1, was 0). | `resolveHedged` returns the primary's failure and the caller records it. |
| `ModuleManager.kt` 144-147 | InnerTubeX could be demoted behind PipePipe by its failure streak and then never recover (only reachable once the fix above counts failures). | InnerTubeX (`PRIMARY_MODULE_ID`) is exempt from streak demotion. |
| `PipePipeExtractor.kt` 49-53 | `setCookie` had no callers (dead). | Removed. The account cookie stays with InnerTubeX and is not handed to a third-party extractor. |
| `PipePipeDownloader.kt` | `Request.followRedirects()` ignored. | Honoured. |

## Tests actually executed (JUnit 4.13.2, not Gradle) - 32 tests, 0 failures
Built from source in the sandbox: JUnit 4.13.2, Hamcrest 1.3 (2 inference patches, scratch only), kotlinx.coroutines 1.10.2,
atomicfu 0.27.0, Kotlin 2.2.20 (project uses 2.4.21). OkHttp/okio/InnerTubeMusicApi are type-check STUBS; the PipePipe
downloader-package classes are the real sources at commit 78e6f0d162; heavier PipePipe classes are signature-faithful stubs.
- `AudioFormatSelectorVerificationTest`: original code 7 run / 1 failure (line 83); fixed 8 / 0 (one regression test added).
- `PipePipeMappingTest` 8, `PipePipeCallScopeTest` 3, `PipePipeResolverModuleTest` 10 (extraction failure, empty result,
  candidate selection, codec scoring, failed probe -> fallback, throwing probe, probe limit, headers, cancellation).
- `PrimaryModuleOrderTest` 2 (PipePipe never called while InnerTubeX works; InnerTubeX first again after 3 failures).
- Existing `ModuleManager` test: fails on the original code, passes after the fix (run as a verbatim copy, `runTest` -> `runBlocking`).
- Mutation checks: re-introducing each defect makes the matching tests fail (SABR filter, POST body, codec mime, cancel, primary exemption).

## NOT executed / NOT verified
`:app:testDebugUnitTest`, `:app:assembleDebug`, `:app:assembleRelease`, R8 + resource shrinking, armeabi-v7a / arm64-v8a native
builds, APK signature and update compatibility, any on-device or live-network PipePipe extraction, JitPack artifact fetch.
`MixtapeV48FeaturesTest` / `MixtapeV55OptimizationTests` were not run (their normalization inputs are in range).

## Remaining dependency / runtime risks
- OkHttp: app compiles against 4.10.0; the extractor declares 5.4.0 (SimpMusic: 5.5.1). Expect 5.x at runtime. Check `:app:dependencies`.
- The extractor and `protobuf-java 4.35.1` bring a full protobuf runtime; duplicate-class clashes with transitive protobuf-lite can only be seen in a real build.
- R8: rules for PipePipe (timeago patterns, Rhino) exist at the end of `proguard-rules.pro`; missing-class warnings can only be seen in a real R8 run.
- JDK 17 bytecode from the artifact: confirm D8 desugaring/compileOptions in the real build.
- PipePipe returns no loudness; its tracks take the no-metadata normalization path.
- ModuleManager still races PipePipe after 6 s of InnerTubeX silence (by design). PipePipe can win against a merely slow InnerTubeX.

## Release configuration
- `versionCode = 6`, `versionName = "1.5.0"`: unchanged since V55. The previously published versionCode could not be checked. If any 1.5.0 build was published, bump versionCode, or in-place updates will be refused. `release.yml` already enforces tag == `v<versionName>`.
- Gradle wrapper restored from the official `gradle/gradle` tag v9.6.1 (`gradlew`, `gradlew.bat`, `gradle-wrapper.jar`, sha256 497c8c2a...a9c7). Provenance checked by tag only.
- `local.properties` removed from the distributable archive (machine path, already gitignored; regenerated by `settings.gradle.kts`). `.env` (Discord application id only) and `debug.keystore` (public debug key; CI regenerates it) are still in the archive: remove if you do not want them shipped.
- Stale comments corrected: root `build.gradle.kts` (nanojson), `app/build.gradle.kts` ("no call site yet"), `libs.versions.toml` (OkHttp / PipePipe).
- Archive name says v109, the request said v108, the newest report before this one was V78: confirm which build this is.
