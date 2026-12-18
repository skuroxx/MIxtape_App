# V66 - Limiter redesign

Replaces the zero-latency, fixed-release peak limiter in the native DSP core (`app/src/main/cpp/dsp/stages.*`).
The EQ, gain stage, parameter mailbox and bypass behaviour are unchanged.

## What was wrong
- The gain dropped to `ceiling / peak` in a single frame. On an abrupt onset that is a step in the gain, i.e. distortion
  on the very transient the limiter is meant to protect.
- Recovery was a fixed 120 ms exponential. Boosted bass puts a peak in every 10-20 ms, so the gain never got back up
  between peaks and every frequency band stayed ducked with it. After a single kick the bed took 200-320 ms to come back.
- No gain-reduction measurement existed, so none of this could be seen.

## The new limiter
- **Detection**: one linked peak per frame (max |x| across channels). Unchanged in behaviour: a loud left channel pulls
  the right one down by the same gain, so the image does not move.
- **Look-ahead**: audio is delayed 4 ms (`kLookaheadSeconds`; 192 frames at 48 kHz, 3072 at the 768 kHz maximum). The
  needed gain is the sliding minimum of the per-frame requirement over the last L+1 frames, smoothed by a moving average
  of the same length. Every sample covered by that average has a requirement at least as strict as the result, so
  `|out| <= 0.98` holds by construction, not by clamping. A final sample clamp remains as a seat belt and is counted
  (`safetyClamps()`); the tests require it to stay at 0.
- **Slope bound**: the gain changes by at most `(1 - need) / (L + 1)` per frame on the way down (test-enforced).
- **Release**: an exponential on top of the look-ahead gain, which can only hold the gain lower, never raise it. Its time
  constant is interpolated between 25 ms and 100 ms by a "busy" measure: a one-pole average of "gain reduction was
  needed" that rises slowly (150 ms) and falls slower (300 ms). An isolated kick barely moves it, so the track returns to
  full level quickly; a chorus or sustained bass line saturates it, so the gain holds still instead of being modulated at
  the bass frequency. Never slower than the 120 ms it replaces.
- **Exact pass-through**: when the look-ahead window is clean and the gain is within 1e-6 of unity it snaps to exactly 1,
  so quiet passages are bit-untouched again a few hundred ms after a peak.
- **Metering** (`PeakLimiter::Meter`): gain reduction in dB, measured on the gain actually applied: now, deepest in the
  last block, deepest since reset, a 1-2 s hold, and engaged-frame counts. Published as stats 9/10 (thousandths of a dB)
  and shown in the Sound & EQ diagnostics.

## Latency, and why it is confined to the processed path
A look-ahead is a delay, so the engine contract changed from "zero latency" to:
- **Bypass** (Pure Direct, EQ off at ~0 dB): unchanged. Zero latency, byte-exact copy.
- **Processing**: audio is `latencyFrames()` late (stat 11).
- **Entering processing**: the chain first runs hidden for one look-ahead while the output stays dry, so the wet path is
  primed (EQ state warm, delay line holding real audio) before the existing 5 ms cross-fade starts. Without this the
  first 4 ms of the wet path would be silence and the fade would dip.
- **Leaving processing**: the existing cross-fade back to bypass; the look-ahead's few ms are skipped inside it.
- **End of stream**: `Engine::drain` / `nativeDrain` return the audio still inside the delay; `NativeDspProcessor`
  calls it from `onQueueEndOfStream`. Nothing is dropped. (`nativePendingBytes` sizes the buffer.)
- **Seek / flush**: `reset()` clears the delay, so no audio from the old position leaks.
- JNI ABI is now 4 (two new calls, stats array grows 9 -> 12). The Kotlin and C++ constants must move together.

Known, accepted cost: during the 5 ms toggle cross-fade the dry and wet copies are 4 ms apart in time, so a tonal signal
can briefly comb-filter. It is continuous (no click: measured largest step 0.0291 vs the sine's own 0.0288) and only
happens on a user toggle.

## Evidence (synthetic material, host tests; `old` = model of the replaced limiter)
| Scenario | old | new |
|---|---|---|
| Bed ducking 150-450 ms after a kick (kick 1.2 / 1.5 / 2.0 / 3.0 x full scale) | 0.28 / 0.41 / 0.57 / 0.81 dB | 0.00 / 0.00 / 0.02 / 0.09 dB |
| Back within 0.5 dB after a kick | 200-323 ms | 51-162 ms |
| Max gain step on a hard-onset transient | 0.51 (one frame) | 0.0027 |
| Recovery within 0.5 dB after a 5-30 ms burst | ~300 ms | 63-72 ms |
| Recovery within 0.5 dB after a 1 s burst | 300 ms | 233 ms |
| Loud chorus, mean gain reduction (moderate overs) | 0.81 dB | 0.40 dB |
| Loud chorus, mean gain reduction (extreme overs, 2.2x) | 7.44 dB | 7.31 dB |
| +6 dB preamp, sparse 1.4 kick: worst bed ducking | 0.43 dB | 0.008 dB |
| Sustained 30-120 Hz bass, hard-limited: gain ripple (peak-to-peak) | 0.2-0.6 dB | 0.3-0.8 dB |

The last rows are the honest limits. When the material is far over the ceiling for most of its duration, the
reduction it needs is set by its peaks and no release time changes that (see the chorus row at 2.2x). And a sustained hard-limited bass note
ripples slightly more than before (the price of a faster release; it stays under 1 dB peak-to-peak in the tests).

## Tests (`tests/dsp_tests.cpp`)
`limiter_sustained_bass_holds_ceiling_and_does_not_pump`, `limiter_kick_transients_ramp_in_before_the_peak`,
`limiter_loud_chorus_is_limited_cleanly_and_not_crushed_more_than_before`,
`limiter_recovers_after_peaks_and_returns_to_bit_exact_pass_through`, `limiter_measures_gain_reduction_in_db`,
`limiter_preamp_boost_does_not_crush_the_track`, `engine_lookahead_latency_and_drain_lose_no_audio`,
`engine_toggling_processing_never_clicks`, `engine_reports_gain_reduction_and_latency_in_stats`, plus the JNI glue
checks for ABI 4 and the drain. A constant 1e-3 "tracer" channel makes the applied gain exactly measurable for any
material. Mutating the limiter (fixed 120 ms release; no gain ramp; no look-ahead window) fails the relevant tests.
Two older tests were updated for the delay: `active_path_at_unity_is_transparent` (same bytes, one look-ahead later) and
`matches_previous_kotlin_processor` (EQ + preamp only; the limiter has its own tests now).

## Not changed, but worth knowing
- `ExperimentalAudioProcessor` (spatial / Skull Crusher / 3D Fluid) has its own downstream limiter: ceiling 0.96, 90 ms
  release, and an `if (abs(s) > 0.92) s = 0.92 * tanh(s / 0.92)` that is discontinuous (a 0.93 sample becomes ~0.70).
  It only runs while one of those effects is on, but then it can undo this work. Worth replacing with the native limiter.
- The limiter cannot create headroom. A boost that pushes most of a track far over full scale will still cost gain;
  lowering the preamp (the Sound & EQ headroom note already says so) is the only real fix there.
- Verified on a host with g++ only. The Kotlin edits (ABI 4, `onQueueEndOfStream`, diagnostics row) and the NDK build are
  not compiled in this environment; listening tests on real tracks are still needed.
