package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Mixtape design system, colour tokens.
//
// Identity: a black canvas, ONE saturated cobalt, cool slate surfaces and white type. The playing song's colour
// still replaces the primary at runtime (see PulseTubeTheme), so every token below that is tinted with
// `colorScheme.primary` keeps following the cover art.
val MixtapeCobalt = Color(0xFF3E5BFF)        // default brand colour
val MixtapeAuraViolet = Color(0xFF8A5CFF)    // companion hue to cobalt: hero gradients, liked-songs cover

// Cool slate surface ramp (slab < slabHigh < slabTop). Dark theme only; light uses the M3 light scheme.
val MixtapeSlab = Color(0xFF14171E)
val MixtapeSlabHigh = Color(0xFF1C202A)
val MixtapeSlabTop = Color(0xFF262B37)

// Legacy names, kept so nothing that still references them breaks.
val MixtapePrimary = MixtapeCobalt
val MixtapePrimaryContainer = Color(0xFF0E1A5C)
val MixtapeSecondary = Color(0xFFA3A8BA)     // secondary text / icons
val MixtapeTertiary = Color(0xFF3EA6FF)      // YouTube link blue
val MixtapeAccent = Color(0xFFFF4E45)

// Surfaces
val MixtapeCanvas = Color(0xFF000000)
val MixtapeSurfaceLow = Color(0xFF0F0F0F)
val MixtapeCard = Color(0xFF181818)
val MixtapeCardSubtle = Color(0xFF1F1F1F)
val MixtapeCardElevated = Color(0xFF212121)  // YT Music chips and cards
val MixtapeCardHighest = Color(0xFF2B2B2B)

// Borders & glass
val MixtapeBorder = Color(0x14FFFFFF)
val MixtapeBorderHighlight = Color(0x24FFFFFF)
val MixtapeGlassSurface = Color(0xCC181818)
val MixtapeGlassBar = Color(0xD90F0F0F)

// Text tiers
val MixtapeTextPrimary = Color(0xFFFFFFFF)
val MixtapeTextSecondary = Color(0xFFA3A8BA)
val MixtapeTextMuted = Color(0xFF6C7285)

// 19 Preset Palettes for User Customization
const val DefaultPaletteName = "Cobalt"

val PresetPalettes = mapOf(
    "Cobalt" to Color(0xFF3E5BFF),
    "YouTube Red" to Color(0xFFFF0000),
    "Audiophile Amber" to Color(0xFFFF9500),
    "Cyberpunk Cyan" to Color(0xFF0A84FF),
    "Emerald Studio" to Color(0xFF30D158),
    "Neon Violet" to Color(0xFFBF5AF2),
    "Midnight Blue" to Color(0xFF5E5CE6),
    "Sunset Orange" to Color(0xFFFF6432),
    "Rose Gold" to Color(0xFFFF375F),
    "Acid Lime" to Color(0xFFAEEA00),
    "Golden Brass" to Color(0xFFFFD60A),
    "Iceberg" to Color(0xFF64D2FF),
    "Deep Coral" to Color(0xFFFF525E),
    "Vaporwave Pink" to Color(0xFFFF725C),
    "Matrix Green" to Color(0xFF00E676),
    "Solar Flare" to Color(0xFFFFAB00),
    "Pure Crimson" to Color(0xFFE50914),
    "Turquoise Spark" to Color(0xFF00B4D8),
    "Lavender Mist" to Color(0xFFD0BCFF),
    "Obsidian Platinum" to Color(0xFFE2E2E2)
)
