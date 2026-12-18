# V69 - Release signal chain

```
decoded PCM (16 / 24 / 32-bit int or float)
  -> DSP FRONT    ReplayGain + user preamp (+ profile preamps, + headroom trim), then EQ / AutoEq. Writes float. Latency 0.
  -> Effects      Spatial Audio, Skull Crusher, Fluid Stereo. Float in, float out, NO limiter.
  -> DJ filter    only while crossfading (float).
  -> DSP FINAL    ONE limiter (4 ms look-ahead, linked detection, adaptive release). Float in, original encoding out.
  -> Visualizer   sees the final processed signal.
  -> AudioTrack   Android / Bluetooth / USB.
```
Shared headroom = `HeadroomPlanner` (Kotlin, runs where the parameters are published) + the final limiter.

## Why float between the stages
ExoPlayer hands 16-bit PCM from stage to stage. A boost above full scale inside an int16 buffer hard-clips right there,
before any later limiter can see it, so "one limiter at the end" is only true if the stages in between carry float.
FRONT therefore converts to float, FINAL converts back to the stream's original encoding (a `DspChainLink` carries it
from one to the other). int16 / 24-bit <-> float32 is exact, so Pure Direct / Original quality is still sample-exact.
32-bit integer PCM loses its lowest 8 bits to float's 24-bit mantissa in that mode (decoders rarely produce it).

## What changed
- C++ engine: `Role` (full / front / final), separate input and output encoding, drain / pending in output bytes.
  JNI ABI 5. `kFull` is the old behaviour and still what the host tests of the DSP stages use.
- FINAL is on whenever the signal may be touched (not Pure Direct / Original quality), even with EQ and gain off, because
  the effects and the DJ filter can raise peaks by themselves. Clean signal -> bit-exact pass-through.
- `ExperimentalAudioProcessor`: the second limiter and the tanh soft clip are gone; Skull Crusher keeps its own level
  compensation (`skullTrimDb`).
- `HeadroomPlanner`: predicted boost = gain stage + loudest EQ response peak + enabled effects (worst case: full-scale
  tone at the most boosted frequency). Budget 12 dB: below it nothing is touched, above it the excess is removed from
  the gain stage (never added, max 24 dB). Diagnostics get `headroomTrimDb` and `predictedBoostDb`.
- `UserSettings.soundPreampDb` default 12 dB. Only applies while nothing is stored: a saved value (including 0) wins.
  Anyone who never saved any setting also gets the new default.

## Verified here (g++ host tests, 1529 checks; ASan+UBSan, TSan, -O2, JNI glue)
- front -> x4 effect -> final: peak <= 0.98 and zero full-scale samples for int16 / 24-bit / float input.
  Disabling FINAL makes this test fail.
- Pure Direct through front + final is bit-exact for int16 / 24-bit / float, with the single fixed latency.
- FINAL is bit-exact below the ceiling across Direct on/off toggles; FRONT has no limiter and no latency.
- JNI glue: role / encoding validation, 2x / 0.5x output sizes, output-capacity bounds, ABI 5.

## NOT verified (no Gradle / Android SDK / device here)
- The Kotlin changes were not compiled. Written to the same APIs as the existing code (`AudioProcessor.AudioFormat`,
  `BaseAudioProcessor.replaceOutputBuffer`), so compile errors, if any, should be small.
- `HeadroomPlannerTest` is written but was not run.
- On-device: chain order in the real `DefaultAudioSink`, float output into the AudioTrack when FINAL is inactive, EOS drain
  of the final stage, Bluetooth / USB output, visualizer behaviour.
- LastWave / SimpMusic loudness comparison (use tools/loudness_compare.py on captures).

## Risks to know about
- A +12 dB default preamp puts most mastered music (peaks near 0 dBFS) 12 dB over full scale, so the limiter works hard
  on nearly everything: audible gain reduction, lost dynamics, possible pumping on dense material. ReplayGain
  (negative for loud tracks) offsets part of it. The limiter's tested envelope (v66) is moderate overs; consider
  +6 dB if loudness-matched comparisons show dynamics suffering.
- The no-native-library fallback path (platform Equalizer / LoudnessEnhancer) has no limiter of its own any more and the
  effects clip hard in a 16-bit chain there; previously the effects processor limited. Rare, but a regression.
