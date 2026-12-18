package com.example.lyrics.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Lyrics loading animation: italic chrome "MIX TAPE." with a light glint sweeping across it, two glass-tube
 * orbit rings and glass bubbles circling the title (behind it on the far side of each ring, in front of it on the
 * near side), twinkling sparkles and a soft glow that tints itself with [accentColor].
 *
 * Everything is drawn natively (no GIF / video): crisp at any size, 60 fps, a few draw calls per frame, and the
 * animation clock is only read while drawing, so nothing recomposes per frame.
 */
@Composable
fun LyricsLoadingSkeleton(
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "lyrics_loading_chrome")
    // One master clock 0..1. Every motion is an INTEGER number of turns per master cycle, so the loop is seamless.
    val master = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(MASTER_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "master"
    )

    val accent = accentColor.copy(alpha = 1f)
    val glowColor = remember(accent) { lerp(Color(0xFF9650BE), accent, 0.35f) }
    val captionColor = remember(accent) { lerp(Color(0xFFE2A9F0), accent, 0.30f) }
    val sparkles = remember {
        val rnd = Random(7)
        List(22) { Sparkle(0.08f + 0.84f * rnd.nextFloat(), 0.10f + 0.80f * rnd.nextFloat(), 0.6f + 1.4f * rnd.nextFloat(), rnd.nextFloat()) }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val stageW = minOf(maxWidth * 0.96f, maxHeight * 0.96f * STAGE_ASPECT)
        val stageH = stageW / STAGE_ASPECT
        val density = LocalDensity.current
        val stagePx = with(density) { stageW.toPx() }

        Box(modifier = Modifier.size(stageW, stageH), contentAlignment = Alignment.Center) {
            // ---- back layer: glow, sparkles, far half of the rings, bubbles behind the title
            Canvas(Modifier.fillMaxSize()) {
                val m = master.value
                drawGlow(m, glowColor)
                drawSparkles(m, sparkles)
                val wob = WOBBLE_DEG * sin(2f * PI.toFloat() * m * 2f)
                RINGS.forEachIndexed { i, r -> drawRingHalf(r, if (i == 0) wob else -wob, front = false) }
                drawBubbles(m, wob, front = false)
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ChromeTitle(stagePx = stagePx, master = master)
                Spacer(Modifier.height(stageW * 0.004f))
                BasicText(
                    text = "SYNCING REAL-TIME LYRICS",
                    style = TextStyle(
                        color = captionColor,
                        fontSize = with(density) { (stagePx * 0.021f).toSp() },
                        letterSpacing = with(density) { (stagePx * 0.0042f).toSp() },
                        fontWeight = FontWeight.SemiBold
                    ),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .wrapContentWidth(unbounded = true)
                        .graphicsLayer {
                            val ph = (master.value * 4f) % 1f
                            alpha = 0.55f + 0.40f * (0.5f + 0.5f * sin(2f * PI.toFloat() * ph))
                        }
                )
            }

            // ---- front layer: near half of the rings and bubbles in front of the title
            Canvas(Modifier.fillMaxSize()) {
                val m = master.value
                val wob = WOBBLE_DEG * sin(2f * PI.toFloat() * m * 2f)
                RINGS.forEachIndexed { i, r -> drawRingHalf(r, if (i == 0) wob else -wob, front = true) }
                drawBubbles(m, wob, front = true)
            }
        }
    }
}

