package com.example.ui.components

import kotlinx.coroutines.ensureActive
import com.example.ui.theme.playerInk
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.composed
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.max
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.sin

/**
 * "Liquid glass" surface in the SimpMusic / iOS style: a translucent tinted body, a bright specular sheen along
 * the top edge and a light rim that fades around the shape.
 *
 * Compose has no backdrop-filter, so this is a translucent layer. Over the blurred cover that
 * [PlayerBackdrop] draws, it reads as frosted glass.
 */
fun Modifier.glassSurface(
    shape: Shape,
    tint: Color = Color.Black,
    tintAlpha: Float = 0.34f,
    rimAlpha: Float = 0.32f,
    sheen: Boolean = true
): Modifier = composed {
    if (com.example.ui.theme.LocalMaterial3Ui.current) {
        val m3Fill = if (tint == Color.Black) {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f)
        } else {
            androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surfaceContainerHigh, tint, 0.22f).copy(alpha = 0.95f)
        }
        return@composed this
            .clip(shape)
            .background(m3Fill)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                shape = shape
            )
    }
    if (com.example.ui.theme.LocalSolidMaterial.current) {
        val staticFill = if (tint == Color.Black) {
            Color(0xFF1A1C22)
        } else {
            androidx.compose.ui.graphics.lerp(Color(0xFF1A1C22), tint, 0.16f)
        }
        return@composed this
            .clip(shape)
            .background(staticFill)
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.14f),
                shape = shape
            )
    }
    this
        .clip(shape)
        .background(tint.copy(alpha = tintAlpha))
        .background(
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.10f), Color.Transparent, Color.White.copy(alpha = 0.05f))
            )
        )
        .then(
            if (sheen) Modifier.drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                        startY = 0f,
                        endY = size.height * 0.45f
                    )
                )
            } else Modifier
        )
        .border(
            width = 1.dp,
            brush = Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = rimAlpha),
                    Color.White.copy(alpha = 0.05f),
                    Color.White.copy(alpha = rimAlpha * 0.6f)
                )
            ),
            shape = shape
        )
}

/** Converts a normalized seekbar position (0..1) into an exact millisecond target without Float rounding loss. */
fun computeSeekTargetMs(fraction: Float, durationMs: Long): Long {
    if (durationMs <= 0L) return 0L
    val clamped = fraction.toDouble().coerceIn(0.0, 1.0)
    return kotlin.math.round(clamped * durationMs.toDouble()).toLong().coerceIn(0L, durationMs)
}

/** Converts [positionMs] / [durationMs] into a normalized seekbar fraction (0..1) using Double precision. */
fun computeSeekFraction(positionMs: Long, durationMs: Long): Float {
    if (durationMs <= 0L) return 0f
    return (positionMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0).toFloat()
}

/**
 * Seek bar like YouTube Music's: a flat thin white track with no thumb at rest. While a finger is down the track
 * thickens and a small thumb shows. [onPreview] reports the finger position (0..1) while dragging, and
 * [onFinished] reports where the finger was lifted so the caller can seek there.
 */
