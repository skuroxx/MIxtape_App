# V61 - Lyrics: no clipping, Apple-Music scroll/blur behaviour, long-press share

## Changes
| Area | Change | File |
|---|---|---|
| Clipped lyrics | Top fade was 2 % (lines sliced in half); now ~64 dp soft fade, top content padding matched | `SyncedLyricsPane.kt` |
| Clipped glow | Sweep layer was too small, glow boxed; layer enlarged, glow drawn once on the base text | `AnimatedWordLine.kt` |
| Blur | Depth blur off while touching/scrolling (fast un-blur, slow re-blur); blur snapped to 0.5 dp steps | `SyncedLyricsPane.kt` |
| Sung lines | `LineRenderState.isPast`; sung lines stay white (alpha 1) and sharp | `LyricsEngine.kt`, `SyncedLyricsPane.kt` |
| Scroll | Frame loop no longer forgets it placed the list: no snap-back after a manual scroll | `SyncedLyricsPane.kt` |
| Share | Long-press a line -> in-lyrics selection (max 6) -> Cancel / Share; Share opens the existing share card | `SyncedLyricsPane.kt`, `NowPlayingSheet.kt` |

## Notes
- `paneLyrics()` is the single source of the pane's line layout. The share card receives those lines, so indices match even after normalisation (which drops blank lines and adds break lines).
- State reuse in `computeState` now also compares `isPast`; otherwise a line could keep a stale side at equal distance.

## Verification
- Engine compiled standalone with kotlinc 2.1.20 and the `isPast` checks pass (12/12), incl. side-flip reuse. Same cases are in `LyricsPastStateTest.kt` (not run through Gradle).
- Compose files: syntax / brace balance only. **Not built, not run on device** (no Android SDK).

## First on-device checks
Scroll by hand (sharp lines, smooth glide back after ~3 s); sung lines white; top edge fade; held-word glow; long-press -> haptic, controls tuck away, tap to add lines, Cancel/Back, Share opens card with the right lines; unsynced lyrics long-press.
