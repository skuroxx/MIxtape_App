# Mixtape v55 Engineering Report — Playback, Cache & Lifecycle Audit

## 1. Executive Summary

Upgrade target: Mixtape `1.5.0-v55` (`versionCode = 6`).  
Beyond UI/colour isolation (`SongColorExtractor`, `LocalAlbumColorState`), v55 resolves root causes in Media3 caching, next-track prefetch readiness, `forceRefresh` concurrency, Continue Listening restoration, HTTP header protection, cold-start initialization, background service lifecycle, and playback diagnostics.

---

## 2. Root Causes Identified & Fixed

### 2.1 Audio Cache Writes, Identity & Lock Contention (`AudioCache.kt`)
- **Root causes in v54**:
  1. `cachedFactory` set `CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR`, allowing `CacheWriter` to silently read over the network without writing to `SimpleCache` when a cache write failed or contended on a non-blocking span lock, falsely reporting warm success.
  2. Rotating `googlevideo.com` URLs (`sig=`, `expire=`, `id=o-...`, CDN hostlines) hashed to distinct keys between prefetch and playback, while `warm()` only buffered 256 KB and excluded `PROGRESSIVE`.
  3. `CacheWriter.cancel()` only flipped a read-loop boolean, leaving blocked OkHttp `Socket.connect()` calls holding `SimpleCache` span write locks on track skips.
- **Fixes**:
  - Added canonical stream registration `AudioCache.registerStreamIdentity(videoId, url, itag, lmt, contentLengthBytes)` -> `"ytv:$videoId:$itag:$suffix"` (keeping `range=` URLs isolated).
  - Separated **Policy A** (`playbackCachedFactory`: keeps `FLAG_IGNORE_CACHE_ON_ERROR`, records `cacheLookupAvgUs`, `cacheHits`, `cacheMisses`, `cacheBytesRead`, `networkBytesDownloaded`) from **Policy B** (`writerCachedFactory`: removes `FLAG_IGNORE_CACHE_ON_ERROR` and validates actual written bytes via `SimpleCache.getCachedBytes` inside `warmWithDependencies`, returning `WarmResult`).
  - Raised warm threshold to `DEFAULT_WARM_BYTES = 512 KB` (`PROGRESSIVE_WARM_BYTES = 1 MB`).
  - Added `activeWarmCalls`, `activeWarmJobs`, and `cancelWarm()` so OkHttp sockets abort and span locks release immediately on track transition or eviction.
  - Serialized `AudioCache.evict()` under `evictMutex` so callers await deletion before starting replacement streams.

### 2.2 Continue Listening & Per-Track Resume Positions (`DiscoverScreen.kt`, `PulseViewModel.kt`, `PulsePlayerController.kt`, `PlaybackSessionStore.kt`)
- **Root causes in v54**:
  1. Continue Listening cards invoked `viewModel.playTrack()`, resetting `positionMs = 0L`, wiping queue/history, and re-resolving even when tapped for the already-active/paused/restored song.
  2. `SavedPlaybackSession` saved no stream URL/cache-key metadata, forcing network re-resolution on process restart even when audio bytes were cached on disk.
  3. `PulsePlayerController.persistSession()` ignored saves if `sessionRestoreDone` was still `false` (blocking persistence if a user played quickly before Settings emitted), and read ticked `st.positionMs` instead of live `activePositionMs()`.
- **Fixes**:
  - Added `PulsePlayerController.continueListeningOrPlay()` and guarded `PulseViewModel.playTrack()` / `PulseViewModel.continueListening()` so active playback is left untouched, paused playback resumes via `playActive()`, and restored sessions resume at saved `positionMs` via `tryPlayFromReusableStream()` (reusing cached bytes or unexpired URLs on the current network).
  - Added bounded per-track position persistence (`PlaybackSessionStore.saveTrackPosition` / `getTrackPosition` / `hasResumablePosition`) so `DiscoverScreen`'s hero card only labels tracks as resumable when a meaningful saved position exists (`>= 3s` and `< duration - 3s`).

### 2.3 False Prefetch Readiness, Gapless Multi-Skip Bug & Decorative Contention (`PulsePlayerController.kt`, `MusicPlaybackService.kt`, `CrossfadeEngine.kt`)
- **Root causes in v54**:
  1. `prefetchNext()` launched `AudioCache.warm()` fire-and-forget and immediately marked `preloadedNextId` + `recordPrefetchReady()`.
  2. `handleMediaItemTransition()` called `controller.removeMediaItems(0, controller.currentMediaItemIndex)` asynchronously via `MediaController`, leaving `mediaItemCount == 2` so subsequent `addGaplessNextItem` calls silently skipped.
  3. Crossfade / `goToIndex` called `resolveAndPlayCurrent()` -> `resetPreloadState()`, discarding `preloadedMediaItem` and re-resolving an already-prefetched track.
  4. `prefetchFailedAtMs` applied globally across all tracks instead of per `videoId`.
