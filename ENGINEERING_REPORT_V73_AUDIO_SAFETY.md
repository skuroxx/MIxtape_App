# V73 - Audio safety pass

Scope as requested: (1) native DSP fallback safety, (2) double spatial processing, (3) USB DAC / bit-perfect investigation,
(5) output routing stale state, (6) audio format selection verification, (7) performance and regression testing.
The list jumped from 2 to 5; "USB DAC and bit-perfect investigation" was treated as one item.

## What was NOT done
- No Gradle build, no Kotlin compile, no Kotlin/Robolectric test run, no device run (no Android SDK or network here).
  Every Kotlin edit below is unbuilt. Two platform calls are from memory and must be confirmed by the compiler:
  `AudioManager.getPreferredMixerAttributes(AudioAttributes, AudioDeviceInfo)` and `AudioMixerAttributes.format`
  (both API 34). If either does not exist, `SoundEngine.applyBitPerfect` is the only place to adjust.
- No C++ was changed.

## 1. Native DSP fallback safety (findings, fixes)
- F1 Failed native call across an encoding change copied same-size samples byte for byte (32-bit int <-> float): loud
  noise. FIX: `audio/eq/PcmFallback.java` decodes to float and encodes to the stage's output encoding (all of 16/24/32/float).
  `NativeDspProcessor.queueInput` uses it; the old `convertFallback` is gone. Tested (see below).
- F2 No native library, or the FINAL stage could not be configured, left the effects (Spatial / Skull Crusher / Fluid)
  with NO limiter: they hard-clipped at the encoder (the V69 report's known regression). FIX: `SafetyLimiter.java`
  (sample-peak, instant attack, 80 ms release, ceiling 0.98) runs inside `ExperimentalAudioProcessor` only while the
  chain's FINAL stage is not running (`DspChainLink.finalActive`). It is never used when the native limiter runs.
- F3 FRONT active but FINAL failed: the headroom planner still allowed 12 dB of boost with nothing to catch it. FIX:
  `DspChainLink` tracks front/final per audio sink; while any sink is unprotected `NativeDspControl` republishes with a
  0 dB budget (`HeadroomPlanner.plan(..., budgetDb)`, default unchanged). `Published.limiterMissing` + a diagnostics row.
- F4 Platform fallback (Equalizer / LoudnessEnhancer) applied the full +12 dB default preamp with no limiter. FIX:
  `FallbackGain.capDb` caps positive gain at +6 dB there (`MAX_UNPROTECTED_GAIN_DB`). 6 dB is a conservative choice,
  not a measurement; I did not verify what the platform LoudnessEnhancer does internally.

## 2. Double spatial processing
- F5 The app paired its own 3D DSP with Android's system Spatializer (`SPATIALIZATION_BEHAVIOR_AUTO` when ready) and
  the settings text said "System Spatializer + 3D Binaural DSP". FIX: one engine only: the stream is always marked
  `NEVER` for Mixtape's player; `Supported.systemSpatializerBypassed` tells the UI; text updated in two places.
  Consequence: the system Spatializer (and its head tracking) is no longer used with Mixtape. An engine choice
  setting could be added if that matters.
- F6 NOT changed, needs a decision: 3D Spatial (widening + reflections) and 3D Fluid (binaural orbit) can both be on and
  then stack. The processor documents them as independent, so I left it.

## 3. USB DAC / bit-perfect investigation
- F7 Pure Direct / Bit-perfect / Original quality did not bypass the effects stage: Spatial / Skull Crusher / Fluid
  kept running, so those modes were not sample-exact. FIX: `ExperimentalAudioProcessor` treats `SoundEngine.config.direct`
  as "all effects off". Skip-silence (removes samples) is now off in those modes too.
- F8 The setting said bit-perfect while nothing told whether Android accepted it (Android < 14, no USB, DAC without the
  mixer, refused request, format mismatch). FIX: `BitPerfectStatus` (7 states) in `SoundEngine.bitPerfectStatus`, shown in
  Audio diagnostics. "Engaged" now requires Android to confirm the preferred mixer.
- F9 The first bit-perfect mixer entry was always requested. FIX: `BitPerfectMixer.pick` prefers the entry matching the
  playing stream's rate and encoding (re-picked when the stream format changes); a mismatch is reported as
  `ENGAGED_FORMAT_UNCONFIRMED`, not as success.
- Open (cannot be settled without a device): whether Android honours bit-perfect for an AudioTrack whose format differs
  from the mixer entry; what the DAC actually receives. Use `adb shell dumpsys audio` / `dumpsys media.audio_flinger` with a DAC.

## 5. Output routing stale state
- F10 The route was read only inside the device add/remove callback, where Android may still report the old route, and
  nothing re-read it. FIX: `OutputRouter.requestRefresh()` reads now, +350 ms, +1200 ms (also when playback starts).
- F11 A failed read silently kept an old route. FIX: `RouteInfo.stale`, shown in diagnostics.

## 6. Audio format selection verification
- F12 `AudioQualityProfile.AUTO` had no case in the scoring switch: all Opus tied on bitrate, so the 55 kbps stream could
  beat the 160 kbps one (reproduced on the v69 code: picked itag 249 instead of 251). The app resolves AUTO to a concrete
  profile first, so users were not hit; any direct caller would be. FIX: AUTO scores like HIGH.
- F13 `toLowerCase()` without a locale: under tr-TR / az-AZ the mime matching broke (reproduced on v69). FIX: `Locale.ROOT`.
- Not verified: that the decoder output matches the chosen candidate (needs a device).

## 7. Tests actually run here
- Native DSP (unchanged code): ASan+UBSan 1529 checks 0 failures; TSan 2 checks 0 failures; -O2 1529 checks 0 failures;
  JNI glue all passed.
- Pure Java (compiled with the JDK 21 compiler; JUnit and androidx.annotation replaced by tiny stand-ins, test files
  unchanged): 35 passed, 0 failed = new AudioSafetyTest (15) + AudioFormatSelectorVerificationTest (7) + existing
  BypassAndRouteTest (13). On the v69 selector the two new selector tests FAIL (AUTO, tr-TR), so they do catch the bugs.
- Written but NOT run (need Gradle): `ExperimentalAudioProcessorSafetyTest.kt`, an added case in `HeadroomPlannerTest.kt`.
- Performance, HOST x86 CPU, -O2, 1024-frame blocks (`dsp/tests/dsp_bench.cpp`), front + final stage:
  44.1k st 16-bit 10 EQ: 230x real time (0.44% of a core), p99.9 165 us, worst 244 us (buffer 23220 us);
  48k st 16-bit 10 EQ: 215x, worst 683 us; 96k 24-bit 10 EQ: 107x, worst 502 us (buffer 10667 us);
  192k float 16 EQ: 35x (2.8%), worst 725 us (buffer 5333 us); 48k 8ch 10 EQ: 56x, worst 909 us;
  Pure Direct: 2206x. Kotlin `SafetyLimiter` (JVM, host): ~4 ns/frame, ~0.02% of a core at 48 kHz.
  Phone CPUs are slower and these are not phone numbers; re-run the benchmark on the target device build.

## Behaviour changes to be aware of
Effects and skip-silence are off in Pure Direct / Bit-perfect / Original quality; the system Spatializer is no longer
combined with the 3D DSP; the fallback path caps positive gain at +6 dB; with no limiter running, boosts are held at 0 dB.
