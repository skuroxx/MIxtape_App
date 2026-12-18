# V57 - Native C++ DSP core (foundation)

## What changed
- **Removed** `player/AuraPlay.kt` (`AuraPlayProcessor`, `AuraRenderersFactory`) and every reference to it.
- **Added** `libmixtape_dsp` (`app/src/main/cpp/dsp`, new CMake target, independent of the Discord SDK) and
  `player/dsp/NativeDsp.kt` (`NativeDspProcessor`, `NativeDspRenderersFactory`, JNI declarations, control-plane publisher).
- `MusicPlaybackService` builds its players with `NativeDspRenderersFactory`; sink order is unchanged:
  DSP -> Experimental -> DJ filter -> visualizer.

## Layers
| File | Role |
|---|---|
| `dsp_types.h` | formats, limits, `BlockView` (planar view) |
| `pcm_convert.h` | PCM I/O: 16/24/32-bit int and float32 <-> planar double. Exact round trip, NaN/Inf-safe in, saturating out |
| `planar_buffer.h` | 64-byte aligned processing buffers, allocated once in `prepare()` |
| `params.h`, `param_mailbox.h` | control -> audio hand-off: seqlock, wait-free non-spinning reader, sanitised on publish |
| `stages.*` | `ParametricEq`, `Gain`, `PeakLimiter` (same algorithm and constants as before) |
| `engine.*` | chunking (512 frames), dry/wet fade, bypass, parameter polling |
| `jni_bridge.cpp` | `nativeProcess` = 2 direct-buffer lookups + bounds checks + `Engine::process` |

## Real-time rules (audio path = `NativeDspProcessor.queueInput` -> `Engine::process`)
- No heap allocation, locks, syscalls, exceptions, logging or JNI callbacks. Verified: allocation-counting test, TSan, ASan/UBSan.
- All buffers are sized in `prepare()`; blocks of any length are cut into 512-frame chunks. Output does not depend on how the
  caller slices the stream (tested bit-for-bit).
- Parameters: `publish()` takes a mutex (control threads only). The audio thread does one wait-free attempt per block; if a writer
  is mid-update it keeps the previous settings until the next block. Torn snapshots are impossible.
- Denormals: handled by flushing IIR state below -400 dBFS (portable, no FPCR/MXCSR access); processing is in double precision.
- Pure Direct / bit-perfect / "EQ off and ~0 dB": byte-exact `memmove`, any bytes, any length.
- A trailing partial frame is passed through; audio is never dropped. If the native call ever fails, Kotlin passes the buffer
  through unchanged.
- Remaining non-RT events, by design: `ByteBuffer` allocation by Media3's `replaceOutputBuffer` (same as every processor) and a
  one-time grow-only scratch buffer if a non-direct input buffer ever arrives.

## Behaviour differences vs AuraPlay
- Toggling EQ / Direct cross-fades over ~5 ms instead of switching instantly; gain changes ramp over 10 ms.
- EQ band slots are stable, so enabling or disabling one band no longer shifts the filter history of the others.
- Non-finite float samples are treated as silence instead of poisoning the filters.
- Settings reach the audio thread via a background collector (milliseconds) instead of a `StateFlow.value` read in `queueInput`.

## Verification
Host (g++ 13): `app/src/main/cpp/dsp/tests/run_tests.sh` - 492 checks under ASan+UBSan, TSan run for the mailbox/engine race test,
optimised run, and JNI glue against a fake `JNIEnv`. Output matches an independent port of the old Kotlin loop to 3e-8 (float32 rounding).
**Not verified in this environment** (no NDK / Gradle / Kotlin compiler): the Android build, the Kotlin sources, ARM code generation,
and on-device behaviour. First on-device checks: playback with EQ on/off, Pure Direct, crossfade between decks, airplane-mode start.

## Next phases (not started)
Move the remaining Kotlin processors (Experimental / spatial, DJ filter, visualizer tap) onto the `Stage` interface; per-deck parameters
if needed; optional dither on 16-bit output.
