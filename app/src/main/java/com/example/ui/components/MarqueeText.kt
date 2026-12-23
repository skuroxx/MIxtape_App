package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

/**
 * One line of text that fits its row when it can, and glides across it when it cannot.
 *
 * The text is measured on its own against the width of the row, so the decision "does this need to scroll?" never
 * depends on the marquee itself (a marquee gives its child unlimited width, which would make an overflow check
 * flip on and off). Short text is drawn as a plain, static Text. Long text scrolls, starting after a short pause,
 * and fades out on the right edge so it never looks chopped. With animations switched off in system settings
 * the long text falls back to the usual "…" ellipsis.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MarqueeText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    fadeEdge: Dp = 16.dp,
    velocity: Dp = 36.dp,
    initialDelayMillis: Int = 1_800
) {
    val resolved = remember(style, fontSize, fontWeight) {
        style.copy(
            fontSize = if (fontSize != TextUnit.Unspecified) fontSize else style.fontSize,
            fontWeight = fontWeight ?: style.fontWeight
        )
    }
    val measurer = rememberTextMeasurer()
    val motionAllowed = rememberMotionAllowed()
    val naturalWidthPx = remember(text, resolved) {
        measurer.measure(
            text = text,
            style = resolved,
            overflow = TextOverflow.Clip,
            softWrap = false,
            maxLines = 1
        ).size.width
    }
    BoxWithConstraints(modifier = modifier) {
        val available = constraints.maxWidth
        val overflows = available != androidx.compose.ui.unit.Constraints.Infinity && naturalWidthPx > available
        if (overflows && motionAllowed) {
            val fadePx = with(androidx.compose.ui.platform.LocalDensity.current) { fadeEdge.toPx() }
            // The left edge only fades once the text has started to move, so a title at rest keeps its first letter solid.
            var running by remember(text) { mutableStateOf(false) }
            LaunchedEffect(text) { running = false; delay(initialDelayMillis.toLong()); running = true }
            val leftFade by animateFloatAsState(if (running) 1f else 0f, tween(300), label = "marqueeLeftFade")
            Text(
                text = text,
                color = color,
                style = resolved,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                modifier = Modifier
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        // soft edges: the text melts away instead of being cut (left edge only while it scrolls)
                        val start = (size.width - fadePx).coerceAtLeast(0f)
                        val leftEnd = (fadePx * leftFade).coerceAtMost(start)
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0f to (if (leftFade > 0f) Color.Transparent else Color.Black),
                                    (leftEnd / size.width).coerceIn(0f, 1f) to Color.Black,
                                    (start / size.width).coerceIn(0f, 1f) to Color.Black,
                                    1f to Color.Transparent
                                ),
                                startX = 0f,
                                endX = size.width
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
                    .basicMarquee(
                        iterations = Int.MAX_VALUE,
                        initialDelayMillis = initialDelayMillis,
                        spacing = MarqueeSpacing(32.dp),
                        velocity = velocity
                    )
            )
        } else {
            Text(
                text = text,
                color = color,
                style = resolved,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
