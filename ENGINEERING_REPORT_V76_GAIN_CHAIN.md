# Mixtape gain-chain fix: engineering report (interim)

Status key: DONE = implemented and covered by tests that were executed; CODE = implemented, not compiled or run here
(no Android SDK or Gradle in this environment); OPEN = not done.

## Root causes
1. Fallback ReplayGain double attenuation. `NormalizationPolicy.baseVolume()` attenuated the player and `SoundEngine.applyEffects()`
   also fed the signed ReplayGain (and a negative preamp) to the LoudnessEnhancer. +12 dB preamp with -10 dB ReplayGain played
   at about -8 dB instead of +2 dB.
2. Stale shared preamp. Native publish used the active device profile; `PulsePlayerController` / `SoundEngine` read `config.preampDb`.
   `OutputRouter` was only started when the native library loaded.
3. Skull Crusher: `applyEffects()` returned early (dropping LoudnessEnhancer + fallback EQ), no observation of
   `ExperimentalAudioEngine.config`, two independent BassBoost owners on one session.
4. Crossfade: effects bound to one deck; standby deck unconfigured when it became audible; outgoing deck effects released at swap.
5. `PcmGain.fromVolumeIndex` used (index/max)^2: -12.04 dB at 50%, -24.08 dB at 25%.
6. USB: `playerVolume` reached the PCM only through the 150 ms poll.
7. Direct USB writes in front of the whole DSP sink: FRONT, FINAL, Experimental effects and platform effects are all bypassed.
   A stale FRONT counter could leave ReplayGain with no owner.

## Fixes
| Area | Change | Status |
|---|---|---|
| Fallback gain | `FallbackGainPlan`: signed net of preamp + ReplayGain, +6 dB cap, one carrier (player if net < 0, enhancer if net > 0) | DONE (tested) |
| Ownership | `GainOwnership` rebuilt on the plan; `usbDirectStreaming` input ignores stale FRONT, holds positive gain | DONE (tested) |
| Active preamp | `EffectiveOutput` + `SoundEngine.resolveActive/effectivePreampDb/effectivePreampChanges`; controller and `NativeDspControl.publish` use it; controller re-ramps volume on route/profile change | pure part DONE, wiring CODE |
| Platform effects | `PlatformEffectRegistry` (one EQ/BassBoost/LE per session, updated in place), `BassBoostArbiter`, `SessionLedger`, `PlatformEffectsPlan`; Skull Crusher only requests bass | pure part DONE, Android part CODE |
| Decks | both decks attach at creation (`attachDeck`), detach only on deck release; outgoing deck keeps effects through its fade | CODE |
| PcmGain | linear-amplitude mapping, documented; `effective()` clamps (NaN = silence); per-buffer ramp | DONE (tested) |
| USB sink | gain derived from current volatile inputs each buffer; only system volume polled; ramp; primed at stream start; `UsbDirectConfig.softwareGain` | CODE |
| Diagnostics | debug-only publish log line in `NativeDspControl.publish` | CODE, partial |

## Signal chain (who applies what, once)
| Stage | Owner | Linear / dB | Affects | Routes |
|---|---|---|---|---|
| Master volume | PulsePlayerController | x m | player output | all except direct modes (forced 1) |
| Sleep fade | PulsePlayerController | x s | player output | same |
| ReplayGain + preamp, FRONT active | native FRONT | +/- up to 10 dB + preamp | PCM | system-mixer routes |
| ReplayGain + preamp, FRONT inactive | `FallbackGainPlan`: player volume if net < 0, LoudnessEnhancer if net > 0 | 10^(net/20), net capped +6 | player / platform effect | system-mixer routes |
| ReplayGain + preamp, Direct USB | player volume only; positive gain held at 0 dB | <= 1 | PCM (sink) | Direct USB |
| AutoEq / custom EQ preamp, headroom trim | native FRONT / HeadroomPlanner | dB | PCM | FRONT only |
| Limiter | native FINAL | n/a | PCM | system-mixer routes |
| Crossfade curve, duck | CrossfadeEngine | x c, x d on top of player volume | player output | not in direct modes |
| System media volume | Android mixer (system routes) or `PcmGain.effective` (Direct USB, not when fixed volume) | index/max | PCM | one of the two, never both |
| Platform effects | `PlatformEffectRegistry` | EQ, BassBoost, LE | session | fallback chain only |
| Glass volume | not audited (`inAppGlassVolume` not traced in this pass) | | | OPEN |

