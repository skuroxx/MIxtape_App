package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.audio.TrackMetadataFormatter
import com.example.data.model.PlaybackState
import com.example.data.model.RepeatModeState
import com.example.data.model.TrackItem
import com.example.data.model.displayArtists
import com.example.ui.components.YtSeekBar
import com.example.ui.components.lightPressScale
import com.example.ui.components.openAlbumOnTap
import com.example.ui.components.openArtistOnTap
import com.example.ui.components.rememberDebouncedFlag
import com.example.ui.theme.playerInk
import kotlinx.coroutines.flow.StateFlow

/**
 * Material 3 Expressive transport button (only used while the M3 UI is on). A tonal container that is a full pill at
 * rest and squishes into a tighter rounded rectangle with a springy scale while it is pressed, like the expressive
 * button groups. Colours animate, so toggles (shuffle / repeat) glide between off and on.
 */
@Composable
internal fun ExpressiveTransportButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    iconSize: androidx.compose.ui.unit.Dp = 26.dp
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) 14.dp else height / 2,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 500f),
        label = "xport_corner"
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 600f),
        label = "xport_scale"
    )
    val container by animateColorAsState(containerColor, tween(220), label = "xport_container")
    val content by animateColorAsState(contentColor, tween(220), label = "xport_content")
    Box(
        modifier = modifier
            .size(width, height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(corner))
            .background(container)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = content,
            modifier = Modifier.size(iconSize)
        )
    }
}

/** Apple Music Classical order for classic artwork: composer, work, movement, performers. */
@Composable
internal fun ClassicalMetadata(track: TrackItem, modifier: Modifier = Modifier) {
    val parts = remember(track.title) { com.example.ui.components.parseClassicalTitle(track.title) }
    val base = MaterialTheme.typography.bodyLarge
    Column(modifier) {
        parts.composer?.let {
            com.example.ui.components.MarqueeText(
                text = it.uppercase(),
                style = base.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
                color = playerInk.copy(alpha = 0.70f),
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
            )
        }
        com.example.ui.components.MarqueeText(
            text = parts.work,
            style = base.copy(fontSize = 21.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
            color = playerInk,
            modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp).openAlbumOnTap(track)
        )
        parts.movement?.let {
            com.example.ui.components.MarqueeText(
                text = it,
                style = base.copy(fontSize = 17.5.sp, fontWeight = FontWeight.Medium),
                color = playerInk.copy(alpha = 0.85f),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            )
        }
        com.example.ui.components.MarqueeText(
            text = displayArtists(track.artist),
            style = base.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Normal),
            color = playerInk.copy(alpha = 0.60f),
            modifier = Modifier.fillMaxWidth().openArtistOnTap(track)
        )
    }
}

