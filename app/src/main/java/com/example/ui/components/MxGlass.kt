package com.example.ui.components

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalAlbumColorState
import com.example.ui.theme.LocalSolidMaterial
import com.example.ui.theme.rememberDeviceCapabilities
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassOptics
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/*
 * Mixtape glass kit (v65).
 *
 * Two kinds of glass, picked for cost:
 *
 *  1. [hazeFrosted]  - REAL backdrop blur (Haze). Only for the few surfaces that float above scrolling content:
 *     the dock (tab pill + search circle), the mini player, and the player's bottom row. It freezes to a cheap
 *     translucent fill while a list flings fast, on low-RAM / weak-GPU devices, on Android 11 and older, and in
 *     "solid material" mode, so scrolling never pays for a blur it cannot show.
 *  2. [glassCard]    - NO blur. A translucent gradient plus a hairline, drawn in one pass. For everything that sits
 *     INSIDE the scrolling content (Home cards, library rows, settings groups): dozens of them can be on screen
 *     and a blur per card would cost far more than it is worth. Over the album-colour wash the Home screen paints
 *     behind them they read as the same frosted panels.
 *
 * Neither draws a white ring. Edges are a hairline tinted by the playing song's colour, brighter on top and fading
 * out toward the bottom, like the reference screenshots.
 */

/**
 * Source of the edge tint. Returns a lambda so the animating colour is only read while DRAWING (never in
 * composition): a 900 ms song-colour fade then repaints the hairlines without recomposing a single card.
 */
@Composable
private fun rememberGlassAccent(): () -> Color {
    val albumColors = LocalAlbumColorState.current
    val fallback = MaterialTheme.colorScheme.primary
    return remember(albumColors, fallback) { { albumColors?.animatedAccent?.value ?: fallback } }
}

/** Draws the hairline above the content (so flush cover art in a row never hides it). */
private fun Modifier.glassEdge(shape: Shape, accent: () -> Color, strength: Float = 1f, light: Boolean = false): Modifier =
    this.drawWithCache {
        // Built once per size / shape / density: the outline and the 1 dp stroke never change between frames.
        val outline = shape.createOutline(size, layoutDirection, this)
        val stroke = Stroke(width = 1.dp.toPx())
        // The song colour fades over ~900 ms, so the brush is rebuilt only when the accent actually changed.
        var cachedAccent = Color.Unspecified
        var cachedBrush: Brush? = null
        onDrawWithContent {
            drawContent()
            val current = accent()
            val brush = cachedBrush?.takeIf { current == cachedAccent }
                ?: glassEdgeBrush(current, strength, light).also {
                    cachedAccent = current
                    cachedBrush = it
                }
            drawOutline(outline, brush, style = stroke)
        }
    }

/** Hairline for a glass edge: soft song-tinted light on top, almost gone at the bottom. */
fun glassEdgeBrush(accent: Color, strength: Float = 1f, light: Boolean = false): Brush =
    if (light) {
        // A white-ish hairline vanishes on a light canvas: use a darker, accent-tinted line instead.
        Brush.verticalGradient(
            0f to lerp(accent, Color.Black, 0.20f).copy(alpha = (0.30f * strength).coerceAtMost(1f)),
            0.5f to lerp(accent, Color.Black, 0.30f).copy(alpha = (0.14f * strength).coerceAtMost(1f)),
            1f to lerp(accent, Color.Black, 0.30f).copy(alpha = (0.10f * strength).coerceAtMost(1f))
        )
    } else Brush.verticalGradient(
        0f to lerp(accent, Color.White, 0.35f).copy(alpha = 0.26f * strength),
        0.45f to lerp(accent, Color.White, 0.20f).copy(alpha = 0.09f * strength),
        1f to accent.copy(alpha = 0.05f * strength)
    )

/** Surface weight: how opaque a card is. Keeps text contrast on bright covers while staying see-through. */
enum class GlassWeight(internal val top: Float, internal val bottom: Float) {
    /** Hero / large cards. */
    Regular(0.115f, 0.062f),

