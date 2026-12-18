package com.example.ui.theme

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/** Mixes [base] towards [accent]; used to wash the dark surfaces with the colour of the song that is playing. */
private fun washed(base: Color, accent: Color, amount: Float, tint: Float): Color =
    lerp(base, accent, (amount * tint).coerceIn(0f, 1f))

fun buildDarkColorScheme(
    primaryColor: Color,
    isPureBlack: Boolean,
    tint: Float = 0f,
    material3Ui: Boolean = false
): androidx.compose.material3.ColorScheme {
    // Material 3 mode uses M3's expressive charcoal canvas & rich tonal surface containers unless AMOLED pure-black is chosen.
    val baseBg = when {
        isPureBlack -> Color(0xFF000000)
        material3Ui -> Color(0xFF111318)
        else -> Color(0xFF030303)
    }
    val bg = baseBg // pure per theme (Dark / AMOLED); the playing song never tints the canvas
    val t = tint
    val p = primaryColor
    val lowBase = if (material3Ui) Color(0xFF191C22) else Color(0xFF0D0F14)
    val midBase = if (material3Ui) Color(0xFF1E2128) else MixtapeSlab
    val highBase = if (material3Ui) Color(0xFF282C35) else MixtapeSlabHigh
    val topBase = if (material3Ui) Color(0xFF333742) else MixtapeSlabTop
    val m3PrimaryContainer = lerp(Color(0xFF232C46), p, 0.45f)
    val m3SecondaryContainer = lerp(Color(0xFF2B3040), p, if (t > 0f) 0.34f else 0.16f)

    return darkColorScheme(
        primary = primaryColor,
        onPrimary = if (primaryColor.luminance() > 0.55f) Color.Black else Color.White,
        primaryContainer = if (material3Ui) m3PrimaryContainer else primaryColor.copy(alpha = 0.25f),
        onPrimaryContainer = if (material3Ui) Color(0xFFEAEFFF) else Color(0xFFFFDAD6),
        // Selected chips are filled with the brand colour; M3 widgets that use secondaryContainer follow
        secondary = if (material3Ui) Color(0xFFB9C0D4) else Color(0xFFA3A8BA),
        onSecondary = Color.Black,
        secondaryContainer = if (material3Ui) m3SecondaryContainer else washed(Color(0xFF262B37), p, 0.30f, t),
        onSecondaryContainer = Color.White,
        tertiary = Color(0xFF3EA6FF),
        onTertiary = Color.Black,
        tertiaryContainer = Color(0xFF3EA6FF).copy(alpha = 0.2f),
        onTertiaryContainer = Color(0xFF3EA6FF),
        background = bg,
        onBackground = Color.White,
        surface = bg,
        onSurface = Color.White,
        surfaceVariant = washed(highBase, p, 0.20f, t),
        onSurfaceVariant = if (material3Ui) Color(0xFFBFC4D3) else Color(0xFFA3A8BA),
        surfaceDim = bg,
        surfaceBright = washed(topBase, p, 0.24f, t),
        surfaceContainerLowest = bg,
        surfaceContainerLow = washed(lowBase, p, 0.14f, t),
        surfaceContainer = washed(midBase, p, 0.18f, t),
        surfaceContainerHigh = washed(highBase, p, 0.22f, t),
        surfaceContainerHighest = washed(topBase, p, 0.26f, t),
        outline = if (material3Ui) Color(0x55FFFFFF) else Color(0x4DFFFFFF),
        outlineVariant = if (material3Ui) Color(0x2EFFFFFF) else Color(0x1FFFFFFF),
        inverseSurface = Color(0xFFF1F2F6),
        inverseOnSurface = Color(0xFF030303),
        error = Color(0xFFFF6E6E),
        onError = Color.Black
    )
}

