- **v165: player arrow, avatar tabs, album sheet, festive seek bar**: removed the round up arrow beside the quick lyric line (tapping the line still opens lyrics); Avatars / Borders is one split pill; the Library album sheet is lazy and opens straight to full height; the player seek bar has a dot with a sleigh, reindeer or Santa hat picked per song. NOT run: Gradle build, unit tests, device check.

- **Canvas full screen, no blur**: in the main player a playing video fills the whole screen. Removed the bottom blur strip, the blurred mesh behind the video and the partial-height fade; a plain dark gradient sits under the controls. The artwork blur setting now affects only the still cover. NOT compiled or run.

- **v164: JioSaavn wired into playback**: `JioSaavnService` existed but had no callers. Playback and prefetch now use it when YouTube cannot resolve a song, or first when Settings > Audio & Playback > Prefer JioSaavn 320 kbps is on (default off). Strict title / artist / duration match unchanged; 320 > 160 > 96 is probed on the CDN. A stream that fails in playback is not retried from JioSaavn that run. Downloads and offline caching are unchanged. Unofficial API. NOT run: Gradle build, unit tests, a real JioSaavn request.

- **v163: player, queue, mini player art, stats**: no idle timers on the player (full screen only by tapping Canvas / motion artwork, top bar always visible); mini lyric line above the song name, also in full screen. Queue is a full page with its own top bar, segmented borderless rows, action pill. New `mini_player_edge_art` setting; square cover only when it is off. Lyrics style sheet has no gradient border. Stats gains `ListeningInsights` (14-day chart, streaks, sessions, best week / month, favourite day, 12-week grid, on repeat) from listening history. Insights logic checked on sample data; changed Kotlin checked for syntax and call signatures only. NOT run: Gradle build, unit tests, device check.

- **v162: bug pass over the v152 to v161 changes**: queue song options follow the song if the queue moves; Play next / Add to queue hidden under shuffle and Remove hidden for the current song; manual retry and network return refill the silent retry budget; lyrics style border no longer re-records the panel each frame. Whole-source kotlinc diff against v151 without Android libraries showed no missing imports of its own; DSP suites pass. `SettingsSearchFocusTest` fails on four "Clear $label" rows in v151 too. NOT run: Gradle build, unit tests, device check.

- **v161: lyrics style sheet, search, lyrics cover**: Lyrics style is a full-width glass sheet with a turning gradient border, spring entrance / exit, sliding segmented controls and toggle tiles. Search: flat header, glass pill field with gradient edge, glass chips, top result on its blurred cover. Lyrics header row clip is 3 dp so the cover is no longer rounded on one side only. Changed Kotlin syntax-checked only. NOT run: Gradle build, device check.

- **v160: edge-to-edge playlist cover, glass queue**: playlist hero is full bleed like the artist one. Queue has a blurred-cover glass backdrop, numbered glass rows, an immediate drag handle (long-press still works), speed-ramped frame-timed auto scroll, a lock, scroll back to the current song on track change, and the full song options sheet (play next, move to end, artist radio, add to playlist, remove). Changed Kotlin syntax-checked only. NOT run: Gradle build, device check.

- **v159: limiter leaves a flat EQ alone**: true-peak detection now engages only for positive gain or a boosted EQ band, not merely because the equalizer is switched on. DSP host suites pass. NOT run: Gradle build, listening test.

- **v158: Crisp tone option**: Sound & EQ > Tone Boost (was Bass & Punch) gains Crisp, a +6 dB high shelf at 9 kHz, shaped to the treble gap measured against a second player on one song. The cause of that gap is still not identified. Default stays Off. NOT run: Gradle build, listening test.

- **v157: clean sound by default**: Bass & Punch defaults to Off, including installs that had the v155 default (new `sound_bass_punch_v2` key); it left part of its boost to the limiter, which flattened dynamics. Punch / Heavy boost less and add a high shelf. Changed Kotlin syntax-checked only. NOT run: Gradle build, listening test.

- **v156: settings rows, lyrics card corners**: grouped settings rows no longer get sliced by the group's curve; solid circle icons, up to 4 description lines, no cross on off switches; settings headers are flat (`LargeScreenHeader` now honours `glassPanel = false`); lyrics share card cover 3 dp. Changed Kotlin syntax-checked only. NOT run: Gradle build, device check.

- **v155: Spotify library read, Bass & Punch**: library reads now use a web-player token, the live client version and the web player's headers, with a fallback to the previous token; the failing step and HTTP status are shown in the message. New Sound & EQ > Bass & Punch (Off / Punch / Heavy, default Punch), applied after the EQ and counted by the headroom planner. Changed Kotlin syntax-checked only. NOT run: Gradle build, signed-in Spotify sync, listening test.

- **v154: mini player seekbar modes**: Appearance > Mini Player Seekbar: Off (default), Wavy ring, Half ring, Bottom line (tap or drag to seek). New `mini_seek_style` preference, `MiniSeekbar.kt`. The mini player cover now stays circular when docked beside Search. Changed Kotlin syntax-checked only. NOT run: Gradle build, device check.

