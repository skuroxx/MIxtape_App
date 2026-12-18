# V58 - AutoEq headphone correction

## What it does
Pick your headphones (searched in AutoEq's live catalogue) or import a `ParametricEQ.txt`; the native DSP core applies the
profile before the EQ preset: `Preamp` + `LSC` (low shelf) / `PK` (peaking) / `HSC` (high shelf) filters.

## Where the pieces are
| Layer | Files |
|---|---|
| Native engine | `cpp/dsp/stages.cpp` (RBJ shelves + peaking), `params.h` (`BandType`, `Band.type`), 32 bands, ABI v2 |
| Pure Java logic (tested) | `audio/autoeq/AutoEqParser|AutoEqProfile|AutoEqFilter|AutoEqIndex.java` |
| Network + cache | `audio/autoeq/AutoEqRepository.kt` |
| Wiring | `UserSettings` / `PreferencesRepository` (3 fields), `SoundEngine.Config.autoEq`, `PulseViewModel.soundConfigFor`, `player/dsp/NativeDsp.kt` (`publish`) |
| UI | `ui/settings/AutoEqSettings.kt` (`AutoEqPanel`), one item in Audio & Playback > Sound engine; search-index entry |

## Source of data ("latest")
- Catalogue: `https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/INDEX.md` (parsed from the live file; format
  verified: `- [Name](./source/rig-and-type/folder) by source [on rig]`, including paths containing parentheses, `&`, `'`, `%C3%BC`).
- Profile: `.../results/<source>/<rig-and-type>/<folder>/<folder> ParametricEQ.txt` (layout confirmed from the repository structure and an
  independent implementation; a single profile file was not fetched live in this environment, see "Not verified").
- Safety: URLs must stay under `results/` (also after redirects, host-checked), paths are validated (3 segments, no dot segments even when
  percent-encoded), responses are size-capped (index 8 MB, profile 64 KB), the catalogue is cached for 7 days with stale fallback.

## Behaviour
- Order: AutoEq filters, then the preset's 10 ISO bands; gain = user preamp + loudness normalisation + profile preamp. The limiter still
  protects against stacked boosts.
- Pure Direct / bit-perfect bypass everything (byte-exact, as before). "Original quality" also turns AutoEq off.
- A pasted profile without a `Preamp` line gets one derived from the curve's largest boost (0.1 dB steps).
- Parser accepts CRLF/BOM/case/comma decimals, `Filter:` without number, `BW Oct` / `BW Hz`, `PK/PEQ/MODAL`, `LSC/LS/LSQ`, `HSC/HS/HSQ`;
  skips `OFF` filters; reports (never silently applies) unsupported types, out-of-range Fc, clamped gain/Q, >16 filters, GraphicEQ files.
- If the native library is unavailable the toggle is disabled with an explanation (the platform Equalizer fallback only knows the preset).

## Verification (this environment)
- Native: 516 checks (ASan/UBSan, TSan, optimised) + JNI glue; shelves checked against analytic RBJ properties; 3000-iteration random-parameter fuzz.
- Java: 14 JUnit-4 tests against real AutoEq profiles and verbatim index lines (run here through a local stand-in for `org.junit`; they run
  under Gradle with the project's JUnit 4.13.2). 20k-entry index parses in ~190 ms, searches in ~10 ms.
- Cross-check: native engine vs Java model on the real 10-filter HD 600 profile at 20 frequencies: max difference 0.0000 dB.

## Not verified
Kotlin / Compose compilation (no Kotlin compiler or Android SDK here), the Gradle/NDK build, on-device audio, and a live download of an
individual `ParametricEQ.txt` (only the catalogue was fetched live). First on-device checks: search + apply a headphone, toggle on/off while
playing (should cross-fade, no clicks), kill the network after applying (should keep working), Pure Direct on (should bypass).

## Not included (possible next steps)
Auto-switching by output device (speaker vs headphones), a correction-strength slider, a response-curve graph, GraphicEQ / FIR profiles.