- **Fixes**:
  - Added `PrefetchReadiness` (`NONE`, `STREAM_RESOLVED`, `CACHE_WARMING`, `AUDIO_CACHE_READY`, `UNWARMED_MANIFEST`, `PLAYER_PREPARING`, `PLAYER_READY`, `FAILED`) exposed via `PulsePlayerController.prefetchStatus`.
  - Awaited `AudioCache.warmDetailed()` before transitioning to `AUDIO_CACHE_READY` / `UNWARMED_MANIFEST` and adding gapless items (`PLAYER_READY`), while allowing `goToIndex()` to consume `preloadedMediaItem` (after `cancelWarm` + `StreamHeaderRegistry.activate`) if the user skips early.
  - Added synchronous `CrossfadeDeckHost.trimToCurrentItem()` and `seekToGaplessNext()` on `MusicPlaybackService`.
  - Isolated decorative prefetch (`scheduleDecorativePrefetch`) to run sequentially only after audio warm completion, deferring while `isBuffering` and suppressing heavy animated assets on metered networks or `DATA_SAVER`.

### 2.4 Force-Refresh Concurrency & Cold-Start Deduplication (`ModulePlaybackResolver.kt`, `ModuleManager.kt`, `InnerTubeMusicApi.kt`, `PulsePlayerController.kt`)
- **Root causes in v54**:
  1. `ModulePlaybackResolver.resolvePlaybackStream(forceRefresh = true)` cleared `streamCache[key]` yet joined stale `inFlight[key]` entries and allowed slow completions from older generations to overwrite newer forced cache entries.
  2. `InnerTubeMusicApi.ensureVisitorData()` and `ModuleManager.initializeAll()` lacked single-flight mutual exclusion; `PulsePlayerController` delayed prewarm by 250 ms and polled `awaitController()` in 100 ms steps.
- **Fixes**:
  - Implemented generation-stamped `InFlightEntry` / `CacheEntry` in `ModulePlaybackResolver` enforcing single-flight coalescing for compatible requests, isolation/supersession for `forceRefresh`, clean cancellation cleanup, and stale-write rejection.
  - Added `Mutex.withLock` single-flight guards to `ModuleManager.initializeAll()`, `InnerTubeMusicApi.prewarm()`, and `InnerTubeMusicApi.ensureVisitorData()`.
  - Triggered `AudioCache.preInit()` + `repository.prewarmEngine()` immediately in `PulsePlayerController.init` and replaced polling `awaitController()` with `CompletableDeferred` (`hostOrControllerSignal`).

### 2.5 Error Classification & Cache Preservation (`PulsePlayerController.kt`)
- Added `StreamFailureClassifier` classifying `PlaybackException` into `NETWORK_INTERRUPTION`, `HTTP_AUTH_OR_EXPIRED_URL`, `SERVER_THROTTLING`, `INVALID_OR_GONE_URL`, `CORRUPT_CACHED_DATA`, `UNSUPPORTED_MEDIA_FORMAT`, `DECODER_FAILURE`, `AUDIO_RENDERER_FAILURE`, `UNKNOWN`.
- Cache eviction (`AudioCache.evict`) is now awaited before replacement playback **only** on `CORRUPT_CACHED_DATA`, `UNSUPPORTED_MEDIA_FORMAT`, or `INVALID_OR_GONE_URL` (e.g. 404/410/416, `CacheException`, container/manifest parse errors). Transient network losses, HTTP 403/401 URL expiries, HTTP 429 stalls, stuck buffering, and decoder/renderer errors preserve valid cached disk bytes.

### 2.6 Bounded Header Registry, Service Task Lifecycle & Diagnostics (`StreamHeaderRegistry.kt`, `MusicPlaybackService.kt`, `PlaybackDiagnostics.kt`, `AboutSettingsScreen.kt`)
- **StreamHeaderRegistry**: Replaced content-equality checks with explicit `activeUrl`/`activeKey` and `standbyUrl`/`standbyKey` protection inside a synchronized `MAX_ENTRIES = 96`, `ENTRY_TTL_MS = 6h` LRU map.
- **MusicPlaybackService.onTaskRemoved()**: Reads `PlaybackTuning.restore(this)` and calls `shouldStopServiceOnTaskRemoved(backgroundPlaybackEnabled, hasActivePlayback)` so active playback continues across task removal when Background Playback is enabled.
- **PlaybackDiagnostics & Listener**: Passed `isDeckActive = { this === activeDeck }` to `PlaybackDiagnosticsListener` so standby crossfade preparation records `standbyPrepAvgMs` instead of polluting `readyAvgMs`, `firstAudioAvgMs`, or `rebuffers`, and ignored seek discontinuities (`DISCONTINUITY_REASON_SEEK`) when counting `rebuffers`. Surfaced cache hit rate, cache/network MB, HTTP connect, warm, resume, and switch latencies in `AboutSettingsScreen`.