- **v153: dock sizes, Outfit, solid M3 settings**: mini player 70 dp with 14 dp margins, navbar 64 dp with 26 dp margins, filled icons and a rimmed selected pill; Outfit is the only UI typeface (static weights, OFL in assets/licenses, old font files removed); header and detail buttons are flat translucent M3 fills; settings icon badges, groups and search are opaque; new profile card (change / remove photo, M3 name dialog); home hero card fades at the top; light player no longer washes out full-screen artwork. DSP host suites pass; changed Kotlin syntax-checked only. NOT run: Gradle build, device check.

- **v152: mini player, artwork corners, Spotify sync, retry fixes, true-peak limiter**: mini player has an edge-to-edge cover (circle by default, old installs included via the new `mini_player_squircle_v2` key), blurred cover and song colour fading to the end, filled play / next circles; artwork corners 3 dp; full screen no longer shows "Now playing". Spotify library and playlists are read with the web player's Pathfinder queries (`SpotifyLibraryQuery`), imports run one at a time, reuse earlier matches and never shrink a saved playlist after a partial read. Play / retry after an error resumes at the same position; the retry budget no longer refills on every ready state. Limiter reads true peaks while EQ or gain is active. DSP host suites pass (1534 checks); changed Kotlin syntax-checked only. NOT run: Gradle build, device playback, a signed-in Spotify sync.

- **Studio Clarity (off by default)**: a switch in Sound & EQ adds four gentle filters after the EQ (+1.5 dB low shelf 80 Hz, -2 dB 300 Hz, +1.5 dB 3.5 kHz, +2 dB high shelf 10 kHz; measured peak +2.00 dB). Off in Pure Direct / bit-perfect / Original quality; saved in backups. Own implementation. Native engine only. Filter response and bypass checked with javac; NOT run: Gradle build, device playback.

- **Clarity: EQ headroom and 16-bit dither**: EQ boost above 3 dB is now taken off the gain stage instead of being left to the limiter (the preamp still works as the loudness control; negative AutoEq / ReplayGain gain counts as headroom). A preset with a 6 dB peak therefore plays about 3 dB quieter than before. Processed 16-bit output is TPDF dithered; untouched samples stay bit-exact. Both diagnostic screens show the automatic headroom, and the pipeline sheet explains Android mixing on the phone speaker. Native host suites pass; new planner and pipeline tests pass on a standalone Kotlin compiler with JUnit stubs. NOT run: Gradle build, device playback.

- **v124 polish, all screens (static edits; NOT compiled or run)**: calmer springs app-wide (heart burst, tab bar and disc cover unchanged); status bar fade on every page except album/artist pages; wrapping headings and search hints held to one line.

- **v123 polish (static edits; NOT compiled or run)**: one shared scrolling-text style (delay, slow glide, edge fade, ellipsis when animations are off); Home greeting no longer overlaps the mood chips; fade under the status bar; gentler scroll reveal; less bounce on press and on the play/pause cover.

- **v122 (static edits; NOT compiled or run)**: Quote card rebuilt to the reference layout (cover, title with explicit badge, artist, like heart, more dots, large lyric, no panel).

- **v121 (static edits; NOT compiled or run)**: share card preview no longer animates its size or cross-fades; Quote card has a still fluid backdrop and a heart that is filled for liked songs; mini players have no progress line.

- **v120 UI fixes (static edits; NOT compiled or run)**: lyrics card video backdrop is now still (no cover push-in, no drifting colour pools); Now Playing cover centred again; Home hero artwork lifted inside the same card; light theme lyrics backgrounds now show through (thinner wash, AMOLED is black, readable highlight, header and break dots); share card option rows show a peek, edge fade and arrow when more choices exist; long song, artist and album lines scroll, other single lines end in an ellipsis.

- **Release signal chain (single final limiter, float between stages, shared headroom, +12 dB new-install preamp)**: the chain is now decoded PCM -> DSP FRONT (ReplayGain + preamp, EQ / AutoEq) -> effects (Spatial, Skull Crusher, Fluid) -> DJ filter (only while crossfading) -> DSP FINAL (the ONE limiter) -> visualizer -> output. Before, the native limiter sat in front of the effects and the DJ filter, so they could push the signal past full scale afterwards, and the effects processor carried a second limiter plus a tanh soft clip of its own. Now: (1) the native engine has roles (full / front / final; JNI ABI 5: `nativeCreate(role)`, `nativePrepare(..., outEncoding)`); FRONT has no limiter and no latency and writes 32-bit float, so a boost above full scale survives the effects instead of clipping in a 16-bit buffer; FINAL reads float, limits and writes the original encoding back (int16 / 24-bit <-> float is exact, so Pure Direct stays sample-exact). (2) The effects processor lost its limiter and soft clip. (3) FINAL is engaged whenever the signal may be touched (everything but Pure Direct / Original quality) and is bit-exact while nothing needs limiting; it keeps the v66 4 ms look-ahead, linked detection and adaptive release and the v68 time-aligned toggles. (4) `HeadroomPlanner`: gain stage + loudest EQ boost + enabled effects are summed; up to +12 dB of predicted boost nothing changes, any excess is taken off the gain stage (never added, max 24 dB) and published as one gain. (5) New installs default to a +12 dB preamp (`UserSettings.soundPreampDb`); a stored value is never changed. Host suites (ASan+UBSan, TSan, -O2, JNI glue) pass; Kotlin changes are NOT compiled or run here (no Gradle / Android SDK). See ENGINEERING_REPORT_V69_RELEASE_CHAIN.md.

