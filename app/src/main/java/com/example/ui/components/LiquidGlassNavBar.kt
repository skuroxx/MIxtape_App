package com.example.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.composed
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassOptics
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

data class GlassNavItem(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
    val testTag: String
)

// ---- Floating dock layout: mini player pill above a translucent liquid glass tab pill + round search button ----
private val BarHeight = 64.dp
private val EdgeMargin = 16.dp
private val RowGap = 10.dp
private val StackGap = 8.dp
private val BottomGap = 16.dp
private val PillInset = 4.dp

/** Space the tab row takes above the system navigation bar (for the screen's bottom padding). */
val LiquidNavBarReservedHeight = BarHeight + BottomGap + 4.dp

/**
 * Explicit dark fallback backdrop color for Haze 2.1.0 `hazeGlass` on Android 15 (Moto G45 / Adreno GPUs),
 * ensuring LazyColumn content always blurs and refracts cleanly without transparent-layer glitches.
 */
// Pure translucent glass backdrop (zero opaque fill so it stays crystal-clear translucent on every device)
private val PureGlassBackdrop = Color.Transparent

private val FrostStyle: GlassStyle = GlassStyle.clear.then {
    shape(CircleShape)
    backgroundColor(PureGlassBackdrop)
    tint(Color.White.copy(alpha = 0.05f))
    specularIntensity(0.76f)
    ambientResponse(0.36f)
    edgeSoftness(1.2.dp)
    edgeShadow(Color.Black.copy(alpha = 0.12f))
    optics(
        GlassOptics.clear.copy(
            refractionStrength = 0.55f,
            refractionDisplacement = 16.dp,
            blurRadius = OpticalSizeValue.Fixed(6.dp)
        )
    )
}

private val NavBarLiquidGlassStyle: GlassStyle = GlassStyle.clear.then {
    shape(CircleShape)
    backgroundColor(PureGlassBackdrop)
    tint(Color.White.copy(alpha = 0.04f))
    specularIntensity(0.35f)
    ambientResponse(0.25f)
    edgeSoftness(0.5.dp)
    edgeShadow(Color.Transparent)
    optics(
        GlassOptics.clear.copy(
            refractionStrength = 0.62f,
            refractionDisplacement = 18.dp,
            blurRadius = OpticalSizeValue.Fixed(5.dp)
        )
    )
}

private val SliderLensGlassStyle: GlassStyle = GlassStyle.clear.then {
    shape(CircleShape)
    backgroundColor(PureGlassBackdrop)
    // liquid glass, translucent: barely tinted, almost no blur (the tab behind stays crisp), bright specular rim
    tint(Color.White.copy(alpha = 0.025f))
    specularIntensity(0.30f)
    ambientResponse(0.30f)
    edgeSoftness(0.5.dp)
    edgeShadow(Color.Transparent)
    optics(
        GlassOptics.clear.copy(
            refractionStrength = 0.48f,
            refractionDisplacement = 14.dp,
            blurRadius = OpticalSizeValue.Fixed(1.5.dp)
        )
    )
}

private val FrostedSheenBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.11f), Color.Transparent, Color.White.copy(alpha = 0.05f))
)
private val FrostedBorderBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.48f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.20f))
)
private val NavBarSheenBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.10f), Color.Transparent, Color.White.copy(alpha = 0.05f))
)
private val NavBarBorderBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.56f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.24f))
)
private val SliderSheenBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.03f), Color.White.copy(alpha = 0.07f))
)
private val SliderBorderBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.78f), Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.36f))
)

fun Modifier.frostedGlass(hazeState: HazeState): Modifier = this
    .shadow(elevation = 14.dp, shape = CircleShape, ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.45f))
    .clip(CircleShape)
    .then(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Modifier.hazeGlass(input = HazeInput.Sources(state = hazeState), style = FrostStyle)
        } else {
            Modifier.background(Color.Black.copy(alpha = 0.36f))
        }
    )
    .background(FrostedSheenBrush)

/** True while a list flings fast: the dock swaps its blur for a cheap translucent surface (see NavBarScrollState). */
val LocalGlassFrozen = androidx.compose.runtime.compositionLocalOf { false }

/** Reads the fling state in its own scope, so only the dock recomposes when the glass freezes / thaws. */
@Composable
fun GlassFreezeProvider(state: NavBarScrollState, content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalGlassFrozen provides state.glassFrozen, content = content)
}

