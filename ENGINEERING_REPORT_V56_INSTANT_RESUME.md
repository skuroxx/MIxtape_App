# Mixtape v56 - instant resume (static edits; NOT compiled, tests NOT run)

## Problem
After the app was closed and reopened, the restored song only showed up as a paused card. Nothing was loaded in the
player, so the first Play had to resolve the stream, open the data source and buffer: a visible loading delay.
The saved stream URL was also never reused after a restart: `tryPlayFromReusableStream` requires
`resolvedAtMs >= lastNetworkChangeAtMs`, and `lastNetworkChangeAtMs` starts at process start (and the connectivity
callback bumps it again on the first `onAvailable`), so every cold start re-resolved.

## Fix (same idea as SimpMusic's `restoreSavedQueue(playWhenReady = false)`)
1. `restoreLastSession()` now also **pre-loads the restored song paused, in the background** (`prewarmRestoredSession`
   -> `resolveAndPlayCurrent(..., startPaused = true)`): resolve (or reuse a fully cached disk copy), open the data
   source, buffer from the saved position. No audio focus, no sound. Play is then just `play()`.
2. Play tapped while that pre-load is still running does NOT start a second resolve: `playWhenPrewarmed` makes the
   pre-load start playing the moment it is ready. The pre-load is marked "running" before the song is published to the
   UI, so there is no window in which a tap could start a competing load.
3. Silent failure: if the pre-load fails (offline, no stream, ExoPlayer error while only pre-loaded) there is no error
   banner and no auto-retry (the silent-retry path would have started PLAYING at launch). The next Play does the old
   full start from the saved position.
4. "Came back later" with the process still alive: `MainActivity.onStart -> onAppForegrounded()`. If the paused song's
   stream URL expired (`expire=`) or was resolved on another network, it is quietly re-resolved paused, so Play does not
   fail first and retry. Skipped when playing, loading, errored, local file, or fully cached on disk.
5. `onTrackStarted` (autoplay top-up, next-track prefetch bookkeeping) still runs once on the first real play of a
   pre-loaded song (`noteFirstPlayAfterPrewarm`), as the old first-Play path did.

## Files
- `player/CrossfadeEngine.kt`: `CrossfadeDeckHost.loadPausedOnActive` (default no-op so test fakes still compile).
- `player/MusicPlaybackService.kt`: implementation (setMediaItem + prepare, playWhenReady = false, no focus).
- `player/PulsePlayerController.kt`: pre-load flow, `startPaused` mode of `resolveAndPlayCurrent` /
  `tryPlayFromReusableStream`, `loadOnActive`, error guard, `onAppForegrounded`.
- `MainActivity.kt`: `onStart` hook.
- `test/.../PlaybackAndCacheAcceptanceTest.kt`: fake host supports paused load; 2 new tests
  (`restoredSession_isPreloadedPausedSoPlayIsInstant`, `restoredSession_playTappedWhilePreloading_...`).

## Not changed on purpose
The "saved URL is untrusted after a restart" rule (googlevideo URLs are bound to the IP that resolved them) is kept:
the pre-load resolves a fresh URL in the background instead of gambling on an old one.

## Verify on device
`./gradlew :app:compileDebugKotlin :app:testDebugUnitTest`, then: play a song for 30 s, swipe the app away, wait,
reopen, wait ~2 s, press Play -> sound at once at the saved position. Also try: Play immediately on open (should start
as soon as the pre-load finishes, one resolve only), airplane mode on open then Play (normal offline behaviour, no
error shown before you press Play), and pause -> leave the app 7+ h -> return -> Play.

## Addendum: "Original quality" (UI only, NOT compiled / run)
Audit of everything between stream and speaker: with default settings nothing alters the samples. AuraPlayProcessor
(EQ + preamp + peak limiter) copies buffers untouched when EQ is off and preamp is 0; ExperimentalAudioProcessor
(spatial / skull crusher / fluid stereo) copies untouched unless a feature is on; DjFilter only works during a DJ
crossfade; the cache stores the original bytes. Default stream quality is already HIGH (best YouTube serves: Opus ~160
kbps, or 256 kbps AAC with Premium). What can still change the sound: Auto/Normal/Data-saver quality, EQ/preamp,
loudness normalisation (a gain change, not compression), crossfade, experimental effects, 16-bit output.
Added Settings > Audio & Playback > "Original quality": one tap sets quality High, EQ off, preamp 0, normalisation off,
crossfade 0, 32-bit output, experimental effects off; a tick shows when all of that is active.
Not touched: Pure Direct / bit-perfect (still separate), per-song EQ presets, playback speed/pitch, skip silence.

## Addendum 2: test fix
`restoredSession_playTappedWhilePreloading_...` failed under Robolectric: the resolver stub used `delay(400)` on the
controller's `Dispatchers.Main.immediate` scope = the paused Robolectric main looper, whose clock does not advance while
`pumpUntil` polls, so the delayed lookup never completed. The test now holds the lookup open with a CompletableDeferred
gate that the test opens by hand (no wall-clock dependence), waits until the lookup is in flight before tapping Play,
and asserts nothing plays until the gate opens. No production code changed.
Release build: `:app:assembleRelease` refuses to run without KEYSTORE_PATH, STORE_PASSWORD, KEY_PASSWORD (guard in
app/build.gradle.kts, intended). Set those environment variables (and KEY_ALIAS if your config reads it) to build it.

