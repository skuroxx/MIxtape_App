package com.example.ui.components

import androidx.compose.ui.graphics.toArgb
import com.example.data.model.MiniSeekStyle
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.model.displayArtists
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.PlaybackState
import dev.chrisbanes.haze.HazeState

/** Height of the glass mini player (without the gap under it), scaled to match the 72 dp navbar. */
val LiquidMiniPlayerHeight = 70.dp

/** Vertical room the mini player takes in the layout: its height plus the gap above the tab row. */
val LiquidMiniPlayerReservedHeight = LiquidMiniPlayerHeight + 8.dp

private val MiniShape = RoundedCornerShape(percent = 50)

/**
 * Frosted-glass mini player (v65, matches the reference screenshots): a wide rounded panel with real Haze blur over the
 * content behind it, a song-tinted hairline instead of a white ring, the same cover as the full player on the left,
 * title + artist, a filled play circle and a tinted next circle. No seek or progress line.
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
    compact: () -> Float = { 0f },
    onSeek: (Long) -> Unit = {}
) {
    val track = playbackState.currentTrack ?: return
    val interaction = remember { MutableInteractionSource() }
    val density = LocalDensity.current
    val view = LocalView.current
    val swipeSkipEnabled = com.example.ui.theme.LocalMiniPlayerSwipeSkip.current
    val coverOpensLyrics = com.example.ui.theme.LocalMiniPlayerCoverLyrics.current
    val swipeThresholdPx = with(density) { 52.dp.toPx() }
    val downThresholdPx = with(density) { 42.dp.toPx() }
    val material3Ui = com.example.ui.theme.LocalMaterial3Ui.current
    val m3Bg = MaterialTheme.colorScheme.surfaceContainerHigh
    val m3Track = MaterialTheme.colorScheme.surfaceVariant
    val m3Primary = MaterialTheme.colorScheme.primary
    val m3OnSurface = MaterialTheme.colorScheme.onSurface
    val m3OnSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val m3PrimaryContainer = MaterialTheme.colorScheme.primaryContainer
    val m3OnPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer
    val shape = MiniShape
    val albumColors = com.example.ui.theme.LocalAlbumColorState.current
    // white on dark glass, black on light glass
    val glassInk = MaterialTheme.colorScheme.onSurface
    val lightGlass = MaterialTheme.colorScheme.background.luminance() > 0.5f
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
            animate(fromX, 0f, animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMedium)) { v, _ -> dragX = v }
        }
        scope.launch {
            animate(fromY, 0f, animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMedium)) { v, _ -> dragY = v }
        }
    }

    // Settings > "Squircle mini player": off (default) = round cover, on = 3 dp square. Both run edge to edge.
    val squircle = com.example.ui.theme.LocalSquircleMiniPlayer.current
    // Same cover as the full player: the registry's canonical URL, refreshed when a better cover is found
    val artVersion = com.example.data.model.ArtworkRegistry.version.intValue
    val miniArtUrl = remember(track.videoId, track.thumbnailUrl, artVersion) {
        com.example.data.model.ArtworkRegistry.peekUrl(track)
    }
    val barHeight = if (material3Ui) 64.dp else LiquidMiniPlayerHeight
    val accent = albumColors?.targetPalette?.accent ?: progressFallback
    val seekStyle = com.example.ui.theme.LocalMiniSeekStyle.current
    val ringSeek = seekStyle == MiniSeekStyle.RING || seekStyle == MiniSeekStyle.HALF_RING
    // the artwork's colour, turned half way round the colour wheel
    val seekColor by androidx.compose.animation.animateColorAsState(
        targetValue = remember(accent, lightGlass) { oppositeOnColorWheel(accent, lightGlass) },
        animationSpec = androidx.compose.animation.core.tween(400),
        label = "mini_seek_color"
    )
    val seekTrack = glassInk.copy(alpha = 0.18f)

    Box(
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
                        } else if ((axis == 2 && totalY < -downThresholdPx) ||
                            (kotlin.math.abs(totalX) < 60f && kotlin.math.abs(totalY) < 60f)) {
                            onExpand() // a tap that slid a little, or a swipe up
                        }
                        totalX = 0f; totalY = 0f
                        springHome()
                    },
                    onDragCancel = { totalX = 0f; totalY = 0f; springHome() }
                )
            }
            .graphicsLayer { translationX = dragX; translationY = dragY }
            .fillMaxWidth()
            .height(barHeight)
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
                    Modifier.clearGlass(hazeState, shape)
                }
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onExpand)
            .testTag("mini_player_bar")
    ) {
        // edge to edge off = clean glass, with no artwork colour on the bar
        if (com.example.ui.theme.LocalMiniEdgeArt.current) {
            MiniBackdrop(url = miniArtUrl, accent = accent, light = lightGlass, modifier = Modifier.matchParentSize())
        }
        Row(
            modifier = Modifier.matchParentSize().padding(end = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
        // a ring needs a round cover and some room around it
        val edge = com.example.ui.theme.LocalMiniEdgeArt.current && !ringSeek
        // the square cover only exists inside the bar: edge to edge is always the circle that fits its end
        val square = squircle && !ringSeek && !com.example.ui.theme.LocalMiniEdgeArt.current
        val miniArtShape = if (square) RoundedCornerShape(14.dp) else CircleShape
        // square by the height actually given, so the circle stays a circle when the bar shrinks beside Search
        // the square sits a little further in, so the bar's round end doesn't crowd its corners
        Box(Modifier.padding(start = if (square) 6.dp else 0.dp).fillMaxHeight().aspectRatio(1f)) {
        ArtworkImage(
            url = miniArtUrl,
            contentDescription = stringResource(R.string.cd_album_art),
            decodeSizePx = 300,
            retainPreviousOnLoad = true,
            modifier = Modifier
                .fillMaxSize()
                .padding(if (ringSeek) 8.dp else if (edge) 0.dp else if (square) 6.dp else 7.dp)
                .clip(miniArtShape)
                .then(if (coverOpensLyrics) Modifier.clickable(onClick = onOpenLyrics) else Modifier),
            shape = miniArtShape
        )
        if (ringSeek) {
            MiniRingProgress(
                half = seekStyle == MiniSeekStyle.HALF_RING,
                live = livePlayback,
                playbackState = playbackState,
                color = seekColor,
                trackColor = seekTrack,
                modifier = Modifier.matchParentSize()
            )
        }
        }

        Spacer(Modifier.width(12.dp))

        Crossfade(
            targetState = track,
            animationSpec = tween(280),
            modifier = Modifier.weight(1f),
            label = "mini_glass_text"
        ) { shownTrack ->
            val err = playbackState.errorMessage?.takeIf { shownTrack.videoId == track.videoId }
            // Same quiet retry line as Now Playing ("Reconnecting, attempt 2 of 4"), never next to a hard error.
            val retryNote = playbackState.statusMessage
                ?.takeIf { err == null && playbackState.isBuffering && shownTrack.videoId == track.videoId }
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MarqueeText(
                        text = shownTrack.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (material3Ui) FontWeight.Medium else FontWeight.SemiBold, fontSize = if (material3Ui) 16.sp else 17.sp),
                        color = if (material3Ui) m3OnSurface else glassInk,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (shownTrack.isExplicit) {
                        ExplicitBadge(
                            containerColor = (if (material3Ui) m3OnSurface else glassInk).copy(alpha = 0.22f),
                            contentColor = if (material3Ui) m3OnSurface else glassInk
                        )
                    }
                }
                MarqueeText(
                    text = err ?: retryNote ?: displayArtists(shownTrack.artist),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                    color = when {
                        err != null -> MaterialTheme.colorScheme.error
                        material3Ui -> m3OnSurfaceVariant
                        else -> glassInk.copy(alpha = 0.66f)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        // [Cover] [Title / Artist] [Play/Pause] [Next], both buttons on filled circles
        Box(
            modifier = Modifier
                .size(MiniButtonSize)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .clickable(role = Role.Button, onClick = onTogglePlayPause)
                .testTag("mini_player_play_pause"),
            contentAlignment = Alignment.Center
        ) {
            val onPrimary = MaterialTheme.colorScheme.onPrimary
            if (rememberDebouncedFlag(playbackState.isBuffering)) {
                WavyLoadingIndicator(size = 22.dp, strokeWidth = 2.5.dp, color = onPrimary, alwaysWavy = true)
            } else {
                val showPlay = playbackState.errorMessage == null && !playbackState.isPlaying
                Icon(
                    imageVector = when {
                        playbackState.errorMessage != null -> Icons.Rounded.Refresh
                        playbackState.isPlaying -> Icons.Rounded.Pause
                        else -> Icons.Rounded.PlayArrow
                    },
                    contentDescription = stringResource(R.string.cd_play_pause),
                    tint = onPrimary,
                    modifier = Modifier
                        .size(MiniPlayIconSize)
                        .then(if (showPlay) Modifier.offset(x = MiniPlayIconSize * PlayGlyphNudgeFraction) else Modifier)
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        // next: stays beside play, also while docked next to the search circle
        Box(
            modifier = Modifier
                .size(MiniButtonSize)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.26f))
                .clickable(role = Role.Button, onClick = onSkipNext)
                .testTag("mini_player_next"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipNext,
                contentDescription = stringResource(R.string.cd_next_track),
                tint = glassInk,
                modifier = Modifier.size(MiniPlayIconSize)
            )
        }
        }
        if (seekStyle == MiniSeekStyle.LINE) {
            MiniLineSeekbar(
                live = livePlayback,
                playbackState = playbackState,
                color = seekColor,
                trackColor = seekTrack,
                onSeek = onSeek,
                // starts after the cover and stops before the pill's rounded end
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(start = barHeight + 8.dp, end = 30.dp)
            )
        }
    }
}

/**
 * The cover carried across the whole bar: a blurred copy of the art plus the song colour, strongest beside the cover
 * and fading out towards the end, where only the glass is left.
 */
