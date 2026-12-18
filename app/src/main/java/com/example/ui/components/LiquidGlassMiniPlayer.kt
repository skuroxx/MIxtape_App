package com.example.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.offset
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape as RR
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.PlaybackState
import dev.chrisbanes.haze.HazeState

/** Height of the glass mini player (without the gap under it), for reserving space above the tab row. */
val LiquidMiniPlayerHeight = 72.dp

/** Vertical room the mini player takes in the layout: its height plus the gap above the tab row. */
val LiquidMiniPlayerReservedHeight = LiquidMiniPlayerHeight + 8.dp

private val MiniShape = RoundedCornerShape(30.dp)

/**
 * Frosted-glass mini player (v65, matches the reference screenshots): a wide rounded panel with real Haze blur over the
 * content behind it, a song-tinted hairline instead of a white ring, the same cover as the full player on the left,
 * title + artist, then previous / a round glass play button / next. Playback progress is a thin line along the bottom
 * edge, drawn in the draw phase only so the bar never recomposes per tick.
 *
 * With Material 3 Expressive on, the original solid tonal bar is kept.
 */
@Composable
fun LiquidGlassMiniPlayer(
    playbackState: PlaybackState,
    hazeState: HazeState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
    onSkipPrevious: () -> Unit = {},
    onOpenLyrics: () -> Unit = onExpand,
    onSwipeDown: (() -> Unit)? = null,
    /** Live (position-ticking) playback state; only read while drawing so the bar never recomposes per tick. */
    livePlayback: StateFlow<PlaybackState>? = null,
    /** 0 = full width above the tab bar, 1 = docked next to the search circle (prev / next fold away). */
    compact: () -> Float = { 0f }
) {
    val track = playbackState.currentTrack ?: return
    val interaction = remember { MutableInteractionSource() }
    val density = LocalDensity.current
    val view = LocalView.current
    val swipeSkipEnabled = com.example.ui.theme.LocalMiniPlayerSwipeSkip.current
    val coverOpensLyrics = com.example.ui.theme.LocalMiniPlayerCoverLyrics.current
    val swipeThresholdPx = with(density) { 52.dp.toPx() }
    val downThresholdPx = with(density) { 42.dp.toPx() }
    val live: State<PlaybackState>? = livePlayback?.collectAsStateWithLifecycle()
    val progress: () -> Float = {
        val p = live?.value ?: playbackState
        if (p.durationMs > 0L) (p.positionMs.toFloat() / p.durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    }

    val material3Ui = com.example.ui.theme.LocalMaterial3Ui.current
    val m3Bg = MaterialTheme.colorScheme.surfaceContainerHigh
    val m3Track = MaterialTheme.colorScheme.surfaceVariant
    val m3Primary = MaterialTheme.colorScheme.primary
    val m3OnSurface = MaterialTheme.colorScheme.onSurface
    val m3OnSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val m3PrimaryContainer = MaterialTheme.colorScheme.primaryContainer
    val m3OnPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer
    val shape = if (material3Ui) RoundedCornerShape(18.dp) else MiniShape
    val albumColors = com.example.ui.theme.LocalAlbumColorState.current
    val progressFallback = MaterialTheme.colorScheme.primary

    // Drag the whole bar with the finger through a rubber band (growing resistance); on release it springs back with
    // a small bounce. A long enough horizontal drag still skips, a long enough downward drag still collapses.
    val scope = rememberCoroutineScope()
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val rubberLimitPx = with(density) { 90.dp.toPx() }
    fun rubber(d: Float): Float = d * 0.55f / (1f + kotlin.math.abs(d) / (rubberLimitPx * 2f))
    fun springHome() {
        val fromX = dragX
        val fromY = dragY
        scope.launch {
            animate(fromX, 0f, animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium)) { v, _ -> dragX = v }
        }
        scope.launch {
            animate(fromY, 0f, animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium)) { v, _ -> dragY = v }
        }
    }

    Row(
        modifier = modifier
            .pointerInput(track.videoId, swipeThresholdPx, swipeSkipEnabled) {
                var totalX = 0f
                var totalY = 0f
                // The bar is NOT free-floating: the first clear movement locks one axis (sideways = skip, down =
                // collapse) and the other axis stays put, so it can no longer be dragged around the screen.
                var axis = 0 // 0 = undecided, 1 = horizontal, 2 = vertical
                detectDragGestures(
                    onDragStart = { totalX = 0f; totalY = 0f; axis = 0 },
                    onDrag = { change, dragAmount ->
                        totalX += dragAmount.x
                        totalY += dragAmount.y
                        if (axis == 0 && (kotlin.math.abs(totalX) > 12f || kotlin.math.abs(totalY) > 12f)) {
                            axis = if (kotlin.math.abs(totalX) >= kotlin.math.abs(totalY)) 1 else 2
                        }
                        change.consume()
                        dragX = if (axis == 1 && swipeSkipEnabled) rubber(totalX) * 0.6f else 0f
                        // downward follows the finger a little; upward barely moves (a tiny resistance, never up the screen)
                        dragY = if (axis == 2) (if (totalY > 0f) rubber(totalY) * 0.5f else rubber(totalY) * 0.12f) else 0f
                    },
                    onDragEnd = {
                        if (axis == 1 && swipeSkipEnabled && kotlin.math.abs(totalX) > swipeThresholdPx) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            if (totalX < 0f) onSkipNext() else onSkipPrevious()
                        } else if (axis == 2 && totalY > downThresholdPx) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onSwipeDown?.invoke()
                        }
                        totalX = 0f; totalY = 0f
                        springHome()
                    },
                    onDragCancel = { totalX = 0f; totalY = 0f; springHome() }
                )
            }
            .graphicsLayer { translationX = dragX; translationY = dragY }
            .fillMaxWidth()
            .height(if (material3Ui) 64.dp else LiquidMiniPlayerHeight)
            .then(
                if (material3Ui) {
                    Modifier
                        .shadow(
                            6.dp,
                            shape,
                            ambientColor = Color.Black.copy(alpha = 0.3f),
                            spotColor = Color.Black.copy(alpha = 0.4f)
                        )
                        .clip(shape)
                        .background(m3Bg)
                } else {
                    // real frosted glass over the content behind the dock; falls back to smoked glass on weak devices
                    Modifier.hazeFrosted(hazeState, shape, blurDp = 24)
                }
            )
            .drawBehind {
                if (material3Ui) {
                    val h = 3.dp.toPx()
                    val y = size.height - h
                    drawRect(m3Track, topLeft = androidx.compose.ui.geometry.Offset(0f, y), size = Size(size.width, h))
                    val w = size.width * progress()
                    if (w > 0f) {
                        drawRect(m3Primary, topLeft = androidx.compose.ui.geometry.Offset(0f, y), size = Size(w, h))
                    }
                } else {
                    // thin progress line along the bottom edge, inset from the rounded corners
                    val inset = 24.dp.toPx()
                    val lineH = 2.dp.toPx()
                    val y = size.height - 6.dp.toPx()
                    val full = (size.width - inset * 2f).coerceAtLeast(0f)
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.10f),
                        topLeft = androidx.compose.ui.geometry.Offset(inset, y),
                        size = Size(full, lineH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(lineH / 2f)
                    )
                    val w = full * progress()
                    if (w > 0f) {
                        val accent = albumColors?.animatedAccent?.value ?: progressFallback
                        drawRoundRect(
                            color = androidx.compose.ui.graphics.lerp(accent, Color.White, 0.45f).copy(alpha = 0.92f),
                            topLeft = androidx.compose.ui.geometry.Offset(inset, y),
                            size = Size(w, lineH),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(lineH / 2f)
                        )
                    }
                }
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onExpand)
            .padding(start = if (material3Ui) 8.dp else 10.dp, end = if (material3Ui) 6.dp else 12.dp)
            .testTag("mini_player_bar"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Settings > "Squircle mini player": on = rounded square (default look); off = round cover that spins while playing
        val squircle = com.example.ui.theme.LocalSquircleMiniPlayer.current
        val occluded = com.example.ui.theme.LocalSheetOccluded.current
        val isResumed = rememberIsResumed()
        val angleState: State<Float>? = if (!squircle && playbackState.isPlaying && !occluded && isResumed) {
            val spin = androidx.compose.animation.core.rememberInfiniteTransition(label = "mini_spin")
            spin.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                    animation = tween(durationMillis = 14_000, easing = androidx.compose.animation.core.LinearEasing)
                ),
                label = "mini_spin_angle"
            )
        } else null
        // Same cover as the full player: the registry's canonical URL, refreshed when a better cover is found
        val artVersion = com.example.data.model.ArtworkRegistry.version.intValue
        val miniArtUrl = remember(track.videoId, track.thumbnailUrl, artVersion) {
            com.example.data.model.ArtworkRegistry.peekUrl(track)
        }
        val miniArtShape = if (squircle) RoundedCornerShape(if (material3Ui) 12.dp else 16.dp) else androidx.compose.foundation.shape.CircleShape
        ArtworkImage(
            url = miniArtUrl,
            contentDescription = stringResource(R.string.cd_album_art),
            decodeSizePx = 300,
            retainPreviousOnLoad = true,
            modifier = Modifier
                .size(if (material3Ui) 48.dp else 54.dp)
                .clip(miniArtShape)
                .then(if (coverOpensLyrics) Modifier.clickable(onClick = onOpenLyrics) else Modifier)
                .graphicsLayer { rotationZ = angleState?.value ?: 0f },
            shape = miniArtShape
        )

        Spacer(Modifier.width(if (material3Ui) 12.dp else 14.dp))

        Crossfade(
            targetState = track,
            animationSpec = tween(280),
            modifier = Modifier.weight(1f),
            label = "mini_glass_text"
        ) { shownTrack ->
            val err = playbackState.errorMessage?.takeIf { shownTrack.videoId == track.videoId }
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MarqueeText(
                        text = shownTrack.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (material3Ui) FontWeight.Medium else FontWeight.SemiBold, fontSize = if (material3Ui) 16.sp else 17.sp),
                        color = if (material3Ui) m3OnSurface else Color.White,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (shownTrack.isExplicit) {
                        ExplicitBadge(
                            containerColor = (if (material3Ui) m3OnSurface else Color.White).copy(alpha = 0.22f),
                            contentColor = if (material3Ui) m3OnSurface else Color.White
                        )
                    }
                }
                MarqueeText(
                    text = err ?: shownTrack.artist,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                    color = when {
                        err != null -> MaterialTheme.colorScheme.error
                        material3Ui -> m3OnSurfaceVariant
                        else -> Color.White.copy(alpha = 0.62f)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // previous: folds away while docked beside the search circle
        IconButton(
            onClick = onSkipPrevious,
            modifier = Modifier
                .layout { measurable, c ->
                    val placeable = measurable.measure(c)
                    val w = (placeable.width * (1f - compact())).toInt().coerceAtLeast(0)
                    layout(w, placeable.height) { placeable.place(0, 0) }
                }
                .graphicsLayer { alpha = (1f - compact() * 1.6f).coerceIn(0f, 1f) }
                .size(40.dp)
                .testTag("mini_player_prev")
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipPrevious,
                contentDescription = null,
                tint = if (material3Ui) m3OnSurface else Color.White,
                modifier = Modifier.size(if (material3Ui) 26.dp else 30.dp)
            )
        }

        if (rememberDebouncedFlag(playbackState.isBuffering)) {
            Box(Modifier.size(if (material3Ui) 40.dp else 56.dp).then(if (material3Ui) Modifier else Modifier.glassControl(androidx.compose.foundation.shape.CircleShape)), contentAlignment = Alignment.Center) {
                WavyLoadingIndicator(
                    size = 24.dp,
                    strokeWidth = 2.5.dp,
                    color = if (material3Ui) m3Primary else Color.White,
                    alwaysWavy = true
                )
            }
        } else {
            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier
                    .size(if (material3Ui) 40.dp else 56.dp)
                    .then(
                        if (material3Ui) Modifier
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(m3PrimaryContainer)
                        else Modifier.glassControl(androidx.compose.foundation.shape.CircleShape)
                    )
                    .testTag("mini_player_play_pause")
            ) {
                Icon(
                    imageVector = when {
                        playbackState.errorMessage != null -> Icons.Rounded.Refresh
                        playbackState.isPlaying -> Icons.Rounded.Pause
                        else -> Icons.Rounded.PlayArrow
                    },
                    contentDescription = stringResource(R.string.cd_play_pause),
                    tint = if (material3Ui) m3OnPrimaryContainer else Color.White,
                    modifier = Modifier
                        .size(if (material3Ui) 24.dp else 32.dp)
                        // A triangle's weight sits toward its flat side, so the bare glyph reads slightly left of
                        // the circle's centre. Nudge only the play glyph right by about 3 % of its size (by eye,
                        // tune PlayGlyphNudgeFraction); pause and refresh are symmetric and stay put.
                        .then(
                            if (playbackState.errorMessage == null && !playbackState.isPlaying)
                                Modifier.offset(x = (if (material3Ui) 24.dp else 32.dp) * PlayGlyphNudgeFraction)
                            else Modifier
                        )
                )
            }
        }

        // next: folds away while docked
        IconButton(
            onClick = onSkipNext,
            modifier = Modifier
                .layout { measurable, c ->
                    val placeable = measurable.measure(c)
                    val w = (placeable.width * (1f - compact())).toInt().coerceAtLeast(0)
                    layout(w, placeable.height) { placeable.place(0, 0) }
                }
                .graphicsLayer { alpha = (1f - compact() * 1.6f).coerceIn(0f, 1f) }
                .size(40.dp)
                .testTag("mini_player_next")
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipNext,
                contentDescription = stringResource(R.string.cd_next_track),
                tint = if (material3Ui) m3OnSurface else Color.White,
                modifier = Modifier.size(if (material3Ui) 26.dp else 30.dp)
            )
        }
    }
}

/** Optical nudge of the play triangle to the right, as a fraction of its own size. */
private const val PlayGlyphNudgeFraction = 0.03f