- **Limiter transition alignment (no more comb filtering on toggles)**: the engine now runs at ONE fixed latency (the 4 ms look-ahead) in every state. Before, bypass was zero-latency while the processed path was 4 ms late, so the 5 ms toggle cross-fade mixed two copies of the audio 4 ms apart (a comb filter, first notch near 125 Hz). The bypass / dry path is now an exact byte delay line of the same length, so dry and wet are time-aligned and every fade, in every direction (EQ on/off, Original quality / Pure Direct on/off), returns the same audio bit for bit when the processing is transparent. Costs: bypass output is also 4 ms late (sample values unchanged), the first 4 ms of a stream and of each seek are silence, and the tail comes out via the existing EOS drain (now also in bypass). Stat 11 (latency) is constant; JNI ABI stays 4. The chain order is now gain (ReplayGain + preamp) -> EQ -> limiter. New tests catch the old behaviour (verified by re-introducing it: 3 tests fail) and `tools/loudness_compare.py` measures BS.1770 loudness / true peak of level-matched captures. Host suites (ASan+UBSan, TSan, -O2, JNI glue) pass; NOT run: Android NDK build, device playback, LastWave / SimpMusic comparison. See ENGINEERING_REPORT_V68_ALIGNMENT.md.

- **Restored streams: one cache key per stream, range-chunk settings kept (static edits; NOT compiled, tests NOT run)**: (1) When a stream's playback URL differs from its media URL (the player opens one, the warmer / downloader the other), only the media URL was mapped to the canonical `ytv:<videoId>:<itag>:<lmt>` cache key, so the player could miss the bytes the warmer had written, or write a second copy. `AudioCache.registerPlaybackAlias` now maps both URLs (and the playback URL's alias key) to the same key; it is called from `canonicalKeyForStream`, the resolver's `registerHeadersForSource`, the saved-index reload, `restoreLastSession` and the reuse path. It only applies to plain DIRECT / PROGRESSIVE http(s) streams: a manifest, the synthetic `pulse-dash://` URI or a `range=` slice is a different resource and is never mapped onto the audio key. (2) `SavedPlaybackSession` now stores `activeUseRangeChunks` and `activeRangeChunkSizeBytes` (defaults `false` / `0`, so sessions saved by older versions still load, as "not chunked"). They are kept on every commit of the active stream (fresh resolve, reuse, gapless / crossfade preload), written by `persistSession`, restored into the `PersistedStreamEntry` by `restoreLastSession`, and `ChunkedReads` is re-marked for both URLs at restore time. Tests (`PlaybackAndCacheAcceptanceTest`): differing playback / media URLs share one key and survive an index reload, no alias for manifests / range slices / identical URLs, session round trip plus an old-format session, restored session keeps chunk settings and shares the saved cache key.

- **Limiter redesigned (look-ahead, programme-dependent release, gain-reduction metering)**: the native `PeakLimiter` used to take the whole drop in one frame and recover with a fixed 120 ms time constant, so a bass-heavy boost (a peak every 10-20 ms) kept the gain pinned and ducked the entire track. It now delays the audio by 4 ms and ramps the gain down so it lands exactly on each peak (channel-linked detection, ceiling still 0.98 and guaranteed by construction), and recovers with a release that is 25 ms after isolated transients and eases to 100 ms only while the limiter has been busy most of the recent past (sustained bass, dense choruses). Gain reduction is measured in dB (now / held / since reset) and shown in Settings > Sound & EQ > diagnostics. The 4 ms of latency exists only while processing: bypass stays zero-latency and byte-exact, entering processing runs the chain hidden for one look-ahead so toggling never dips, and a new end-of-stream drain (`nativePendingBytes` / `nativeDrain`, ABI 4) plays the last 4 ms instead of dropping it. Host tests (`app/src/main/cpp/dsp/tests/run_tests.sh`) cover sustained bass, kick transients, loud choruses and recovery after peaks, each against a model of the old limiter. See `ENGINEERING_REPORT_V66_LIMITER.md`.

- **Cached song instant playback (cold start)**: the first network callback after launch used to count as a network switch, which rejected every stream URL saved by the previous run, so a cached song still waited for a full resolve. It is now the baseline (`isRealNetworkChange`); only a move between two known networks invalidates saved URLs. The UI hint and the real start now share one decision (`decideStreamReuse`), so the spinner matches what happens. Safety guards: only DIRECT / PROGRESSIVE http(s) URLs are reused from the network (fully cached audio plays regardless), range-chunk flags are saved with the URL and restored on reuse, and a saved URL that errors is not reused again for that song until a fresh resolve succeeds. Skipped decisions are logged with a reason in debug builds. Tests: `StreamReusePolicyTest`. Not compiled or run. No DSP code changed.

