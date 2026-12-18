# Mixtape v50 - engineering report (partial pass)

**Build status: NOT BUILT. Tests: NOT RUN.** The sandbox has no Android SDK, no Gradle distribution and no network.
Everything below is *implemented but unverified*. Only brace/paren balance of the edited files was checked by script.

## Scope actually completed
Phases 1-3 (partially), 7 and parts of 2/8. NOT done: audio-engine DSP changes (Phase 4), Compose/lyrics/artwork UI
work (Phase 5), memory/battery pass (Phase 6), OkHttp tuning, LoadControl retuning (no measurements available, so the
existing 20s/50s/600ms/1500ms values were left alone), instrumented/service tests.

## Bugs found and fixed (unverified)
1. AudioCache.warm / cacheWhole / evict used `runCatching`, which swallows `CancellationException`, and CacheWriter is
   blocking so a cancelled prefetch kept downloading. Now: cancellation propagates and cancels the CacheWriter.
2. cacheWhole had no de-duplication; it now shares the in-flight set with warm (same stream is never downloaded twice).
3. SimpleCache (SQLite) was opened synchronously from service onCreate / a Compose `remember` on the main thread.
   Added `AudioCache.preInit` (background thread) and `lazyCachedFactory` (cache opened on first data-source creation).
4. Audio focus: results of `requestAudioFocus()` were ignored, so playback started when focus was denied. Now play(),
   setPlayWhenReady, playActive and loadAndPlayOnActive only play while holding focus.
5. Audio focus: a new AudioFocusRequest was built on every call (older ones leaked). One request is reused.
6. Audio focus: delayed grants were not supported; `setAcceptsDelayedFocusGain(true)` added, and a delayed grant arms resume.
7. Audio focus: a second AUDIOFOCUS_LOSS_TRANSIENT overwrote `resumeOnFocusGain` with false (we had already paused), so
   playback never resumed. Now OR-ed.
8. Prefetch: AudioCache.warm ran in front of standby preparation; it now runs as a concurrent child job.
9. Prefetch: a cancelled prefetch left `lastPrefetchedId` set, so that track was never prefetched again. Reset on cancel.
10. Prefetch artwork/canvas/SponsorBlock steps used `runCatching` (swallowed cancellation); replaced by `runCatchingCancellable`.

## Found, NOT fixed
- `warmSongAfter` has the same stale `lastWarmAheadId` pattern as #9.
- The service keeps audio focus while user-paused (never abandoned until LOSS/destroy).
- CanvasArtworkPlayer shares the audio LRU cache for MP4 loops, so they can evict audio.
- ~60 other `runCatching` sites in player/controller code were not individually reviewed.
- DjFilter processor copies the buffer even when bypassed (BaseAudioProcessor limitation); review otherwise found no allocations in its loop. ExperimentalAudioProcessor and SoundEngine were not reviewed.
- Gradle/dependency versions (compileSdk 37, Kotlin 2.4.21, Gradle 9.6.1, Media3 1.5.1, OkHttp 4.10.0) look unusual and could not be validated offline.

## New files
- `player/PlaybackDiagnostics.kt`: in-memory counters + a Media3 `AnalyticsListener` (time to READY, time to first audio,
  buffering, rebuffers, underruns, resolve time, prefetch success, warm ok/fail, player init). No URLs/tokens/titles.
  Verbose logging is off by default (`PlaybackDiagnostics.verbose`), and SafeLog is debug-only anyway.
  Cache hit/miss and transition-duration recorders exist but are not yet wired to call sites.
- `player/CoroutineSafety.kt`: `runCatchingCancellable`.
- `test/.../PlaybackDiagnosticsTest.kt`: 5 JVM tests, never executed.

## Modified files
AudioCache.kt, MusicPlaybackService.kt, PulsePlayerController.kt, CanvasArtworkPlayer.kt, app/build.gradle.kts (versionName only).

## Next step for you
Run `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest` and fix any compile error; likely spots are the
`AnalyticsListener` override signatures and the try/catch added in `prefetchNext`.

## Addendum: cover mismatch, Material 3 Expressive, animated artwork (all UNVERIFIED, not compiled or run)
- Cover mismatch cause: Home/Detail/Actions used the raw `track.thumbnailUrl`, while mini player + player use the
  registry cover, which a text-matched catalogue lookup (Apple/Deezer/Tidal, plus an unvalidated M8tec fallback) could
  replace with another release. Fixes: `ArtworkRegistry.remember` no longer lets a catalogue cover override a square
  album cover supplied by the track's own source; the player only tries a catalogue upgrade when the cover is a video
  frame (ytimg); Home, Detail and the track sheet now use `rememberCanonicalArtUrl(track)`. Not fixed: the M8tec
  fallback in AppleMusicHdArtworkProvider still accepts any answer (only matters for video-frame covers).
- Material 3 mode ("UI theme: Material 3"): wavy seek bar (travelling wave, pill handle, flat when paused or dragging,
  frame loop runs only while playing), play button that morphs circle <-> rounded square, rippling ring loader. All are
  custom Canvas/Compose code, not the official MaterialExpressiveTheme / LinearWavyProgressIndicator APIs, because
  the source says they are unavailable in the pinned material3 and I could not check the dependency offline.
  Current UI (Liquid Glass) is unchanged. Mini-player progress and other screens were not made expressive.
- Animated artwork: the pipeline (Spotify/Apple/Tidal resolver, validation, cache, player) was read, not run. One fix:
  the HLS player used a client with a 15 s whole-call timeout; it now uses the no-call-timeout stream client.
  Whether motion artwork actually plays on a device is unverified.

## Addendum 2: Integrations screen simplified (UI only, unverified)
Removed from Settings > Integrations: the "Authenticated Mode / Guest Mode" card, the "Canvas Login" and "Animated
Artwork" tiles, and the "Motion Artwork Services / Ready" card. No behaviour changed: the resolvers, Spotify session,
defaults and the remaining switches are untouched, so motion artwork keeps working as before.

## Addendum 3: floating Material 3 nav bar (UI only, unverified)
M3 nav bar is now an inset rounded pill (12 dp side/bottom margin, 28 dp corners, elevation + outline) instead of a
docked full-width bar; system nav inset applied outside the pill. Content reserve for M3 raised 16 -> 28 dp in the two
places in PulseTubeApp.kt so lists are not hidden behind it. Not compiled or run; check spacing on device.