fun Modifier.translucentLiquidGlass(hazeState: HazeState, shape: androidx.compose.ui.graphics.Shape = CircleShape): Modifier =
    composed {
        val material3Ui = com.example.ui.theme.LocalMaterial3Ui.current
        if (material3Ui) {
            return@composed this
                .shadow(elevation = 6.dp, shape = shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.30f))
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
        }
        // v65: one frosted-glass recipe shared with the mini player and the player's bottom row (see MxGlass.kt).
        // Real Haze blur, no lens refraction and no specular rim (those drew the white ring), a song-tinted hairline,
        // and it freezes to a cheap smoked fill during fast flings / on weak devices / in solid mode.
        this.hazeFrosted(hazeState, shape, blurDp = 22)
    }

/**
 * The dock: [miniPlayer] floats on top, then a row with the fully translucent Liquid Glass tab pill
 * (Home, Library, Create) and a round Liquid Glass button for the last item (Search).
 *
 * While the user scrolls down ([isNavBarVisible] = false) the tab pill does not just disappear: it shrinks and
 * slides INTO the round search button, and the mini player glides down into the row and stretches to sit
 * right next to that circle (iOS 26 Music behaviour). Scrolling up reverses it. One spring-driven progress value
 * drives everything and is only read inside layout / graphicsLayer blocks, so the morph never recomposes.
 */