- **Seek bound to its track; three settings made automatic**: a pending seek now remembers the track it was made on and the progress ticker drops a position it read for the previous track, so a seek or tick from the old song can no longer move the new one. Removed from Settings and always on: Playback start buffering (now always starts as soon as audio is ready), Resume After Calls & Interruptions, Auto-Retry on Network Restore. Old stored values are ignored; the preference keys stay for backup compatibility. Not compiled or run on device. No DSP code changed.

- **Lyrics tap-to-seek lag**: tapping a line used to freeze the word sweep until the list finished gliding, because the frame loop awaited `animateScrollToItem` inline (the glide now runs in its own job and the loop keeps ticking). The clock also waited for the player's position round trip and treated the player's repeated echo of the requested target as a stall; `SyncClock.seekTo` now jumps to the tapped line at once, ignores that echo for up to 4 s and trusts the first real position sample. Two unit tests added in `LyricsEngineTest`. Not compiled or run on device yet. No playback, DSP or Media3 code changed.

- **Connection messages**: `PulseViewModel` now shows the existing snackbar when the device has no internet ("No internet connection. Turn on mobile data or Wi-Fi.", after a 2 s debounce so Wi-Fi/mobile handover does not trigger it) and when the connection is slow ("Slow connection. Songs may take longer to load."). Slow means the OS-reported downstream link estimate is under 1000 kbps, or playback stays on buffering for 8 s while online; at most one slow message per 60 s. No playback, DSP or Media3 code changed.

- **Crash capture (diagnostic only)**: new `CrashReporter` writes uncaught exceptions to `<external files>/crash/crash-<time>.txt` and, on API 30+, logs why earlier processes died (native crash, low memory kill, ANR) to `crash/exit-info.txt`. Installed from `MixtapeApplication.onCreate`. No playback, DSP or Media3 code changed.

- **InnerTubeX v0.13.2 -> v0.14.0 (dependency alignment)**: `gradle/libs.versions.toml` now pins InnerTubeX v0.14.0 and aligns the libraries it exposes as `api` dependencies with the versions it is built against: Ktor 3.6.0 -> 3.6.2, kotlinx.serialization 1.8.0 -> 1.13.0, kotlinx.coroutines 1.10.2 -> 1.11.0. Kotlin (2.4.21), AGP (9.5.2) and the Gradle wrapper (9.6.1) are unchanged. The only binary-incompatible InnerTubeX changes are `ContentHints.withStreamCapabilities` (new defaulted `allowWebmVideo` parameter) and the explicit-client `toSabrBootstrap` overload; the app's named-argument `withStreamCapabilities` calls compile unchanged. Added `CLAUDE.md` with project working rules.

- **Sound & EQ hardening (Original quality, 32-bit output, safe profile removal, routing diagnostics)**: Original quality is a temporary, non-destructive master bypass with its own status banner and switch on Sound & EQ; it never deletes or edits a saved profile (an older note claiming it deleted per-output overrides was wrong and has been removed). Screens now name the mode that is actually on (Original quality vs Pure Direct vs Bit-perfect) and say what Original quality bypasses, including the audio visualizer and software volume. 32-bit output is reported as four separate facts (requested, forced by Original quality, what the running player was started with, the audio track actually playing) and needs an app restart to change; it is captured once per service lifetime so both crossfade decks always agree. "Use shared settings" now asks first and archives the output's own profile (Undo / Restore previous settings) instead of deleting it; shared edits never touch device profiles. Diagnostics (Sound & EQ and About) show connected outputs, the active device, whether Android selected the route or Mixtape inferred it, manual-selection status and whether the active EQ profile is the output's own or the shared fallback. Tests now drive the real PulseViewModel. See `ENGINEERING_REPORT_V62_HARDENING.md`.

- **Sound & EQ section, per-output profiles, AutoEq strength, response graph, custom EQ, diagnostics**: new Settings > Sound & EQ holds every EQ setting (moved out of Audio & Playback). Separate EQ / AutoEq profiles for phone speaker, wired headphones, Bluetooth and USB DAC, switched automatically when the output changes (also with the app UI closed), with a manual output selector as fallback. AutoEq correction strength 0-100% (only filter gains are scaled; the preamp is re-derived so scaled boosts cannot clip). A frequency-response graph drawn from the exact filter list the engine receives, plus AutoEq's measured and target curves when available. Custom parametric EQ (peak / low shelf / high shelf, frequency, gain, Q; up to 16 bands) with import / export as ParametricEQ.txt, and "copy applied EQ". Audio diagnostics: output, stream format, DSP state, AutoEq profile, processing counters, underruns and error counters. Native engine: 48 bands, lock-free diagnostics counters, ABI v3. See `ENGINEERING_REPORT_V59_SOUND_EQ.md`.

