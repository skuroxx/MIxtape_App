package com.example.lyrics.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Instrumental break indicator, matched to Apple Music's intro dots:
 * three uniform left-aligned dots (0.44em, 0.24em apart) that stay still without waving and fill cleanly
 * left-to-right in brightness (`0.28 -> 1.0`), then fade and collapse their vertical space when the break ends.
 *
 * @param fontSize the lyric font size in dp; all dimensions are in em of that size, like the web.
 */
@Composable
fun InstrumentalBreakDots(
    progress: Float,
    isActive: Boolean,
    isEnding: Boolean,
    fontSize: Dp,
    modifier: Modifier = Modifier
) {
    val springLike = CubicBezierEasing(0.34f, 1.4f, 0.5f, 1f)
    val isShown = isActive && !isEnding
    val containerScale by animateFloatAsState(
        targetValue = when {
            isEnding -> 0.86f
            isActive -> 1f
            else -> 0.86f
        },
        animationSpec = tween(if (isEnding) 360 else 420, easing = if (isEnding) FastOutSlowInEasing else springLike),
        label = "break_scale"
    )
    val containerAlpha by animateFloatAsState(
        targetValue = if (isShown) 1f else 0f,
        animationSpec = tween(if (isEnding) 360 else 320, easing = FastOutSlowInEasing),
        label = "break_alpha"
    )

    val boxHeight by animateDpAsState(
        targetValue = if (isShown) fontSize * 2.2f else 0.dp,
        animationSpec = tween(
            durationMillis = if (isShown) 360 else 420,
            easing = FastOutSlowInEasing
        ),
        label = "break_height"
    )

    val dotSize = fontSize * 0.44f
    val gap = fontSize * 0.24f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(boxHeight)
            .clipToBounds(),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier
                .padding(start = fontSize * 0.1f)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    scaleX = containerScale
                    scaleY = containerScale
                    alpha = containerAlpha.coerceIn(0f, 1f)
                },
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(3) { k ->
                // Equal-size dots filling smoothly left-to-right (zero waving/bobbing).
                val df = if (isActive) (progress * 3f - k).coerceIn(0f, 1f) else 0f
                val ink = com.example.ui.theme.playerInk
                Canvas(modifier = Modifier.size(dotSize)) {
                    drawCircle(
                        color = ink.copy(alpha = 0.28f + df * 0.72f),
                        radius = size.minDimension / 2f
                    )
                }
            }
        }
    }
}