@Composable
fun LiquidGlassDock(
    items: List<GlassNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    showMiniPlayer: Boolean,
    hazeState: HazeState,
    isNavBarVisible: Boolean = true,
    /** Swipe up anywhere on the dock (mini player or tabs): opens the full player. */
    onSwipeUp: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    miniPlayer: @Composable (compact: () -> Float) -> Unit
) {
    if (items.size < 2) return
    val material3Ui = com.example.ui.theme.LocalMaterial3Ui.current
    if (material3Ui) {
        val density = LocalDensity.current
        val swipeUpPx = with(density) { 36.dp.toPx() }
        val dockView = LocalView.current
        val currentSwipeUp by rememberUpdatedState(onSwipeUp)
        Column(
            modifier = modifier
                .fillMaxWidth()
                .pointerInput(showMiniPlayer, swipeUpPx) {
                    if (!showMiniPlayer) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var dx = 0f
                        var dy = 0f
                        var fired = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            dx += change.position.x - change.previousPosition.x
                            dy += change.position.y - change.previousPosition.y
                            if (!fired && -dy > swipeUpPx && -dy > abs(dx) * 1.6f) {
                                fired = true
                                dockView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                currentSwipeUp?.invoke()
                            }
                        }
                    }
                }
        ) {
            AnimatedVisibility(
                visible = showMiniPlayer,
                enter = expandVertically(tween(260)) + fadeIn(tween(260)),
                exit = shrinkVertically(tween(220)) + fadeOut(tween(160))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    miniPlayer { 0f }
                }
            }
            // Floating Material 3 Expressive pill bar: full capsule shape with a spring-animated active pill tab.
            Box(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 22.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(BarHeight)
                        .shadow(
                            elevation = 10.dp,
                            shape = CircleShape,
                            ambientColor = Color.Black.copy(alpha = 0.22f),
                            spotColor = Color.Black.copy(alpha = 0.28f)
                        )
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f), CircleShape)
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                ) {
                    M3TabRow(items = items, selectedIndex = selectedIndex, onSelect = onSelect)
                }
            }
        }
        return
    }
    val pillItems = items.dropLast(1)
    val circleItem = items.last()
    val circleIndex = items.lastIndex
    val density = LocalDensity.current

    // 0f = tab pill fully open, 1f = collapsed into the search circle (read only inside layout / graphicsLayer)
    val collapse = animateFloatAsState(
        targetValue = if (isNavBarVisible) 0f else 1f,
        animationSpec = spring(dampingRatio = 0.92f, stiffness = 300f),
        label = "dock_collapse"
    )

    val floating = com.example.ui.theme.LocalFloatingDock.current
    // floating: inset pill with a gap under it. docked: flush to the screen edge with squarer corners.
    val pillShape: androidx.compose.ui.graphics.Shape = if (floating) RoundedCornerShape(28.dp) else RoundedCornerShape(20.dp)
    val sideMargin = if (floating) EdgeMargin else 6.dp

    androidx.compose.foundation.layout.BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val rowWidth = maxWidth - sideMargin * 2
        val pillFullWidth = rowWidth - BarHeight - RowGap
        val pillFullPx = with(density) { pillFullWidth.toPx() }.roundToInt()
        val barPx = with(density) { BarHeight.toPx() }
        val gapPx = with(density) { RowGap.toPx() }
        val stackPx = with(density) { (BarHeight + StackGap).toPx() }

        val swipeUpPx = with(density) { 36.dp.toPx() }
        val dockView = LocalView.current
        val currentSwipeUp by rememberUpdatedState(onSwipeUp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Watches (never consumes) touches: a clear upward swipe opens the player, taps / tab drags are untouched
                .pointerInput(showMiniPlayer, swipeUpPx) {
                    if (!showMiniPlayer) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var dx = 0f
                        var dy = 0f
                        var fired = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            dx += change.position.x - change.previousPosition.x
                            dy += change.position.y - change.previousPosition.y
                            if (!fired && -dy > swipeUpPx && -dy > abs(dx) * 1.6f) {
                                fired = true
                                dockView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                currentSwipeUp?.invoke()
                            }
                        }
                    }
                }
                .navigationBarsPadding()
                .padding(
                    start = sideMargin,
                    end = sideMargin,
                    bottom = if (floating) BottomGap else 4.dp
                )
        ) {
            AnimatedVisibility(
                visible = showMiniPlayer,
                enter = expandVertically(tween(300)) + fadeIn(tween(300)),
                exit = shrinkVertically(tween(240)) + fadeOut(tween(180))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = StackGap)
                        // narrower by the search circle while collapsed, so it sits beside the circle
                        .layout { measurable, c ->
                            val w = (c.maxWidth - ((barPx + gapPx) * collapse.value).roundToInt()).coerceAtLeast(0)
                            val placeable = measurable.measure(c.copy(minWidth = w, maxWidth = w))
                            layout(c.maxWidth, placeable.height) { placeable.place(0, 0) }
                        }
                        // ...and glides down into the row the tab pill just left
                        .graphicsLayer { translationY = collapse.value * stackPx }
                ) {
                    miniPlayer { collapse.value }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RowGap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(BarHeight)
                        // the pill narrows towards the circle and slides under it; it keeps its true rounded shape
                        .layout { measurable, c ->
                            val p = collapse.value
                            val w = (pillFullPx + (barPx - pillFullPx) * p).roundToInt().coerceAtLeast(1)
                            val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, c.maxHeight.coerceAtLeast(1)))
                            val x = ((pillFullPx + gapPx) * p).roundToInt()
                            layout(c.maxWidth, placeable.height) { placeable.place(x, 0) }
                        }
                        .graphicsLayer { alpha = (1f - collapse.value * 1.15f).coerceIn(0f, 1f) }
                        .translucentLiquidGlass(hazeState, pillShape)
                ) {
                    // the tab row keeps its full width while the glass narrows (it is clipped and faded, never squashed)
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .layout { measurable, c ->
                                val placeable = measurable.measure(
                                    androidx.compose.ui.unit.Constraints.fixed(pillFullPx, c.maxHeight)
                                )
                                layout(c.maxWidth, c.maxHeight) {
                                    placeable.place((c.maxWidth - pillFullPx) / 2, 0)
                                }
                            }
                            .graphicsLayer { alpha = (1f - collapse.value * 2.2f).coerceIn(0f, 1f) }
                    ) {
                        GlassTabRow(
                            items = pillItems,
                            selectedIndex = selectedIndex,
                            hazeState = hazeState,
                            onSelect = onSelect
                        )
                    }
                }
                SearchCircle(
                    item = circleItem,
                    selected = selectedIndex == circleIndex,
                    hazeState = hazeState,
                    onClick = { onSelect(circleIndex) }
                )
            }
        }
    }
}

@Composable
private fun SearchCircle(
    item: GlassNavItem,
    selected: Boolean,
    hazeState: HazeState,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(BarHeight)
            .translucentLiquidGlass(hazeState, CircleShape)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .testTag(item.testTag)
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                this.selected = selected
            },
        contentAlignment = Alignment.Center
    ) {
        // same colour whether selected or not: the button never tints
        Icon(
            imageVector = if (selected) item.selectedIcon else item.icon,
            contentDescription = item.label,
            tint = navInk().copy(alpha = 0.94f),
            modifier = Modifier.size(28.dp)
        )
    }
}

/** Icons and labels on the glass dock: black on the light theme, white on dark. */
@Composable
private fun navInk(): Color =
    if (MaterialTheme.colorScheme.background.luminance() > 0.5f) Color.Black else Color.White