Output modes: Pure Direct / Bit-Perfect / Original Quality set `config.direct`: no FRONT, no platform effects, player volume 1, no
skip-silence. Direct USB output is a separate opt-in that bypasses the whole DSP sink; a software gain below 1 (system volume or
attenuation) means the stream is not bit-exact whatever mode is selected.

## Test results
Executed here through a JUnit shim (kotlinc 2.1.21 + javac 21, pure classes only): 57 tests, 0 failures
(GainOwnershipTest, NormalizationPolicyTest model tests, FallbackGainPlanTest, EffectiveOutputTest, PlatformEffectsPlanTest, PcmGainTest).
Not run: tests touching `SoundEngine`/Robolectric, `testDebugUnitTest`, native DSP tests (C++ untouched), debug build, minified release build.

Gain measurements (computed, not measured): +12/-10 dB: before about -8 dB net, after +2 dB. +6/-6: before -6 dB net (player -6 plus
enhancer 0 dB), after 0 dB. USB curve: 50% before -12.04 dB, after -6.02 dB; 25% before -24.08 dB, after -12.04 dB.

## Open items and risks
- Android-facing files were edited without a compiler: expect to fix compile errors in SoundEngine, service, controller, sink, NativeDsp.
- Missing tests: SoundEngine/Robolectric transitions, crossfade gain continuity, USB sink with a fake stream, fixed-volume in the sink,
  rapid skip during crossfade, route changes while playing.
- Missing diagnostics: PCM peak/RMS before/after DSP, FINAL gain reduction, USB effective gain log.
- USB curve is a tuning decision: Android's own music curve is steeper, so this path may be louder than Android's USB route at the same
  slider position. Needs an A/B on a real DAC.
- The fallback cap (+6 dB) applies to the combined net now, so a +12 dB preamp with 0 ReplayGain is still capped at +6 as before.
- Physical-device verification (Phase 7): not performed. No output route has been measured.

## Additional bug fixes from a general scan (pattern-based, not a full audit of the 300 source files)
- `PlatformEffectRegistry`: when Skull Crusher turned off, the shared BassBoost kept Skull Crusher's strength until another reconcile
  ran. Withdrawal now retunes the single BassBoost to the next owner's level (or releases it).
- `TrackDownloads.claim()`: a plain read-then-write on the progress map could overwrite a concurrent progress update or removal and leave a
  finished track stuck as "downloading". It is now one atomic `update`.
- `YtSyncQueue`, `OutputRouter`, `PulsePlayerController` (prefetch status): five `x.value = x.value.copy(...)` sites made atomic with `update`.
- `PcmWindowDecoder`, `AudioEnvelopeReader`: `MediaCodec.getOutputBuffer(index)!!` could throw on a null buffer (flush race) and kill the
  analysis; the buffer is now released and skipped.
- Reviewed and left alone: the `artists!!` uses in `SpotifyCanvasProvider` (guarded by the length check), `Thread.sleep` calls (all on
  worker threads or the watchdog), `runBlocking` uses.
Not compiled or run here.

## Native DSP test results (executed)
`app/src/main/cpp/dsp/tests/run_tests.sh` built with g++ and run here: ASan+UBSan, TSan (mailbox/engine concurrency), optimised build,
and the JNI-glue test. 1529 checks, 0 failures; JNI glue: all checks passed. The C++ was not modified.

## Playback / DSP review findings (read-through of CrossfadeEngine, native stages/engine/params/pcm_convert, NativeDsp processors, HeadroomPlanner, queue editing)
No functional defect found in the native limiter, EQ, gain ramp or PCM conversion; parameters are sanitized before reaching the audio
thread and the stages flush NaN/denormal state. Known limitations, not fixed:
- `SoundEngine.frontPcmActive` is "any deck has FRONT configured" (a counter). Gain ownership is therefore global, not per deck. If one
  deck's FRONT is active and the other deck's stream is not processed by FRONT (native stage failed or unsupported encoding), that deck
  gets the other deck's ownership. Per-deck ownership (Phase 4 item 5) needs the controller's crossfade base factors to take a per-deck
  flag from each deck's processor.
