# V59 - Sound & EQ section, output profiles, strength, graph, custom EQ, diagnostics

## What was added
| Feature | Where |
|---|---|
| New settings section **Sound & EQ** (all EQ settings moved here) | `ui/settings/SoundEqSettingsScreen.kt`, route `SettingsRoute.SoundEq`, entry in Settings, search index |
| Per-output profiles (speaker / wired / Bluetooth / USB DAC), auto-switch + manual fallback | `audio/eq/EqModel.kt`, `player/dsp/OutputRouter.kt`, `NativeDspControl` |
| AutoEq correction strength 0-100 % | `AutoEqProfile.withStrength`, slider in `AutoEqPanel` |
| Frequency-response graph (measured, target, corrected, applied filters) | `ui/settings/EqResponseGraph.kt`, `AutoEqCsv.java`, `AutoEqRepository.fetchMeasurement` |
| Parametric EQ editor, filter type / frequency / gain / Q, import / export | `ui/settings/CustomEqEditor.kt` |
| Audio diagnostics | `ui/settings/AudioDiagnosticsPanel.kt`, `player/dsp/DspDiagnostics.kt`, native `Engine::readStats` |

## Design decisions
- **Profiles.** One `EqProfile` = EQ on/off + preset + preamp + AutoEq (profile text, strength) + custom bands. The shared ("All outputs")
  profile stays in the original settings fields, so nothing else in the app had to change; per-output overrides are one encoded string
  (`KvCodec`). An output without an override follows the shared profile. A per-song preset still wins over the profile's preset.
- **Switching lives at process level.** `NativeDspControl` combines settings, the loudness gain and `OutputRouter.kind`, so a Bluetooth
  connect re-publishes the right profile even when the UI is closed. Output detection: Android 13+ asks which device media will use;
  older versions use USB > wired > Bluetooth > speaker among connected outputs.
- **Strength.** Only filter gains (dB) are interpolated between flat and the full profile; frequency, Q and type never change.
  The preamp is re-derived from the scaled curve: preamp = -(scaled peak + strength x the author's headroom), so strength 100 % reproduces
  the file's preamp exactly and 0 % changes nothing. Scaling the preamp by the strength would let partial boosts clip.
  Measured: the scaled response stays within 0.02 dB of exactly strength x full response (HD 600, 10 strengths, 200 frequencies).
- **Graph = what is applied.** `EqPipeline.effective()` builds the filter list (AutoEq at strength, then custom, then preset bands) and the
  total gain; the engine publisher and the graph both call it. The response uses the same biquad design and skip rules as the engine.
  "Measured" and "Target" come from AutoEq's `<name>.csv` (columns found by header name; confirmed in the live files). Corrected =
  measured + applied filters (preamp is a flat level offset, not drawn). Imported profiles have no measurement, so only the applied
  filters are drawn and the screen says so. A headroom warning appears when stacked boosts exceed 0 dB after the preamps.
- **Capacity.** Native engine now takes 48 bands (AutoEq 16 + custom 16 + preset 10).

## Verification (this environment)
- Native: 520 checks under ASan/UBSan, TSan run, optimised, JNI glue incl. the stats call (shelves vs analytic RBJ properties,
  random-parameter fuzz, allocation-free `process()`, byte-exact bypass, stats counters).
- Java (28 JUnit-4 tests, run here through a stand-in for `org.junit`): parser, index/search, strength properties, effective-EQ ordering and
  capacity, measurement CSV (both column orders), log resampling, settings codec, export text.
- Cross-check: native engine vs the graph model on a realistic mixed list (AutoEq at 40 % + 3 custom bands + Bass preset = 23 filters) at
  44.1 and 48 kHz: max difference 0.0000 dB over 20 frequencies.

## Not verified
Kotlin / Compose compilation and the Gradle / NDK build (no Kotlin compiler or Android SDK here); on-device audio; real output-routing
events (Bluetooth / USB / wired connect and disconnect); a live download of one profile's `ParametricEQ.txt` or `.csv` (catalogue and the
CSV format were verified live). First on-device checks: connect / disconnect each output type and watch "Active now" and the diagnostics;
set different EQs per output; drag strength while playing (no clicks); open the graph for a catalogue profile (measured + target appear);
add / edit / delete custom bands; copy / paste round-trip; underrun counter while skipping tracks.

## Known limits
- Auto-switch follows what Android reports as the media output. Two outputs at once (e.g. USB + Bluetooth) follow Android's choice.
- The platform-Equalizer fallback (used only if the native library is missing) knows the shared preset, not profiles, AutoEq or custom bands.
- "Original quality" is a temporary, non-destructive bypass: it never changes or deletes any saved profile, preset, AutoEq or
  custom setting (an earlier version of this report said otherwise; that was wrong and is superseded by `ENGINEERING_REPORT_V62_HARDENING.md`).
- Diagnostics counters for the DSP are per process; with two crossfading decks the last-written deck's counters show.
