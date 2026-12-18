# Mixtape v42 – Stage 2 report (static analysis + edits; NOTHING built or run)

No Android SDK / Gradle / network was available. Nothing below was compiled or tested. "Fixed" = edited, unverified.

## Dependency map (what was actually read)
Playback chain: UI (NowPlayingSheet/TheaterModeScreen -> YtSeekBar) -> PulseViewModel -> PulsePlayerController
(1775 lines; owns queue state, resolveJob, prefetchJob, crossfade, pending-seek) -> MediaController -> MusicPlaybackService
(MediaSessionService, ExoPlayer, AudioCache.cachedFactory) ; stream URLs come from InnerTubeRepository.resolveAudioStream
(InnerTubeX; vendored :innertune only for search backup). Not read in full: InnerTubeMusicApi, FallbackStreamResolver,
CrossfadeEngine, QueueRepository, lyrics engine, search/dedupe code, SoundEngine/DSP classes.

## Findings
| P | Finding | Status |
|---|---|---|
| P0 | WebView allowed navigation to any https host | fixed (stage 1) |
| P0 | canvas_credentials / player-config prefs not excluded from backup | fixed (stage 1) |
| P1 | TrackDownloads swallowed CancellationException; duplicate-request check not atomic; no completeness / free-space check; non-atomic index write | fixed |
| P1 | HdArtworkCache filename truncation (100 chars) could serve one track's entry for another; no disk cap; non-atomic write | fixed (hash suffix, stored key check, prune) |
| P1 | AudioCache: corrupt SimpleCache made playback fail (cache was a hard dependency) | fixed (wipe+recreate, fresh-dir fallback) |
| P1 | Stale prefetch could overwrite preloadedStreamUrl, later copied into activeStreamUrl | fixed (commit after guard) |
| P2 | YtSeekBar had no accessibility semantics; used first pointer rather than the gesture's pointer | fixed |
| P2 | concurrent duplicate AudioCache.warm of same stream | fixed |
| P3 | About screen showed "1.3.0-beta (Beta)" | fixed |

## Verified-by-reading as already correct (no change)
- Seek math: Double precision, ms rounding, clamped; drag state separate from playback state; bar disabled when duration
  unknown; controller pending-seek guard vs stale position updates; 100% seek intentionally leaves a short tail.
- Stream-resolution races: trackGeneration + resolveGeneration, resolveJob cancel, commit-time checks.
- CanvasCache: sha1 keys + eviction already present.
- AudioCache keys: stable googlevideo id+itag+lmt, not the signed URL; FLAG_IGNORE_CACHE_ON_ERROR already set.

## Not changed on purpose
- Dependencies: no CVE data/network offline. Observation to verify with `./gradlew :app:dependencies`: declared OkHttp 4.10.0
  is probably raised by transitive requirements (Ktor okhttp engine, media3-datasource-okhttp). Ktor is used (lyrics, BotGuard),
  so not removable. Upgrades need a build + playback test.
- InnerTubeX, format selection, fallbacks, crossfade engine, DSP chain, applicationId/versionCode.

## Not done
Search dedupe/normalization, lyrics sync review, audio-pipeline labelling (source vs output codec), Compose recomposition
profiling, instrumentation/stress/process-death tests, R8 verification, APK signing check, dependency upgrades.

## Tests added (not run)
RedactorTest, WebViewPolicyTest, SeekMathTest.
