# Mixtape v71 (cumulative with v70 glass pass) - static edits, NOT compiled or run

## Lyrics (Apple Music style swell, not word-by-word pop)
- LyricsEngine.kt: `popAt` is now a soft rise (0.3 s) + slow settle (0.6 s) over 0.9 s, so neighbouring words overlap into one wave.
  `zoomAt` (held words) eases in over the note length and relaxes in 0.6 s. Held-word (per-letter stretch) threshold 1.1 s -> 0.85 s.
  Live window of a word 0.5 s -> 0.9 s after its end; line linger 0.55 -> 0.9 s so the last word can finish settling.
- AnimatedWordLine.kt: softer scale (7.5% -> 6%), soft white glow on short words following the swell, wider sweep feather
  (syllable 0.20 -> 0.34 em, letter 0.15 -> 0.24 em).
- SyncedLyricsPane.kt: removed the overshoot bezier on line scale (bounce on each new line).

## Queue (Apple Music layout)
- NowPlayingSheet.kt: panel is a flat opaque cover-tinted surface: no Haze glass, no border (all variants). Title "Playing Next".
- QueueComponents.kt: now-playing row and song rows are flat (no cards/borders). Glass stays only on the Shuffle/Repeat/Similar/Clear pills.

## Daily Mix
- New DailyMixScreen.kt: cover, title, Play + Shuffle, full song list. Tap = play from that song, long-press or ⋮ = TrackActionsSheet (Play next, Add to queue, ...).
- DiscoverScreen.kt: tapping a mix card opens the page (slides in) instead of auto-playing.

## Gestures
- NowPlayingSheet.kt: player/queue settle spring critically damped (1.0 / 360), dismiss snap-back (1.0 / 380), dismiss slide 250 ms ease-out.
