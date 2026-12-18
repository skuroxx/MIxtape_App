# V75: direct USB output, reconnect hardening, signal path, tag editing

## Status: written without a build. READ BEFORE MERGING
Written in a sandbox with no Gradle, Android SDK or Maven access. What WAS checked:
- Pure-Java logic (`SignalPath`, `PcmGain`, `UsbIsoMath`) compiled and unit-tested with JUnit 4 (15 tests pass).
- `UsbDirectAudioSink.kt` / `UsbDirectConfig.kt` type-checked with kotlinc 2.1 against the REAL Media3 1.5.1 `AudioSink` /
  `ForwardingAudioSink` sources and the real driver `UsbAudioStream`, with hand-written stubs for the Android framework.
What was NOT checked: Gradle sync, the NDK build of the vendored driver, Compose UI edits, R8, and any real DAC.
Run `./gradlew :app:testDebugUnitTest :app:assembleDebug` first, then test on hardware (see checklist).

## Changes
1. **Reconnect (SoundEngine)**: `clearMixer()` forgets state before clearing (clearing an unplugged device threw and left
   stale state); device add/remove re-applies once more after 600 ms; `bitPerfectMixer` flow exposes the confirmed mixer.
2. **Signal path**: `SignalPath.describe/direct`, one row in the audio diagnostics panel, plus a "Direct USB output" status row.
3. **Direct USB output** (opt-in, off by default, Android 10+): vendored `audio/decent-usb-audio-driver` (MIT, from LastWave;
   see `third_party_licenses/decent-usb-audio-driver-MIT.txt`) and `player/usb/UsbDirectAudioSink`, which wraps the existing
   `DefaultAudioSink` in `NativeDspRenderersFactory`. Bypasses Android's mixer AND the DSP chain; crossfade is off while it is
   engaged. Software volume follows the system media volume by default (direct USB bypasses Android volume, so full scale
   would be dangerous); "Fixed volume" sends full scale. Buffer 40-480 ms. Falls back to normal output on any problem and
   never moves audio to the speaker when the DAC disappears (playback errors instead).
4. **Tag editing** for downloaded songs: `TrackDownloads.editTags` + "Edit tags" in the track actions sheet.

## Hardware checklist (nothing below has been run)
- Plug in a DAC, enable Settings > Direct USB output, grant the USB prompt, play 44.1/48/96/192 kHz, 16/24-bit files.
- Pause/resume, seek, skip, background, screen off, unplug mid-song (expect an error, not speaker audio), replug.
- Volume keys change level; "Fixed volume" is full scale (turn the DAC/amp down first).
- Position/seek bar accuracy (position = frames handed to the DAC minus the isochronous buffer).
- Format the DAC cannot take (expect a fallback to Android output and a status line saying why).
- Release build: R8 keeps `com.decent.usbaudio.**` (JNI).

## Known limits
- No hardware (UAC feature-unit) volume, no DSD/DoP over the direct path, no rate step-down, stereo only.
- Pause/seek close and reopen the isochronous stream (documented driver lifecycle); expect a short gap on resume.
- The sink only decides at the first buffer after play; turning the setting off takes effect from the next track.
- Not done in this change: Android Auto, localization (see summary).