- Crossfade `outgoingBaseFactor` / `incomingBaseFactor` are captured when the fade begins. A route change or preamp edit during a fade
  (up to 12 s) only reaches the incoming deck through `updateMasterAndTrackFactors`; the outgoing deck keeps its old factor until the fade ends.

## Follow-up fixes (post-audit)
- `UsbAudioDevice`: `@SuppressLint("StaticFieldLeak")` on the singleton field. getInstance() already passes `applicationContext`, so the
  warning was a false positive; the reason is documented at the field.
- `AudioCache.onCacheLimitChanged`: replaced "one new thread per call" with a coalesced single worker (dirty flag + running flag, re-reads
  the current limit until nothing changed, re-arms if a change lands while stopping). Checked in isolation: 200 randomized rounds, 8
  racing threads, no lost update, no overlapping trims, far fewer trims than calls. Not compiled against Media3 here.
- `app/build.gradle.kts`: `lint { baseline = file("lint-baseline.xml"); abortOnError = true }`. ONE-TIME STEP REQUIRED: run
  `./gradlew :app:updateLintBaseline` and commit `app/lint-baseline.xml`; until it exists, lint will report all existing
  UnsafeOptInUsageError findings.
- Sentry: `uploadSentryProguardMappings*` tasks now run only when SENTRY_AUTH_TOKEN is set, so local builds (including paths with
  spaces) no longer need `-x`. CI with the token is unchanged.

## Per-deck gain ownership and crossfade follow-up
Fixed in code (Android-facing parts NOT compiled here; the pure parts are tested):
- Item 1, per-deck FRONT ownership. New `NativeStageTracker` (pure, tested) counts native stages PER DECK. `SoundEngine.frontPcmActive` now
  follows the ACTIVE deck, `SoundEngine.frontActiveFor(deckId)` answers for a specific deck, and `setActiveDeck()` is called by the service
  when the active deck is created and when a crossfade commits. `NativeDspProcessor` / `NativeDspRenderersFactory` take a `deckId`; the
  service assigns ids (first deck 0, so single-deck behaviour and the existing tests are unchanged). A healthy standby deck can no longer
  mask a failed active one. Per-deck platform effects: each session's plan uses that deck's own FRONT state.
- Item 2, outgoing factor during a fade. `CrossfadeEngine.updateOutgoingFactor()` is called from `applyVolume()` for the whole fade, and
  on any stage change, so route/preamp/ownership changes reach the outgoing deck. The outgoing deck's platform-effect gain is pinned to
  ITS track's ReplayGain (`SoundEngine.pinDeckNormalization`) and cleared when the fade ends or is cancelled.
- Item 8, glass volume: traced. `settings.inAppGlassVolume` is the app's master volume (`PulseViewModel` -> `applyTuning(masterVolume)`),
  forced to 1 in direct modes, applied once as the master stage in `GainOwnership`; the USB sink multiplies the resulting player volume by
  the system volume, which is a different control. No double application found.
- Item 9, diagnostics (debug builds only, numbers only): per-deck stage line with limiter gain reduction and USB software gain every ~32
  buffers. Still missing: PCM peak/RMS before and after DSP (needs a native change).
- Item 10, tests added: `NativeStageTrackerTest` (8 tests, executed), `CrossfadeEngineTest.outgoingFactorFollowsAMidFadeChangeAndStaysWithinBounds`
  (NOT executed here). Still missing: USB sink with a fake stream, fixed-volume mode in the sink, rapid skip during a fade, route change
  while playing.
Executed: 60 pure-logic tests, 0 failures.

NEW finding (partly mitigated): `jni_bridge.cpp` uses ONE `sharedMailbox()` for every engine, so both decks' FRONT stages read the same
gain. After a crossfade commits, the outgoing deck's FRONT applies the NEW track's ReplayGain for the rest of the fade.
`GainOwnership.outgoingFrontCompensationLinear` attenuates the outgoing deck when the shared gain is higher than its own; when it is lower
nothing can add the gain back without a boost. A full fix needs a per-deck mailbox in the native layer (not done, needs measured evidence
and device testing).

Not code bugs (decisions/measurements): item 3 (USB curve needs a DAC A/B), item 4 (Direct USB bypass is the feature), items 5 and 6
(intended behaviour changes), item 7 (the +6 dB cap protects the path that has no limiter).