@Composable
private fun MiniBackdrop(url: String, accent: Color, light: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lightweight = com.example.ui.theme.LocalLightweightEffects.current
    Box(modifier.fadeTowardsEnd(solidUntil = 0.2f, endAlpha = 0.12f)) {
        if (url.isNotBlank()) {
            // A tiny decode is already soft when stretched (all Android versions); 12+ adds a real blur on top.
            AsyncImage(
                model = remember(url) { ImageRequest.Builder(context).data(url).size(40).crossfade(280).build() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (lightweight) Modifier else Modifier.blur(20.dp))
            )
        }
        val veil = if (light) Color.White else Color.Black
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.34f), accent.copy(alpha = 0.10f))))
                // keeps the title readable over bright covers
                .background(veil.copy(alpha = if (light) 0.46f else 0.34f))
        )
    }
}

/** Horizontal alpha mask: fully opaque up to [solidUntil] of the width, then fading to [endAlpha]. */
private fun Modifier.fadeTowardsEnd(solidUntil: Float, endAlpha: Float = 0f): Modifier =
    this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to Color.Black,
                    solidUntil to Color.Black,
                    1f to Color.Black.copy(alpha = endAlpha)
                ),
                blendMode = BlendMode.DstIn
            )
        }

private val MiniButtonSize = 46.dp
private val MiniPlayIconSize = 26.dp

/**
 * Optical alignment of the play triangle, as a fraction of the icon size. The Material glyph is drawn from x = 8 to 19
 * in a 24 unit box, so its visual mass (the centroid, x = 11.67) sits a third of a unit left of the middle. Moving it
 * by that third puts the mass on the centre of the circle.
 */
private const val PlayGlyphNudgeFraction = 1f / 72f

/** Same colour with its hue rotated 180 degrees, kept strong enough to read on the mini player's surface. */
internal fun oppositeOnColorWheel(color: Color, lightSurface: Boolean): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    hsv[0] = (hsv[0] + 180f) % 360f
    hsv[1] = hsv[1].coerceAtLeast(0.55f)
    hsv[2] = if (lightSurface) hsv[2].coerceIn(0.45f, 0.70f) else hsv[2].coerceAtLeast(0.85f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}
