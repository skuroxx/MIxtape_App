# Mixtape v46 - player fixes (static edits + new unit tests; NOT built, NOT run on a device)

## Changed
- PlayerArtwork.kt / ArtworkRegistry.kt: new ArtworkRegistry.heroChain() = sharpest rendition first, smaller ones next, URLs as
  given last. Root cause found by reading: the chain started with the URL exactly as listed, so a 120-480 px YouTube frame loaded
  "successfully" and was kept. Not reproduced on a device; verify visually.
- AudioOutputKind.kt (new) + NowPlayingSheet.kt: speaker / headphones icon from AudioManager output devices, live via
  AudioDeviceCallback. Bluetooth speakers cannot be told from Bluetooth headphones by the Android API: both show headphones.
- NowPlayingSheet.kt: lyrics -> pull down at list top (>110 dp, or flick after a pull) or drag header down => Now Playing card.
- NowPlayingSheet.kt (InlineKaraokeLyricBar): long lines scroll with line progress instead of being cut at 2 lines.
- MusicVideoCounterpart.kt (new), InnerTubeRepository.resolveMusicVideo(): official video via YouTube Music counterpart;
  guarded search (title must match, duration tolerance max(15 s, 20%)); never an audio-only still as "video"; 30 min URL cache.
- MusicVideoPlayer.kt + NowPlayingSheet.kt: container follows real video aspect ratio (16:9, 4:3, vertical).

## EQ presets
Read end to end: UI -> UserSettings -> PulseViewModel.soundConfigFor -> SoundEngine.Config -> platform Equalizer / BassBoost
(or the AuraPlay PCM biquad when active); both read the same curves via SoundEngine.gainAt. No defect found.
SoundEnginePresetsTest pins the curves. Whether they SOUND right needs a device (platform EQ band count differs per phone).
Note: Pure Direct / bit-perfect intentionally bypass EQ.

## Tests added (not run)
MusicVideoCounterpartTest, AudioOutputClassifierTest, SoundEnginePresetsTest, ArtworkHeroChainTest.

## Not verified
Compilation, any test, drag-down feel, video playback, artwork sharpness, icon switching on a real headset.
Alternate-video sync: a music video with a different intro length than the audio track will be offset (video follows audio position).
