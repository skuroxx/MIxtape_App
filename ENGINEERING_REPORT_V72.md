# Mixtape v72 - seek bar reverted, nav slider liquid glass, lyrics upgrade (static edits; NOT built or run)

## Reverted
- Music seek bar (YtSeekBar): restored byte-for-byte from v69. NowPlayingSheet no longer passes `liquidGlass`.

## Nav bar slider
- LiquidGlassNavBar.kt: the sliding selection lens is now translucent liquid glass: tint 0.025, blur 14 -> 1.5 dp, stronger
  specular rim, light sheen + thin lit border (`SliderSheenBrush` / `SliderBorderBrush`, which already existed but were unused).

## Lyrics - what already existed (kept, not rewritten)
LyricsEngine (per-frame word state), SyncClock (pause/seek/rate), LyricsSyncQuality (WORD / LINE / NONE gating),
AnimatedWordLine (left-to-right swept fill per word/syllable, per-letter held notes), SyncedLyricsPane (spring scroll,
manual-scroll hold 3 s then glide back, tap line = seek, depth fade of past/future lines), Media3 position via `livePlayback`.
Parsers: LRC (enhanced), TTML, LyricsPlus.

## Lyrics - changes
- Pop is now the briefed shape: scaleX 1.035, scaleY 1.12 (small 2%-em lift), ~320 ms (100 ms rise, eased 220 ms settle, no bounce).
  Constants: POP_SCALE_X / POP_SCALE_Y / POP_LIFT_EM in AnimatedWordLine.kt; POP_SECONDS in LyricsEngine.kt. UNTUNED on device.
- Removed the glow I added in v71 on short words; sweep feather back to the original 0.20 / 0.15 em.
- Held words (>= 0.85 s) keep the per-letter stretch (eased swell, 0.6 s relax). Line linger 0.9 -> 0.6 s.
- Do-not-invent rule: lines without real word timings (inside an otherwise word-timed file) are flagged `wordsEstimated`
  by the normalizer and rendered line-level (whole line lights). Whole files without real word sync were already line-level.
- Tests: LyricsV72Test.kt (pop curve, estimated flag, real timings not flagged). Not executed.

## Not done
- Gradle build / tests / on-device sync checks: the sandbox has no Android SDK, Gradle or network.
