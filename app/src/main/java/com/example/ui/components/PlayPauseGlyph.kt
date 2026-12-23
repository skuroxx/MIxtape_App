package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A bare play / pause glyph with no disc behind it, the way Apple Music draws it.
 *
 * It is drawn rather than taken from an icon set so its alignment is exact: a triangle placed by its bounding box
 * looks pushed to the left (its weight is at the flat edge), so the play triangle is positioned so that its OPTICAL
 * centre sits on the centre of the glyph; see [GlyphGeometry]. The pause bars are symmetric and need no correction.
 */
@Composable
fun PlayPauseGlyph(
    isPlaying: Boolean,
    color: Color,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp
) {
    Canvas(modifier = modifier.size(size).semantics { this.contentDescription = contentDescription }) {
        val s = this.size.minDimension
        if (isPlaying) {
            val g = GlyphGeometry.pause(s)
            for (x in listOf(g.leftBarX, g.rightBarX)) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, g.barTop),
                    size = Size(g.barWidth, g.barHeight),
                    cornerRadius = CornerRadius(g.barRadius, g.barRadius)
                )
            }
        } else {
            val g = GlyphGeometry.play(s)
            val path = Path().apply {
                moveTo(g.leftX, g.topY)
                lineTo(g.leftX, g.bottomY)
                lineTo(g.tipX, (g.topY + g.bottomY) / 2f)
                close()
            }
            // fill + a round-joined stroke of the same colour = a triangle with softly rounded corners
            drawPath(path, color, style = Fill)
            drawPath(path, color, style = Stroke(width = g.radius * 2f, join = StrokeJoin.Round))
        }
    }
}

/** The shapes of the glyph in pixels for a square of side `s`. Plain numbers so the alignment can be unit tested. */
internal object GlyphGeometry {
    /** Where the triangle's optical centre sits, as a share of its width from the flat edge: between the centroid (33 %) and the box centre (50 %). */
    const val OPTICAL_CENTRE = 0.42f

    data class Play(val leftX: Float, val tipX: Float, val topY: Float, val bottomY: Float, val radius: Float) {
        /** Outer extent after the corner rounding. */
        val outerLeft get() = leftX - radius
        val outerRight get() = tipX + radius
        val opticalCentreX get() = outerLeft + OPTICAL_CENTRE * (outerRight - outerLeft)
    }

    data class Pause(
        val leftBarX: Float,
        val rightBarX: Float,
        val barTop: Float,
        val barWidth: Float,
        val barHeight: Float,
        val barRadius: Float
    )

    fun play(s: Float): Play {
        val radius = 0.075f * s
        val innerWidth = 0.433f * s          // the inner triangle is equilateral; the rounding adds `radius` on every side
        val innerHeight = 0.50f * s
        val outerWidth = innerWidth + 2f * radius
        val outerLeft = 0.5f * s - OPTICAL_CENTRE * outerWidth
        val leftX = outerLeft + radius
        val cy = 0.5f * s
        return Play(
            leftX = leftX,
            tipX = leftX + innerWidth,
            topY = cy - innerHeight / 2f,
            bottomY = cy + innerHeight / 2f,
            radius = radius
        )
    }

    fun pause(s: Float): Pause {
        val barWidth = 0.17f * s
        val gap = 0.16f * s
        val barHeight = 0.62f * s
        val left = 0.5f * s - gap / 2f - barWidth
        return Pause(
            leftBarX = left,
            rightBarX = 0.5f * s + gap / 2f,
            barTop = (s - barHeight) / 2f,
            barWidth = barWidth,
            barHeight = barHeight,
            barRadius = 0.045f * s
        )
    }
}