@Composable
private fun GlassTabRow(
    items: List<GlassNavItem>,
    selectedIndex: Int,
    hazeState: HazeState,
    onSelect: (Int) -> Unit
) {
    val count = items.size
    val density = LocalDensity.current
    val view = LocalView.current
    val tactile = com.example.ui.theme.LocalTactileHaptics.current
    val scope = rememberCoroutineScope()

    var target by remember { mutableIntStateOf(selectedIndex.coerceIn(0, count - 1)) }
    var settleTick by remember { mutableIntStateOf(0) }
    var pressed by remember { mutableStateOf(false) }
    val slot = remember { Animatable(target.toFloat()) }
    val stretchAnim = remember { Animatable(0f) }
    // +1 = the lens is travelling right, -1 = left: the leading edge runs ahead, the trailing edge stays put
    var stretchDir by remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    val lift by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "nav_slider_lift"
    )
    val sliderAlpha by animateFloatAsState(
        targetValue = if (selectedIndex in 0 until count) 1f else 0f,
        animationSpec = tween(220),
        label = "nav_slider_alpha"
    )

    LaunchedEffect(selectedIndex) {
        if (selectedIndex in 0 until count) {
            target = selectedIndex
            settleTick++
        }
    }
    // Settle on the target tab with a soft, slightly bouncy spring (also runs after a drag is released).
    LaunchedEffect(settleTick) {
        slot.animateTo(target.toFloat(), spring(dampingRatio = 0.82f, stiffness = 380f))
    }

    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentSelected by rememberUpdatedState(selectedIndex)
    val primary = MaterialTheme.colorScheme.primary

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(PillInset)
            .pointerInput(count, tactile) {
                val tabW = size.width.toFloat() / count
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    var dragging = false
                    var lastUnder = -1
                    var lastPos = slot.value
                    val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        tracker.addPosition(change.uptimeMillis, change.position)
                        if (!dragging && abs(change.position.x - down.position.x) > viewConfiguration.touchSlop) {
                            dragging = true
                        }
                        if (dragging) {
                            change.consume()
                            val pos = ((change.position.x - tabW / 2f) / tabW).coerceIn(0f, (count - 1).toFloat())
                            val delta = pos - lastPos
                            lastPos = pos
                            if (delta != 0f) stretchDir = if (delta > 0f) 1f else -1f
                            // UNDISPATCHED: the slider is already at the finger when this returns (no queued lag)
                            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { slot.snapTo(pos) }
                            scope.launch {
                                stretchAnim.animateTo(min(abs(delta) * 3.2f, 0.34f), spring(stiffness = Spring.StiffnessHigh))
                                stretchAnim.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 240f))
                            }
                            val under = pos.roundToInt()
                            if (under != lastUnder) {
                                if (lastUnder != -1 && tactile) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                lastUnder = under
                            }
                        }
                    }
                    val index = if (dragging) {
                        // the finger decides (the animatable could still be catching up), plus a small fling projection
                        val vx = tracker.calculateVelocity().x
                        (lastPos + (vx / tabW) * 0.08f).roundToInt().coerceIn(0, count - 1)
                    } else {
                        (down.position.x / tabW).toInt().coerceIn(0, count - 1)
                    }
                    pressed = false
                    target = index
                    settleTick++
                    if (index != currentSelected) {
                        if (!dragging && tactile) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        currentOnSelect(index)
                    }
                }
            }
    ) {
        val tabPx = with(density) { (maxWidth / count).toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val lensRimPx = with(density) { 14.dp.toPx() }   // bevel width kept proportional to the 56dp nav pill

        // lens size follows the press "lift" and the gel stretch, read only while drawing
        val lensStretch = { maxOf(stretchAnim.value, min(abs(slot.velocity) * 0.035f, 0.34f)) }
        val lensScaleX = { (1f + 0.06f * lift) * (1f + lensStretch()) }
        // volume is kept: the longer the lens, the flatter it gets
        val lensScaleY = { (1f + 0.06f * lift) * (1f - lensStretch() * 0.45f) }
        val lensDir = { if (abs(slot.velocity) > 0.05f) (if (slot.velocity > 0f) 1f else -1f) else stretchDir }
        // Scaling around the TRAILING edge makes the leading edge run ahead (gel stretch); the centre moves with it.
        val lensCenterX = {
            val w = tabPx * lensScaleX()
            val left = slot.value * tabPx
            if (lensDir() > 0f) left + w / 2f else left + tabPx - w / 2f
        }

        // Glass body: the same Haze liquid glass as the navbar, or clean static solid pill when solid mode is on
        val solidNav = com.example.ui.theme.LocalSolidMaterial.current
        Box(
            Modifier
                .size(maxWidth / count, maxHeight)
                .graphicsLayer {
                    translationX = slot.value * tabPx
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (lensDir() > 0f) 0f else 1f, 0.5f)
                    scaleX = lensScaleX()
                    scaleY = lensScaleY()
                    alpha = sliderAlpha
                }
                .clip(CircleShape)
                .then(
                    when {
                        solidNav -> Modifier.background(Color(0xFF2B2E36))
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                            Modifier.hazeGlass(input = HazeInput.Sources(state = hazeState), style = SliderLensGlassStyle)
                        else -> Modifier.background(Color.White.copy(alpha = 0.12f))
                    }
                )
                .then(
                    if (solidNav) Modifier
                    else Modifier
                        .background(SliderSheenBrush)
                        .border(0.9.dp, SliderBorderBrush, CircleShape) // thin lit rim = liquid glass edge
                )
        )

        // The tab icons / labels are refracted by the kit's glass-lens shader in glass mode, or clean static in solid mode.
        Row(
            Modifier
                .fillMaxSize()
                .then(
                    if (solidNav) Modifier else Modifier.glassLens(
                        centerX = { lensCenterX() },
                        centerY = { heightPx / 2f },
                        halfWidth = { tabPx / 2f * lensScaleX() },
                        halfHeight = { heightPx / 2f * lensScaleY() },
                        strength = { sliderAlpha },
                        rimPx = lensRimPx,
                        bend = 0.40f,
                        dispersion = 0.04f,
                        zoom = 1.03f,
                        shine = 0.12f
                    )
                )
        ) {
            items.forEachIndexed { index, item ->
                NavTab(
                    item = item,
                    index = index,
                    slot = slot,
                    sliderAlpha = { sliderAlpha },
                    selectedColor = navInk(),
                    isSelected = index == selectedIndex,
                    modifier = Modifier.weight(1f),
                    onTap = {
                        target = index
                        settleTick++
                        currentOnSelect(index)
                    }
                )
            }
        }
    }
}

