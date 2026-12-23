package com.example.ui.components

import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.basicMarquee
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The app's motion language. New animations reuse these instead of ad-hoc tween / spring values,
 * so every press, entrance and stagger feels like the same app.
 */
object MxMotion {
    // ---- the three durations everything else is built from -------------------------------------------------------
    /** Small interactions: a toggle, a chip, a like, a confirmation (120 to 180 ms). */
    const val SMALL_MS = 150

    /** Screen and pane transitions: queue, lyrics, sheets, mode changes (220 to 320 ms). */
    const val SCREEN_MS = 280

    /** Artwork changes: a new cover, a backdrop (300 to 450 ms). Slower than the rest because it is the largest thing moving. */
    const val ARTWORK_MS = 380

    const val STAGGER_MS = 50L
    const val ENTER_MS = 300
    const val PRESS_MS = 90

    fun <T> small() = tween<T>(durationMillis = SMALL_MS, easing = FastOutSlowInEasing)
    fun <T> screen() = tween<T>(durationMillis = SCREEN_MS, easing = FastOutSlowInEasing)
    fun <T> artwork() = tween<T>(durationMillis = ARTWORK_MS, easing = FastOutSlowInEasing)

    /** A spring that settles without wobble, for things that follow a finger or change size. */
    fun <T> settle() = spring<T>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

    /** Press feedback (buttons, cards): a hint of life, no visible bounce. */
    fun <T> press() = spring<T>(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)

    /** Short linear press feedback for big, fast-scrolling lists. */
    fun <T> pressLight() = tween<T>(durationMillis = PRESS_MS)

    /** Entrance of a shelf / card the first time it is shown. */
    fun <T> enter() = tween<T>(durationMillis = ENTER_MS, easing = FastOutSlowInEasing)
}

/**
 * Press scale driven straight from the interaction stream. The returned [Animatable] is read only inside a
 * graphicsLayer block, so a press or release redraws the layer and never recomposes the row that owns it (the old
 * `collectIsPressedAsState` + `animateFloatAsState` pair recomposed the host composable twice per tap).
 * Each interaction launches its own animation, and [Animatable] cancels the previous one, so a quick release is
 * never queued behind the press animation and a re-press takes over from the current value.
 */
@Composable
private fun rememberPressScale(
    source: MutableInteractionSource,
    pressedScale: Float,
    spec: () -> androidx.compose.animation.core.AnimationSpec<Float>
): Animatable<Float, androidx.compose.animation.core.AnimationVector1D> {
    val scale = remember { Animatable(1f) }
    val currentSpec by androidx.compose.runtime.rememberUpdatedState(spec)
    LaunchedEffect(source, pressedScale) {
        source.interactions.collect { interaction ->
            val target = when (interaction) {
                is androidx.compose.foundation.interaction.PressInteraction.Press -> pressedScale
                is androidx.compose.foundation.interaction.PressInteraction.Release,
                is androidx.compose.foundation.interaction.PressInteraction.Cancel -> 1f
                else -> null
            }
            if (target != null) launch { scale.animateTo(target, currentSpec()) }
        }
    }
    return scale
}

/**
 * Clickable that squishes slightly while pressed and springs back (iOS / Apple Music feel).
 * Drop-in replacement for `.clickable(onClick = ...)`.
 */
/**
 * Lighter press feedback for big, fast-scrolling lists (shelf cards): a short linear shrink, no spring bounce and no
 * ripple, so a card costs almost nothing while scrolling. [pressScale] keeps the bouncy version for everything else.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.lightPressScale(
    pressedScale: Float = 0.96f,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val scale = rememberPressScale(source, pressedScale) { MxMotion.pressLight<Float>() }
    this
        .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .combinedClickable(
            interactionSource = source,
            indication = null,
            onLongClick = onLongClick?.let { lc ->
                {
                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    lc()
                }
            },
            onClick = onClick
        )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.pressScale(
    pressedScale: Float = 0.965f,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val scale = rememberPressScale(source, pressedScale) { MxMotion.press<Float>() }
    this
        .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .combinedClickable(
            interactionSource = source,
            indication = LocalIndication.current,
            onLongClick = onLongClick?.let { lc ->
                {
                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    lc()
                }
            },
            onClick = onClick
        )
}

/**
 * Fades + slides an item in the first time it is shown. [seen] remembers which keys already played, so scrolling back
 * up a list never replays the animation. The delay is staggered by [index] for a gentle cascade.
 */
