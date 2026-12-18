# Mixtape design system

Black canvas, one saturated cobalt, cool slate surfaces, heavy tightly-tracked type.
The playing song's colour still replaces the primary at runtime, so anything tinted with
`colorScheme.primary` follows the cover art.

## Where things live
| File | What it holds |
|---|---|
| `ui/theme/Color.kt` | Brand tokens (`MixtapeCobalt`, `MixtapeAuraViolet`, slate ramp), `PresetPalettes`, `DefaultPaletteName` |
| `ui/theme/Type.kt` | Plus Jakarta Sans (5 static weights) scale + frozen `getLegacyTypography()` used by the navbar dock |
| `ui/theme/Theme.kt` | `PulseTubeTheme`: colour schemes (dark / AMOLED / light), shapes |
| `ui/theme/Mx.kt` | `Mx` colour roles, `MxShape` radii, `MxSpace` spacing. **Screens read these, never hex values** |
| `ui/components/MxComponents.kt` | `AuraText`, `MxChip`, `MxPillButton`, `MxPillAction`, `MxSectionHeader`, `MxIconBadge`, `MxEmptyState` |
| `ui/components/ScreenHeader.kt` | `LargeScreenHeader` (aura title) and `HeaderIconButton`, shared by Home / Search / Library / Create |

## Rules
- **Colour roles:** `Mx.ink` text, `Mx.mist` secondary, `Mx.fog` hints, `Mx.slab` / `slabHigh` / `slabTop` surfaces,
  `Mx.accentText` for *small* accent text and icons (raw cobalt on black is ~4:1; accentText is ~8:1).
  Use `colorScheme.primary` for fills only, with `onPrimary` on top of it.
- **Radii follow hierarchy:** pill (chips, buttons) · 12 cover · 18 shelf cover · 16 control · 22 slab · 30 hero.
- **No shadows.** Depth comes from surface lightness.
- **Sentence case everywhere.** No all-caps labels, no middle-dot meta strings.
- **One expressive moment:** the aura-glow screen title. Everything else stays quiet.
- Text that sits on cover art stays white (it is on an image, not on a theme surface).

## Not changed on purpose
`LiquidGlassNavBar`, `LiquidGlassMiniPlayer` and `LiquidGlassDock` are untouched. `PulseTubeApp` wraps the dock in the
legacy typography so its labels look exactly as before.

Plus Jakarta Sans is licensed under the SIL OFL (see `third_party_licenses/`).
