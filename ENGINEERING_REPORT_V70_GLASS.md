# Mixtape v70 - glass pass (static edits; NOT compiled or run)

## Glass glitch (dock + mini player: clear while scrolling, then hazy)
Cause: `NavBarScrollState.glassFrozen` swapped the Haze blur for a flat translucent fill during fast flings and swapped
back 240 ms later, so the dock/mini player visibly popped between "see-through" and "frosted".
- MxGlass.kt `hazeFrosted`: no longer reads `LocalGlassFrozen`; blur stays on. Fallback fill (weak devices/solid mode) and tint lightened to match.
- Motion.kt: `noteFastFling()` is a no-op, `glassFrozen` stays false.

## Player
- NowPlayingSheet.kt: play/pause disc is 88 dp (icon 52 dp) on the lyrics page too (was 76/44 dp).
- GlassPlayerComponents.kt `YtSeekBar(liquidGlass = true)`: transparent frosted groove, glassy played part, see-through lens handle with rim + glint. Used when Material 3 UI is off. Transport buttons unchanged (no extra buttons).

## Settings (glass, like the reference)
- SettingComponents.kt: `SettingRow` / `SettingSliderRow` use `glassCard`; new `SettingGlassGroup`, `SettingGlassRow`, `SettingGlassDivider`; category headers are white.
- MxComponents.kt: `MxIconBadge` is a glass tile (`glassControl`).
- SettingsScreen.kt: profile card + search field glass; each section (Insights, Playback & UI, ...) is ONE glass card with hairline dividers.
- AccountsSection.kt: YouTube Music + Discord in one glass card; status as a glass chip.
Home already used `glassCard` / `glassControl`, so it picks up the same recipe unchanged.

Verify on device: compile, scroll Home/Library with the mini player up (no pop), seek bar drag, lyrics page button size, every Settings sub-screen.
