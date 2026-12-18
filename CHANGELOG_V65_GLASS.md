# v65 glass pass
- New ui/components/MxGlass.kt: hazeFrosted (real Haze blur, floating surfaces only), glassCard/glassControl (no-blur glass for in-list UI), glassEdge hairline (song-tinted, no white), RubberBand (nested-scroll bounce), scrollReveal / scrollParallaxHeader.
- Dock: frosted Haze pill/search, no refraction + no specular rim, no heavy shadow; selected-tab lens shine 0.45 -> 0.12.
- Mini player: 72dp frosted panel, glass play circle, bottom progress line.
- Player: cream play disc, resting seek dot, mono timers, heart-only title row, Devices | LYRICS pill | Audio+Queue row.
- Home: glass header button/chips/continue card/recent cards/quick picks; scroll reveal + parallax; bottom rubber band.
- Library rows, chips, pills, Up Next chips use glass. Library list has rubber band.
NOT compiled here (no Android SDK): syntax-checked only.

## Settings cleanup (same v65)
- Settings.copy-only UI changes: no saved value, EQ profile, DSP or USB code removed.
- SettingDropdownRow / SettingSliderRow gained `enabled` (greyed out, not tappable).
- Direct (Original quality, Pure Direct or Bit-perfect) greys out: crossfade, curve, DJ transition, player volume, normalization + target, EQ switch/preset/preamp, AutoEq strength, custom EQ band sliders. Profile import/search/remove stay usable.
- Original quality greys out: stream quality, Hi-res output (shown as requested), experimental master + features.
- Bit-perfect forces Pure Direct shown on + locked (saved Pure Direct value untouched); Bit-perfect disabled below Android 14.
- Duplicate Original quality switch removed from Audio & Playback (now a pointer to Sound & EQ). Audio screen regrouped: Transitions, Volume & loudness, Audio mode, Output format, Tempo & skipping, Advanced audio.
- Sound & EQ: "Audio mode" header, one banner for every active mode, diagnostics collapsed under "Advanced".
