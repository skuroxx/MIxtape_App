package com.example.ui.applemusic

import com.example.ui.components.mxMarquee
import androidx.compose.foundation.basicMarquee
import com.example.data.model.displayArtists
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs

/** Everything the screens draw. Position / duration are in milliseconds, volume is 0..1. */
@Immutable
data class AppleNowPlayingState(
    val title: String,
    val artist: String,
    val artwork: ImageBitmap?,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val volume: Float = 0.5f,
    val isFavorite: Boolean = false,
    val album: String? = null,
    val isExplicit: Boolean = false
)

/** Every tap target. All default to no-ops so a screen only wires what it has. */
@Immutable
data class AppleNowPlayingActions(
    val onTogglePlay: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onSeek: (Long) -> Unit = {},
    val onVolumeChange: (Float) -> Unit = {},
    val onToggleFavorite: () -> Unit = {},
    val onMore: () -> Unit = {},
    val onLyrics: () -> Unit = {},
    val onCast: () -> Unit = {},
    val onQueue: () -> Unit = {},
    val onCollapse: () -> Unit = {}
)

private val Ink = Color.White
private val InkSoft = Color.White.copy(alpha = 0.62f)

/* ================================================================================================ classic layout */

/**
 * "Classic album card" (first reference): fluid mesh background, a rounded cover card that gently shrinks while paused,
 * title / artist with round star and more buttons, scrubber, transport, volume, lyrics and queue.
 */
@Composable
fun AppleNowPlayingClassic(
    state: AppleNowPlayingState,
    actions: AppleNowPlayingActions,
    modifier: Modifier = Modifier,
    spec: FluidMeshSpec = FluidMeshSpec()
) {
    Box(modifier.fillMaxSize()) {
        FluidMeshBackground(state.artwork, Modifier.fillMaxSize(), spec)
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(horizontal = 28.dp)
                .padding(bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CollapseChevron(actions.onCollapse)
            // The cover takes whatever height is left and never gets taller than it is wide.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                AlbumCard(state.artwork, state.isPlaying, Modifier.size(min(maxWidth, maxHeight)))
            }
            Spacer(Modifier.height(22.dp))
            TitleRow(state, actions, circleButtons = true)
            Spacer(Modifier.height(14.dp))
            PlaybackProgress(state, actions.onSeek)
            Spacer(Modifier.height(10.dp))
            TransportRow(state.isPlaying, actions)
            Spacer(Modifier.height(14.dp))
            VolumeRow(state.volume, actions.onVolumeChange)
            Spacer(Modifier.height(12.dp))
            BottomRow(actions, showCast = false)
        }
    }
}

@Composable
private fun CollapseChevron(onCollapse: () -> Unit) {
    IconButton(onClick = onCollapse, modifier = Modifier.size(40.dp)) {
        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Collapse", tint = Ink.copy(alpha = 0.7f), modifier = Modifier.size(30.dp))
    }
}

@Composable
private fun AlbumCard(artwork: ImageBitmap?, isPlaying: Boolean, modifier: Modifier = Modifier) {
    // Apple's card breathes in while playing and shrinks back when paused.
    val scale by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.86f,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 260f),
        label = "album_card_scale"
    )
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(32.dp, shape, ambientColor = Color.Black.copy(alpha = 0.45f), spotColor = Color.Black.copy(alpha = 0.55f))
            .clip(shape)
            .background(Color(0xFF2A2A30))
    ) {
        Crossfade(targetState = artwork, animationSpec = tween(600), label = "album_card_art") { art ->
            if (art != null) {
                Image(art, contentDescription = "Album artwork", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

/* ============================================================================================ edge-to-edge layout */

/**
 * "Edge to edge" (second reference): the cover is full-bleed under the status bar and melts into the same fluid mesh
 * through a vertical fade, with the controls laid over the melted part. Call `enableEdgeToEdge()` in the activity.
 */
@Composable
fun AppleNowPlayingEdgeToEdge(
    state: AppleNowPlayingState,
    actions: AppleNowPlayingActions,
    modifier: Modifier = Modifier,
    spec: FluidMeshSpec = FluidMeshSpec()
) {
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(modifier.fillMaxSize()) {
        FluidMeshBackground(state.artwork, Modifier.fillMaxSize(), spec)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val artHeight = maxHeight * 0.64f

            // Full-bleed cover. DstIn with a black -> transparent ramp erases its bottom edge into the mesh.
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(artHeight)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(0f to Color.Black, 0.58f to Color.Black, 1f to Color.Transparent),
                            blendMode = BlendMode.DstIn
                        )
                    }
            ) {
                Crossfade(targetState = state.artwork, animationSpec = tween(700), label = "edge_art") { art ->
                    if (art != null) {
                        Image(art, contentDescription = "Album artwork", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
            }

            // Keeps the clock / battery icons readable on a bright cover.
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(statusBarHeight + 72.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.38f), Color.Transparent)))
            )
            // ...and behind the controls, where the cover is only half faded.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(maxHeight * 0.5f)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.32f))))
            )

            GrabHandle(
                onCollapse = actions.onCollapse,
                modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars)
            )

            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 12.dp)
            ) {
                TitleRow(state, actions, circleButtons = false)
                Spacer(Modifier.height(14.dp))
                PlaybackProgress(state, actions.onSeek)
                Spacer(Modifier.height(12.dp))
                TransportRow(state.isPlaying, actions)
                Spacer(Modifier.height(16.dp))
                VolumeRow(state.volume, actions.onVolumeChange)
                Spacer(Modifier.height(14.dp))
                BottomRow(actions, showCast = true)
            }
        }
    }
}

