package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * The app's loading animation:
 * - [contained] = true: Material 3 Expressive ContainedLoadingIndicator (morphing scalloped flower inside a filled circle)
 * - [alwaysWavy] or Material 3 Expressive mode: Material 3 Expressive CircularWavyProgressIndicator (thick wavy arc + track)
 * - Classic/Fallback: standard Material 3 indeterminate CircularProgressIndicator.
 */
@Composable
fun WavyLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    strokeWidth: Dp = 2.5.dp,
    alwaysWavy: Boolean = false,
    contained: Boolean = !alwaysWavy,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer
) {
    when {
        contained -> ContainedMorphingIndicator(
            modifier = modifier.size(size),
            containerColor = containerColor,
            shapeColor = contentColor
        )
        alwaysWavy || com.example.ui.theme.LocalMaterial3Ui.current -> WavyRing(
            modifier = modifier.size(size),
            color = color,
            trackColor = color.copy(alpha = 0.24f)
        )
        else -> CircularProgressIndicator(
            modifier = modifier.size(size),
            color = color,
            strokeWidth = strokeWidth,
            trackColor = Color.Transparent
        )
    }
}

/**
 * Material 3 Expressive ContainedLoadingIndicator: a filled circular badge housing a smooth
 * rotating/morphing multi-lobed flower shape (Variant #2).
 */
@Composable
private fun ContainedMorphingIndicator(
    modifier: Modifier,
    containerColor: Color,
    shapeColor: Color
) {
    val transition = rememberInfiniteTransition(label = "m3_contained_loader")
    val rotationRad = transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "contained_rot"
    )
    val morph = transition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.17f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "contained_morph"
    )
    val path = remember { Path() }
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize(0.68f)) {
            val minDim = size.minDimension
            if (minDim <= 2f) return@Canvas
            val meanR = minDim * 0.41f
            val amp = morph.value
            val lobes = 9f
            val rot = rotationRad.value
            val steps = 120
            path.reset()
            for (i in 0..steps) {
                val theta = (i.toFloat() / steps.toFloat()) * (2.0 * Math.PI).toFloat()
                val r = meanR * (1f + amp * cos(lobes * (theta - rot)))
                val x = center.x + r * cos(theta)
                val y = center.y + r * sin(theta)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path = path, color = shapeColor, style = Fill)
        }
    }
}

/**
 * Material 3 Expressive circular wavy loader matching Android's `CircularWavyProgressIndicator`:
 * - Active rotating/sweeping wavy arc with round caps and traveling sinusoidal lobes
 * - Smooth circular track behind the inactive portion with crisp symmetric end gaps
 */
@Composable
private fun WavyRing(
    modifier: Modifier,
    color: Color,
    trackColor: Color
) {
    val transition = rememberInfiniteTransition(label = "m3_wavy_ring")
    val baseRotation = transition.animateFloat(
        initialValue = 0f,
        targetValue = 720f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavy_base_rot"
    )
    val sweepFraction = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "wavy_sweep_frac"
    )
    val wavePhase = transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavy_wave_phase"
    )

    val path = remember { Path() }
    Canvas(modifier) {
        val minDim = size.minDimension
        if (minDim <= 2f) return@Canvas

        val strokePx = (minDim * 0.145f).coerceIn(2.8f * density, 7.2.dp.toPx())
        val amp = (strokePx * 0.62f).coerceAtMost(minDim * 0.085f)
        val baseR = (minDim / 2f) - strokePx * 0.65f - amp
        if (baseR <= 2f) return@Canvas

        // Material 3 Expressive CircularWavyProgressIndicator (Variant #3)
        val sweepDeg = 72f + 168f * sweepFraction.value
        val startDeg = baseRotation.value - sweepDeg * 0.5f
        val startRad = Math.toRadians(startDeg.toDouble()).toFloat()
        val sweepRad = Math.toRadians(sweepDeg.toDouble()).toFloat()

        val lobes = 8f
        val steps = 110
        path.reset()
        for (i in 0..steps) {
            val u = i / steps.toFloat()
            val a = startRad + u * sweepRad
            // Gentle taper on the outermost 6% so rounded stroke caps align cleanly with the track radius.
            val tipEnvelope = (minOf(u, 1f - u) / 0.06f).coerceIn(0f, 1f)
            val r = baseR + amp * tipEnvelope * sin(lobes * a - wavePhase.value)
            val x = center.x + r * cos(a)
            val y = center.y + r * sin(a)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }

        val strokeStyle = Stroke(
            width = strokePx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )

        // Smooth circular inactive track with symmetric gap around both rounded ends of the wavy arc.
        val capGapDeg = Math.toDegrees(((strokePx * 1.55f) / baseR).toDouble()).toFloat()
        val trackSweep = 360f - sweepDeg - capGapDeg * 2f
        if (trackSweep > 4f) {
            drawArc(
                color = trackColor,
                startAngle = startDeg + sweepDeg + capGapDeg,
                sweepAngle = trackSweep,
                useCenter = false,
                topLeft = Offset(center.x - baseR, center.y - baseR),
                size = Size(baseR * 2f, baseR * 2f),
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }

        drawPath(
            path = path,
            color = color,
            style = strokeStyle
        )
    }
}

/** "Searching songs..." placeholder shown while search results load — always showcases the M3 Expressive wavy ring. */
@Composable
fun WavySearchLoading(modifier: Modifier = Modifier, label: String = "Searching songs\u2026") {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 40.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        WavyLoadingIndicator(size = 56.dp, contained = true, alwaysWavy = true)
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

/** Full-area centered loader for screens that have no layout to show a skeleton of. */
@Composable
fun WavyLoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        WavyLoadingIndicator(size = 56.dp, contained = true, alwaysWavy = true)
    }
}