/** The chrome title. The glint is a white band clipped to the letters (SrcAtop) plus a small star drawn over it. */
@Composable
private fun ChromeTitle(stagePx: Float, master: androidx.compose.runtime.State<Float>) {
    val density = LocalDensity.current
    Box(contentAlignment = Alignment.Center) {
        BasicText(
            text = "MIX TAPE.",
            style = TextStyle(
                brush = CHROME,
                fontSize = with(density) { (stagePx * 0.150f).toSp() },
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                letterSpacing = with(density) { (-stagePx * 0.003f).toSp() },
                shadow = Shadow(Color(0xB3140A28), Offset(0f, stagePx * 0.006f), stagePx * 0.02f)
            ),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .wrapContentWidth(unbounded = true)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val g = glint(master.value)
                    if (g.intensity > 0.01f) {
                        val tw = size.width
                        val gx = g.x(tw)
                        drawRect(
                            brush = Brush.horizontalGradient(
                                0f to Color.White.copy(alpha = 0f),
                                0.5f to Color.White.copy(alpha = 0.9f * g.intensity),
                                1f to Color.White.copy(alpha = 0f),
                                startX = gx - 0.14f * tw,
                                endX = gx + 0.14f * tw
                            ),
                            blendMode = BlendMode.SrcAtop
                        )
                    }
                }
        )
        Canvas(Modifier.matchParentSize()) {
            val g = glint(master.value)
            if (g.intensity <= 0.01f) return@Canvas
            val c = Offset(g.x(size.width), size.height / 2f)
            val len = stagePx * 0.10f
            val strokeW = max(1f, stagePx * 0.0022f)
            drawCircle(
                brush = Brush.radialGradient(
                    0f to Color.White.copy(alpha = 0.70f * g.intensity),
                    1f to Color.White.copy(alpha = 0f),
                    center = c, radius = stagePx * 0.09f
                ),
                radius = stagePx * 0.09f, center = c
            )
            drawLine(
                brush = Brush.horizontalGradient(
                    0f to Color.White.copy(alpha = 0f), 0.5f to Color.White.copy(alpha = g.intensity), 1f to Color.White.copy(alpha = 0f),
                    startX = c.x - len, endX = c.x + len
                ),
                start = Offset(c.x - len, c.y), end = Offset(c.x + len, c.y), strokeWidth = strokeW
            )
            drawLine(
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0f), 0.5f to Color.White.copy(alpha = g.intensity), 1f to Color.White.copy(alpha = 0f),
                    startY = c.y - len * 0.6f, endY = c.y + len * 0.6f
                ),
                start = Offset(c.x, c.y - len * 0.6f), end = Offset(c.x, c.y + len * 0.6f), strokeWidth = strokeW
            )
        }
    }
}

// ------------------------------------------------------------------------------------------------ constants

private const val MASTER_MS = 14_400
private const val STAGE_ASPECT = 1.06f
private const val WOBBLE_DEG = 3f

/** Chrome: light top, dark "horizon" line just under the middle, bright reflection below. Opaque on purpose. */
private val CHROME = Brush.verticalGradient(
    0.00f to Color(0xFFFFFFFF),
    0.28f to Color(0xFFC9D1E0),
    0.47f to Color(0xFF5D6784),
    0.52f to Color(0xFF1B2035),
    0.56f to Color(0xFF8E9BB8),
    0.78f to Color(0xFFD8DEEA),
    1.00f to Color(0xFFF2F5FA)
)

/** [rx], [ry] are fractions of the stage width. */
private class RingSpec(val rx: Float, val ry: Float, val rotDeg: Float)

/** [turns] = whole orbits per master cycle (negative = other direction); [r] in 1/720 of the stage width. */
private class BubbleSpec(val ring: Int, val phase: Float, val turns: Int, val r: Float)

private class Sparkle(val x: Float, val y: Float, val r: Float, val phase: Float)

private val RINGS = listOf(RingSpec(0.47f, 0.27f, -16f), RingSpec(0.44f, 0.20f, 24f))

private val BUBBLES = listOf(
    BubbleSpec(0, 0.05f, 2, 26f), BubbleSpec(0, 0.30f, 2, 16f), BubbleSpec(0, 0.52f, 3, 21f),
    BubbleSpec(0, 0.78f, 2, 12f), BubbleSpec(0, 0.90f, 3, 9f),
    BubbleSpec(1, 0.12f, -3, 23f), BubbleSpec(1, 0.40f, -2, 14f), BubbleSpec(1, 0.66f, -3, 28f),
    BubbleSpec(1, 0.88f, -2, 10f)
)

private const val TWO_PI = (2.0 * PI).toFloat()

// ------------------------------------------------------------------------------------------------ glint

private class Glint(val progress: Float, val intensity: Float) {
    /** x position inside a span of width [w]: starts a little before the left edge, ends past the right edge. */
    fun x(w: Float): Float = -0.1f * w + progress * 1.2f * w
}

/** The glint crosses the title once every 3.6 s (4 times per master cycle) and rests for the first 15 %. */
private fun glint(master: Float): Glint {
    val ph = (master * 4f) % 1f
    val p = ((ph - 0.15f) / 0.65f).coerceIn(0f, 1f)
    val eased = p * p * (3f - 2f * p)
    return Glint(eased, sin(PI.toFloat() * p))
}