// Mixtape light: white canvas, cool grey slabs
private val PulseLightColorScheme = lightColorScheme(
    primary = MixtapeCobalt,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE3FF),
    onPrimaryContainer = Color(0xFF0E1A5C),
    secondary = Color(0xFF5B6072),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3E6F0),
    onSecondaryContainer = Color(0xFF0B0D14),
    tertiary = Color(0xFF065FD4),
    onTertiary = Color.White,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color.White,
    onSurface = Color.Black,
    surfaceVariant = Color(0xFFF0F2F7),
    onSurfaceVariant = Color(0xFF5B6072),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8F9FC),
    surfaceContainer = Color(0xFFF0F2F7),
    surfaceContainerHigh = Color(0xFFE6E9F1),
    surfaceContainerHighest = Color(0xFFDCE0EA),
    outline = Color(0xFFC6CAD6),
    outlineVariant = Color(0xFFE3E6EE)
)

// Radii follow hierarchy: small covers 12, controls 14, slabs 20, hero and sheets 28 (pills are CircleShape).
val PulseShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/** Material 3 Expressive playful organic container hierarchy with deeper squircle curvature. */
val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun PulseTubeTheme(
    themeMode: String = "AMOLED",
    paletteName: String = DefaultPaletteName,
    useBoldFonts: Boolean = true,
    /** Colour of the cover that is playing; null = no song colouring (nothing playing, or turned off). */
    songAccent: Color? = null,
    material3Ui: Boolean = false,
    content: @Composable () -> Unit
) {
    // "Electric Carmine" was the old default: it keeps meaning red. Unknown names fall back to the brand cobalt.
    val palettePrimaryTarget = if (paletteName == "Electric Carmine") Color(0xFFFF0000) else (PresetPalettes[paletteName] ?: MixtapeCobalt)
    // Picking another theme colour FLOWS into place: every tint that follows the primary (buttons, chips, glows,
    // the avatar ring) glides from the old colour to the new one instead of snapping. Only runs when the choice
    // changes, so it costs nothing while the colour is at rest.
    val palettePrimary by animateColorAsState(
        targetValue = palettePrimaryTarget,
        animationSpec = tween(durationMillis = 650, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "theme_palette_primary"
    )
    // Apply settled primary & tint directly to MaterialTheme so root recomposes once cleanly instead of
    // animating every composable in the entire tree on every frame during playback start (long fades stay in drawBehind).
    val primaryColor = songAccent ?: palettePrimary
    val tintAmount = if (songAccent != null) 1f else 0f
    val isSystemDark = isSystemInDarkTheme()

    val useDarkTheme = when (themeMode) {
        "Light" -> false
        "Dark", "AMOLED", "Pure Black" -> true
        else -> isSystemDark
    }

    val isPureBlack = themeMode == "AMOLED" || themeMode == "Pure Black" || (themeMode == "System" && isSystemDark) || (themeMode == "Dynamic" && isSystemDark)
    val colorScheme = if (useDarkTheme) {
        buildDarkColorScheme(primaryColor, isPureBlack, tint = tintAmount, material3Ui = material3Ui)
    } else {
        PulseLightColorScheme.copy(
            primary = primaryColor,
            onPrimary = if (primaryColor.luminance() > 0.55f) Color.Black else Color.White,
            primaryContainer = if (material3Ui) lerp(Color(0xFFDDE3FF), primaryColor, 0.35f) else PulseLightColorScheme.primaryContainer,
            secondaryContainer = if (material3Ui) lerp(Color(0xFFE3E6F0), primaryColor, if (tintAmount > 0f) 0.22f else 0f) else PulseLightColorScheme.secondaryContainer
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !useDarkTheme
                    isAppearanceLightNavigationBars = !useDarkTheme
                }
            }
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalAppThemePrimary provides palettePrimary
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = getPulseTypography(useBoldFonts = useBoldFonts, material3Ui = material3Ui),
            shapes = if (material3Ui) ExpressiveShapes else PulseShapes,
            content = content
        )
    }
}