@Composable
private fun GrabHandle(onCollapse: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(width = 96.dp, height = 28.dp)
            .clickable(onClick = onCollapse),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(width = 36.dp, height = 5.dp).clip(CircleShape).background(Ink.copy(alpha = 0.55f)))
    }
}

/* ========================================================================================================= parts */

@Composable
private fun TitleRow(state: AppleNowPlayingState, actions: AppleNowPlayingActions, circleButtons: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            com.example.ui.components.SongTitleWithExplicit(
                title = state.title,
                isExplicit = state.isExplicit,
                style = androidx.compose.ui.text.TextStyle(
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Ink,
                badgeSize = 16.dp,
                badgeFontSize = 10.sp,
                badgeContainerColor = Ink.copy(alpha = 0.22f),
                badgeContentColor = Ink
            )
            Text(
                text = if (circleButtons && !state.album.isNullOrBlank()) "${displayArtists(state.artist)} \u2014 ${state.album}" else displayArtists(state.artist),
                color = InkSoft,
                fontSize = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
            )
        }
        Spacer(Modifier.width(12.dp))
        RoundAction(
            icon = if (state.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            description = if (state.isFavorite) "Remove from favourites" else "Add to favourites",
            circle = circleButtons,
            onClick = actions.onToggleFavorite
        )
        Spacer(Modifier.width(if (circleButtons) 12.dp else 4.dp))
        RoundAction(Icons.Rounded.MoreHoriz, "More", circleButtons, actions.onMore)
    }
}

@Composable
private fun RoundAction(icon: ImageVector, description: String, circle: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(if (circle) 34.dp else 40.dp)
            .clip(CircleShape)
            .then(if (circle) Modifier.background(Color.White.copy(alpha = 0.22f)) else Modifier)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = Ink.copy(alpha = 0.92f), modifier = Modifier.size(if (circle) 20.dp else 26.dp))
    }
}