fun Modifier.fadeSlideInOnce(
    seen: MutableSet<String>,
    key: String,
    index: Int = 0,
    offsetY: Dp = 22.dp
): Modifier = composed {
    val alreadySeen = remember(key) { key in seen }
    val progress = remember(key) { Animatable(if (alreadySeen) 1f else 0f) }
    LaunchedEffect(key) {
        if (!alreadySeen) {
            seen += key
            delay((index * MxMotion.STAGGER_MS).coerceAtMost(MxMotion.STAGGER_MS * 6))
            progress.animateTo(1f, MxMotion.enter())
        }
    }
    this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * offsetY.toPx()
    }
}

/**
 * Tracks vertical scroll gestures across any nested scrollable list so the floating bottom dock can collapse its tab
 * pill into the search circle while scrolling down and expand again when scrolling up.
 *
 * Scroll distance is accumulated per direction (with hysteresis), so a tiny finger wobble or the bounce at the end of a
 * fling can never flip the dock back and forth - that flip-flopping was the source of the "glitchy" nav bar.
 */
@Stable
class NavBarScrollState(
    private val scope: CoroutineScope,
    private val hideAfterPx: Float = 56f,
    private val showAfterPx: Float = 28f
) {
    var isVisible by mutableStateOf(true)
        private set

    /**
     * True while a list is flinging fast. The glass blur behind the dock is the most expensive thing on screen, so
     * it is swapped for a plain translucent surface during a fast fling and comes back [GLASS_THAW_MS] after the
     * list slows down.
     */
    var glassFrozen by mutableStateOf(false)
        private set

    // v70: kept for API compatibility, intentionally a no-op. Freezing the glass during flings caused the
    // translucent -> hazy pop on the dock / mini player, so [glassFrozen] now stays false.
    @Suppress("UNUSED_PARAMETER")
    private fun noteFastFling() { /* no-op */ }

    private var accumulated = 0f

    fun show() {
        accumulated = 0f
        isVisible = true
    }

    val nestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val dy = available.y
            if (dy == 0f) return Offset.Zero
            if (source == NestedScrollSource.SideEffect && abs(dy) > FAST_FLING_PX) noteFastFling()
            // a direction change starts counting again from zero
            if ((dy < 0f) != (accumulated < 0f)) accumulated = 0f
            accumulated += dy
            when {
                accumulated < -hideAfterPx && isVisible -> { isVisible = false; accumulated = 0f }
                // only a real finger drag may bring the dock back, never the tail of a fling
                accumulated > showAfterPx && !isVisible && source == NestedScrollSource.UserInput -> {
                    isVisible = true; accumulated = 0f
                }
            }
            return Offset.Zero
        }
    }
}

@Composable
fun rememberNavBarScrollState(): NavBarScrollState {
    val scope = rememberCoroutineScope()
    return remember { NavBarScrollState(scope) }
}

private const val FAST_FLING_PX = 45f
private const val GLASS_THAW_MS = 240L


/**
 * True while the host is at least RESUMED. Ambient animations key on this so they stop completely when the app is in
 * the background, the screen is off or another window has focus, instead of waiting for the frame clock to starve.
 */
@Composable
fun rememberIsResumed(): Boolean {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var resumed by remember(owner) {
        mutableStateOf(owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
    }
    androidx.compose.runtime.DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            resumed = owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return resumed
}

/**
 * Scrolling for a single line that does not fit: waits, glides slowly and fades out at the right edge instead of being
 * cut. A line that fits is untouched. With system animations off the text keeps its own "..." ellipsis.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.mxMarquee(): Modifier = composed {
    if (!rememberMotionAllowed()) return@composed this
    var overflows by remember { mutableStateOf(false) }
    this
        .graphicsLayer {
            compositingStrategy = if (overflows) CompositingStrategy.Offscreen else CompositingStrategy.Auto
        }
        .drawWithContent {
            drawContent()
            if (overflows) {
                val fade = 16.dp.toPx().coerceAtMost(size.width / 4f)
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - fade, size.width),
                    topLeft = Offset(size.width - fade, 0f),
                    blendMode = BlendMode.DstIn
                )
            }
        }
        .layout { measurable, constraints ->
            overflows = constraints.hasBoundedWidth &&
                measurable.maxIntrinsicWidth(constraints.maxHeight) > constraints.maxWidth
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        .basicMarquee(initialDelayMillis = 2_000, velocity = 30.dp)
}
