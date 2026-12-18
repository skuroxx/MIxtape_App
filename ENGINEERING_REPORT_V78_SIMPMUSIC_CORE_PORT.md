# Mixtape v78: ported from SimpMusic `core` (static edits; NOT built or run)

Source: github.com/maxrave-dev/core @ 418f5a4 (the commit pinned by SimpMusic ec77542), PipePipeExtractor @ 78e6f0d1.
InnerTubeX, the innertune module and the InnerTube repository are untouched.

## Loudness (CODE, not compiled)
- Correction to an earlier statement: Mixtape's gain formula was already SimpMusic's (`-loudnessDb`, relative to -14 LUFS).
- Ported the one missing rule from `MediaServiceHandlerImpl.mayBeNormalizeVolume`: metadata outside +-20 dB
  (|mB| > 2000) gives NO gain instead of a clamped one. Mixtape's own +-10 dB safety clamp stays.
- Files: `AudioFormatSelector.computeNormalizationGainDb`, `AudioFormatSelectorVerificationTest` (40/-40 now 0;
  20.01 -> 0; exactly +-20 -> clamped +-10).

## Cache clears (CODE, not compiled)
- SimpMusic `CacheRepositoryImpl` just removes every SimpleCache key (no protection for the playing stream).
  Mixtape's `AppCaches` split (player / canvas / thumbnails / temp) keeps its safer `AudioCache.clearSafely`. No change needed.

## Spotify canvas (verified, no change)
Compared `service/spotify` + `LyricsCanvasRepositoryImpl` with `SpotifyCanvasProvider`/`SpotifyTotp`/`CanvazProto`:
same pathfinder hash, web-player app-version header, canvaz UA, client-token body, TOTP (the kotlin-onetimepassword
`GoogleAuthenticator(ByteArray)` constructor base32-decodes, so Mixtape's decoded key is identical), transport->init retry.
Differences kept on purpose: Mixtape throttles/pauses on 429 and requires an https .mp4 whose entity matches.
Not read by Mixtape: the canvas thumbnail field (13).

## PipePipe extractor (CODE, not compiled)
- `data/pipepipe/PipePipeDownloader.kt`: port of `NewPipeDownloaderImpl` on Mixtape's NetworkResilience client.
- `data/pipepipe/PipePipeExtractor.kt`: `StreamInfo.getInfo(ServiceList.YouTube, music.youtube.com/watch?v=)`, itag + content.
- `data/plugin/PipePipeResolverModule.kt`, registered in `ModuleManager` at priority 5, after InnerTubeX.
- REMOTE decoder tier only. SimpMusic's local tier needs its QuickJS "Faraday" engine; Brave/NewPipe tier not ported.
- PipePipe gives no loudness figure, so those tracks use the no-metadata fallback gain.
- Dependency/nanojson/proguard from v77.

## Unverified
Gradle resolve of the JitPack artifact, Kotlin compile of the new files, R8, minSdk/Java level of the PipePipe jar,
and that PipePipe's remote decoder server is reachable.

## Speed / reliability pass (CODE, not compiled; no new tests were run)
- `ModuleManager.resolveHedged`: if the first module (InnerTubeX) is still silent after 6 s, the next module (PipePipe) is
  raced alongside it; first stream wins, the loser is cancelled and not waited for (detached SupervisorJob, because
  coroutineScope would wait for a module stuck in blocking network code). A primary that FAILS starts the backup at once.
  A primary that answers in time never starts the backup. A single-module setup (what the unit tests use) takes the old
  plain path. Before: a hung InnerTubeX delayed the fallback by up to the 25 s module timeout.
- PipePipe: HTTP call timeout 30 s -> 12 s, at most 2 probed candidates (was 3), extractor built in `initialize()` during
  prewarm instead of on the first fallback.
- Bug fix in `AppCaches`: `runCatching` around suspend calls swallowed coroutine cancellation; replaced by a `guard` helper
  that rethrows `CancellationException`.
- Self-review fixed before shipping: the first hedge draft would have made a FAST primary failure wait the full 6 s.
- Checked by reading: every API the new code calls exists with the signature used (apiClient, PlaybackResolverModule,
  ResolvedPlaybackSource, selectBestStream, probeStreamPlayable, AudioCache.clearSafely, CanvasMediaCache.clear,
  CanvasServices.clearCanvasCache); brace/paren balance of every edited file.
- Not verified: compilation, existing unit tests, the hedge under real network conditions, PipePipe's remote decoder.