- **AutoEq headphone correction**: search the latest AutoEq catalogue (downloaded from the project's GitHub, cached for a week) or paste / import a `ParametricEQ.txt`, and the native DSP core applies the profile (peaking + low/high shelf filters, profile preamp) on top of the EQ preset. Settings > Audio & Playback > Sound engine. The chosen profile is stored locally so it works offline; Pure Direct / bit-perfect bypass it, and "Original quality" turns it off. The native EQ gained low/high shelves, a per-band type and 32 bands (ABI v2). See `ENGINEERING_REPORT_V58_AUTOEQ.md`.

- **Native C++ DSP Core (foundation) replaces the Kotlin PCM layer**: removed `AuraPlay.kt` (`AuraPlayProcessor` / `AuraRenderersFactory`) and added `libmixtape_dsp` (`app/src/main/cpp/dsp`) with `com.example.player.dsp.NativeDspProcessor` / `NativeDspRenderersFactory`. Establishes PCM I/O for 16/24/32-bit and float, preallocated planar double processing buffers, and a real-time-safe audio path (no allocation, locks or JNI callbacks in `process()`; settings handed over through a lock-free, never-blocking mailbox shared by both crossfade decks). EQ, preamp / loudness normalisation and the peak limiter are ported 1:1 as the first stages; Pure Direct / bit-perfect stays byte-exact, and toggling the EQ now cross-fades (~5 ms) instead of stepping. If the native library cannot load, playback is untouched and the platform Equalizer fallback takes over. Host tests: `app/src/main/cpp/dsp/tests/run_tests.sh`. See `ENGINEERING_REPORT_V57_NATIVE_DSP.md`.

- **Playback & Cache Reliability Pass (6 fixes)**: (1) Next-track prefetch now commits `preloadedNextId` and the preload state only after the audio warm is verified; failed warms clear the "already prefetched" mark and retry with exponential back-off (8 s up to 60 s, reset on network change), and `goToIndex` reports buffering for manifest-only preloads. (2) `ModulePlaybackResolver.invalidate`/`invalidateAll` now cover in-flight resolves: every call only joins a flight of the current generation, joiners discard results invalidated while they waited, and stale completions are never cached. (3) Resume no longer estimates a byte offset from `position / duration`; a saved stream is reused only if its URL is still valid on the current network or the whole stream is verifiably cached (`AudioCache.isFullyCached`). (4) `StreamFailureClassifier` evicts cached audio only for `CORRUPT_CACHED_DATA`; 404/410/416, out-of-range reads and unsupported formats keep valid bytes. (5) `AudioCache.evict`/`clear` cancel writers and wait for them to finish unwinding, and hold the key claimed until removal; `cancelWarm` no longer frees the claim early. (6) Diagnostics now time the real cache lookup, count one outcome per read session (full hit / mixed / miss) with separate cache and network bytes, and count manifest-only prefetches separately from ready prefetches.

- **Lazy List Duplicate-Key Crash Hardening (`DiscoverScreen`, `DetailScreen`, `SearchScreen`, `LibraryScreen`)**: Indexed all `LazyColumn`, `LazyRow`, and `LazyVerticalGrid` keys across home shelves, mood filters/tracks, recent strips, search results/banners, artist/album related shelves, and library/download/playlist views so duplicate feed item IDs or titles from YouTube Music cannot trigger Compose `IllegalArgumentException: Key "..." was already used`.
- **Continue Listening & Per-Track Resume Integrity**: Added `continueListeningOrPlay` and guarded `PulseViewModel.playTrack` / `DiscoverScreen` so tapping Continue Listening on the active, paused, or restored track resumes cleanly without restarting, re-resolving streams, or wiping queue/history. Added bounded per-track resume persistence (`PlaybackSessionStore.SavedTrackPosition`) so recent songs only present as resumable when a meaningful position is stored.
- **AudioCache Strict Write Verification & Lock-Free Handoff**: Unified cache identity via `AudioCache.registerStreamIdentity` (`ytv:<videoId>:<itag>:<lmt>` across rotating signatures, hosts, and ephemeral `o-` ids while keeping `range=` isolated); separated normal playback `CacheDataSource` policy (`FLAG_IGNORE_CACHE_ON_ERROR`) from strict `CacheWriter` policy (`writerCachedFactory` without ignore-on-error + post-write `SimpleCache.getCachedBytes` verification); raised warm threshold to 512 KB audio / 1 MB progressive; added `activeWarmCalls` OkHttp `Call.cancel()` and `cancelWarm` to release `SimpleCache` span locks immediately on track skip/start; added `AudioCache.evict` mutex serialization and non-destructive error classification (`StreamFailureClassifier`) so transient network/403/429/decoder/renderer errors preserve valid cached audio.
- **Prefetch Readiness State Machine & Contention Removal**: Introduced `PrefetchReadiness` (`STREAM_RESOLVED`, `CACHE_WARMING`, `AUDIO_CACHE_READY`, `UNWARMED_MANIFEST`, `PLAYER_PREPARING`, `PLAYER_READY`, `FAILED`) on `PulsePlayerController.prefetchStatus`, awaited audio cache warming before reporting `AUDIO_CACHE_READY`, fixed gapless multi-item trimming (`CrossfadeDeckHost.trimToCurrentItem`), explicitly distinguished MPD/HLS manifests (`UNWARMED_MANIFEST`), and moved decorative prefetch (artwork, Canvas, SponsorBlock) behind active buffering checks and metered-network guards.
- **Single-Flight Concurrency, Cold-Start, Header Registry & Service Lifecycle**: Added generation-stamped single-flight coalescing in `ModulePlaybackResolver.resolvePlaybackStream` (so `forceRefresh` ignores stale flights and old completions never overwrite newer results), single-flight `Mutex` guards on `ModuleManager.initializeAll` and `InnerTubeMusicApi.ensureVisitorData`/`prewarm`, immediate signal-based `awaitController()` readiness, explicit `active` + `standby` protection inside bounded 96-entry LRU+TTL `StreamHeaderRegistry`, active/standby isolation + seek-rebuffering exclusion in `PlaybackDiagnosticsListener`, and `MusicPlaybackService.onTaskRemoved` honoring `PlaybackTuning.backgroundPlayback`.

## v55 - performance, dynamic colour & home feed upgrade

- **Authoritative Dynamic Album Colour Pipeline**: Unified `SongColorExtractor` and `rememberArtPalette` into a single
  off-main-thread 64x64 extraction pass with canonical artwork key deduplication (Google, Apple, YouTube resolution
  variants share one cache entry and one in-flight `CompletableDeferred`), bounded 128-entry LRU cache, and perceptual
  difference gating so near-identical colours do not trigger transitions.
- **Root Recomposition Isolation**: Introduced `LocalAlbumColorState` + `rememberActiveAlbumColorCoordinator`.
  `MainActivity` passes a settled `songAccent` to `PulseTubeTheme` once per track, while `PulseTubeApp`, `DiscoverScreen`,
  and `NowPlayingSheet` read animated colour states strictly inside `drawBehind` / `graphicsLayer` instead of
  rebuilding `MaterialTheme` on every animation frame.
- **Discover Screen Redesign**: Reorganized `DiscoverScreen` into a calmer, minimalist editorial hierarchy: clean greeting
  header with minimal actions, single mood filter rail, 1:1 Featured Continue Listening card, compact Recently Played strip,
  Quick Picks, Daily Mixes, Vibe tuner, and consistent browse shelves without per-item scroll animation overhead.
- **Playback Engine & Cache Optimizations**: Cached `AudioQualityProfile` to remove DataStore `.first()` overhead during
  track switches, deferred bulk `ArtworkRegistry` canonicalization for large queues, added direct in-process
  `seekToGaplessNext()` on `CrossfadeDeckHost`, prevented next-track prefetch/artwork fetches from competing with active
  track startup, added `SimpleCache.isCached` short-circuits in `AudioCache.warm`/`cacheWhole`, coalesced session saves,
  and unregistered `ConnectivityManager.NetworkCallback` instances on release/clear.
- **Artwork & Memory Cleanup**: Added an 8-entry LRU cache for precomputed `AppleMusicMesh` textures, request
  deduplication in `SquareArtworkBitmapLoader`, `remember`ed `sharpArtworkUrl` in `ArtworkImage`, replaced mutating
  `canonicalUrl` calls in `LazyColumn` items with read-only `rememberCanonicalArtUrl`, reused the shared Coil
  `ImageLoader` in `LyricsShareDialog`, and moved settings cache size/clear operations off the main thread.

## v46 - player fixes

- Artwork: the full-screen cover now tries the sharpest file first (YouTube frames go to maxresdefault, Google covers to the
  full requested size) and only then smaller ones; before, a low-resolution frame could be tried first and kept.
- Output icon next to the bitrate shows a speaker on the phone speaker and headphones for wired / Bluetooth / USB output, and
  follows connect / disconnect live.
- Lyrics page: pull down at the top of the lyrics (or drag the song header down) to return to the Now Playing card.
- Now Playing lyric line: lines longer than the strip scroll while they are sung.
- Music video: uses YouTube Music's own video counterpart of the song, a guarded search second, and no longer passes off an
  audio-only still cover as a video. The video box follows the video's real shape. Video stream URLs are cached for 30 minutes.
- Tests added for EQ presets, output classification, artwork chain and the video counterpart logic.

## v42 - security: Discord integration removed

- Removed Discord Rich Presence entirely (WebView login, token capture/paste, Gateway client). It authenticated as the user's own
  account with a user token, which is a credential-handling risk and not an official integration path.
- Existing installs delete any stored Discord token (`discord_rpc_prefs`) on next launch.
- New official-SDK scaffold (presence mapper, backend interface, player listener, settings row). The SDK itself is NOT
  bundled yet: the setting shows "Soon" and nothing reports Connected until a real backend is installed.

## v36 - nav bar slider: real refracting glass

- Ported the Liquid Glass Kit shader (rim bend profile, zoom 1.06, rainbow 0.22, edge highlight) to AGSL (`glassLens` in LensShader.kt).
- The nav bar slider now bends the tab icons / labels under it with the kit's 0.22 colour split (Android 13+; older versions keep the Haze glass body).

## v35 - playback & sharing upgrades

- Sleep timer now fades the music out over its last 20 seconds before pausing.
- Quiet "Retrying with another source..." / "Reconnecting..." note replaces the silent stall while playback recovers.
- Per-song sound: Track actions > "Sound for this song" remembers an EQ preset for that song (forces EQ on for it).
- Daily Mixes row on Discover (3 mixes from liked + recently played songs, stable per day, no account needed).
- Lyrics share cards: Classic / Midnight / Paper templates, Post (4:5) or Story (9:16) size, one-tap Instagram Story button.
- Settings > Library > "Cache liked songs": saves whole liked songs to the audio cache on unmetered networks for offline play.
- Haptics respect the "Tactile haptics" setting and now also fire on queue add and swipe-to-skip.
- Build fixes: NavTransitions VisibilityThreshold import, DiscoverScreen opt-in, standard CircularProgressIndicator, local.properties.

# Mixtape 1.3.0-beta

## Stream engine: InnerTubeX only
- **InnerTubeX (MetrolistGroup) is now the single stream engine.** NewPipe Extractor and the InnerTune player cascade are no
  longer registered as fallbacks (`ModuleManager.buildDefaultModules`). Their classes stay in `ExtraResolverModules.kt` and can
  be re-registered with `ModuleManager.registerModule(...)` if ever needed.
- Stalled / refused songs recover *inside* InnerTubeX: the client profile that served the bad URL is cooled down for 5 min and
  the next profile is used, with a player-config refresh (`InnerTubeMusicApi.reportPlaybackFailure`).

## Seek bar / crossfade
- Dragging the seek bar to the end no longer skips the song: seeks stop 1.5 s before the end so the last seconds always play.
- A user seek into the crossfade window no longer fires the overlap crossfade immediately; the song plays out and rolls into the
  next one gaplessly. Any other seek re-arms the crossfade (a cancelled one used to disable it for the rest of the song).
- InnerTubeX bumped v0.12.0 -> v0.13.2 (config-parser fixes, blank `gl`/`hl` no longer sent as empty strings -> HTTP 400).

## Storage
- Default audio cache 2 GB -> 1 GB (a limit you already chose is kept). Options: 0.5 / 1 / 2 / 5 / 10 GB.
- Leftover `.part` files of downloads killed with the app are deleted at start-up.
- "Clear Cache & Temporary Files" also empties the artwork / canvas / share folders.
- Settings > Library shows how much space the downloads use (they are not part of the cache).

## Cache / stall fixes
- **Resolved-URL cache vs network switch**: googlevideo URLs are bound to the IP that resolved them. Switching Wi-Fi / mobile / VPN
  left 20-minute-old cached URLs (and the preloaded next song) in place, which then 403'd or crawled. A real default-network change now
  clears them and re-resolves.
- **Header registry**: the 64-entry cleanup used to wipe the headers of the song that was playing. It now keeps the active stream's entry.
- **Prefetch no longer steals the active headers**: resolving the NEXT song registered its headers as "active"; fixed (`setAsActive = false`).
- **Bad cache entries are dropped**: when a song errors (non-network) or sits on "buffering" past the watchdog, that stream's disk-cache
  entry is evicted before the retry (`AudioCache.evict`). Before, a partial / mismatched entry was read first on every retry, so the retry
  failed the same way until "Clear cache" was pressed by hand.
- Debug builds log `StreamDiag` lines (bounded vs open-ended range speed on the freshly resolved URL):
  `adb logcat -s StreamDiag InnerTubeMusicApi`.

## Fluid Stereo 2.0 + Discord (latest)
- **Fluid Stereo modes** (Settings > Experimental): Material 3 dropdown. **3D Fluid** (new, default, no gyro) and
  **Tilt Motion** (the previous gyro panning).
- **3D Fluid**: the mix flows around your head on a smooth, organic path (two virtual speakers through a spherical-head
  binaural model: time difference, head shadow, level difference, "behind" darkening). Bass stays centred.
  Sweep range (Subtle / Medium / Strong), Flow speed slider, and a live orbit visualiser.
- **Discord Rich Presence**: real Settings > Integrations toggle (was "Soon"). Needs the Discord Social SDK .aar, see README.

## Playback / background
- **Gapless engine**: the next song is resolved and loaded *into ExoPlayer* before the current one ends, so the foreground
  service never goes idle between songs. This was the main reason playback stopped in the background (Android 12+ may
  refuse to re-promote a demoted service when the app is not on screen).
- No more `pause()` before a song is re-resolved; Next / Previous / errors keep the player "playing".
- Repeat-one now loops inside ExoPlayer (gapless, works with the screen off).
- Battery optimisation prompt (first run) + Settings > Playback > "Unrestricted Battery Use".
- Stuck-"buffering" watchdog: a song starved for 14 s while online is re-resolved with a *different extractor*
  (per-song failover in `ModuleManager`) and resumed where it stopped.
- Fixed: prefetching the next song overwrote the "active" stream headers of the song that was playing (403 / stall).
- Fixed: downloaded / local files (`file://`, `content://`) were routed through the HTTP stack and never played.
- Decoder fallback enabled (Opus / AAC hardware decoder failures fall back to another decoder).
- Notification / lock-screen artwork is centre-cropped to a square (new `SquareArtworkBitmapLoader`).
- Media-button receiver added.

## Queue
- "Play next" now really inserts into the playing queue (it only touched the saved backup before).
- Queue edits (add / remove / move / shuffle / repeat) keep the preloaded next song in sync.
- Swiped-away rows can no longer stay behind as empty slots.
- Shuffle / repeat-all / auto-clear-played handled in one place.

## Artwork
- One canonical cover per song (`ArtworkRegistry`) for mini player, queue, player and notification.
  The player no longer swaps in a looked-up "HD" cover that could be another release.
- Player cover is a true square under the top buttons instead of a zoomed full-screen crop.
- Swiping the cover sideways skips / goes back; a plain tap does nothing.

## Lyrics
- Hindi / Arabic / Thai ... lines render as one shaped text run (no per-letter nodes, no negative tracking).
- No more pulsing between lines: a sung line stays lit until the next starts (max 3 s).
- Held notes no longer swap layouts (that caused the jump / flicker).
- Romanization (ICU transliteration), translation (shown under each line) and animation style now work.

## Sound engine (AuraPlay-style)
- EQ presets, preamp, Pure Direct, skip silence, USB DAC routing, bit-perfect USB (Android 14+), 32-bit float output.

## Settings that were dead and now work
Background playback, skip silence, equalizer + preset, bit-perfect DAC, shuffle-unplayed-first, auto-clear played,
retry on network loss, cache limit + Clear cache, local audio files, lyrics animation / romanization / translation,
stream motion loops, Spotify Canvas (+ sp_dc link), iOS translucent material, floating dock, squircle mini player,
tactile haptics, dynamic wallpaper. Last.fm / Discord are marked "Soon" (they need sign-ins that are not built yet).

## Search
- Focus is released when a search finishes (the caret / teardrop handle no longer lingers).

## Spotify Canvas
- 15 s budget (was 6 s), faster hops, a single 403 no longer disables it for 30 min.

## FLAC / lossless files
- FLAC, WAV, ALAC, MP3, AAC, OGG and Opus files play from the phone (content / file URIs no longer go through the HTTP stack).
- "Include local audio files" also picks up FLAC / WAV / AIFF files that were never tagged as music.
- "Open with Mixtape": tap a .flac (or any audio file) in a file manager and it plays.
- The player's top bar shows the real format: `FLAC • 44.1 kHz • LOSSLESS`, `HI-RES LOSSLESS` above 48 kHz / 16-bit.
- Works with the sound engine: Pure Direct, bit-perfect USB, 32-bit float output.
- YouTube itself only carries Opus / AAC, so a YouTube stream can never be FLAC. Streaming FLAC now works through your own
  Subsonic-compatible server (Settings > Integrations > Lossless streaming): a song found there plays as the original file.

## Round 3
- Swiping Mixtape out of the recent apps list now stops playback and removes the notification.
- Player cover: full width and from the top, but ~1.5x the screen width tall (about 2/3 of the screen) instead of the whole
  screen, so it is no longer over-zoomed. Melts into the controls like the reference.
- Sharper covers: Google covers with no size parameter now get one; YouTube video frames use maxresdefault (1280x720)
  instead of 120x90 / 480x360, with automatic fallback to smaller files if a size does not exist.

## UI refresh
- **Dock**: scrolling down folds the tab pill into the round search button and the mini player glides down to sit beside
  it; scrolling up reverses it. Scroll direction is now accumulated (hysteresis), so the bar no longer flickers.
- **Search**: dark search field, recents as a list with a bin per row, "Explore" cover pills, wide mix cards, text tabs.
- **Home**: "continue listening" hero card, recently-played strip, soft quick-picks cards, pill mood chips.
- **Queue**: swipe-to-remove shows a bin and folds the row away; bin in the header clears Up Next; haptic on drag.
- Bin icons on every remove action (queue, playlists, downloads, search history).
- Player no longer shows the OPUS / AAC label; only a lossless format badge (FLAC...) appears.

## v62
- Removed "Live Lock-Screen Blur Artwork" and "Set Animated Home & Lock Wallpaper" from Appearance settings (and search). Lock-screen / notification artwork is now always the plain square cover.
- Player: the blurred mesh layer only fades in once the motion artwork is actually rendering, so the static cover is never replaced by a blurred smear while a video loads.
- Motion artwork: a fallback source's video is stored as "stale" when a higher-priority source only timed out, so the same song no longer pins a different loop than the preferred source would give.
- Settings home regrouped into sections (Services & Add-ons, Playback & UI, Insights, Labs & About) with icon-tile cards, staggered entrance and spring press feedback; all setting rows now use the spring press.

## v63
- Lyrics: fixed lyrics getting stuck after the app was in the background. A scroll effect restarted itself every clock tick after a position jump and kept the follow-scroll blocked; scrolling now has one owner, the clock resyncs on resume, and the list jumps to the right line.
- Lyrics: idle lines keep the same state instance between ticks (only the sung line is rebuilt), so state ticks run at ~60 Hz for a fluid syllable sweep at a fraction of the recomposition cost.
- Lyrics background (glass UI): real Apple-style AGSL fluid mesh from the cover. It freezes without a jump when paused, backgrounded or when "Moving background" is off.
- Lyrics: the palette button is now a quick-action button opening Lyrics quick settings (background, text size, sync +/-50 ms, animation style, bold, moving background, romanization, translation, link to all lyrics settings), applied live over a nearly clear scrim.