/** Title + artist + like, thin seek bar with times, and the transport row (white play button, like YT Music). */
@Composable
internal fun PlayerControlsBlock(
    track: TrackItem,
    playbackState: PlaybackState,
    isLiked: Boolean,
    accentColor: Color,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: () -> Unit,
    onOpenAddToPlaylist: () -> Unit = {},
    onRetryStream: () -> Unit,
    lyricsActive: Boolean,
    showInlineLyrics: Boolean = false,
    classicMeta: Boolean = false,
    timeOffsetMs: Long = 0L,
    playbackRate: Float = 1f,
    romanizeLyrics: Boolean = false,
    onToggleLyrics: () -> Unit,
    onMoreLikeThis: () -> Unit,
    onArtistRadio: () -> Unit,
    onOpenTrackActions: () -> Unit,
    /** Lyrics page: no title row, white play disc, and an info / queue row; transport sinks smoothly during playback. */
    lyricsLayout: Boolean = false,
    controlsHidden: Boolean = false,
    onOpenQueue: () -> Unit = {},
    onShowInfo: () -> Unit = {},
    onOpenAudioPipeline: () -> Unit = {},
    onControlsInteraction: () -> Unit = {},
    onSeekDraggingChange: (Boolean) -> Unit = {},
    livePlayback: StateFlow<PlaybackState>? = null,
    isVisiblyActive: Boolean = true,
    crossfadeMs: Long = 0L
) {
    val tactile = com.example.ui.theme.LocalTactileHaptics.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    fun tick() {
        if (tactile) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
    }

    val audioSpecText = remember(
        playbackState.audioBitrateKbps,
        playbackState.audioSampleRateHz,
        playbackState.activeFormatBadge
    ) {
        formatPlayerAudioSpec(
            bitrateKbps = playbackState.audioBitrateKbps,
            sampleRateHz = playbackState.audioSampleRateHz,
            badge = playbackState.activeFormatBadge
        )
    }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (playbackState.errorMessage != null) {
            Surface(
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = playbackState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 2
                    )
                    TextButton(onClick = onRetryStream) {
                        Text(stringResource(if (playbackState.canTryAlternate) R.string.action_try_another_version else R.string.action_retry))
                    }
                }
            }
        }

        // Quiet retry note ("Reconnecting, attempt 2 of 4"): only while recovering, never next to a hard error.
        val retryStatus = playbackState.statusMessage
        if (retryStatus != null && playbackState.isBuffering && playbackState.errorMessage == null) {
            Text(
                text = retryStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth(), overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }

        AnimatedVisibility(
            visible = !lyricsLayout,
            enter = fadeIn(tween(300, delayMillis = 50, easing = FastOutSlowInEasing)) +
                expandVertically(tween(360, easing = FastOutSlowInEasing), expandFrom = Alignment.Top),
            exit = fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                shrinkVertically(tween(320, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top)
        ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showInlineLyrics) {
            QuickLyricsPanel(playbackState.lyricsState) {
                InlineKaraokeLyricBar(
                    lyricsState = playbackState.lyricsState,
                    positionMs = playbackState.positionMs,
                    isPlaying = playbackState.isPlaying && !playbackState.isBuffering && isVisiblyActive,
                    timeOffsetMs = timeOffsetMs,
                    playbackRate = playbackRate,
                    romanize = romanizeLyrics,
                    livePlayback = livePlayback,
                    onOpenLyrics = onToggleLyrics
                )
            }
        }

        // Title + artist, with the Lyrics button on the right
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (classicMeta) {
                ClassicalMetadata(track, Modifier.weight(1f))
            } else {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        com.example.ui.components.MarqueeText(
                            text = track.title,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontFamily = com.example.ui.theme.MontserratFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 30.sp,
                                letterSpacing = (-0.4).sp
                            ),
                            color = playerInk,
                            modifier = Modifier.weight(1f, fill = false).openAlbumOnTap(track)
                        )
                        if (track.isExplicit) {
                            com.example.ui.components.ExplicitBadge(
                                size = 15.dp,
                                fontSize = 9.2.sp,
                                containerColor = playerInk.copy(alpha = 0.10f),
                                contentColor = playerInk.copy(alpha = 0.82f)
                            )
                        }
                    }
                    // Artist line (retries and source switching happen silently in the background)
                    com.example.ui.components.MarqueeText(
                        text = displayArtists(track.artist),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
                        color = playerInk.copy(alpha = 0.58f),
                        modifier = Modifier.fillMaxWidth().openArtistOnTap(track)
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                com.example.ui.components.LikeHeartButton(
                    isLiked = isLiked,
                    likedTint = accentColor,
                    unlikedTint = playerInk,
                    contentDescription = if (isLiked) "Unlike" else "Like",
                    burstKey = track.videoId,
                    onClick = onToggleLike,
                    iconSize = 28.dp
                )
            }
        }

        }
        }

        // Isolated Seek bar + timestamps + audio spec so 100ms ticks never recompose PlayerControlsBlock.
        SeekBarAndTimeSection(
            trackId = track.videoId,
            fallbackPositionMs = playbackState.positionMs,
            durationMs = playbackState.durationMs,
            isPlaying = playbackState.isPlaying,
            isBuffering = playbackState.isBuffering,
            lyricsLayout = lyricsLayout,
            audioSpecText = audioSpecText,
            onOpenAudioPipeline = onOpenAudioPipeline,
            livePlayback = livePlayback,
            onSeekTo = onSeekTo,
            onControlsInteraction = onControlsInteraction,
            onSeekDraggingChange = onSeekDraggingChange,
            tint = androidx.compose.ui.graphics.lerp(accentColor, playerInk, 0.80f),
            crossfadeMs = crossfadeMs
        )

        // Transport: sinks smoothly downward during active lyrics playback, rises cleanly on tap or pause
        AnimatedVisibility(
            visible = !(lyricsLayout && controlsHidden),
            enter = fadeIn(tween(340, delayMillis = 40, easing = FastOutSlowInEasing)) +
                slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it / 2 } +
                expandVertically(tween(380, easing = FastOutSlowInEasing), expandFrom = Alignment.Top),
            exit = fadeOut(tween(220, easing = FastOutSlowInEasing)) +
                slideOutVertically(tween(360, easing = FastOutSlowInEasing)) { it / 2 } +
                shrinkVertically(tween(360, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top)
        ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val showSpinner = rememberDebouncedFlag(playbackState.isBuffering)
        val m3Transport = com.example.ui.theme.LocalMaterial3Ui.current
        val scheme = MaterialTheme.colorScheme
        // reference look: the big play disc is the song colour pushed almost to white (a warm cream), icons are soft grey
        val playDisc = androidx.compose.ui.graphics.lerp(accentColor, playerInk, 0.82f)
        val sideIdle = playerInk.copy(alpha = 0.55f)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (m3Transport) {
                // toggle: tonal when off, filled with the song colour when on
                ExpressiveTransportButton(
                    icon = Icons.Filled.Shuffle,
                    contentDescription = stringResource(R.string.cd_shuffle),
                    onClick = { tick(); onControlsInteraction(); onToggleShuffle() },
                    width = 46.dp,
                    height = 46.dp,
                    containerColor = if (playbackState.shuffleEnabled) scheme.primary else scheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = if (playbackState.shuffleEnabled) scheme.onPrimary else scheme.onSurfaceVariant,
                    modifier = Modifier.testTag("player_shuffle_button")
                )
            } else {
            IconButton(onClick = { tick(); onControlsInteraction(); onToggleShuffle() }, modifier = Modifier.testTag("player_shuffle_button")) {
                Icon(
                    imageVector = Icons.Filled.Shuffle,
                    contentDescription = stringResource(R.string.cd_shuffle),
                    tint = if (playbackState.shuffleEnabled) playDisc else sideIdle,
                    modifier = Modifier.size(26.dp)
                )
            }
            }
            if (m3Transport) {
                ExpressiveTransportButton(
                    icon = Icons.Filled.SkipPrevious,
                    contentDescription = stringResource(R.string.cd_previous_track),
                    onClick = { tick(); onControlsInteraction(); onSkipPrevious() },
                    width = 62.dp,
                    height = 52.dp,
                    containerColor = scheme.secondaryContainer,
                    contentColor = scheme.onSecondaryContainer,
                    iconSize = 30.dp,
                    modifier = Modifier.testTag("player_prev_button")
                )
            } else {
            IconButton(onClick = { tick(); onControlsInteraction(); onSkipPrevious() }, modifier = Modifier.size(56.dp).testTag("player_prev_button")) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = stringResource(R.string.cd_previous_track),
                    tint = playDisc,
                    modifier = Modifier.size(42.dp)
                )
            }
            }
            // Apple Music style: just the bare glyph, no disc or ring (PlayPauseGlyph, optically centred by construction).
            // Material 3 Expressive: a filled container that morphs circle (playing) <-> rounded square (paused).
            val expressivePlay = com.example.ui.theme.LocalMaterial3Ui.current
            val playInteraction = remember { MutableInteractionSource() }
            val playPressed by playInteraction.collectIsPressedAsState()
            val playCorner = androidx.compose.animation.core.animateDpAsState(
                targetValue = when {
                    expressivePlay && playPressed -> 18.dp   // squishes while held, springs back on release
                    playbackState.isPlaying -> 38.dp
                    else -> 24.dp
                },
                animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 400f),
                label = "play_corner"
            ).value
            val playScale by animateFloatAsState(
                targetValue = if (expressivePlay && playPressed) 0.92f else 1f,
                animationSpec = spring(dampingRatio = 0.86f, stiffness = 600f),
                label = "play_scale"
            )
            Box(
                modifier = Modifier
                    .size(88.dp) // same size on the lyrics page (it used to shrink to 76 dp)
                    .graphicsLayer {
                        scaleX = playScale
                        scaleY = playScale
                    }
                    .clip(if (expressivePlay) RoundedCornerShape(playCorner) else CircleShape)
                    .then(if (expressivePlay) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
                    .then(
                        if (expressivePlay) {
                            Modifier.clickable(
                                interactionSource = playInteraction,
                                indication = null,
                                role = Role.Button,
                                onClick = { tick(); onControlsInteraction(); onTogglePlayPause() }
                            )
                        } else {
                            Modifier.clickable(role = Role.Button, onClick = { tick(); onControlsInteraction(); onTogglePlayPause() })
                        }
                    )
                    .testTag("player_play_pause_button"),
                contentAlignment = Alignment.Center
            ) {
                if (showSpinner) {
                    com.example.ui.components.WavyLoadingIndicator(
                        size = 32.dp,
                        color = if (expressivePlay) Color(0xFF0B0B0D) else playDisc,
                        strokeWidth = 3.dp,
                        alwaysWavy = true
                    )
                } else if (!expressivePlay) {
                    com.example.ui.components.PlayPauseGlyph(
                        isPlaying = playbackState.isPlaying,
                        color = playDisc,
                        contentDescription = stringResource(R.string.cd_play_pause),
                        size = 64.dp
                    )
                } else {
                    Icon(
                        imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play_pause),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .size(52.dp)
                            // Optical alignment: a triangle's weight sits at its left, so centred by its box it
                            // looks pushed left. Nudge it right by ~5 % of its size; the symmetric pause bars stay put.
                            .graphicsLayer { translationX = if (playbackState.isPlaying) 0f else 52.dp.toPx() * 0.05f }
                    )
                }
            }
            if (m3Transport) {
                ExpressiveTransportButton(
                    icon = Icons.Filled.SkipNext,
                    contentDescription = stringResource(R.string.cd_next_track),
                    onClick = { tick(); onControlsInteraction(); onSkipNext() },
                    width = 62.dp,
                    height = 52.dp,
                    containerColor = scheme.secondaryContainer,
                    contentColor = scheme.onSecondaryContainer,
                    iconSize = 30.dp,
                    modifier = Modifier.testTag("player_next_button")
                )
            } else {
            IconButton(onClick = { tick(); onControlsInteraction(); onSkipNext() }, modifier = Modifier.size(56.dp).testTag("player_next_button")) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.cd_next_track),
                    tint = playDisc,
                    modifier = Modifier.size(42.dp)
                )
            }
            }
            if (m3Transport) {
                val repeatOn = playbackState.repeatMode != RepeatModeState.OFF
                ExpressiveTransportButton(
                    icon = if (playbackState.repeatMode == RepeatModeState.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                    contentDescription = stringResource(R.string.cd_repeat),
                    onClick = { tick(); onControlsInteraction(); onCycleRepeat() },
                    width = 46.dp,
                    height = 46.dp,
                    containerColor = if (repeatOn) scheme.primary else scheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = if (repeatOn) scheme.onPrimary else scheme.onSurfaceVariant,
                    modifier = Modifier.testTag("player_repeat_button")
                )
            } else {
            IconButton(onClick = { tick(); onControlsInteraction(); onCycleRepeat() }, modifier = Modifier.testTag("player_repeat_button")) {
                Icon(
                    imageVector = if (playbackState.repeatMode == RepeatModeState.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                    contentDescription = stringResource(R.string.cd_repeat),
                    tint = if (playbackState.repeatMode != RepeatModeState.OFF) playDisc else sideIdle,
                    modifier = Modifier.size(26.dp)
                )
            }
            }
        }
        }
        }
    }
}

