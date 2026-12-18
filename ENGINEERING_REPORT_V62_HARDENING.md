# V62 - Sound & EQ integration hardening

Addresses the independent review of the Original-quality fix. The DSP engine, AutoEq implementation and EQ routing
architecture are unchanged.

## 1. Original quality is a non-destructive bypass (and says so)
- Implementation (unchanged in principle): a separate saved flag, `soundOriginalQuality`, folded into `SoundEngine.Config.direct`.
  The native engine then copies samples byte-exactly. No profile, preset, AutoEq, custom, preamp, crossfade or per-output field is
  edited or deleted when it is switched on or off. The earlier V59 note that it removed per-output overrides was wrong and is corrected.
- Sound & EQ now has a **Temporary bypass** section: a status banner while it is on, the switch itself, what it bypasses
  (EQ and profiles, AutoEq, loudness levelling, crossfade, sound effects, **software volume and the audio visualizer**), and how it
  differs from Pure Direct / Bit-perfect, which are audio modes the user saves.
- All bypass wording comes from one place, `audio/eq/BypassModes.java`, so AutoEqSettings, EqResponseGraph, SoundEqSettingsScreen,
  AudioDiagnosticsPanel and the About report cannot blame the wrong mode. Several modes at once are all named.

## 2. 32-bit output
- Finding: `buildExoPlayer()` read the live `PlaybackTuning.floatOutput`, and the standby deck is built lazily
  (`ensureStandbyDeck`), so toggling Original quality could leave two decks with different output modes.
- Decision: **require a restart**, do not rebuild live players (swapping the audio sink under a playing deck is not safe).
  `PlaybackTuning.activeFloatOutput` is captured once in `MusicPlaybackService.onCreate` and used by every `buildExoPlayer()`;
  `floatOutput` stays the choice wanted now.
- The UI shows four separate facts (`OutputFormatStatus.java`): requested in settings, forced by Original quality (setting unchanged),
  what the running player was started with, and the format of the audio track actually playing (observed through
  `AnalyticsListener.onAudioTrackInitialized`). "32-bit float output is active" is only ever shown when that last one really is float.
  A restart prompt appears when the player was started with a different choice than the one wanted now.

## 3. Shared fallback and safe removal
- Shared and per-output profiles were already independent in storage (shared = original fields, overrides = a separate string);
  this is now stated in the UI and pinned by tests (`EqModelTest`).
- "Use shared settings" asks first, then **archives** the profile (`eqDeviceArchive`) instead of deleting it. An Undo bar appears
  immediately and "Restore previous settings" stays available. Restoring never overwrites a profile the output has since got.
- Profile encoding is now canonical (OutputKind order), so equal sets always give equal stored strings.

## 4. Routing diagnostics
- `RouteDecision.java` decides the route and labels how it knows: *Selected by Android* (Android 13+ answered), *Inferred by Mixtape*
  (older Android, or Android's answer was empty/unusable; ranked USB > wired > Bluetooth > speaker), or *Assumed* (nothing reported).
- Sound & EQ diagnostics and the About report show: bypass modes, connected outputs, active output (+ device name), how it was chosen,
  automatic / manual selection (and when the pinned output differs from the active one), and whether the active EQ profile is the
  output's own or the shared fallback.
- Two outputs at once still follow Android's choice on Android 13+; on older versions the ranking above is only a best guess and is labelled so.

## 5. Tests
| Test | What it really exercises | Status |
|---|---|---|
| `BypassAndRouteTest` (Java) | wording, 32-bit status logic, route decision | **run here: 13 pass** |
| `AutoEq*Test` (Java) | parser, index, strength, effective EQ, CSV, codec | **run here: 28 pass** |
| Native suite | engine, shelves, stats, JNI glue | **run here: 520 pass** |
| `PulseViewModelSoundEqIntegrationTest` | the **real PulseViewModel**: enable / disable, saved config restored, shared + device profiles survive, normalisation + crossfade, hi-res matrix, repeated toggling, restart | written, **not run** |
| `OriginalQualityBypassTest` | real Playback UI toggle, DataStore persistence, `NativeDspControl.publish` (it does **not** test the ViewModel; the replica test that did was removed) | not run |
| `SoundEqScreenTest` | real Sound & EQ screen: status banner + switch | not run |
| `EqModelTest` | profile model, archive / restore, route type numbers vs Android constants | not run |
| `NoMisleadingBypassTextTest` | source scan: no hard-coded "Pure Direct / Bit-perfect" blame, docs claim nothing destructive | not run |

## 6. Not verified (be explicit)
No Kotlin compiler, Android SDK or Robolectric is available in the environment that produced this change, so **none of the Kotlin
(production or test) was compiled or executed**. Only the Java and native code ran. The ViewModel tests are real-ViewModel
tests by construction, but they have never been run: expect to fix test-harness details (looper idling, DataStore reuse) on first run.
Not covered by any test: the confirm dialog / undo bar interaction, ExoPlayer's real AudioTrack output, the foreground service.