/** Scrubber with elapsed / remaining time. Keeps showing the dragged-to position until the player has caught up. */
@Composable
private fun PlaybackProgress(state: AppleNowPlayingState, onSeek: (Long) -> Unit) {
    val duration = state.durationMs.coerceAtLeast(0L)
    var scrub by remember { mutableStateOf<Float?>(null) }
    var pendingSeekMs by remember { mutableStateOf<Long?>(null) }

    // After a seek the player needs a moment to report the new position; showing the old one would make the bar
    // snap back for a few frames. Clear the hold once the player is there, or after a safety timeout.
    LaunchedEffect(state.positionMs) {
        val target = pendingSeekMs
        if (target != null && abs(state.positionMs - target) < 1_500L) pendingSeekMs = null
    }
    LaunchedEffect(pendingSeekMs) {
        if (pendingSeekMs != null) {
            delay(1_500L)
            pendingSeekMs = null
        }
    }

    val shownMs = scrub?.let { (it * duration).toLong() } ?: pendingSeekMs ?: state.positionMs
    val fraction = if (duration > 0L) (shownMs.toFloat() / duration).coerceIn(0f, 1f) else 0f

    Column(Modifier.fillMaxWidth()) {
        AppleBar(
            fraction = fraction,
            enabled = duration > 0L,
            onPreview = { scrub = it },
            onCommit = { f ->
                val target = (f * duration).toLong()
                pendingSeekMs = target
                scrub = null
                onSeek(target)
            },
            onCancel = { scrub = null }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(shownMs), color = InkSoft, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text("-" + formatTime((duration - shownMs).coerceAtLeast(0L)), color = InkSoft, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/**
 * The thin Apple bar used for both the scrubber and the volume: a translucent track with a lighter fill that swells
 * while it is touched. Touching anywhere jumps there; dragging follows the finger.
 *
 * The long-running touch handler reads its callbacks through [rememberUpdatedState]. Capturing them directly would
 * leave it calling the callbacks of the first composition after the song (and its duration) had changed.
 */
@Composable
fun AppleBar(
    fraction: Float,
    onPreview: (Float) -> Unit,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onCancel: () -> Unit = {},
    restHeight: Dp = 5.dp,
    activeHeight: Dp = 12.dp,
    trackAlpha: Float = 0.30f,
    fillAlpha: Float = 0.85f
) {
    var dragging by remember { mutableStateOf(false) }
    var preview by remember { mutableFloatStateOf(0f) }
    val latestPreview by rememberUpdatedState(onPreview)
    val latestCommit by rememberUpdatedState(onCommit)
    val latestCancel by rememberUpdatedState(onCancel)
    val barHeight by animateDpAsState(
        targetValue = if (dragging) activeHeight else restHeight,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 600f),
        label = "apple_bar_height"
    )
    val steady = fraction.coerceIn(0f, 1f)

    Canvas(
        modifier
            .fillMaxWidth()
            .height(32.dp)
            .semantics(mergeDescendants = true) {
                progressBarRangeInfo = ProgressBarRangeInfo(steady, 0f..1f)
                setProgress { target -> latestCommit(target.coerceIn(0f, 1f)); true }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    dragging = true
                    var f = (down.position.x / width).coerceIn(0f, 1f)
                    preview = f
                    latestPreview(f)
                    down.consume()
                    val completed = drag(down.id) { change ->
                        f = (change.position.x / width).coerceIn(0f, 1f)
                        preview = f
                        latestPreview(f)
                        change.consume()
                    }
                    dragging = false
                    if (completed) latestCommit(f) else latestCancel()
                }
            }
    ) {
        val shown = if (dragging) preview else steady
        val h = barHeight.toPx()
        val top = (size.height - h) / 2f
        val corner = CornerRadius(h / 2f)
        drawRoundRect(Ink.copy(alpha = trackAlpha), Offset(0f, top), Size(size.width, h), corner)
        if (shown > 0f) drawRoundRect(Ink.copy(alpha = fillAlpha), Offset(0f, top), Size(size.width * shown, h), corner)
    }
}

@Composable
private fun TransportRow(isPlaying: Boolean, actions: AppleNowPlayingActions) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        TransportButton(Icons.Rounded.FastRewind, "Previous", 44.dp, actions.onPrevious)
        TransportButton(
            icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            description = if (isPlaying) "Pause" else "Play",
            iconSize = 56.dp,
            onClick = actions.onTogglePlay
        )
        TransportButton(Icons.Rounded.FastForward, "Next", 44.dp, actions.onNext)
    }
}

/** White glyph that squishes on press and lights a soft round highlight behind it, like Apple's controls. */
@Composable
private fun TransportButton(icon: ImageVector, description: String, iconSize: Dp, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 500f),
        label = "transport_scale"
    )
    val glow by animateFloatAsState(if (pressed) 0.20f else 0f, tween(120), label = "transport_glow")
    Box(
        Modifier
            .size(78.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(Color.White.copy(alpha = glow))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(targetState = icon, animationSpec = tween(160), label = "transport_icon") { shown ->
            Icon(shown, contentDescription = description, tint = Ink, modifier = Modifier.size(iconSize))
        }
    }
}

@Composable
private fun VolumeRow(volume: Float, onVolumeChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Filled.VolumeMute, contentDescription = null, tint = InkSoft, modifier = Modifier.size(18.dp))
        AppleBar(
            fraction = volume,
            onPreview = onVolumeChange,
            onCommit = onVolumeChange,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
        )
        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = InkSoft, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun BottomRow(actions: AppleNowPlayingActions, showCast: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        BottomIcon(Icons.Outlined.Lyrics, "Lyrics", actions.onLyrics)
        if (showCast) BottomIcon(Icons.Rounded.Cast, "Cast", actions.onCast)
        BottomIcon(Icons.AutoMirrored.Outlined.QueueMusic, "Queue", actions.onQueue)
    }
}

@Composable
private fun BottomIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(icon, contentDescription = description, tint = Ink.copy(alpha = 0.85f), modifier = Modifier.size(26.dp))
    }
}

/** 3:07 style; hours are folded into the minutes, which is how Apple Music shows long tracks too. */
internal fun formatTime(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(total / 60L, total % 60L)
}