@Composable
internal fun SeekBarAndTimeSection(
    trackId: String,
    fallbackPositionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    isBuffering: Boolean,
    lyricsLayout: Boolean,
    audioSpecText: String,
    onOpenAudioPipeline: () -> Unit = {},
    livePlayback: StateFlow<PlaybackState>?,
    onSeekTo: (Long) -> Unit,
    onControlsInteraction: () -> Unit,
    onSeekDraggingChange: (Boolean) -> Unit,
    /** Colour of the played part and the handle: the song colour pushed toward white (the reference's cream). */
    tint: Color = playerInk,
    crossfadeMs: Long = 0L
) {
    val liveState = livePlayback?.collectAsStateWithLifecycle()
    var seekDragging by remember(trackId) { mutableStateOf(false) }
    var seekPreview by remember(trackId) { mutableFloatStateOf(0f) }
    val hasDuration = durationMs > 0L
    val currentPosMs = { liveState?.value?.positionMs ?: fallbackPositionMs }
    val shownPositionMs = if (seekDragging) {
        com.example.ui.components.computeSeekTargetMs(seekPreview, durationMs)
    } else {
        currentPosMs()
    }
    val m3Ui = com.example.ui.theme.LocalMaterial3Ui.current
    // A new pick for each song; stays put while that song plays
    val festiveIcon = remember(trackId) {
        listOf(R.drawable.ic_xmas_sleigh, R.drawable.ic_xmas_reindeer, R.drawable.ic_xmas_santa_hat).random()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(lyricsLayout) {
                if (!lyricsLayout) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    onControlsInteraction()
                }
            }
    ) {
        YtSeekBar(
            dragging = seekDragging,
            onPreview = {
                if (!seekDragging) onSeekDraggingChange(true)
                seekDragging = true
                seekPreview = it
                onControlsInteraction()
            },
            onFinished = { f ->
                seekDragging = false
                onSeekDraggingChange(false)
                onControlsInteraction()
                if (hasDuration) {
                    onSeekTo(com.example.ui.components.computeSeekTargetMs(f, durationMs))
                }
            },
            wavy = m3Ui,
            waveAnimating = isPlaying && !isBuffering,
            activeColor = if (m3Ui) MaterialTheme.colorScheme.primary else tint,
            inactiveColor = if (m3Ui) MaterialTheme.colorScheme.primary.copy(alpha = 0.24f) else playerInk.copy(alpha = 0.14f),
            restingThumbRadius = 0.dp,
            thumbIcon = androidx.compose.ui.res.painterResource(festiveIcon),
            enabled = hasDuration,
            valueDescription = if (hasDuration) "${TrackMetadataFormatter.formatDurationMs(shownPositionMs)} of ${TrackMetadataFormatter.formatDurationMs(durationMs)}" else null,
            onCancel = {
                seekDragging = false
                onSeekDraggingChange(false)
            },
            fractionProvider = {
                if (seekDragging) seekPreview
                else com.example.ui.components.computeSeekFraction(currentPosMs(), durationMs)
            },
            cutFraction = if (crossfadeMs > 0L && hasDuration) {
                1f - minOf(crossfadeMs, durationMs / 3L).toFloat() / durationMs
            } else null,
            modifier = Modifier.testTag("player_seek_slider")
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = TrackMetadataFormatter.formatDurationMs(shownPositionMs),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                color = playerInk.copy(alpha = 0.50f),
                maxLines = 1,
                modifier = Modifier.align(Alignment.CenterStart), overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            if (audioSpecText.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 56.dp)
                        .testTag("player_audio_spec")
                        .lightPressScale(pressedScale = 0.94f) { onOpenAudioPipeline() }
                ) {
                    val outputKind = com.example.ui.components.rememberAudioOutputKind()
                    // A genuine Atmos stream shows the Atmos mark in place of the output-device icon.
                    val isAtmos = audioSpecText.contains("ATMOS", ignoreCase = true)
                    if (isAtmos) {
                        Icon(
                            imageVector = Icons.Filled.SurroundSound,
                            contentDescription = "Dolby Atmos",
                            tint = playerInk.copy(alpha = 0.92f),
                            modifier = Modifier.size(15.dp)
                        )
                    } else Icon(
                        imageVector = if (outputKind == com.example.ui.components.AudioOutputKind.HEADPHONES) {
                            Icons.Rounded.Headphones
                        } else {
                            Icons.Rounded.Speaker
                        },
                        contentDescription = if (outputKind == com.example.ui.components.AudioOutputKind.HEADPHONES) {
                            "Playing on headphones"
                        } else {
                            "Playing on speaker"
                        },
                        tint = playerInk.copy(alpha = 0.62f),
                        modifier = Modifier.size(13.dp)
                    )
                    com.example.ui.components.MarqueeText(
                        text = audioSpecText,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = playerInk.copy(alpha = 0.65f)
                    )
                }
            }
            Text(
                text = TrackMetadataFormatter.formatDurationMs(durationMs),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                color = playerInk.copy(alpha = 0.50f),
                maxLines = 1,
                modifier = Modifier.align(Alignment.CenterEnd), overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Apple Music style playback-controls auto-sink predicate on the Lyrics view: controls only sink
 * while Lyrics are active and actively playing without open sheets, queue expansion, active seek
 * scrub, or playback error overlays.
 */
internal fun shouldAutoSinkLyricsControls(
    isLyricsPane: Boolean,
    isPlaying: Boolean,
    hasError: Boolean,
    isDraggingSeek: Boolean,
    hasOverlayOpen: Boolean,
    queueExpanded: Boolean
): Boolean = isLyricsPane && isPlaying && !hasError && !isDraggingSeek && !hasOverlayOpen && !queueExpanded

/**
 * Formats compact audio bitrate + sample rate for the Now Playing seekbar footer
 * (e.g. "158 kbps · 48 kHz", or "FLAC · 44.1 kHz" when bitrate is unavailable).
 */
internal fun formatPlayerAudioSpec(
    bitrateKbps: Int,
    sampleRateHz: Int,
    badge: String
): String {
    val khzFromHz = if (sampleRateHz > 0) {
        if (sampleRateHz % 1000 == 0) "${sampleRateHz / 1000} kHz"
        else String.format(java.util.Locale.US, "%.1f kHz", sampleRateHz / 1000f)
    } else ""

    if (bitrateKbps > 0 && khzFromHz.isNotEmpty()) {
        return "$bitrateKbps kbps \u00B7 $khzFromHz"
    }
    if (bitrateKbps > 0) {
        return "$bitrateKbps kbps"
    }
    if (badge.isNotBlank()) {
        val parts = badge.split("\u2022", "\u00B7")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val kbpsPart = parts.firstOrNull { it.contains("kbps", ignoreCase = true) }
        val khzPart = parts.firstOrNull { it.contains("kHz", ignoreCase = true) } ?: khzFromHz.takeIf { it.isNotEmpty() }
        if (kbpsPart != null && khzPart != null) return "$kbpsPart \u00B7 $khzPart"
        if (kbpsPart != null) return kbpsPart
        val codecPart = parts.firstOrNull {
            it.equals("FLAC", ignoreCase = true) ||
                it.equals("ALAC", ignoreCase = true) ||
                it.equals("WAV", ignoreCase = true) ||
                it.equals("DOLBY ATMOS", ignoreCase = true) ||
                it.equals("OPUS", ignoreCase = true) ||
                it.equals("AAC", ignoreCase = true) ||
                it.equals("MP3", ignoreCase = true)
        }
        if (codecPart != null && khzPart != null) return "$codecPart \u00B7 $khzPart"
        if (khzPart != null) return khzPart
    }
    if (khzFromHz.isNotEmpty()) return khzFromHz
    return ""
}