    /** Rows and small cards. */
    Thin(0.088f, 0.046f),

    /** Controls (chips, round buttons). */
    Control(0.130f, 0.075f)
}

/**
 * In-content glass with no blur: a translucent top-lit gradient, a hairline edge, clipped to [shape].
 * One background draw + one border draw. No shadow, no RenderEffect, no offscreen layer.
 */
fun Modifier.glassCard(
    shape: Shape = RoundedCornerShape(26.dp),
    weight: GlassWeight = GlassWeight.Regular,
    accent: Color = Color.Unspecified,
    edge: Boolean = true
): Modifier = composed {
    // Material 3 Expressive theme: a plain tonal surface, no translucency, sheen or hairline edge.
    if (com.example.ui.theme.LocalMaterial3Ui.current) {
        return@composed this.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
    }
    val solid = LocalSolidMaterial.current
    val onSurface = MaterialTheme.colorScheme.onSurface
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val tintSource = rememberGlassAccent()
    val fixed = accent
    val fillBrush = remember(onSurface, solid, weight) {
        if (solid) {
            Brush.verticalGradient(listOf(onSurface.copy(alpha = 0.10f), onSurface.copy(alpha = 0.07f)))
        } else {
            Brush.verticalGradient(listOf(onSurface.copy(alpha = weight.top), onSurface.copy(alpha = weight.bottom)))
        }
    }
    this
        .clip(shape)
        .background(fillBrush)
        // light canvas: a white veil would only wash the card out, and a dark tint reads as glass instead
        .then(if (solid) Modifier else Modifier.background(if (light) FrostSheenLight else FrostSheen))
        .then(if (edge) Modifier.glassEdge(shape, { if (fixed == Color.Unspecified) tintSource() else fixed }, 1f, light) else Modifier)
}

/** Top-lit frost: a soft white veil that fades out by the middle of the surface (one gradient, no blur). */
private val FrostSheen: Brush = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.075f), 0.55f to Color.Transparent)
private val FrostSheenLight: Brush = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.55f), 0.7f to Color.Transparent)

/** A round / pill control on glass (header buttons, chips): same recipe, a little brighter. */
fun Modifier.glassControl(shape: Shape, selected: Boolean = false, accent: Color = Color.Unspecified): Modifier = composed {
    if (com.example.ui.theme.LocalMaterial3Ui.current) {
        val scheme = MaterialTheme.colorScheme
        return@composed this.clip(shape)
            .background(if (selected) scheme.secondaryContainer else scheme.surfaceContainerHighest)
    }
    val tintSource = rememberGlassAccent()
    val fixed = accent
    val onSurface = MaterialTheme.colorScheme.onSurface
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val fill = remember(onSurface, selected) {
        Brush.verticalGradient(
            listOf(
                onSurface.copy(alpha = if (selected) 0.20f else 0.10f),
                onSurface.copy(alpha = if (selected) 0.12f else 0.055f)
            )
        )
    }
    this
        .clip(shape)
        .background(fill)
        .background(if (light) FrostSheenLight else FrostSheen)
        .glassEdge(shape, { if (fixed == Color.Unspecified) tintSource() else fixed }, if (selected) 1.4f else 1f, light)
}

/**
 * Frosts what is behind a dialog / bottom-sheet window with the compositor's own blur (Android 12+, only when the
 * device allows cross-window blur). Call it first inside the sheet's content. Does nothing in solid (M3) material mode.
 */
@Composable
fun FrostedWindowBackdrop(radiusDp: Int = 28) {
    val solid = LocalSolidMaterial.current
    val caps = rememberDeviceCapabilities()
    val view = androidx.compose.ui.platform.LocalView.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.SideEffect {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: return@SideEffect
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !solid && caps.canUseRenderEffectBlur &&
            window.windowManager.isCrossWindowBlurEnabled
        ) {
            val px = with(density) { radiusDp.dp.roundToPx() }
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.also { it.blurBehindRadius = px }
            window.setBackgroundBlurRadius(px)
        }
    }
}

