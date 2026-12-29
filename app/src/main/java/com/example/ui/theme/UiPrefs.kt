package com.example.ui.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/** Settings > Appearance, made available to every composable without threading parameters through each screen. */
/** "iOS translucent material" off = solid dark surfaces instead of frosted glass. */
val LocalSolidMaterial = compositionLocalOf { false }

/** "Lightweight / Classic Effects": disables live Haze/RenderEffect blurs and heavy shaders across all themes. */
val LocalLightweightEffects = compositionLocalOf { false }

/** "Floating dock navigation" off = the tab bar is docked to the bottom edge instead of floating above it. */
val LocalFloatingDock = compositionLocalOf { true }

/** "Square mini player artwork": off (default) = round cover, on = 3 dp square. */
val LocalSquircleMiniPlayer = compositionLocalOf { false }

/** "Edge to Edge Mini Player Artwork". */
val LocalMiniEdgeArt = compositionLocalOf { true }

/** "Mini Player Seekbar": how song progress is drawn on the mini player. */
val LocalMiniSeekStyle = compositionLocalOf { com.example.data.model.MiniSeekStyle.OFF }

/** "Tactile haptics": a small tick on taps of the main player controls and the tab bar. */
val LocalTactileHaptics = compositionLocalOf { true }

/** "UI Theme": true when the user picks expressive Material 3 UI instead of Glass UI (Liquid Glass). */
val LocalMaterial3Ui = compositionLocalOf { false }

/** Visual preset for Now Playing ("Full-Bleed Art", "Classic Album Card", "Kinetic Lyrics Focus"). */
val PlayerLayoutPresetOptions = listOf(
    "Full-Bleed Art",
    "Classic Album Card",
    "Kinetic Lyrics Focus"
)

/** Typography preset for Lyrics ("SF Pro Bold", "Clean Minimal", "Editorial Serif"). */
val LyricsTextStyleOptions = listOf(
    "SF Pro Bold",
    "Clean Minimal",
    "Editorial Serif"
)

val LyricsFlowColorOptions = listOf(
    "Song Color",
    "White"
) + PresetPalettes.keys

val LocalAppThemePrimary = compositionLocalOf { MixtapeCobalt }

fun resolveLyricsFlowColor(
    mode: String,
    songColor: Color,
    appThemeColor: Color = MixtapeCobalt
): Color {
    fun keepVivid(c: Color): Color {
        val lum = c.luminance()
        return when {
            lum < 0.12f -> lerp(c, Color.White, 0.28f)
            lum < 0.22f -> lerp(c, Color.White, 0.14f)
            else -> c
        }
    }
    val presetColor = PresetPalettes.entries.firstOrNull {
        it.key.equals(mode, ignoreCase = true)
    }?.value
    return when {
        mode.equals("Song Color", ignoreCase = true) -> keepVivid(songColor)
        presetColor != null -> keepVivid(presetColor)
        mode.equals("App Theme", ignoreCase = true) -> keepVivid(appThemeColor)
        else -> Color.White
    }
}

val LocalLyricsTextStyle = compositionLocalOf { "SF Pro Bold" }
val LocalMiniPlayerSwipeSkip = compositionLocalOf { true }
val LocalMiniPlayerCoverLyrics = compositionLocalOf { false }

val UiThemeOptions = listOf(
    "Glass UI",
    "Material 3 Expressive"
)

fun isMaterial3UiTheme(value: String): Boolean =
    value == "Material 3 Expressive" || value == "Material 3"

fun normalizeUiTheme(value: String): String =
    if (isMaterial3UiTheme(value)) "Material 3 Expressive" else "Glass UI"

/** User-selected artwork decode resolution in px (default 2048px Original quality). */
val LocalArtworkResolutionPx = compositionLocalOf { 2048 }

val ArtworkResolutionOptions = listOf(
    "Original (2048px)",
    "High (1080px)",
    "Balanced (720px)",
    "Data Saver (512px)"
)

fun artworkResolutionPx(label: String): Int = when (label) {
    "High (1080px)" -> 1080
    "Balanced (720px)" -> 720
    "Data Saver (512px)" -> 512
    else -> 2048
}
