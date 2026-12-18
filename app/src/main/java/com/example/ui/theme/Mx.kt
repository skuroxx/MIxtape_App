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
import androidx.compose.ui.unit.dp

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

/** Corner radii follow hierarchy: the bigger and more important the surface, the rounder it is. */
object MxShape {
    /** Small album art in lists and rows. */
    val cover = RoundedCornerShape(12.dp)

    /** Cover art on shelves and grids. */
    val coverLarge = RoundedCornerShape(18.dp)

    /** Text fields and non-pill buttons. */
    val control = RoundedCornerShape(16.dp)

    /** Grouped content surfaces. */
    val slab = RoundedCornerShape(22.dp)

    /** Hero cards. */
    val hero = RoundedCornerShape(30.dp)

    /** Chips, buttons, icon buttons. */
    val pill = CircleShape

    /** M3 Expressive bottom sheets: extra-large (32dp) top corners. */
    val sheet = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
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

/** Spacing scale (dp). */
object MxSpace {
    /** Left/right screen margin. */
    val gutter = 20.dp

    /** Space between neighbouring cards or covers. */
    val gap = 12.dp

    /** Space above a section heading. */
    val section = 26.dp
}