/** Sheet / dialog fill: translucent in glass mode (so the frost shows through), the normal opaque slab in M3 mode. */
@Composable
fun frostedSlab(slab: Color): Color = if (LocalSolidMaterial.current) slab else slab.copy(alpha = 0.74f)

private fun frostedStyle(glassShape: RoundedCornerShape, tintColor: Color, blurDp: Int): GlassStyle = GlassStyle.clear.then {
    shape(glassShape)
    backgroundColor(Color.Transparent)
    tint(tintColor)
    // No specular rim and no edge shadow: those were the white rings. The edge is drawn separately as a hairline.
    specularIntensity(0f)
    ambientResponse(0.18f)
    edgeSoftness(0.5.dp)
    edgeShadow(Color.Transparent)
    optics(
        GlassOptics.clear.copy(
            // frosted, not refractive: a lens warp on every scroll frame is the expensive part of liquid glass
            refractionStrength = 0f,
            refractionDisplacement = 1.dp,
            blurRadius = OpticalSizeValue.Fixed(blurDp.dp)
        )
    )
}

/**
 * Real frosted glass for surfaces that float over scrolling content. [hazeState] must be the state the app shell
 * passes to `hazeSource`. Falls back to a cheap smoked-glass fill (same hairline, same tint) whenever blur is not
 * worth it, so the look stays the same and only the blur goes.
 */
fun Modifier.hazeFrosted(
    hazeState: HazeState,
    shape: Shape,
    blurDp: Int = 28,
    shadow: Boolean = false,
    clear: Boolean = false
): Modifier = composed {
    val solid = LocalSolidMaterial.current
    val caps = rememberDeviceCapabilities()
    val accent = rememberGlassAccent()
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.let { (it.red * 0.299f + it.green * 0.587f + it.blue * 0.114f) < 0.5f }
    val glassTint = if (dark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.26f)
    // Fallback fill (weak devices / solid mode only). Kept close to what the blurred glass looks like so nothing pops.
    val smoke = if (dark) Color(0xFF1B1A1D).copy(alpha = 0.62f) else Color.White.copy(alpha = 0.70f)
    // Scrim between the blurred content and the glass sheen: keeps text and covers behind the mini player and dock
    // from colliding with the labels drawn on top of them. Only drawn where the real blur is (the smoke fill has its own).
    val scrim = if (dark) Color(0xFF0B0A0D).copy(alpha = if (clear) 0.10f else 0.42f)
        else Color.White.copy(alpha = if (clear) 0.10f else 0.34f)
    val style = remember(shape, glassTint, blurDp) { frostedStyle(shape as? RoundedCornerShape ?: RoundedCornerShape(24.dp), glassTint, blurDp) }
    // v70: the blur is no longer frozen during flings. Swapping it for a flat translucent fill while scrolling and
    // back to blur afterwards was the visible "clear while scrolling, then hazy" jump on the dock + mini player.
    val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && caps.canUseRenderEffectBlur && !solid

    this
        .then(
            if (shadow && !caps.isLowRam) {
                Modifier.graphicsLayer {
                    // a soft drop shadow drawn by the layer itself (no per-frame Modifier.shadow outline work)
                    this.shadowElevation = 10.dp.toPx()
                    this.shape = shape
                    this.clip = false
                    this.ambientShadowColor = Color.Black.copy(alpha = 0.40f)
                    this.spotShadowColor = Color.Black.copy(alpha = 0.40f)
                }
            } else Modifier
        )
        .clip(shape)
        .then(
            if (canBlur) {
                Modifier.hazeGlass(input = HazeInput.Sources(state = hazeState), style = style).background(scrim)
            } else {
                Modifier.background(smoke)
            }
        )
        // top-lit sheen: the one gradient that makes it read as glass rather than a flat tint
        .background(
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = if (dark) 0.07f else 0.14f), Color.Transparent)
            )
        )
        .glassEdge(shape, accent)
}

