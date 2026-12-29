# V92 bug scan fixes
- Pause during retry backoff no longer restarts audio (retry gated on playWhenReady; pause() cancels active retry).
- Atmos transitions now fall back to gapless preload (TransitionPolicy shared by eligibility and overlap guard).
- AtmosProvider shared fetch is independent of its first caller and cancelled only when the last waiter leaves.
- ChunkedRangeDataSource retries a cut connection once on the first open; offline (DNS) still fails fast.

# V92 features
- Retry status: Now Playing shows "Reconnecting, attempt N of M" (or "Waiting for connection") while an automatic retry runs.
- PulsePlayerController.userIntent(): single PLAYING / PAUSED / STOPPED answer used by the retry gate and stalled-stream recovery.
- Settings > Playback > "Prefetch on mobile data": Always / Smaller lookahead (default) / Wi-Fi only. Only affects metered networks;
  downloaded and on-device songs are never blocked. Included in backups.
