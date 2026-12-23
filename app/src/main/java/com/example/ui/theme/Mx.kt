package com.example.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Mixtape design tokens, the one place screens read from instead of hard-coding hex values.
 *
 * Colours are resolved from [MaterialTheme.colorScheme] at call time, so they follow the theme mode (dark / AMOLED /
 * light), the palette, and the tint of the song that is playing, without any screen knowing about those settings.
 */
object Mx {
    // ---- text -------------------------------------------------------------------------------
    /** Primary text and icons. */
    val ink: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onBackground

    /** Secondary text: artists, descriptions, inactive icons. */
    val mist: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant

    /** Tertiary text: hints, placeholders, disabled. */
    val fog: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.66f)

    /**
     * The brand colour for small text and icons. Raw cobalt on black is only about 4:1, so on dark themes it is
     * lightened to reach roughly 8:1. Use `colorScheme.primary` itself for fills.
     */
    val accentText: Color
        @Composable @ReadOnlyComposable get() {
            val scheme = MaterialTheme.colorScheme
            return if (scheme.background.luminance() < 0.5f) lerp(scheme.primary, Color.White, 0.4f) else scheme.primary
        }

    // ---- surfaces (flat, tonal: depth comes from lightness, never from shadows) ---------------
    /** Grouped content: list pages, cards. */
    val slab: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainer

    /** Controls sitting on the canvas or on a slab: chips, search field, icon buttons. */
    val slabHigh: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerHigh

    /** Pressed / selected state of a control that already sits on a slabHigh. */
    val slabTop: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerHighest

    /** One-pixel separators and outlines. */
    val hairline: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)

    /** Destructive actions (delete, remove). */
    val danger: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.error
}

/**
 * Corner radii follow hierarchy: the bigger and more important the surface, the rounder it is.
 * The whole scale sits between 12 and 24 dp (steps of 4): cover 12, control 16, coverLarge 16, slab 20, hero and
 * sheet 24. Pills are fully round.
 */
object MxShape {
    /** Small controls. */
    val small = RoundedCornerShape(8.dp)

    /** Compact surfaces. */
    val compact = RoundedCornerShape(12.dp)

    /** Small album art in lists and rows. */
    val cover = RoundedCornerShape(12.dp)

    /** Cover art on shelves and grids. */
    val coverLarge = RoundedCornerShape(16.dp)

    /** Text fields and non-pill buttons. */
    val control = RoundedCornerShape(16.dp)

    /** Grouped content surfaces. */
    val slab = RoundedCornerShape(20.dp)

    /** Hero cards. */
    val hero = RoundedCornerShape(24.dp)

    /** Chips, buttons, icon buttons. */
    val pill = CircleShape

    /** Bottom sheets: 24 dp top corners, the top of the scale. */
    val sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
}

/** M3 Expressive sheet drag handle: a wider, softer pill with more room around it. */
@Composable
fun MxSheetHandle() {
    androidx.compose.foundation.layout.Box(
        modifier = androidx.compose.ui.Modifier
            .padding(top = 14.dp, bottom = 10.dp)
            .size(width = 44.dp, height = 5.dp)
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f), CircleShape)
    )
}

/** Spacing scale (dp): everything is a multiple of 4, and most gaps are 8, 16 or 24. */
object MxSpace {
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp

    /** Left/right screen margin. */
    val gutter = 20.dp

    /** Space between neighbouring cards or covers. */
    val gap = 12.dp

    /** Space above a section heading. */
    val section = 24.dp

    val xl = 32.dp
    val xxl = 40.dp
}

/**
 * The type scale: screen title 28 to 32 sp, section 20, primary 16, secondary 14, metadata 12. These are styles only;
 * the caller picks the colour ([Mx.ink], [Mx.mist], [Mx.fog]). Weights stay at Medium / SemiBold: bold is kept for
 * screen titles so headings stand out without everything being heavy.
 */
object MxType {
    val screenTitle: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.headlineLarge.copy(
            fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp
        )

    val section: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.titleLarge.copy(
            fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp
        )

    val primary: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.bodyLarge.copy(
            fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium
        )

    val secondary: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.bodyMedium.copy(
            fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal
        )

    val meta: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.labelMedium.copy(
            fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.2.sp
        )
}