// ------------------------------------------------------------------------------------------------ drawing

private fun DrawScope.drawGlow(m: Float, color: Color) {
    val pulse = 0.5f + 0.5f * sin(TWO_PI * m * 4f)
    val c = Offset(size.width / 2f, size.height / 2f * 1.05f)
    drawRect(
        brush = Brush.radialGradient(
            0f to color.copy(alpha = 0.22f + 0.16f * pulse),
            1f to color.copy(alpha = 0f),
            center = c, radius = size.width * 0.55f
        )
    )
}

private fun DrawScope.drawSparkles(m: Float, sparkles: List<Sparkle>) {
    val k = size.width / 720f
    sparkles.forEach { s ->
        val a = 0.2f + 0.8f * max(0f, sin(TWO_PI * (m * 8f + s.phase)))
        drawCircle(Color.White.copy(alpha = a * 0.8f), radius = max(0.8f, s.r * k), center = Offset(s.x * size.width, s.y * size.height))
    }
}

private fun DrawScope.orbitPoint(r: RingSpec, rotDeg: Float, theta: Float): Offset {
    val a = (rotDeg * PI / 180.0).toFloat()
    val x = r.rx * size.width * cos(theta)
    val y = r.ry * size.width * sin(theta)
    return Offset(
        size.width / 2f + x * cos(a) - y * sin(a),
        size.height / 2f + x * sin(a) + y * cos(a)
    )
}

/** Far half (sin < 0, above the title) or near half (sin > 0, below it) of a glass tube. */
private fun DrawScope.drawRingHalf(r: RingSpec, wobbleDeg: Float, front: Boolean) {
    val start = if (front) 0f else PI.toFloat()
    val path = Path()
    val steps = 48
    for (i in 0..steps) {
        val p = orbitPoint(r, r.rotDeg + wobbleDeg, start + PI.toFloat() * i / steps)
        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
    }
    val k = size.width / 720f
    val far = if (front) 1f else 0.7f
    // soft outer glow, glass body, bright edge
    drawPath(path, Color(0xFFE1E8F5).copy(alpha = 0.09f * far), style = Stroke(13f * k, cap = StrokeCap.Round))
    drawPath(path, Color(0xFFE1E8F5).copy(alpha = 0.55f * far), style = Stroke(max(1.5f, 5f * k), cap = StrokeCap.Round))
    drawPath(path, Color(0xFFE1E8F5).copy(alpha = 0.90f * far), style = Stroke(max(1f, 1.6f * k), cap = StrokeCap.Round))
}

private fun DrawScope.drawBubbles(m: Float, wobbleDeg: Float, front: Boolean) {
    val k = size.width / 720f
    BUBBLES.forEach { b ->
        val ring = RINGS[b.ring]
        val theta = TWO_PI * (b.phase + b.turns * m)
        val depth = sin(theta)
        if ((depth >= 0f) != front) return@forEach
        val wob = if (b.ring == 0) wobbleDeg else -wobbleDeg
        val c = orbitPoint(ring, ring.rotDeg + wob, theta)
        drawGlassBubble(c, b.r * k * (0.8f + 0.3f * depth))
    }
}

/** A glass sphere: clear centre, bright rim, a faint pink refraction low-right and a specular dot top-left. */
private fun DrawScope.drawGlassBubble(c: Offset, r: Float) {
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.05f),
            0.7f to Color(0xFFC8D2FF).copy(alpha = 0.10f),
            1f to Color.White.copy(alpha = 0.55f),
            center = c, radius = r
        ),
        radius = r, center = c
    )
    drawCircle(Color.White.copy(alpha = 0.6f), radius = r, center = c, style = Stroke(max(1f, r * 0.11f)))
    val tintC = Offset(c.x + r * 0.35f, c.y + r * 0.40f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color(0xFFFFAAE6).copy(alpha = 0.28f),
            1f to Color(0xFFFFAAE6).copy(alpha = 0f),
            center = tintC, radius = r * 0.8f
        ),
        radius = r, center = c
    )
    val specC = Offset(c.x - r * 0.38f, c.y - r * 0.42f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.95f),
            1f to Color.White.copy(alpha = 0f),
            center = specC, radius = r * 0.34f
        ),
        radius = r * 0.34f, center = specC
    )
}