## Addendum 3: M3 player, seekbar, Discord, settings entry, mini player in settings (NOT compiled / run)
- Discord: the presence payload sent the song title a second time as `assets.large_text`; Discord's "Listening" card
  shows that as a third line, so the title appeared twice. `large_text` now carries the album name only when there is one
  and it differs from title/artist (`PresenceData.album`, `md.albumTitle`); otherwise it is omitted. Tests added.
- Seekbar (`YtSeekBar`): its touch coroutine was keyed only on `enabled`, so it kept calling the callbacks of the first
  composition. After a song change it updated the previous song's drag state (no live preview) and seeked with the
  previous song's duration. Callbacks now go through `rememberUpdatedState`. Touch area 32 -> 40 dp. Also used by Theater mode.
- M3 transport row: shuffle/repeat are toggle pills (filled with the primary colour when on), prev/next are tonal pills,
  all squish into a tighter rounded rectangle with a springy scale while pressed; the play button also squishes. The classic
  (non-M3) look is untouched. New `ExpressiveTransportButton` in NowPlayingSheet.kt.
- Settings entry: the gear buttons on Home and Library and the menu circle on Search are gone. The profile circle
  (`ProfileCircleButton`: picture or first letter of the name) opens Settings; test tags `open_settings` and
  `library_settings_button` are kept on it. Changing the picture still lives in Settings > profile card.
- Mini player in Settings: the glass dock (tabs + mini player) is still hidden there, but a standalone mini player now
  floats above the system bar while a song is loaded (phones; respects "hide navigation tabs"). Settings pages already
  reserve ~100 dp + nav inset at the bottom, so the last rows stay reachable.

## Addendum 4: Spotify Canvas + animated artwork (static edits; NOT compiled here, tests NOT run)
Root causes found by comparing with SimpMusic's current `core/service/spotify` and the original misiektoja reference:
1. **Spotify TOTP key was wrong.** `SpotifyTotp.at` used the base32 TEXT as the HMAC key. SimpMusic passes that text to
   `GoogleAuthenticator(ByteArray)`, which base32-DECODES it (library source), exactly like `pyotp.TOTP(base32)`. The real
   key is the ASCII digit text. Result: every code was wrong -> anonymous token -> "cookie rejected" -> 3 strikes -> session
   EXPIRED; Canvas and Spotify lyrics never worked. Verified: pyotp 661409 vs old code 899178 (v61 @ 1765000000).
   `SpotifyTotpTest` pins 12 pyotp reference values; the same algorithm was also run in Java against them (12/12).
2. **Dead fallback secret.** The built-in secret was v22; the live list (xyloflake/spot-secrets-go, updated hourly) is now
   v59-v61. Built-in list updated; the token source now refreshes the live list every 30 min, keeps the last good one on
   disk (`PrefsTotpSecretStore`), and a failure while only a saved/built-in list was available is reported as an I/O
   error, NOT as a rejected cookie (no strikes). Server-time request now also sends the cookie + Spotify-App-Version
   header like SimpMusic.
3. **Apple Music token expired 2026-07-14.** The embedded JWT is expired, and the scraper regex only accepted `alg`-first
   tokens (Apple also ships `typ`-first ones). `findWebPlayerJwt` accepts both, checks `iss=AMPWebPlay` and expiry, and
   tries up to 4 `/assets/index*.js` bundles.
4. **Failures were cached as "no video".** Apple (401/403/429/5xx) and m8tec (outage) returned null = "none", which the
   resolver cached for 12 h, silently switching motion artwork off for every song. They now fail (`HttpReply.transientFailure`);
   404 still means "not in the catalogue". Old "none" answers (written before 2026-12-05) are ignored once.
5. **Player:** a video that errors is retried twice (new player, 2.5 s apart) before the song is given up on; on final
   failure the remembered video is forgotten (`CanvasArtworkResolver.forget`) so a broken URL is not replayed for a week.
Existing sessions marked EXPIRED recover on the next app start (the state is not persisted). Could not test against
Spotify/Apple (not reachable from the sandbox): confirm on a device with a real sp_dc.

## Addendum 5: Apple Music fluid-mesh Now Playing (new package ui/applemusic; NOT compiled / run here)
New, self-contained files (nothing existing was changed except one dependency line):
- `FluidMeshBackground.kt`: AGSL RuntimeShader (API 33+) + `RenderEffect` blur 140 px + colour-matrix lift + 0.28 black
  scrim; Palette + animated radial-gradient fallback (API < 33, Studio preview, or a driver that rejects the shader).
- `AppleNowPlaying.kt`: `AppleNowPlayingClassic` (album card) and `AppleNowPlayingEdgeToEdge` (full-bleed cover that melts
  into the mesh), `AppleBar` (scrubber / volume), state + actions classes.
- `AppleGlassMiniPlayer.kt`: Haze 2.1 glass lens + sheen + rim + progress hairline.
- `AppleNowPlayingDemo.kt`: demo composables + 3 previews with a generated sample cover.
- `app/build.gradle.kts`: + `androidx.palette:palette-ktx:1.0.0`.
Look was tuned by porting the shader to Python and rendering the two reference covers: offsets aimed at four corners
(a centre-only sample turned the blue cover grey), chroma-weighted blending, mirrored tiles; loop seam error ~1e-15.
Use: `val art = rememberArtworkBitmap(track.thumbnailUrl)`; `AppleNowPlayingEdgeToEdge(AppleNowPlayingState(...), AppleNowPlayingActions(...))`.