// ---------------------------------------------------------------------------------------------------------
// Rubber-band overscroll
// ---------------------------------------------------------------------------------------------------------

/** Which list edges stretch. */
enum class RubberEdges { Both, BottomOnly, TopOnly }

/**
 * iOS-style rubber banding. Put [rubberBandNestedScroll] on the scrollable (or its parent), apply [rubberBandOffset]
 * to the content. Dragging past an edge moves the content with growing resistance; releasing, or flinging into the
 * edge, springs it back with a small bounce. The offset is a plain float state read only inside graphicsLayer, so
 * the stretch never recomposes anything.
 */
@Stable
class RubberBandState internal constructor(private val edges: RubberEdges) {
    private var offset by mutableFloatStateOf(0f)
    private var settleJob: Job? = null

    /** Current content offset in px (positive = pulled down at the top, negative = pulled up at the bottom). */
    val offsetPx: Float get() = offset

    /** Called with the stretch (px) at the moment the finger lifts while the content is pulled. Lets a screen use the top pull as refresh. */
    var onRelease: ((Float) -> Unit)? = null

    private fun allowed(direction: Float): Boolean = when (edges) {
        RubberEdges.Both -> true
        RubberEdges.BottomOnly -> direction < 0f
        RubberEdges.TopOnly -> direction > 0f
    }

    private fun cancelSettle() {
        settleJob?.cancel()
        settleJob = null
    }

    private fun settle(scope: CoroutineScope, velocity: Float = 0f) {
        cancelSettle()
        settleJob = scope.launch {
            animate(
                initialValue = offset,
                targetValue = 0f,
                initialVelocity = velocity,
                animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessLow)
            ) { value, _ -> offset = value }
        }
    }

    internal fun connection(scope: CoroutineScope): NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val cur = offset
            // stretched, and the finger now moves back toward the edge: unwind the stretch before the list scrolls
            if (cur != 0f && source == NestedScrollSource.UserInput && available.y != 0f && sign(available.y) == -sign(cur)) {
                cancelSettle()
                val next = cur + available.y
                return if (sign(next) != sign(cur)) {
                    offset = 0f
                    Offset(0f, -cur)
                } else {
                    offset = next
                    Offset(0f, available.y)
                }
            }
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y == 0f || !allowed(available.y)) return Offset.Zero
            cancelSettle()
            val k = (1f - abs(offset) / MAX_PULL_PX).coerceIn(0.08f, 1f)
            offset = (offset + available.y * 0.5f * k).coerceIn(-MAX_PULL_PX, MAX_PULL_PX)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            // finger lifted while stretched: spring home, and keep the list itself from also flinging
            if (offset != 0f) {
                onRelease?.invoke(offset)
                settle(scope, velocity = 0f)
                return available
            }
            return Velocity.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            // flung into an edge with speed left over: a short overshoot, then back (the "bounce")
            if (available.y != 0f && allowed(available.y)) {
                offset = (offset + (available.y * 0.045f).coerceIn(-90f, 90f)).coerceIn(-MAX_PULL_PX, MAX_PULL_PX)
                settle(scope, velocity = 0f)
                return Velocity(0f, available.y)
            }
            return Velocity.Zero
        }
    }

    private companion object {
        const val MAX_PULL_PX = 220f
    }
}

@Composable
fun rememberRubberBand(edges: RubberEdges = RubberEdges.Both): RubberBandState = remember(edges) { RubberBandState(edges) }

/** Attach on the scrollable itself, or on a parent of it. */
@Composable
fun Modifier.rubberBandNestedScroll(state: RubberBandState): Modifier {
    val scope = rememberCoroutineScope()
    val connection = remember(state, scope) { state.connection(scope) }
    return this.nestedScroll(connection)
}

