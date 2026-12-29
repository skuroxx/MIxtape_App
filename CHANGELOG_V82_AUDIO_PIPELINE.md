# V82: Audio Pipeline sheet

Tapping the bitrate line under the seek bar in Now Playing ("141 kbps \u00B7 48 kHz") opens "Audio Pipeline: live signal path,
decoder to output": TRACK INFO, DECODER, RESAMPLER, DSP, OUTPUT DEVICE. Read only; refreshes once a second while open.

- `player/AudioPipelineModel.kt`: pure rules that turn live facts into the five sections (no Android types, unit tested).
- `ui/components/AudioPipelineDialog.kt`: the dialog. Reads PlaybackState, DspDiagnostics, GainOwnership, OutputRouter,
  SoundEngine, UsbDirectConfig and PlaybackDiagnostics. Writes nothing.
- `ui/screens/NowPlayingSheet.kt`: the label is tappable (same press feedback as other controls, layout unchanged) and hosts the dialog.

Values the app does not record are shown as a dash, never guessed: decoder name, resampler cutoff, bit depth and PCM data
rate for lossy streams. Not shown because the app has no such feature: stereo expand, audio buffer count.
"Bit-exact: Yes" is only shown for direct USB streaming or an engaged bit-perfect mixer, with the DSP bypassed.

Verification: model rules have 12 JUnit tests, run with the Kotlin compiler on the JVM. The Compose code was NOT compiled
(no Android SDK here); a syntax-class comparison against the previous NowPlayingSheet found no new error categories.
