# V88: Dolby Atmos (Provider + Playback Engine)

Settings > Audio & Playback > Dolby Atmos: switch, addon https URL, device status.

- `data/atmos/AtmosProvider.kt`: GET {addon}/stream/{id}?quality=atmos&atmos=auto. A reply is Atmos only if codec=eac3-joc,
  audioMode=DOLBY_ATMOS, quality="Dolby Atmos", format=dash, mp4, not encrypted, https, AND the MPD really declares ec-3.
  Anything else (or any error, 6 s cap) returns null and the normal pipeline plays the track. Caches hits/misses, dedupes
  requests, blocks Atmos per track after a decoder/renderer failure.
- `player/atmos/*`: device check (decoder list, direct-playback support, Spatializer) -> route PASSTHROUGH / DECODED_ATMOS /
  DECODED_CORE / UNSUPPORTED. The addon is only asked when the device can play it. Reports passthrough vs decoded from the
  real AudioTrack. No new renderer: ExoPlayer's Dolby decoder / DefaultAudioSink passthrough do the work; the DSP chain is untouched.
- Wiring: `InnerTubeRepository.resolveAudioStream(atmos = ...)` (playback only, never downloads/offline cache), controller passes it
  at warm-ahead, preload and play; failure path re-resolves without Atmos; crossfade is skipped around Atmos tracks.
- Also fixed `ManifestExposureTest` for the V87 launcher aliases.

NOT verified: no Android SDK here, so nothing was built or run on a device; route decision and manifest regexes were compiled and run on the JVM.
The addon's no-Atmos reply and auth (if any) are not documented, so unknown shapes are treated as "no Atmos".

## Now Playing + 32-bit note
- Now Playing: while an Atmos stream plays, the line under the seek bar shows an Atmos (surround) mark instead of the
  headphone / speaker icon, and reads "DOLBY ATMOS . 48 kHz" (the addon reports no bitrate, so none is shown).
- Settings > Output format: when 32-bit output is on but the stream is 16-bit, the status now says why (Media3 only widens
  24-bit / 32-bit / float sources; 16-bit is passed on unchanged).

## V90: settings overhaul, flat album rows, DJ fix
- Settings rows are flat (no boxes) with hairline dividers; long press shows the full details; greyed-out rows explain
  what to switch on/off when tapped (toast) and in the long-press details; toggles use a stretchy switch with haptic tick + click sound
  while tactile haptics are on (Settings > Appearance).
- Search opens the exact setting: the page scrolls to it and the row flashes (SettingsFocus.kt). 5 search titles that did not
  match a row were fixed with a `focus` title.
- Reordered: main categories, Audio & Playback sections, Library sections.
- Album / playlist track rows use the flat queue style.
- DJ-style transition: the switch now really controls the filter sweep (it was OR-ed with the DJ EQ Cut curve and defaulted on),
  turning it off while the DJ curve is selected moves to Smooth S-Curve, and filters are released if it is switched off mid-fade.

## V91: bug scan
- Static checks run: every Kotlin file parsed (no syntax errors), all R.* / @resource references resolve (0 missing),
  every com.example import and fully-qualified reference resolves, Java files parse.
- Fixed: info-only settings rows showed a press ripple; Atmos device probe could run on the playback path (now pre-warmed
  on a background thread); added SettingsSearchFocusTest so search entries cannot drift away from real rows again.
- Not possible here (no Android SDK): compiling, running the unit tests, runtime checks.