/** Moves the content with the stretch. Reads the offset in the layer block only. */
fun Modifier.rubberBandOffset(state: RubberBandState): Modifier =
    this.graphicsLayer { translationY = state.offsetPx }

/** One-liner for a plain scrolling screen: rubber-band stretch at both edges. */
@Composable
fun Modifier.rubberBand(edges: RubberEdges = RubberEdges.Both): Modifier {
    val state = rememberRubberBand(edges)
    return this.rubberBandNestedScroll(state).rubberBandOffset(state)
}

/**
 * Apple Music style hero stretch: while the page is pulled down at the top, the hero stays pinned to the screen top
 * and scales to fill the gap instead of letting the background show. Use on the hero art (and its scrim) of a screen
 * that also applies [rubberBandOffset] with the same [state].
 */
fun Modifier.rubberBandHeroStretch(state: RubberBandState): Modifier =
    this.graphicsLayer {
        val pull = state.offsetPx.coerceAtLeast(0f)
        if (pull > 0f && size.height > 0f) {
            translationY = -pull
            val s = 1f + pull / size.height
            scaleX = s
            scaleY = s
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
        }
    }

// ---------------------------------------------------------------------------------------------------------
// Scroll-driven animation
// ---------------------------------------------------------------------------------------------------------

/**
 * Scroll-driven entrance for a LazyColumn item: as it rises into the lower part of the viewport it fades in, scales
 * up from 94 % and slides up a few dp; as it leaves through the top it softly shrinks and dims. Everything is derived
 * from the live item offset inside graphicsLayer, so it costs no recomposition and nothing while the list is idle.
 */
fun Modifier.scrollReveal(listState: LazyListState, key: Any, enter: Boolean = true, exit: Boolean = true): Modifier =
    this.graphicsLayer {
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return@graphicsLayer
        val viewportStart = info.viewportStartOffset.toFloat()
        val viewportEnd = info.viewportEndOffset.toFloat()
        val viewport = (viewportEnd - viewportStart).coerceAtLeast(1f)
        val top = item.offset.toFloat()
        val bottom = top + item.size

        var p = 1f
        if (enter) {
            // 0 when the item's top is at the very bottom edge, 1 once it is 30 % of the viewport above it
            val rise = ((viewportEnd - top) / (viewport * 0.30f)).coerceIn(0f, 1f)
            p = rise
        }
        var q = 1f
        if (exit) {
            // 1 while the item's bottom is below 22 % of the viewport, 0 as it reaches the top edge
            q = ((bottom - viewportStart) / (viewport * 0.22f)).coerceIn(0f, 1f)
        }
        val eased = p * p * (3f - 2f * p)
        val easedQ = q * q * (3f - 2f * q)
        val s = (0.98f + 0.02f * eased) * (0.99f + 0.01f * easedQ)
        alpha = (0.55f + 0.45f * eased).coerceIn(0f, 1f) * (0.7f + 0.3f * easedQ).coerceIn(0f, 1f)
        scaleX = s
        scaleY = s
        translationY = (1f - eased) * 12.dp.toPx()
    }

/** Parallax + fade for the first list item (the greeting): drifts up slower than the list and fades as it leaves. */
fun Modifier.scrollParallaxHeader(listState: LazyListState, factor: Float = 0.82f): Modifier =
    this.graphicsLayer {
        if (listState.firstVisibleItemIndex > 0) {
            alpha = 0f
            return@graphicsLayer
        }
        val off = listState.firstVisibleItemScrollOffset.toFloat()
        // the list already moved the item up by `off`; push it back down by (1 - factor) of that
        translationY = off * (1f - factor)
        alpha = (1f - off / (size.height * 0.5f).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val s = (1f - (off / (size.height * 6f).coerceAtLeast(1f))).coerceIn(0.92f, 1f)
        scaleX = s
        scaleY = s
    }
