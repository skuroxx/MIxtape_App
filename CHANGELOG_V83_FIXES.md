# V83: audio pipeline patch + sync switch, cache defaults, bitrate label, Spotify Canvas matching (NOT compiled)

- Applied mixtape_v82_audio_pipeline.patch (clean `git apply`).
- Library settings: "Sync with YouTube" is locked and shown off while no YouTube account is signed in (saved choice kept).
- Defaults: "Cache liked songs" and "Cache Top 25" are on for new installs (existing saved choices unchanged); backup restore default matches.
- Bitrate label: a streamed track keeps the resolver's real kbps; the player's later track report no longer overwrites it
  (`chooseBitrateKbps`). Files still use the player's reading.
- Spotify Canvas: same-song matching now follows SimpMusic's `trackMatchScore` (Dice >= 0.6, version words, any artist)
  instead of 80% Jaccard, which rejected titles like "Song - From \"Film\"".
Tests added: BitrateLabelTest, SpotifyTrackMatchTest. No Kotlin compiler / Android SDK here, so nothing was built or run.

## V83b
- First-run permissions: a message dialog ("Allow access to music and notifications") now comes before the system prompts.
- "Stream motion loops" and "Pulse to the beat" switches (and their search entries) removed; both features now always run.
  Stored values for them are ignored. Animated artwork / Spotify Canvas switches are unchanged.
- Spotify login page lag: removed the live Haze blur over the WebView (the top bar is solid), WebView cache back to default
  (was LOAD_NO_CACHE, re-downloading Spotify's scripts every time; still wiped on finish), progress bar updates in 10% steps.

## V83c
- "Pulse to the beat" removed completely: BeatPulse.kt / BeatEnvelope, the unused AudioVisualizerBackdrop, the `beatReactive`
  parameter and swell in FluidLyricsBackground (blobs now drift only), the `audioVisualizerBackdrop` setting and its stored key,
  and the BeatEnvelope test. The PCM energy tap (AudioVisualizerBus) is untouched. Beat Drop and crossfade beat-matching are separate features and stay.
- Removed the stale "Beat Drop" settings-search entry (it pointed to no real switch).