@Composable
private fun NavTab(
    item: GlassNavItem,
    index: Int,
    slot: Animatable<Float, *>,
    sliderAlpha: () -> Float,
    selectedColor: Color,
    isSelected: Boolean,
    modifier: Modifier,
    onTap: () -> Unit
) {
    // proximity is read inside graphicsLayer, so sliding never recomposes the tabs (smooth at 60/120 fps)
    fun proximity(): Float = (1f - abs(slot.value - index)).coerceIn(0f, 1f) * sliderAlpha()

    Row(
        modifier = modifier
            .fillMaxHeight()
            .testTag(item.testTag)
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                selected = isSelected
                onClick(label = item.label) { onTap(); true }
            },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                tint = selectedColor.copy(alpha = 0.82f),
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 1f - proximity() }
            )
            Icon(
                imageVector = item.selectedIcon,
                contentDescription = null,
                tint = selectedColor,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = proximity() }
            )
        }
        // The label grows out of the icon as the bubble arrives (width read in layout: no recomposition)
        Text(
            text = item.label,
            color = selectedColor,
            style = MaterialTheme.typography.labelLarge.opticallyCentred(20f),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .layout { measurable, c ->
                    val p = proximity()
                    val placeable = measurable.measure(c.copy(minWidth = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity))
                    val w = (placeable.width * p).roundToInt()
                    layout(w, placeable.height) { placeable.place(0, 0) }
                }
                .padding(start = 6.dp)
                .graphicsLayer { alpha = ((proximity() - 0.35f) / 0.65f).coerceIn(0f, 1f) }
        )
    }
}


/**
 * Optical vertical centring for single-line labels: the default line box has uneven space above and below the
 * glyphs, which makes a label sit lower than the icon it belongs to. Trimming both sides and centring the line
 * puts the letters (not the line box) on the centre line.
 */
private fun TextStyle.opticallyCentred(lineHeightSp: Float): TextStyle = copy(
    lineHeight = lineHeightSp.sp,
    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
        alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
        trim = androidx.compose.ui.text.style.LineHeightStyle.Trim.Both
    )
)

