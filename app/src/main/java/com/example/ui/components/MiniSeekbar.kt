package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.PlaybackState
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private fun PlaybackState.fraction(): Float =
    if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

/** The live state as a [State], so position ticks only redraw the bar and never recompose the mini player. */
@Composable
private fun liveState(live: StateFlow<PlaybackState>?, fallback: PlaybackState): State<PlaybackState> =
    live?.collectAsState() ?: rememberUpdatedState(fallback)

/**
 * Material 3 wavy progress bent around the cover: the played part is a wave, the rest a thin plain track.
 * [half] draws only the artwork's outer side, filling from the bottom up; otherwise a full turn from 12 o'clock.
 */
@Composable
fun MiniRingProgress(
    half: Boolean,
    live: StateFlow<PlaybackState>?,
    playbackState: PlaybackState,
    color: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    val state = liveState(live, playbackState)
    // the wave only travels while music plays and motion is wanted
    val moving = playbackState.isPlaying && !com.example.ui.theme.LocalLightweightEffects.current &&
        rememberMotionAllowed()
    val phase: State<Float> = if (moving) {
        rememberInfiniteTransition(label = "mini_ring").animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
            label = "mini_ring_phase"
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    val path = remember { Path() }
    Canvas(modifier.testTag(if (half) "mini_seek_half_ring" else "mini_seek_ring")) {
        val width = 3.dp.toPx()
        val amplitude = 1.5.dp.toPx()
        val radius = size.minDimension / 2f - width / 2f - amplitude - 1.dp.toPx()
        if (radius <= 0f) return@Canvas
        val start = if (half) 90f else -90f
        val total = if (half) 180f else 360f
        val played = total * state.value.fraction()
        // a whole number of waves per turn, about 14 dp each, so a full ring closes without a kink
        val waves = (2 * PI * radius / 14.dp.toPx()).roundToInt().coerceAtLeast(6)

        val gap = 7f
        val restStart = if (played > 0f) played + gap else 0f
        val restEnd = if (half || played <= 0f) total else total - gap
        if (restEnd > restStart) {
            drawArc(
                color = trackColor,
                startAngle = start + restStart,
                sweepAngle = restEnd - restStart,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
                style = Stroke(width, cap = StrokeCap.Round)
            )
        }
        if (played <= 0f) return@Canvas
        path.rewind()
        var degrees = 0f
        while (true) {
            val angle = (start + degrees) * (PI / 180.0).toFloat()
            val r = radius + amplitude * sin(waves * angle - phase.value)
            val x = center.x + r * cos(angle)
            val y = center.y + r * sin(angle)
            if (degrees == 0f) path.moveTo(x, y) else path.lineTo(x, y)
            if (degrees >= played) break
            degrees = minOf(degrees + 3f, played)
        }
        drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round))
    }
}

/** The usual straight bar along the bottom of the mini player. Tap or drag it to seek. */
@Composable
fun MiniLineSeekbar(
    live: StateFlow<PlaybackState>?,
    playbackState: PlaybackState,
    color: Color,
    trackColor: Color,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val state = liveState(live, playbackState)
    val currentSeek by rememberUpdatedState(onSeek)
    // below zero = not being dragged
    var drag by remember(playbackState.currentTrack?.videoId) { mutableFloatStateOf(-1f) }
    fun seek(fraction: Float) {
        val duration = state.value.durationMs
        if (duration > 0L) currentSeek((duration * fraction).toLong())
    }
    Box(
        modifier
            .height(12.dp)
            .testTag("mini_seek_line")
            .pointerInput(Unit) { detectTapGestures { seek((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { if (drag >= 0f) seek(drag); drag = -1f },
                    onDragCancel = { drag = -1f }
                ) { change, _ ->
                    change.consume()
                    drag = (change.position.x / size.width).coerceIn(0f, 1f)
                }
            }
    ) {
        Canvas(Modifier.matchParentSize()) {
            val width = 3.dp.toPx()
            val y = size.height - 4.dp.toPx()
            val x = size.width * (if (drag >= 0f) drag else state.value.fraction())
            drawLine(trackColor, Offset(0f, y), Offset(size.width, y), width, StrokeCap.Round)
            if (x > 0f) drawLine(color, Offset(0f, y), Offset(x, y), width, StrokeCap.Round)
            if (drag >= 0f) drawCircle(color, 4.dp.toPx(), Offset(x, y))
        }
    }
}
