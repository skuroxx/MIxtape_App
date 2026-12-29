package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.canvas.CanvasArtwork
import com.example.canvas.CanvasArtworkPlayer
import com.example.canvas.CanvasServices
import com.example.canvas.SpotifyAuthState
import com.example.data.model.ArtworkRegistry
import com.example.data.model.LyricsState
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.data.model.displayArtists
import com.example.ui.components.ArtworkImage
import com.example.ui.components.LikeHeartButton
import com.example.ui.components.mxMarquee
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.absoluteValue
import kotlin.math.sin

/**
 * Cinematic Mode (Beta): Material 3 Expressive fullscreen floating carousel showcasing
 * only the user's liked songs. Features:
 * - Edge-to-edge Canvas / Motion Artwork backdrop (with slight blur), or a second
 *   edge-to-edge blurred Ken-Burns layer of the static artwork when no motion loop exists.
 * - Sharp 2 dp floating artwork cards with 3D parallax, ambient breathing float, and tap-to-play.
 * - Auto-hiding controls after inactivity (tap anywhere to reveal).
 * - Dedicated Cinematic synced lyrics with kinetic vertical glide & scale transitions.
 */
@Composable
fun CinematicModeScreen(
    likedTracks: List<TrackItem>,
    playbackState: PlaybackState,
    livePlayback: StateFlow<PlaybackState>,
    onClose: () -> Unit,
    onPlayTrackFromLiked: (index: Int, shuffle: Boolean) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    motionArtworkEnabled: Boolean = true,
    spotifyCanvasEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val appContext = context.applicationContext
    val bg = MaterialTheme.colorScheme.background
    val ink = MaterialTheme.colorScheme.onBackground
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh

    val scope = rememberCoroutineScope()
    val live by livePlayback.collectAsState()

    val isEmpty = likedTracks.isEmpty()
    val initialIndex = remember(likedTracks, playbackState.currentTrack?.videoId) {
        if (isEmpty) 0
        else likedTracks.indexOfFirst { it.videoId == playbackState.currentTrack?.videoId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex) { likedTracks.size.coerceAtLeast(1) }
    val activeIndex = if (isEmpty) 0 else pagerState.currentPage.coerceIn(0, likedTracks.lastIndex)
    val focusedTrack = if (isEmpty) null else likedTracks[activeIndex]
    val isFocusedPlayingTrack = focusedTrack != null && live.currentTrack?.videoId == focusedTrack.videoId
    val isPlayingNow = isFocusedPlayingTrack && live.isPlaying

    // Resolve Canvas / Motion Artwork for the focused track
    val spotifyAuth by CanvasServices.session(appContext).state.collectAsStateWithLifecycle()
    val spotifyLoggedIn = spotifyAuth != SpotifyAuthState.LOGGED_OUT
    val canvasArtwork by produceState<CanvasArtwork?>(
        initialValue = null,
        focusedTrack?.videoId,
        motionArtworkEnabled,
        spotifyCanvasEnabled,
        spotifyLoggedIn
    ) {
        val target = focusedTrack
        if (target == null) {
            value = null
            return@produceState
        }
        CanvasServices.spotifyEnabled = spotifyCanvasEnabled
        CanvasServices.animatedEnabled = motionArtworkEnabled
        if (motionArtworkEnabled || (spotifyLoggedIn && spotifyCanvasEnabled)) {
            delay(180L)
            value = CanvasServices.resolver(appContext).resolve(target).getOrNull()
        } else {
            value = null
        }
    }
    var canvasReady by remember(canvasArtwork?.videoUrl) { mutableStateOf(false) }
    var canvasFailed by remember(canvasArtwork?.videoUrl) { mutableStateOf(false) }
    val hasLiveBackdrop = canvasArtwork != null && !canvasFailed

    // Ambient crazy-smooth infinite animations (Ken Burns drift + floating card hover)
    val infinite = rememberInfiniteTransition(label = "cinematic_ambient")
    val bgScale by infinite.animateFloat(
        initialValue = 1.08f,
        targetValue = 1.22f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bg_scale"
    )
    val bgDriftX by infinite.animateFloat(
        initialValue = -18f,
        targetValue = 18f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 15000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bg_drift_x"
    )
    val floatPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "card_float"
    )

    // Auto-hide controls after 4.5s of inactivity while playing
    var chromeVisible by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(pagerState.currentPage) {
        chromeVisible = true
        interactionTick++
    }
    LaunchedEffect(interactionTick, isPlayingNow, isEmpty) {
        if (!isEmpty && isPlayingNow && chromeVisible) {
            delay(4500L)
            chromeVisible = false
        }
    }

    // Current artwork URL for backdrop fallback
    val artVersion = ArtworkRegistry.version.intValue
    val focusedArtUrl = remember(focusedTrack?.videoId, focusedTrack?.thumbnailUrl, artVersion) {
        focusedTrack?.let { ArtworkRegistry.peekUrl(it) } ?: ""
    }

    // Synced lyrics lines when the focused track is playing
    val syncedLines = remember(live.lyricsState, isFocusedPlayingTrack) {
        if (!isFocusedPlayingTrack) emptyList()
        else (live.lyricsState as? LyricsState.Loaded)?.synced?.lines.orEmpty()
    }
    val activeLyricIndex = remember(syncedLines, live.positionMs) {
        if (syncedLines.isEmpty()) -1
        else {
            val pos = live.positionMs + 160L
            syncedLines.indexOfLast { (it.t * 1000f).toLong() <= pos }
        }
    }
    val activeLyricText = syncedLines.getOrNull(activeLyricIndex)?.text?.trim().orEmpty()
    val nextLyricText = syncedLines.getOrNull(activeLyricIndex + 1)?.text?.trim().orEmpty()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                chromeVisible = !chromeVisible
                if (chromeVisible) interactionTick++
            }
    ) {
        // 1) EDGE-TO-EDGE BACKGROUND: Canvas / Motion Artwork OR second blurred Ken-Burns artwork layer
        if (focusedTrack != null) {
            // Always render the blurred static artwork as the base layer so there's never a blank frame
            AsyncImage(
                model = focusedArtUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = bgScale
                        scaleY = bgScale
                        translationX = bgDriftX
                    }
            )

            // If motion artwork / Spotify Canvas is available, layer it edge-to-edge with slight blur
            val artwork = canvasArtwork
            if (artwork != null && !canvasFailed) {
                CanvasArtworkPlayer(
                    artwork = artwork,
                    isMusicPlaying = isPlayingNow,
                    active = true,
                    blendColor = Color.Transparent,
                    gradientBlur = false,
                    onReadyChange = { canvasReady = it },
                    onError = { canvasFailed = true },
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = if (canvasReady) 1f else 0f
                            scaleX = 1.04f
                            scaleY = 1.04f
                        }
                )
            }

            // Soft theme-aware gradient scrim so text, controls, and 2 dp floating card pop cleanly
            val scrimColor = if ((bg.red + bg.green + bg.blue) / 3f < 0.5f) {
                Color.Black
            } else {
                bg
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to scrimColor.copy(alpha = if (hasLiveBackdrop) 0.42f else 0.48f),
                            0.45f to scrimColor.copy(alpha = if (hasLiveBackdrop) 0.24f else 0.30f),
                            0.78f to scrimColor.copy(alpha = 0.62f),
                            1f to scrimColor.copy(alpha = 0.88f)
                        )
                    )
            )
        }

        // 2) FOREGROUND CONTENT
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Auto-hiding Header: Cinematic + BETA badge + Close button
            AnimatedVisibility(
                visible = chromeVisible || isEmpty,
                enter = fadeIn(tween(260)) + slideInVertically(initialOffsetY = { -it / 2 }),
                exit = fadeOut(tween(340)) + slideOutVertically(targetOffsetY = { -it / 2 })
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Cinematic",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                                color = ink
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "BETA",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.8.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        FilledTonalIconButton(
                            onClick = onClose,
                            modifier = Modifier.size(44.dp),
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = surfaceHigh.copy(alpha = 0.72f),
                                contentColor = ink
                            )
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close Cinematic Mode")
                        }
                    }

                    if (!isEmpty) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            shape = CircleShape,
                            color = surfaceHigh.copy(alpha = 0.68f)
                        ) {
                            Text(
                                text = "Liked Songs \u2022 ${activeIndex + 1} / ${likedTracks.size}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = ink.copy(alpha = 0.82f),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            if (isEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(72.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Favorite,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                        Text(
                            "No liked songs yet",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = ink
                        )
                        Text(
                            "Like songs across Mixtape and double-tap your profile anytime to float through them here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = muted,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                return@Column
            }

            // Floating 2 dp sharp artwork carousel with ambient breathing hover & 3D parallax
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                HorizontalPager(
                    state = pagerState,
                    contentPadding = PaddingValues(horizontal = 44.dp),
                    pageSpacing = 16.dp,
                    modifier = Modifier.fillMaxWidth()
                ) { page ->
                    val track = likedTracks[page]
                    val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                    val absOffset = pageOffset.absoluteValue.coerceIn(0f, 1.5f)
                    val breathe = if (isPlayingNow && page == activeIndex) sin(floatPhase) * 6f else 0f
                    val tiltZ = if (isPlayingNow && page == activeIndex) sin(floatPhase * 0.5f) * 1.4f else 0f
                    val cardScale = (1f - 0.14f * absOffset.coerceAtMost(1f)) *
                        (if (!chromeVisible && page == activeIndex) 1.03f else 1f)
                    val cardAlpha = 1f - 0.35f * absOffset.coerceAtMost(1f)
                    val artUrl = remember(track.videoId, track.thumbnailUrl, artVersion) {
                        ArtworkRegistry.peekUrl(track)
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.82f)
                            .graphicsLayer {
                                scaleX = cardScale
                                scaleY = cardScale
                                alpha = cardAlpha
                                rotationY = (-pageOffset * 18f).coerceIn(-22f, 22f)
                                rotationZ = tiltZ
                                translationY = absOffset * 20.dp.toPx() + breathe.dp.toPx()
                                cameraDistance = 14f * density
                            }
                            .shadow(
                                elevation = (24 * (1f - absOffset * 0.5f).coerceAtLeast(0.2f)).dp,
                                shape = RoundedCornerShape(3.dp),
                                ambientColor = primary.copy(alpha = 0.35f),
                                spotColor = Color.Black.copy(alpha = 0.45f)
                            )
                            .clip(RoundedCornerShape(3.dp))
                            .clickable {
                                interactionTick++
                                if (page == activeIndex) {
                                    if (!chromeVisible) {
                                        chromeVisible = true
                                    } else if (isFocusedPlayingTrack) {
                                        onTogglePlayPause()
                                    } else {
                                        onPlayTrackFromLiked(page, false)
                                    }
                                } else {
                                    scope.launch { pagerState.animateScrollToPage(page) }
                                }
                            }
                    ) {
                        ArtworkImage(
                            url = artUrl,
                            contentDescription = track.title,
                            shape = RoundedCornerShape(3.dp),
                            decodeSizePx = 720,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            // Kinetic Cinematic Lyrics Display (always visible when lyrics are loaded; expands when controls hide)
            if (activeLyricText.isNotBlank() || nextLyricText.isNotBlank()) {
                val lyricsBottomPad by animateDpAsState(
                    targetValue = if (chromeVisible) 8.dp else 28.dp,
                    animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
                    label = "lyrics_pad"
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .padding(bottom = lyricsBottomPad),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AnimatedContent(
                        targetState = activeLyricText,
                        transitionSpec = {
                            (fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                                slideInVertically(tween(420, easing = FastOutSlowInEasing)) { it / 2 } +
                                scaleIn(tween(420), initialScale = 0.90f)) togetherWith
                                (fadeOut(tween(260)) +
                                    slideOutVertically(tween(260)) { -it / 2 } +
                                    scaleOut(tween(260), targetScale = 1.06f))
                        },
                        label = "cinematic_lyric_line"
                    ) { line ->
                        Text(
                            text = line,
                            style = (if (chromeVisible) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall)
                                .copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.2).sp,
                                    lineHeight = if (chromeVisible) 28.sp else 32.sp
                                ),
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (!chromeVisible && nextLyricText.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = nextLyricText,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = Color.White.copy(alpha = 0.50f),
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Focused track info (stays subtly visible or hides nicely with controls)
            AnimatedVisibility(
                visible = chromeVisible,
                enter = fadeIn(tween(260)) + slideInVertically(initialOffsetY = { it / 3 }),
                exit = fadeOut(tween(340)) + slideOutVertically(targetOffsetY = { it / 2 })
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val track = focusedTrack ?: return@Column
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = ink,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().mxMarquee()
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = displayArtists(track.artist),
                            style = MaterialTheme.typography.bodyLarge,
                            color = muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    val durationMs = if (isFocusedPlayingTrack) live.durationMs.coerceAtLeast(1L) else 1L
                    val posMs = if (isFocusedPlayingTrack) live.positionMs.coerceIn(0L, durationMs) else 0L
                    var scrubFraction by remember { mutableStateOf<Float?>(null) }
                    val sliderVal = scrubFraction ?: (posMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                    ) {
                        Slider(
                            value = sliderVal,
                            onValueChange = {
                                interactionTick++
                                if (isFocusedPlayingTrack) scrubFraction = it
                            },
                            onValueChangeFinished = {
                                val f = scrubFraction
                                if (isFocusedPlayingTrack && f != null) {
                                    onSeekTo((f * durationMs).toLong())
                                }
                                scrubFraction = null
                            },
                            enabled = isFocusedPlayingTrack,
                            colors = SliderDefaults.colors(
                                thumbColor = primary,
                                activeTrackColor = primary,
                                inactiveTrackColor = surfaceHigh.copy(alpha = 0.65f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                formatCinematicTime(if (isFocusedPlayingTrack) (sliderVal * durationMs).toLong() else 0L),
                                style = MaterialTheme.typography.labelSmall,
                                color = muted
                            )
                            Text(
                                formatCinematicTime(if (isFocusedPlayingTrack) live.durationMs else 0L),
                                style = MaterialTheme.typography.labelSmall,
                                color = muted
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    val playCorner by animateDpAsState(
                        targetValue = if (isPlayingNow) 20.dp else 36.dp,
                        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
                        label = "cinematic_play_corner"
                    )
                    val playContainer by animateColorAsState(
                        targetValue = primary,
                        label = "cinematic_play_bg"
                    )

                    Surface(
                        shape = RoundedCornerShape(32.dp),
                        color = surfaceHigh.copy(alpha = 0.80f),
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .fillMaxWidth()
                            .height(84.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(
                                onClick = { interactionTick++; onPlayTrackFromLiked(activeIndex, true) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Shuffle,
                                    contentDescription = "Shuffle liked songs",
                                    tint = muted,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            FilledTonalIconButton(
                                onClick = {
                                    interactionTick++
                                    val prev = (activeIndex - 1).coerceAtLeast(0)
                                    scope.launch { pagerState.animateScrollToPage(prev) }
                                    if (isFocusedPlayingTrack) onPlayTrackFromLiked(prev, false)
                                },
                                enabled = activeIndex > 0,
                                modifier = Modifier.size(48.dp),
                                shape = CircleShape
                            ) {
                                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(26.dp))
                            }

                            Surface(
                                onClick = {
                                    interactionTick++
                                    if (isFocusedPlayingTrack) onTogglePlayPause()
                                    else onPlayTrackFromLiked(activeIndex, false)
                                },
                                shape = RoundedCornerShape(playCorner),
                                color = playContainer,
                                contentColor = onPrimary,
                                modifier = Modifier.size(64.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isPlayingNow) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlayingNow) "Pause" else "Play",
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }

                            FilledTonalIconButton(
                                onClick = {
                                    interactionTick++
                                    val next = (activeIndex + 1).coerceAtMost(likedTracks.lastIndex)
                                    scope.launch { pagerState.animateScrollToPage(next) }
                                    if (isFocusedPlayingTrack) onPlayTrackFromLiked(next, false)
                                },
                                enabled = activeIndex < likedTracks.lastIndex,
                                modifier = Modifier.size(48.dp),
                                shape = CircleShape
                            ) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(26.dp))
                            }

                            LikeHeartButton(
                                isLiked = true,
                                likedTint = primary,
                                unlikedTint = muted,
                                contentDescription = "Unlike",
                                burstKey = track.videoId,
                                onClick = { interactionTick++; onToggleLike(track) },
                                iconSize = 24.dp,
                                modifier = Modifier.size(48.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

private fun formatCinematicTime(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000L
    val m = totalSec / 60L
    val s = totalSec % 60L
    return "%d:%02d".format(m, s)
}