@Composable
fun YtSeekBar(
    fraction: Float = 0f,
    dragging: Boolean,
    onPreview: (Float) -> Unit,
    onFinished: (Float) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = playerInk,
    inactiveColor: Color = playerInk.copy(alpha = 0.26f),
    enabled: Boolean = true,
    onCancel: () -> Unit = {},
    contentDescription: String = "Seek",
    /** Human readable position for screen readers, e.g. "1:05 of 3:40". */
    valueDescription: String? = null,
    /** Material 3 Expressive look: the played part is a travelling wave and the handle is a vertical pill. */
    wavy: Boolean = false,
    /** The wave only moves (and only costs frames) while true, e.g. while music plays; paused = it settles flat. */
    waveAnimating: Boolean = false,
    /** Optional draw-phase fraction provider so 100ms playback ticks never recompose the seek bar. */
    fractionProvider: (() -> Float)? = null,
    /** Radius of a small round handle that stays visible at rest (0 = none, the YT Music look). */
    restingThumbRadius: androidx.compose.ui.unit.Dp = 0.dp,
    /** Where the crossfade into the next song begins (0..1). Drawn as a cut in the bar; null = no cut. */
    cutFraction: Float? = null,
    /** Small picture that rides beside the handle; null = none. */
    thumbIcon: androidx.compose.ui.graphics.painter.Painter? = null
) {
    val isResumed = rememberIsResumed()
    val effectiveWaveAnimating = wavy && waveAnimating && !dragging && isResumed
    val trackHeight by animateDpAsState(if (dragging) 6.dp else if (wavy) 4.5.dp else 3.dp, label = "seek_track_h")
    val thumbRadius by animateDpAsState(restingThumbRadius, label = "seek_thumb_r")
    // Wave state is read only inside the Canvas draw lambda, so animating it never recomposes the seek bar.
    var wavePhase by remember { mutableFloatStateOf(0f) }
    val waveAmplitude by animateFloatAsState(
        if (effectiveWaveAnimating) 1f else 0f, tween(350), label = "seek_wave_amp"
    )
    LaunchedEffect(effectiveWaveAnimating) {
        if (!effectiveWaveAnimating) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            if (now - last < 32_000_000L) continue
            wavePhase = (wavePhase + (now - last) / 1_000_000_000f * WAVE_SPEED_RAD_PER_SEC) % (2f * PI.toFloat())
            last = now
        }
    }
    val wavePath = remember { Path() }
    val latestFractionProvider by rememberUpdatedState(fractionProvider)
    val latestStaticFraction by rememberUpdatedState(fraction)
    // The touch handler below is one long-running coroutine (keyed only on [enabled]). Without these, it kept calling
    // the callbacks of the FIRST composition: after the song changed it updated the previous song's drag state and
    // seeked with the previous song's duration, so scrubbing stopped following the finger / landed in the wrong place.
    val latestOnPreview by rememberUpdatedState(onPreview)
    val latestOnFinished by rememberUpdatedState(onFinished)
    val latestOnCancel by rememberUpdatedState(onCancel)

    Box(
        modifier = modifier
            .fillMaxWidth()
            // 40 dp touch area (was 32): the thin bar is easy to miss with a thumb
            .height(SEEK_TOUCH_HEIGHT)
            .semantics(mergeDescendants = true) {
                val curFrac = (latestFractionProvider?.invoke() ?: latestStaticFraction).coerceIn(0f, 1f)
                this.contentDescription = contentDescription
                stateDescription = valueDescription ?: "${(curFrac * 100f).toInt()} percent"
                progressBarRangeInfo = ProgressBarRangeInfo(curFrac, 0f..1f)
                if (enabled) {
                    // TalkBack / switch access adjust: commits a seek exactly like lifting a finger
                    setProgress { target -> latestOnFinished(target.coerceIn(0f, 1f)); true }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    var f = (down.position.x / w).coerceIn(0f, 1f)
                    var completed = false
                    try {
                        latestOnPreview(f)
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            // follow the pointer that started the gesture; a second finger must not move the seek
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            f = (change.position.x / w).coerceIn(0f, 1f)
                            if (!change.pressed) {
                                change.consume()
                                completed = true
                                break
                            }
                            latestOnPreview(f)
                            change.consume()
                        }
                    } finally {
                        if (completed) {
                            latestOnFinished(f)
                        } else {
                            latestOnCancel()
                        }
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Canvas(
            Modifier.fillMaxWidth().height(SEEK_TOUCH_HEIGHT)
                // own layer, so the cut can be cleared out of the bar and shows whatever is behind it
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val cut = cutFraction ?: return@drawWithContent
                    val gap = 4.dp.toPx()
                    drawRect(
                        Color.Black,
                        topLeft = Offset(size.width * cut - gap / 2f, 0f),
                        size = Size(gap, size.height),
                        blendMode = androidx.compose.ui.graphics.BlendMode.Clear
                    )
                }
        ) {
            val h = trackHeight.toPx()
            val currentFraction = (latestFractionProvider?.invoke() ?: latestStaticFraction).coerceIn(0f, 1f)
            val activeW = size.width * currentFraction
            if (wavy) {
                val cy = size.height / 2f
                val amp = 3.2.dp.toPx() * waveAmplitude
                val waveLen = 28.dp.toPx()
                val k = 2f * PI.toFloat() / waveLen
                // Remaining track with subtle M3 end-dot & clean gap before thumb/wave
                val trackStart = (activeW + 5.dp.toPx()).coerceAtMost(size.width)
                if (trackStart < size.width) {
                    drawLine(inactiveColor, Offset(trackStart, cy), Offset(size.width, cy), h, StrokeCap.Round)
                }
                wavePath.reset()
                val step = 2.5.dp.toPx()
                val waveEnd = (activeW - 3.dp.toPx()).coerceAtLeast(0f)
                var x = 0f
                wavePath.moveTo(0f, cy)
                while (x < waveEnd) {
                    x = (x + step).coerceAtMost(waveEnd)
                    val edge = (x / waveLen).coerceIn(0f, 1f)
                    wavePath.lineTo(x, cy + amp * edge * sin(k * x - wavePhase))
                }
                if (waveEnd > 1f) {
                    drawPath(wavePath, activeColor, style = Stroke(width = h, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                val handleW = (if (dragging) 3.5.dp else 4.dp).toPx()
                val handleH = (if (dragging) 26.dp else 20.dp).toPx()
                drawRoundRect(
                    activeColor,
                    Offset(activeW - handleW / 2f, cy - handleH / 2f),
                    Size(handleW, handleH),
                    CornerRadius(handleW / 2f)
                )
            } else {
                val y = (size.height - h) / 2f
                val corner = CornerRadius(h / 2f)
                drawRoundRect(inactiveColor, Offset(0f, y), Size(size.width, h), corner)
                drawRoundRect(activeColor, Offset(0f, y), Size(activeW, h), corner)
                if (thumbRadius > 0.dp) {
                    drawCircle(activeColor, thumbRadius.toPx(), Offset(activeW, size.height / 2f))
                }
            }
        }
        if (thumbIcon != null) {
            // a second canvas: the bar's offscreen layer would clip the part of the picture above the touch area
            Canvas(Modifier.fillMaxWidth().height(SEEK_TOUCH_HEIGHT)) {
                val x = size.width * (latestFractionProvider?.invoke() ?: latestStaticFraction).coerceIn(0f, 1f)
                val side = 24.dp.toPx()
                val gap = 4.dp.toPx()
                // ahead of the dot; near the end of the bar it moves behind it so it stays on screen
                val left = if (x + gap + side <= size.width) x + gap else x - gap - side
                translate(left, size.height / 2f - side - 1.dp.toPx()) {
                    with(thumbIcon) { draw(Size(side, side)) }
                }
            }
        }
    }
}

private const val WAVE_SPEED_RAD_PER_SEC = 4.2f
private val SEEK_TOUCH_HEIGHT = 40.dp

/**
 * Drag-to-reorder for a [LazyListState]-backed queue. The row being dragged follows the finger (see
 * [translationFor]); when its centre crosses another row, [onMove] is called with the two LAZY indices and the
 * caller reorders its data. Rows are identified by stable keys, so the drag survives the reorder.
 */
@Stable
private const val MAX_SCROLL_PX_PER_SECOND = 2200f
private const val MIN_SCROLL_PX_PER_SECOND = 300f

class QueueDragState(
    private val listState: LazyListState,
    private val onMove: (fromLazyIndex: Int, toLazyIndex: Int) -> Unit,
    private val canTarget: (lazyIndex: Int) -> Boolean,
    private val indexOfKey: (Any) -> Int = { -1 }
) {
    var draggingKey by mutableStateOf<Any?>(null)
        private set
    private var dragDelta by mutableFloatStateOf(0f)
    private var startOffset = 0
    private var itemSize = 0
    private var pendingFromIndex = -1
    private var pendingAtMs = 0L

    private fun info(key: Any?) = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    fun start(key: Any) {
        val item = info(key) ?: return
        draggingKey = key
        dragDelta = 0f
        startOffset = item.offset
        itemSize = item.size
        pendingFromIndex = -1
    }

    fun dragBy(dy: Float) {
        if (draggingKey == null) return
        dragDelta += dy
        checkSwap()
    }

    fun end() {
        draggingKey = null
        dragDelta = 0f
        pendingFromIndex = -1
    }

    /** Vertical offset to draw [key] with so it stays under the finger even after rows around it moved. */
    fun translationFor(key: Any): Float {
        if (key != draggingKey) return 0f
        val item = info(key) ?: return dragDelta
        return dragDelta - (item.offset - startOffset)
    }

    private fun checkSwap() {
        val key = draggingKey ?: return
        // the dragged row may have scrolled out of the viewport: it is still dragged, so keep swapping
        val myIndex = info(key)?.index ?: indexOfKey(key).takeIf { it >= 0 } ?: return
        // a move was issued and the list has not re-laid out yet: wait, or the row would hop twice.
        // (Never wait longer than 250 ms: if the move was refused, the drag must not freeze.)
        val now = System.nanoTime() / 1_000_000L
        if (myIndex == pendingFromIndex && now - pendingAtMs < 250L) return
        pendingFromIndex = -1
        val centre = startOffset + dragDelta + itemSize / 2f
        val target = listState.layoutInfo.visibleItemsInfo.firstOrNull {
            it.key != key && centre >= it.offset && centre < it.offset + it.size && canTarget(it.index)
        } ?: return
        pendingFromIndex = myIndex
        // Keep the viewport still: LazyColumn would otherwise follow the first visible key and jump
        val first = listState.firstVisibleItemIndex
        if (myIndex == first || target.index == first) {
            listState.requestScrollToItem(first, listState.firstVisibleItemScrollOffset)
        }
        pendingAtMs = System.nanoTime() / 1_000_000L
        onMove(myIndex, target.index)
    }

    /** Called every frame while dragging: scrolls the list when the row is held near the top or bottom edge. */
    suspend fun autoScrollStep(seconds: Float = 1f / 60f) {
        if (draggingKey == null) return
        val layout = listState.layoutInfo
        val centre = startOffset + dragDelta + itemSize / 2f
        val edge = (itemSize * 1.6f).coerceAtLeast(1f)
        val top = layout.viewportStartOffset + edge
        val bottom = layout.viewportEndOffset - edge
        // Only scroll the way the finger has travelled: picking up a row near the bottom must not scroll further down
        val slop = itemSize * 0.25f
        val dy = when {
            centre < top && dragDelta < -slop -> centre - top
            centre > bottom && dragDelta > slop -> centre - bottom
            else -> 0f
        }
        if (dy == 0f) return
        val depth = (kotlin.math.abs(dy) / edge).coerceIn(0f, 1f)
        val speed = MIN_SCROLL_PX_PER_SECOND + (MAX_SCROLL_PX_PER_SECOND - MIN_SCROLL_PX_PER_SECOND) * depth * depth
        val step = kotlin.math.sign(dy) * speed * seconds.coerceIn(0f, 0.05f)
        try {
            listState.scrollBy(step)
        } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
            // a scroll request from a swap interrupted this frame: keep auto-scrolling unless the drag itself ended
            kotlin.coroutines.coroutineContext.ensureActive()
        }
        checkSwap()
    }
}

/**
 * True only after [flag] has been true for [delayMs] without a break. Used for the buffering spinner: ExoPlayer flips
 * BUFFERING / READY many times while a song starts, and showing each flip made the play button flicker.
 */
@Composable
fun rememberDebouncedFlag(flag: Boolean, delayMs: Long = 150L): Boolean {
    var shown by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(flag) {
        if (flag) {
            kotlinx.coroutines.delay(delayMs)
            shown = true
        } else {
            shown = false
        }
    }
    return shown && flag
}