### 2.7 UI Lazy List Key Uniqueness Hardening (`DiscoverScreen.kt`, `DetailScreen.kt`, `SearchScreen.kt`, `LibraryScreen.kt`)
- **Root cause**: `DiscoverScreen` (`moodSection`, `RecentStrip`, `CoverShelf`, `DailyMixes`), `DetailScreen` (`relatedShelves`, `otherShelves`), `SearchScreen` (`bannerCards`, `popularCards`, `featuredVisualCards`, `songs`/`albums`/`artists`/`playlists`/lyrics/history), and `LibraryScreen` (`likedTracks`, `recentlyPlayed`, `downloadedTracks`, `playlists`, grid tiles) keyed Compose lazy items solely by raw item/card IDs or titles, causing `IllegalArgumentException: Key "..." was already used` whenever YouTube Music feeds or local collections contained duplicate IDs.
- **Fix**: Updated these `LazyColumn`, `LazyRow`, and `LazyVerticalGrid` builders to include positional indices in keys and verified with Robolectric UI scroll tests in `AppLaunchSmokeTest`.

---

## 3. Verification Results

Commands executed after the final code edit:
```
gradlew.bat -p <project-dir> :app:testDebugUnitTest :app:assembleDebug --offline --no-daemon
```
- **Unit & Robolectric Acceptance Suite (`:app:testDebugUnitTest`)**:
  - **45 test suites, 210 tests total: 210 passed, 0 failed, 0 errors, 0 skipped.**
  - New launch & UI smoke coverage in `app/src/test/java/com/example/AppLaunchSmokeTest.kt` (7 tests) verifying `MusicPlaybackService` create/destroy, `MainActivity` create/start/resume/destroy, `DiscoverScreen` scroll with duplicate shelf/mood/recent IDs, `NowPlayingSheet` + `meshFromBitmap`, `AboutSettingsScreen` diagnostics dialog + `AudioCache` + `PlaybackSessionStore`, and `LibrarySettingsScreen` Clear Cache.
  - New acceptance & concurrency coverage in `app/src/test/java/com/example/player/PlaybackAndCacheAcceptanceTest.kt` (11 tests):
    1. `audioCache_warmThenPlaybackFactory_servesFromCacheWithZeroDuplicateUpstreamRequest`: verifies `SimpleCache` persistence + URL host/`sig`/`expire`/ephemeral-id reuse + `0` additional upstream opens + `cacheHits > 0` + `networkBytesDownloaded == 0`.
    2. `audioCache_writerFailureNeverReportsFalseSuccess`: simulates `Cache.CacheException` write failure -> strict writer returns `success = false` and increments `warmFail`.
    3. `audioCache_cacheIdentitiesIsolateRangesAndFormatsAndIdentifyManifests`: verifies canonical key normalization, `range=` isolation, `itag` separation, and `isManifestOnly == true` for HLS/MPD.
    4. `streamHeaderRegistry_boundedWith500TracksSharingIdenticalHeadersAndProtectsActiveAndStandby`: registers active, standby, and 500 identical-header tracks -> size stays `<= 96` while active, standby, and redirected range URLs remain protected.
    5. `modulePlaybackResolver_forceRefreshConcurrencyAndStaleGenerationGuard`: verifies normal coalescing, forced-refresh bypassing stale flight, overlapping normal prefetch joining forced retry, stale completion never overwriting cache, cancellation recovery, and failure recovery.
    6. `moduleManager_initializeAllIsSingleFlightAcrossConcurrentCallers`: verifies 5 concurrent cold-start callers wait for one single initialization pass.
    7. `streamFailureClassifier_preservesValidCacheOnTransientErrorsAndEvictsOnlyOnCorruption`: verifies classification and eviction rules across network, 429, 403, decoder, audio-track, container-malformed, and `CacheException`.
    8. `musicPlaybackService_onTaskRemovedObeysBackgroundPlaybackSetting`: verifies keep-alive vs stop decisions under all combinations of `backgroundPlaybackEnabled` and active playback state.
    9. `playbackDiagnosticsListener_isolatesStandbyDeckAndIgnoresSeekBuffering`: verifies standby prep isolation and seek-discontinuity rebuffer exclusion.
    10. `pulsePlayerController_endToEndPlayPauseResumeContinueListeningPreloadAndRapidSkip`: Robolectric end-to-end verification using `FakeControllerDeckHost` covering play, pause/resume (0 extra resolves/loads), Continue Listening while playing & paused & restored from disk cache after process kill (preserving `65_000 ms` and queue), per-track resumability bounds, queue reorder, and 5-track rapid skip.
    11. `pulsePlayerController_prefetchReadinessProgressionAndQualityChangeInvalidation`: verifies `AUDIO_CACHE_READY` / `PLAYER_READY` progression and preload invalidation on quality change (`HIGH` -> `DATA_SAVER`).
- **APK Build (`:app:assembleDebug`)**:
  - **Result**: `BUILD SUCCESSFUL`
  - **Artifact**: `app/build/outputs/apk/debug/app-debug.apk`.
- **Hardware / Live-Network Scope Limitation**:
  - `adb.exe devices -l` showed **0 physical or emulator Android devices attached** in this environment. Accordingly, playback controller orchestration and cache pipelines were exercised under Robolectric (`FakeControllerDeckHost`) and in-memory `DataSource` fixtures + disk `SimpleCache`, rather than live YouTube extraction or hardware `MediaCodec`/`AudioTrack` output on a physical phone.
