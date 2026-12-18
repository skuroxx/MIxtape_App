# V68 - Transition alignment (comb filter removed)

## Cause
V66 made the processed path 4 ms late (limiter look-ahead) but left bypass at zero latency. The 5 ms cross-fade on a
toggle therefore mixed `x(t)` with `x(t-4ms)`: a comb filter (notches at 125, 375 ... Hz) for the length of the fade.
Any scheme where the latency changes with the toggle has this problem: you either mix misaligned copies, or you repeat /
skip 4 ms of audio.

## Fix
One latency in every state. The dry path is a byte ring buffer of `lookaheadFrames` frames (`Engine::delayDry`), so
bypass stays bit-exact and the dry copy used in a fade is the same instant of audio the limiter emits.
- Seek / flush clears the ring (no old audio leaks). `pendingBytes()` is 0 until audio arrives, then one look-ahead.
- Entering processing still primes the chain hidden for one look-ahead; now the dry output during priming is aligned too.
- Stage order is gain -> EQ -> limiter (gain and EQ are linear, so this is audibly identical; it matches the intended
  source -> ReplayGain + preamp -> EQ -> headroom + limiter architecture).
- JNI ABI unchanged (4; 12 stats). Stat 11 is now constant.

## Evidence (host, g++ 13)
- With unity processing the output is exactly the input delayed by L across bypass -> wet -> bypass -> wet -> Direct on/off
  toggles, 44.1 / 48 / 96 kHz, 16 / 24 / float, on broadband noise (bit-exact check).
- An impulse placed at 154 offsets across priming / fade-in / steady / fade-out comes out as ONE impulse, L frames
  later, full height (a misaligned mix gives two).
- Mutation check: restoring the undelayed dry path makes 3 of the new / strengthened tests fail (88 failed checks).
- Largest sample step across the toggles: 0.0288 = the sine's own (was 0.0291).
- 1284 checks pass under ASan+UBSan, -O2; TSan (mailbox) and the JNI glue test pass. `-fno-exceptions -fno-rtti` compiles.

## Trade-offs to be aware of
- Pure Direct / bit-perfect are no longer zero-latency: sample values are untouched, but 4 ms late, with 4 ms of leading
  silence per stream / seek. Alternative (not built): keep zero latency in Direct and accept a splice on Direct toggles.
- `ExperimentalAudioProcessor`, the DJ filter and the visualizer run AFTER the native limiter, so it is not literally the
  final stage of the output chain.

## Not done / not verifiable here
- Android NDK build (no NDK in this environment): checked ABI constants, JNI symbol names vs Kotlin externals, and
  compiled the same sources with the CMake warning flags only.
- On-device playback and EOS drain on real ExoPlayer: drain verified in host and JNI-glue tests only.
- LastWave / SimpMusic loudness comparison: needs captures from a device. Use `tools/loudness_compare.py` (checked
  against BS.1770 reference values: 997 Hz -20 dBFS stereo = -20.0 LUFS; +6.02 dB step = +6.021 LU).
- "+12 dB default preamp" and a shared headroom stage are not implemented (see the message for the question).
