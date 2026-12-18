# Mixtape v80 - glass performance pass (static edits; NOT compiled, run or measured)

Environment limits: no Android SDK, no device, no Gradle build. Nothing below was built, benchmarked or profiled.
The only checks run were a Kotlin 2.5.0 syntax-class comparison (baseline vs edited, no Android libraries on the
classpath, so it cannot catch type errors) and a regex audit of lazy-list calls.

Rule followed: no change to blur radius, blur use, RenderEffect, shadows, tint, colours or any glass appearance.

## Changes (one concern per commit, all UNMEASURED)
| Commit | File and lines | What it fixes | Expected effect |
|---|---|---|---|
| 7f003c0 | ui/components/MxGlass.kt 82-98 (+ import 21) | `glassEdge` rebuilt the outline and gradient Brush on every draw. Now cached by size, and the brush is rebuilt only when the song accent colour changes. Same pixels. | Fewer allocations in the draw phase on every glass surface and row. |
| bb9e5e7 | ui/components/Motion.kt 55-83, 100-102, 124-126 | `pressScale` / `lightPressScale` read pressed state in composition, recomposing the host (the whole row) twice per tap. Scale is now an Animatable driven from the interaction stream, read only inside graphicsLayer. Same specs and scale values. | No recomposition on press or release. |
| 7774688 | ui/screens/NowPlayingSheet.kt 666-668 | Swipe-dismiss commit used a fixed 250 ms tween, ignoring flick speed. Now a critically damped spring seeded with release velocity. | Motion continues the finger's speed. Slight timing change by design. |
| 64414b5 | DiscoverScreen 620, 661; DetailScreen 392, 479, 754, 850, 908; StatsScreen 387, 489; SettingsScreen 239; CreatePlaylistScreen 164; SpotifyLoginActivity 702; LyricsLineSelectSheet 125 | 13 items/itemsIndexed calls had no contentType. | Better item reuse in lists. |
| fe7a57b | ui/components/MusicComponents.kt 141-149 | ArtworkImage resolved the same placeholder drawable three times per recomposition. | Fewer lookups per thumbnail. |
| ea61709 | app/build.gradle.kts (end), app/src/minified/AndroidManifest.xml | `profileable` overlay for the existing `minified` build type only; opt-in compose compiler reports. | Enables Perfetto and Macrobenchmark on a release-like build. No effect on `release`. |

## Not changed, on purpose (glass look)
Shadows on dock, mini player and disc cover; per-line blur in SyncedLyricsPane; full-screen blurs; blur radii; tint.

## Not changed (needs a compiler or a decision)
- `glassCard` / `glassControl` / `pressScale` still use `composed {}`. Converting to Modifier.Node removes per-row
  overhead but cannot be done safely without compiling, and any change to clipping risks edge anti-aliasing differences.
- Skip / play-pause debounce: dropping taps changes behaviour (and would affect the "skip 5 times" scenario). Needs a decision.
- Capability logic is repeated at about 8 sites. Consolidating into one GlassQuality helper changes nothing visible
  but touches many files. `DevicePerformanceTier.isLegacyGpu()` likely always returns false (GL query without a GL
  context, NOT verified); fixing it would turn blur off on some devices, a visible change.
- Reduced motion: only PlayerArtwork reads ANIMATOR_DURATION_SCALE. Whether Compose applies it elsewhere is unverified.
- Press feedback may be delayed about 100 ms inside scrolling lists by foundation's clickable (recalled, unverified).

## How to measure (UNMEASURED until run)
1. Build the release-like variant: `./gradlew :app:assembleMinified` (add `-PcomposeReports` for compiler reports in
   app/build/compose_compiler; look for non-skippable restartable composables in the glass and list item code).
2. Benchmark sources: `benchmark/` (template, NOT in settings.gradle.kts, plugin and library versions are placeholders;
   selectors marked TODO). Metric: FrameTimingMetric gives frameDurationCpuMs and frameOverrunMs percentiles. Janky-frame
   percentage is not one of its outputs: derive it from the Perfetto trace (actual_frame_timeline_slice, jank_type).
3. Run on the slowest device, record before (checkout 0d422e6) and after (HEAD) on the same device and build type.
4. Trace the worst scenario with Perfetto (e.g. `record_android_trace -t 15s -b 64mb gfx view sched freq binder_driver
   am wm dalvik input res`), and confirm the offenders before further work: GPU time from Haze and the lyrics blur,
   main-thread composition during scroll, image decode, first-use shader compilation.
5. Baseline profile: the present one is hand-written. Regenerate from a real run once the benchmark module builds.
