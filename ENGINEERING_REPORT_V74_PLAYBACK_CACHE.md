# v74 playback cache and buffering: report

Base: the uploaded project is v79 (the brief said v73). Much of the brief already existed there, so only real gaps were changed.

## Already present, verified by reading, left alone
- One persistent audio cache (`AudioCache`, SimpleCache) with a persisted stream index; no second cache added.
- Stream reuse decision (`decideStreamReuse`): fully cached plays without a URL; partial cache plus expired URL re-resolves; URL and network checks.
- `mediaStreamUrl` / `playbackUri` alias registration (`registerPlaybackAlias`) on both the reuse and the fresh-resolve path.
- Standby deck released on RUNNING_CRITICAL / background trim levels and low memory; the active and outgoing deck are never released; standby is blocked 60 s then rebuilt on demand.
- Bounded artwork caches: `SquareArtworkBitmapLoader` (8 MB byte-sized LRU, 800 px cap, trimmed on pressure) and the Coil memory cache (`maxSizePercent`).
- Playback state lives in the foreground `MediaSessionService`, independent of the Activity.

## Changed
| File | Change |
|---|---|
| `player/BufferProfile.kt` (new) | Pure profiles. Normal: 15 s min, 40 s max, **32 MB** cap (was unbounded). Low RAM: 12 s / 25 s, **16 MB** cap, time-priority now on (was a hard 8 MB size limit that could starve a hi-res stream below its 12 s minimum). Standby cap helper. |
| `player/MusicPlaybackService.kt` | `TunableLoadControl` uses the profiles; per-deck load control; idle standby stops loading at its cap (12 s low RAM / 20 s normal) and is lifted on commit to active; `releaseStandby`, `tryReuseLoaded` host methods; live diagnostics provider. |
| `player/CrossfadeEngine.kt` | `CrossfadeDeckHost` gains `releaseStandby` and `tryReuseLoaded` (default implementations, existing fakes compile unchanged). |
| `player/PulsePlayerController.kt` | Reuse path keeps an already-loaded item (seek only, no new media source / prepare); standby released when crossfade is turned off; on a real network switch a deck that is already starved is refreshed at its current position, a healthy deck is not restarted; stuck-buffering recovery no longer races a pending retry; reused/prepared counters; cached-bytes probe. |
| `player/PlaybackDiagnostics.kt` | New: `streamReused`, `streamPrepared`, `cacheErrors`, `bufferingStarts`, `networkRecoveries`, lifecycle events `buffering_start/end`, `stream_reused`, `stream_prepared`, `network_recovery`, `cache_error`; `live()` = buffered ms, active / standby / outgoing deck state, cached bytes of the active stream. |
| `player/AudioCache.kt` | Cache bypass caused by a real read/write error is counted separately from "unset length". |
| `player/SquareArtworkBitmapLoader.kt` | Source image read capped at 12 MB before downscaling. |
| Tests | `BufferProfileTest` (new), two cases added to `PlaybackDiagnosticsTest`. |

## Not done / limits
- ExoPlayer exposes no buffered-bytes figure; "buffered bytes" is the disk-cache bytes of the active stream.
- `warmFail` is the strict-writer write-failure count; playback-time read/write errors are `cacheErrors`.
- Network switching proactively refreshes only a starved deck by design; a READY deck plays out its buffer and recovers through the existing error path.