/**
 * Material 3 tab row with ONE sliding pill (instead of a background per tab): tap, or drag the pill with a finger.
 * While it travels the pill stretches along the direction of motion, the leading edge running ahead and the trailing
 * edge catching up, then settles with a soft bounce. Same gesture model as the glass dock's slider.
 */
@Composable
private fun M3TabRow(
    items: List<GlassNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val count = items.size
    val density = LocalDensity.current
    val view = LocalView.current
    val tactile = com.example.ui.theme.LocalTactileHaptics.current
    val scope = rememberCoroutineScope()

    var target by remember { mutableIntStateOf(selectedIndex.coerceIn(0, count - 1)) }
    var settleTick by remember { mutableIntStateOf(0) }
    var pressed by remember { mutableStateOf(false) }
    var stretchDir by remember { mutableIntStateOf(1) }
    val slot = remember { Animatable(target.toFloat()) }
    val stretchAnim = remember { Animatable(0f) }
    val lift by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "m3_nav_slider_lift"
    )

    LaunchedEffect(selectedIndex) {
        if (selectedIndex in 0 until count) {
            target = selectedIndex
            settleTick++
        }
    }
    LaunchedEffect(settleTick) {
        slot.animateTo(target.toFloat(), spring(dampingRatio = 0.82f, stiffness = 380f))
    }

    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentSelected by rememberUpdatedState(selectedIndex)
    val pillColor = MaterialTheme.colorScheme.secondaryContainer

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(count, tactile) {
                val tabW = size.width.toFloat() / count
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    var dragging = false
                    var lastUnder = -1
                    var lastPos = slot.value
                    val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        tracker.addPosition(change.uptimeMillis, change.position)
                        if (!dragging && abs(change.position.x - down.position.x) > viewConfiguration.touchSlop) {
                            dragging = true
                        }
                        if (dragging) {
                            change.consume()
                            val pos = ((change.position.x - tabW / 2f) / tabW).coerceIn(0f, (count - 1).toFloat())
                            val delta = pos - lastPos
                            lastPos = pos
                            if (delta != 0f) stretchDir = if (delta > 0f) 1 else -1
                            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { slot.snapTo(pos) }
                            scope.launch {
                                stretchAnim.animateTo(min(abs(delta) * 1.8f, 0.22f), spring(stiffness = Spring.StiffnessHigh))
                                stretchAnim.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 260f))
                            }
                            val under = pos.roundToInt()
                            if (under != lastUnder) {
                                if (lastUnder != -1 && tactile) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                lastUnder = under
                            }
                        }
                    }
                    val index = if (dragging) {
                        val vx = tracker.calculateVelocity().x
                        (lastPos + (vx / tabW) * 0.08f).roundToInt().coerceIn(0, count - 1)
                    } else {
                        (down.position.x / tabW).toInt().coerceIn(0, count - 1)
                    }
                    pressed = false
                    target = index
                    settleTick++
                    if (index != currentSelected) {
                        if (!dragging && tactile) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        currentOnSelect(index)
                    }
                }
            }
    ) {
        val tabPx = with(density) { (maxWidth / count).toPx() }

        // The pill. Stretch comes from the finger/spring speed; the pivot is the trailing edge so only the leading
        // edge runs ahead. Read inside graphicsLayer only: sliding never recomposes anything.
        Box(
            Modifier
                .size(maxWidth / count, maxHeight)
                .graphicsLayer {
                    val v = slot.velocity
                    val dir = if (abs(v) > 0.05f) (if (v > 0f) 1 else -1) else stretchDir
                    val stretch = maxOf(stretchAnim.value, min(abs(v) * 0.02f, 0.22f))
                    translationX = slot.value * tabPx
                    scaleX = (1f + 0.04f * lift) * (1f + stretch)
                    scaleY = (1f + 0.04f * lift) * (1f - stretch * 0.4f)
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (dir > 0) 0f else 1f, 0.5f)
                }
                .background(pillColor, CircleShape)
        )

        Row(Modifier.fillMaxSize()) {
            items.forEachIndexed { index, item ->
                val isSelected = index == selectedIndex
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                    label = "m3NavTabContent"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics {
                            selected = isSelected
                            role = Role.Tab
                            onClick(label = item.label) { currentOnSelect(index); true }
                        }
                        .testTag(item.testTag),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = if (isSelected) item.selectedIcon else item.icon,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = item.label,
                            color = contentColor,
                            style = MaterialTheme.typography.labelSmall.opticallyCentred(12f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
