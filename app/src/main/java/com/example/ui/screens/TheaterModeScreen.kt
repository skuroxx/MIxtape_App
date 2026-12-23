package com.example.ui.screens

import com.example.ui.components.mxMarquee
import com.example.data.model.displayArtists
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.core.snap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.imageLoader
import coil.request.ImageRequest
import com.example.audio.TrackMetadataFormatter
import com.example.data.model.LyricsState
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.data.model.UserSettings
import com.example.lyrics.engine.LyricsTranslator
import com.example.lyrics.ui.FluidLyricsBackground
import com.example.lyrics.ui.LyricsLoadingSkeleton
import com.example.lyrics.ui.SyncedLyricsPane
import com.example.ui.components.LiquidGlassDiscCover
import com.example.ui.components.YtSeekBar
import com.example.ui.components.theaterLiquidGlass
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Full-screen landscape Theater Mode:
 *  - Left: crystal-clear Liquid Glass CD jewel case with a rotating optical artwork disc inside.
 *    Clicking the disc cover smoothly slides the disc out from the right edge of the case;
 *    clicking again slides it back in. Swiping left/right skips tracks.
 *  - Track-change choreography: when the playing track changes, lyrics smoothly fade away while
 *    the jewel case glides to center stage, ejects the previous CD out to the right, inserts the
 *    new track's CD into the crystal case, spins it up into play position, and then glides back
 *    to the left side as the new song's synced karaoke lyrics reveal.
 *  - Right: Song title & artist, crystal liquid-glass chevron & "Exit full screen" pill buttons,
 *    interactive seek bar with elapsed & remaining ("-m:ss") timestamps, and smooth per-frame
 *    synced karaoke lyrics.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TheaterModeScreen(
    track: TrackItem,
    artworkUrl: String,
    playbackState: PlaybackState,
    accentColor: Color,
    userSettings: UserSettings,
    onExit: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    modifier: Modifier = Modifier,
    canvasArtwork: com.example.canvas.CanvasArtwork? = null,
    livePlayback: StateFlow<PlaybackState>? = null,
    /** "Playing from <label>" above the title (glass layout). */
    sourceLabel: String? = null,
    onMore: () -> Unit = {},
    onOpenQueue: () -> Unit = {},
    onOpenDevices: () -> Unit = {},
    isLiked: Boolean = false,
    onToggleLike: () -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val view = LocalView.current
    val tactile = com.example.ui.theme.LocalTactileHaptics.current
    val haptic = LocalHapticFeedback.current
    fun tick() {
        if (tactile) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    // Entered by rotating the phone, so the orientation is left alone. Hide system bars and keep the screen awake.
    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = if (window != null) WindowCompat.getInsetsController(window, view) else null
        controller?.apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    BackHandler(onBack = onExit)

    val hazeState = remember { HazeState() }

    // Track-change center-stage CD swap choreography state
    var lastTrackId by remember { mutableStateOf(track.videoId) }
    var displayedArtworkUrl by remember { mutableStateOf(artworkUrl) }
    var hasSwappedToNewDisc by remember { mutableStateOf(true) }
    var isTrackTransitioning by remember { mutableStateOf(false) }
    var forceSpinNewDisc by remember { mutableStateOf(false) }

    // 0f = normal side-by-side layout, 1f = jewel case centered on stage
    val centerProgress = remember { Animatable(0f) }
    // 1f = right panel & lyrics visible, 0f = hidden during center-stage CD swap
    val lyricsProgress = remember { Animatable(1f) }
    // Physical CD horizontal offset as a fraction of caseSize (0f = seated, 0.28f = playing, ~1.35f = ejected right)
    val discOffsetFrac = remember { Animatable(if (playbackState.isPlaying) 0.28f else 0f) }
    val discAlpha = remember { Animatable(1f) }
    val discInsertScale = remember { Animatable(1f) }
    val discSwapRotation = remember { Animatable(0f) }

    val latestArtworkUrl = rememberUpdatedState(artworkUrl)
    val latestIsPlaying = rememberUpdatedState(playbackState.isPlaying)
    val discArtPx = minOf(com.example.ui.theme.LocalArtworkResolutionPx.current, 1024)

    // Disc outside case = playing; disc inside case = paused (guarded during CD swap choreography)
    var discEjected by remember { mutableStateOf(playbackState.isPlaying) }
    LaunchedEffect(playbackState.isPlaying, isTrackTransitioning) {
        if (!isTrackTransitioning) {
            discEjected = playbackState.isPlaying
        }
    }

    // Keep displayed artwork synced with late-arriving HD artwork upgrades once the new disc is active
    LaunchedEffect(artworkUrl, hasSwappedToNewDisc) {
        if (hasSwappedToNewDisc) {
            displayedArtworkUrl = artworkUrl
        }
    }

    // Track change: just swap the artwork (the disc-case open / eject / insert choreography was removed).
    LaunchedEffect(track.videoId) {
        if (track.videoId == lastTrackId) return@LaunchedEffect
        lastTrackId = track.videoId
        displayedArtworkUrl = latestArtworkUrl.value
    }

    // Auto-hide playback pill & top-right buttons after 5 seconds of inactivity;
    // any touch anywhere on screen wakes them back up.
    var controlsVisible by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    fun wakeControls() {
        controlsVisible = true
        interactionTick++
    }
    LaunchedEffect(controlsVisible, interactionTick) {
        if (controlsVisible) {
            delay(5_000L)
            controlsVisible = false
        }
    }

    // Seek bar state is isolated into TheaterSeekSection so 100ms ticks never recompose TheaterModeScreen.
    val isResumed = com.example.ui.components.rememberIsResumed()
    val m3Expressive = com.example.ui.theme.LocalMaterial3Ui.current
    val lyricsFlowColor = com.example.ui.theme.resolveLyricsFlowColor(
        mode = userSettings.lyricsFlowColorMode,
        songColor = accentColor,
        appThemeColor = com.example.ui.theme.LocalAppThemePrimary.current
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.pressed }) {
                            wakeControls()
                        }
                    }
                }
            }
    ) {
        // 1. Ambient fluid backdrop registered as the Haze glass source
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
        ) {
            FluidLyricsBackground(
                accentColor = accentColor,
                artworkUrl = artworkUrl,
                showRotatingArtwork = true, // Theater Mode's backdrop is always fluid (it still stills itself when paused, in the background or in lightweight mode)
                isPlaying = (playbackState.isPlaying || forceSpinNewDisc) && isResumed,
                modifier = Modifier.fillMaxSize()
            )
            // Atmospheric dark vignette so white karaoke lyrics and crystal glass highlights pop cleanly
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to Color.Black.copy(alpha = 0.24f),
                            0.45f to Color.Black.copy(alpha = 0.42f),
                            1.0f to Color.Black.copy(alpha = 0.56f)
                        )
                    )
            )
        }

        // One layout for Glass UI and M3 Expressive.
        GlassTheaterStage(
            track = track,
            artworkUrl = displayedArtworkUrl,
            playbackState = playbackState,
            livePlayback = livePlayback,
            userSettings = userSettings,
            accentColor = accentColor,
            flowColor = lyricsFlowColor,
            controlsVisible = controlsVisible,
            sourceLabel = sourceLabel,
            onTogglePlayPause = { tick(); onTogglePlayPause() },
            onSeekTo = onSeekTo,
            onSkipNext = { tick(); onSkipNext() },
            onSkipPrevious = { tick(); onSkipPrevious() },
            onMore = { tick(); onMore() },
            onOpenQueue = { tick(); onOpenQueue() },
            onOpenDevices = { tick(); onOpenDevices() },
            onExit = { tick(); onExit() },
            isLiked = isLiked,
            onToggleLike = { tick(); onToggleLike() }
        )
    }
}

/**
 * Theater mode (Glass UI and M3 Expressive), laid out like Apple Music's landscape player: the cover with three round buttons under it on
 * the left; on the right "Playing from", title + more button, artist, the line being sung, seek bar, transport and
 * volume. The lyrics button swaps the right side for the full synced lyrics. The controls (not the text) fade out
 * after a few seconds of no touch and are inert while hidden.
 */
@Composable
private fun GlassTheaterStage(
    track: TrackItem,
    artworkUrl: String,
    playbackState: PlaybackState,
    livePlayback: StateFlow<PlaybackState>?,
    userSettings: UserSettings,
    accentColor: Color,
    flowColor: Color,
    controlsVisible: Boolean,
    sourceLabel: String?,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onMore: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenDevices: () -> Unit,
    onExit: () -> Unit,
    isLiked: Boolean = false,
    onToggleLike: () -> Unit = {}
) {
    var showLyrics by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val chrome by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (controlsVisible) 1f else 0f,
        animationSpec = tween(if (controlsVisible) 220 else 360),
        label = "theater_chrome"
    )
    // While the controls are hidden a touch only wakes them; it must not also press a button underneath.
    val inertWhenHidden = if (controlsVisible) Modifier else Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
    var dragAccum by remember { mutableFloatStateOf(0f) }

    if (showLyrics) {
        AppleLandscapeLyricsStage(
            track = track,
            artworkUrl = artworkUrl,
            playbackState = playbackState,
            livePlayback = livePlayback,
            userSettings = userSettings,
            accentColor = accentColor,
            flowColor = flowColor,
            chrome = chrome,
            inertWhenHidden = inertWhenHidden,
            isLiked = isLiked,
            onToggleLike = onToggleLike,
            onTogglePlayPause = onTogglePlayPause,
            onSeekTo = onSeekTo,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
            onMore = onMore,
            onOpenQueue = onOpenQueue,
            onOpenDevices = onOpenDevices,
            onExit = onExit,
            onShowPlayer = { showLyrics = false }
        )
        return
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 28.dp, end = 28.dp, top = 10.dp, bottom = 14.dp)
    ) {
        // drag handle: tap it to leave
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(width = 60.dp, height = 24.dp)
                .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onExit() },
            contentAlignment = Alignment.TopCenter
        ) {
            Box(Modifier.padding(top = 8.dp).size(width = 38.dp, height = 4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.55f)))
        }

        val artSize = minOf(maxHeight - 18.dp - 64.dp, maxWidth * 0.40f).coerceAtLeast(96.dp)
        Row(
            modifier = Modifier.fillMaxSize().padding(top = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(30.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // LEFT: cover + three round buttons
            Column(
                modifier = Modifier.weight(0.42f).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                com.example.ui.components.ArtworkImage(
                    url = artworkUrl,
                    contentDescription = track.title,
                    modifier = Modifier
                        .size(artSize)
                        .shadow(18.dp, RoundedCornerShape(6.dp))
                        .pointerInput(track.videoId) {
                            detectHorizontalDragGestures(
                                onDragStart = { dragAccum = 0f },
                                onHorizontalDrag = { _, d -> dragAccum += d },
                                onDragEnd = {
                                    when {
                                        dragAccum < -90f -> onSkipNext()
                                        dragAccum > 90f -> onSkipPrevious()
                                    }
                                    dragAccum = 0f
                                },
                                onDragCancel = { dragAccum = 0f }
                            )
                        },
                    shape = RoundedCornerShape(6.dp)
                )
                Row(
                    modifier = Modifier
                        .width(artSize)
                        .padding(top = 8.dp)
                        .graphicsLayer { alpha = chrome }
                        .then(inertWhenHidden),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.IconButton(onClick = { showLyrics = !showLyrics }) {
                        Icon(
                            Icons.Outlined.Lyrics, "Lyrics",
                            tint = Color.White.copy(alpha = if (showLyrics) 1f else 0.78f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    androidx.compose.material3.IconButton(onClick = onOpenDevices) {
                        Icon(Icons.Rounded.Devices, "Devices", tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(22.dp))
                    }
                    androidx.compose.material3.IconButton(onClick = onOpenQueue) {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic, "Queue", tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(22.dp))
                    }
                }
            }

            // RIGHT: info + controls (the lyrics have their own full-screen landscape layout, AppleLandscapeLyricsStage)
            Column(
                modifier = Modifier.weight(0.58f).fillMaxHeight(),
                verticalArrangement = Arrangement.Center
            ) {
                if (!sourceLabel.isNullOrBlank()) {
                    Text(
                        text = "Playing from $sourceLabel",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).mxMarquee()
                    )
                    if (track.isExplicit) {
                        com.example.ui.components.ExplicitBadge(
                            size = 14.dp, fontSize = 8.5.sp,
                            containerColor = Color.White.copy(alpha = 0.12f),
                            contentColor = Color.White.copy(alpha = 0.85f)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Box(
                        modifier = Modifier
                            // graphicsLayer first: the circle fades with the icon instead of staying behind as a dark dot
                            .graphicsLayer { alpha = chrome }
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f))
                            .then(inertWhenHidden)
                            .clickable(role = Role.Button, onClick = onMore),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.MoreHoriz, "More", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
                Text(
                    text = displayArtists(track.artist),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                    color = Color.White.copy(alpha = 0.58f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                )
                Spacer(Modifier.height(10.dp))
                TheaterLyricLine(
                    lyricsState = playbackState.lyricsState,
                    fallbackPositionMs = playbackState.positionMs,
                    livePlayback = livePlayback,
                    offsetMs = userSettings.lyricsOffsetMs,
                    chrome = chrome,
                    onOpen = { showLyrics = true }
                )
                Spacer(Modifier.height(6.dp))
                Column(modifier = Modifier.graphicsLayer { alpha = chrome }.then(inertWhenHidden)) {
                    TheaterSeekSection(
                        trackId = track.videoId,
                        fallbackPositionMs = playbackState.positionMs,
                        durationMs = playbackState.durationMs,
                        livePlayback = livePlayback,
                        onSeekTo = onSeekTo
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(34.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        androidx.compose.material3.IconButton(onClick = onSkipPrevious, modifier = Modifier.size(52.dp)) {
                            Icon(Icons.Rounded.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(38.dp))
                        }
                        androidx.compose.material3.IconButton(onClick = onTogglePlayPause, modifier = Modifier.size(60.dp)) {
                            Icon(
                                if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                if (playbackState.isPlaying) "Pause" else "Play",
                                tint = Color.White, modifier = Modifier.size(46.dp)
                            )
                        }
                        androidx.compose.material3.IconButton(onClick = onSkipNext, modifier = Modifier.size(52.dp)) {
                            Icon(Icons.Rounded.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(38.dp))
                        }
                    }
                    TheaterVolumeRow()
                }
            }
        }
    }
}

/**
 * Landscape lyrics, laid out like Apple Music on a phone held sideways: the cover is a square edge to edge on the left
 * (top, left and bottom edges of the screen) and its right side melts into the fluid backdrop; on the right the title and
 * artist with the favourite star and the "..." button, then the lyrics, large, with the blur growing away from the line
 * being sung and fading out at the top and bottom. Seek bar, transport and the lyrics / devices / queue buttons sit over
 * the bottom of the cover and fade out after a few seconds without touch (they are inert while hidden).
 */
/** Opaque for the first 40% of the cover, then a smoothstep ramp to transparent at its right edge. */
private val coverFadeStops: Array<Pair<Float, Color>> = Array(13) { i ->
    val u = i / 12f
    val x = 0.40f + 0.60f * u
    val eased = u * u * (3f - 2f * u)
    x to Color.Black.copy(alpha = 1f - eased)
}

@Composable
private fun AppleLandscapeLyricsStage(
    track: TrackItem,
    artworkUrl: String,
    playbackState: PlaybackState,
    livePlayback: StateFlow<PlaybackState>?,
    userSettings: UserSettings,
    accentColor: Color,
    flowColor: Color,
    chrome: Float,
    inertWhenHidden: Modifier,
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onMore: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenDevices: () -> Unit,
    onExit: () -> Unit,
    onShowPlayer: () -> Unit
) {
    var dragAccum by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // a square as tall as the screen, but never more than just over half of it
        val artW = minOf(maxHeight, maxWidth * 0.52f)

        // BLEED: the cover's own colours carry on across the lyrics panel, so the sharp cover melts into the lyrics instead of
        // ending at an edge. It is the same artwork decoded tiny (so it is smooth on every Android version, no blur needed),
        // stretched over the whole stage, strongest next to the cover and fading out to the right, with a soft scrim so the
        // lyrics stay readable.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val edge = (artW.toPx() / size.width).coerceIn(0.2f, 0.9f)
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Black,
                            edge to Color.Black.copy(alpha = 0.86f),
                            edge + (1f - edge) * 0.5f to Color.Black.copy(alpha = 0.46f),
                            1f to Color.Black.copy(alpha = 0.26f)
                        ),
                        blendMode = BlendMode.DstIn
                    )
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Transparent,
                            edge to Color.Black.copy(alpha = 0.10f),
                            1f to Color.Black.copy(alpha = 0.34f)
                        )
                    )
                }
        ) {
            com.example.ui.components.ArtworkImage(
                url = artworkUrl,
                contentDescription = "",
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.25f
                        scaleY = 1.25f
                        alpha = 0.92f
                    },
                shape = RectangleShape,
                decodeSizePx = 48
            )
        }

        // LEFT: cover, edge to edge. The cover and the scrim under the controls share one mask that fades the right edge.
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(artW)
                .fillMaxHeight()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        // eased (smoothstep) fade over the outer 60% of the cover: no visible seam where it meets the lyrics
                        brush = Brush.horizontalGradient(*coverFadeStops),
                        blendMode = BlendMode.DstIn
                    )
                }
        ) {
            com.example.ui.components.ArtworkImage(
                url = artworkUrl,
                contentDescription = track.title,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(track.videoId) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragAccum = 0f },
                            onHorizontalDrag = { _, d -> dragAccum += d },
                            onDragEnd = {
                                when {
                                    dragAccum < -90f -> onSkipNext()
                                    dragAccum > 90f -> onSkipPrevious()
                                }
                                dragAccum = 0f
                            },
                            onDragCancel = { dragAccum = 0f }
                        )
                    },
                shape = RectangleShape,
                decodeSizePx = 1080
            )
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(190.dp)
                    .graphicsLayer { alpha = chrome }
                    .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.62f)))
            )
        }

        // LEFT, over the cover: seek bar, transport, lyrics / devices / queue
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .width(artW)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start))
                .padding(start = 20.dp, end = 26.dp, bottom = 10.dp)
                .graphicsLayer { alpha = chrome }
                .then(inertWhenHidden)
        ) {
            TheaterSeekSection(
                trackId = track.videoId,
                fallbackPositionMs = playbackState.positionMs,
                durationMs = playbackState.durationMs,
                livePlayback = livePlayback,
                onSeekTo = onSeekTo
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(30.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.material3.IconButton(onClick = onSkipPrevious, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(34.dp))
                }
                androidx.compose.material3.IconButton(onClick = onTogglePlayPause, modifier = Modifier.size(56.dp)) {
                    Icon(
                        if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (playbackState.isPlaying) "Pause" else "Play",
                        tint = Color.White, modifier = Modifier.size(42.dp)
                    )
                }
                androidx.compose.material3.IconButton(onClick = onSkipNext, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(34.dp))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.material3.IconButton(onClick = onShowPlayer) {
                    Icon(Icons.Outlined.Lyrics, "Back to player", tint = Color.White, modifier = Modifier.size(22.dp))
                }
                androidx.compose.material3.IconButton(onClick = onOpenDevices) {
                    Icon(Icons.Rounded.Devices, "Devices", tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(22.dp))
                }
                androidx.compose.material3.IconButton(onClick = onOpenQueue) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, "Queue", tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(22.dp))
                }
            }
        }

        // RIGHT: lyrics under the header
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(maxWidth - artW + 8.dp)
                .fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End))
                    .padding(start = 6.dp, end = 22.dp, top = 62.dp)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent, 0.10f to Color.Black, 0.78f to Color.Black, 1f to Color.Transparent
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
            ) {
                TheaterLyricsContent(
                    lyricsState = playbackState.lyricsState,
                    positionMs = playbackState.positionMs,
                    durationMs = playbackState.durationMs,
                    isPlaying = playbackState.isPlaying && !playbackState.isBuffering,
                    playbackRate = userSettings.playbackSpeed,
                    accentColor = accentColor,
                    flowColor = flowColor,
                    userSettings = userSettings,
                    livePlayback = livePlayback,
                    minFontDp = 24f,
                    maxFontDp = 30f,
                    anchorFraction = 0.32f,
                    keepPrevLine = false,
                    bottomPaddingFraction = 0.5f,
                    onSeek = { lyricMs -> onSeekTo((lyricMs - userSettings.lyricsOffsetMs).coerceAtLeast(0L)) }
                )
            }

            // drag handle: tap it to leave
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .size(width = 60.dp, height = 22.dp)
                    .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onExit() },
                contentAlignment = Alignment.TopCenter
            ) {
                Box(Modifier.padding(top = 7.dp).size(width = 38.dp, height = 4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.55f)))
            }

            // title + artist, favourite star and "..."
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End))
                    .padding(start = 10.dp, end = 22.dp, top = 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false).mxMarquee()
                        )
                        if (track.isExplicit) {
                            Spacer(Modifier.width(6.dp))
                            com.example.ui.components.ExplicitBadge(
                                size = 14.dp, fontSize = 8.5.sp,
                                containerColor = Color.White.copy(alpha = 0.12f),
                                contentColor = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                    Text(
                        text = displayArtists(track.artist),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                        color = Color.White.copy(alpha = 0.58f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                    )
                }
                Row(
                    modifier = Modifier.graphicsLayer { alpha = chrome }.then(inertWhenHidden),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        if (isLiked) "Remove from favourites" else "Add to favourites",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onToggleLike)
                    )
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f))
                            .clickable(role = Role.Button, onClick = onMore),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.MoreHoriz, "More", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/**
 * The line being sung. Big while the controls are hidden, it shrinks smoothly as they come up ([chrome] 0..1) so the
 * seek bar and transport fit under it. Words light up gradually while they are sung and a new line slides in.
 * Tap opens the full lyrics.
 */
@Composable
private fun TheaterLyricLine(
    lyricsState: com.example.data.model.LyricsState,
    fallbackPositionMs: Long,
    livePlayback: StateFlow<PlaybackState>?,
    offsetMs: Int,
    chrome: Float,
    onOpen: () -> Unit
) {
    val lines = (lyricsState as? com.example.data.model.LyricsState.Loaded)?.synced?.lines ?: return
    val live = livePlayback?.collectAsStateWithLifecycle()
    val basePos = live?.value?.positionMs ?: fallbackPositionMs
    val playing = live?.value?.isPlaying ?: true
    // Position ticks are coarse: extrapolate on every frame so the word wipe is continuous instead of stepping.
    var smoothMs by remember { mutableFloatStateOf(basePos.toFloat()) }
    LaunchedEffect(basePos, playing) {
        smoothMs = basePos.toFloat()
        if (!playing) return@LaunchedEffect
        val startNs = System.nanoTime()
        while (true) withFrameNanos { smoothMs = basePos + (System.nanoTime() - startNs) / 1_000_000f }
    }
    val t = (smoothMs + offsetMs) / 1000f
    val idx = lines.indexOfLast { it.t <= t && it.kind != "break" }
    val line = lines.getOrNull(idx)?.takeIf { it.text.isNotBlank() } ?: return
    // the one line below stays in a fixed slot (no list scrolling); it just becomes the current line when its turn comes
    val next = lines.drop(idx + 1).firstOrNull { it.kind != "break" && it.text.isNotBlank() }
    val lit = Color.White.copy(alpha = 0.95f)
    val dim = Color.White.copy(alpha = 0.40f)
    val fontSp = androidx.compose.ui.util.lerp(26f, 15f, chrome)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onOpen
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
        androidx.compose.animation.AnimatedContent(
            targetState = line,
            transitionSpec = {
                // fade-through, no slide: the old and new line never overlap on screen
                (fadeIn(tween(220, delayMillis = 140)) togetherWith fadeOut(tween(120)))
                    .using(androidx.compose.animation.SizeTransform(clip = false) { _, _ -> snap() })
            },
            contentAlignment = Alignment.CenterStart,
            label = "theater_lyric_line"
        ) { shown ->
            val text = androidx.compose.ui.text.buildAnnotatedString {
                if (shown.words.isEmpty()) {
                    appendKaraoke(shown.text, ((t - shown.t) / (shown.e - shown.t).coerceAtLeast(0.05f)).coerceIn(0f, 1f), dim, lit)
                } else {
                    shown.words.forEachIndexed { i, w ->
                        // sp = this word starts a new word group, so a space goes before it (syllables join without one)
                        if (i > 0 && w.sp) append(" ")
                        val span = (w.e - w.t).coerceAtLeast(0.05f)
                        appendKaraoke(w.text, ((t - w.t) / span).coerceIn(0f, 1f), dim, lit)
                    }
                }
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = fontSp.sp,
                    lineHeight = (fontSp * 1.25f).sp,
                    fontWeight = FontWeight.SemiBold
                ),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (next != null) {
            androidx.compose.animation.AnimatedContent(
                targetState = next.text,
                transitionSpec = { fadeIn(tween(220, delayMillis = 140)) togetherWith fadeOut(tween(120)) },
                label = "theater_next_line"
            ) { nextText ->
                Text(
                    text = nextText,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = (fontSp * 0.8f).sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = Color.White.copy(alpha = 0.30f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp).blur(1.5.dp) // blur is a no-op below Android 12
                )
            }
        }
        }
        Icon(Icons.Rounded.ChevronRight, "Open lyrics", tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(18.dp))
    }
}

/** How lit (0..1) char [i] of [n] is while a left-to-right wipe is [sung] (0..1) of the way across the span. */
internal fun karaokeCharMix(sung: Float, i: Int, n: Int): Float = (sung * n - i).coerceIn(0f, 1f)

/** User-perceived characters (a Bengali/Hindi consonant plus its vowel sign is one), so a wipe never cuts a glyph in half. */
internal fun graphemes(text: String): List<String> {
    val it = java.text.BreakIterator.getCharacterInstance()
    it.setText(text)
    val out = ArrayList<String>()
    var start = it.first()
    var end = it.next()
    while (end != java.text.BreakIterator.DONE) { out.add(text.substring(start, end)); start = end; end = it.next() }
    return out
}

/** Appends [text] with a karaoke wipe inside it, one grapheme at a time (logical order, so Arabic/Hebrew sweep right to left). */
private fun androidx.compose.ui.text.AnnotatedString.Builder.appendKaraoke(text: String, sung: Float, dim: Color, lit: Color) {
    if (sung <= 0f || sung >= 1f) {
        pushStyle(androidx.compose.ui.text.SpanStyle(color = androidx.compose.ui.graphics.lerp(dim, lit, sung))); append(text); pop()
        return
    }
    val parts = graphemes(text)
    parts.forEachIndexed { i, g ->
        pushStyle(androidx.compose.ui.text.SpanStyle(color = androidx.compose.ui.graphics.lerp(dim, lit, karaokeCharMix(sung, i, parts.size))))
        append(g); pop()
    }
}

/** System music volume with the speaker icons at both ends. */
@Composable
private fun TheaterVolumeRow() {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager }
    val max = remember { audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volume by remember { mutableFloatStateOf(audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / max) }
    var dragging by remember { mutableStateOf(false) }
    // Follow the phone's own volume (hardware keys, system panel) so the slider never shows a stale level.
    DisposableEffect(audio, max) {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val sync = { if (!dragging) volume = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / max }
        val observer = object : android.database.ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) { sync() }
        }
        context.contentResolver.registerContentObserver(android.provider.Settings.System.CONTENT_URI, true, observer)
        sync()
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.VolumeDown, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
        androidx.compose.material3.Slider(
            value = volume,
            onValueChange = {
                dragging = true
                volume = it
                audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, Math.round(it * max).coerceIn(0, max), 0)
            },
            onValueChangeFinished = {
                dragging = false
                volume = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / max
            },
            colors = androidx.compose.material3.SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.25f)
            ),
            modifier = Modifier.weight(1f).height(28.dp)
        )
        Icon(Icons.Rounded.VolumeUp, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun TheaterSeekSection(
    trackId: String,
    fallbackPositionMs: Long,
    durationMs: Long,
    livePlayback: StateFlow<PlaybackState>?,
    onSeekTo: (Long) -> Unit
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
    val remainingMs = if (hasDuration) {
        ((durationMs / 1000L) - (shownPositionMs / 1000L)).coerceAtLeast(0L) * 1000L
    } else {
        0L
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        YtSeekBar(
            dragging = seekDragging,
            onPreview = { seekDragging = true; seekPreview = it },
            onFinished = { f ->
                seekDragging = false
                if (hasDuration) {
                    onSeekTo(com.example.ui.components.computeSeekTargetMs(f, durationMs))
                }
            },
            activeColor = Color.White,
            inactiveColor = Color.White.copy(alpha = 0.24f),
            enabled = hasDuration,
            valueDescription = if (hasDuration) "${TrackMetadataFormatter.formatDurationMs(shownPositionMs)} of ${TrackMetadataFormatter.formatDurationMs(durationMs)}" else null,
            onCancel = { seekDragging = false },
            fractionProvider = {
                if (seekDragging) seekPreview
                else com.example.ui.components.computeSeekFraction(currentPosMs(), durationMs)
            }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = TrackMetadataFormatter.formatDurationMs(shownPositionMs),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = Color.White.copy(alpha = 0.62f)
            )
            Text(
                text = "-${TrackMetadataFormatter.formatDurationMs(remainingMs)}",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = Color.White.copy(alpha = 0.62f)
            )
        }
    }
}

@Composable
private fun TheaterLyricsContent(
    lyricsState: LyricsState,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    playbackRate: Float,
    accentColor: Color,
    flowColor: Color = Color.White,
    userSettings: UserSettings,
    livePlayback: StateFlow<PlaybackState>? = null,
    minFontDp: Float = 20f,
    maxFontDp: Float = 25.5f,
    anchorFraction: Float = 0.24f,
    keepPrevLine: Boolean = false,
    bottomPaddingFraction: Float = 0.48f,
    onSeek: (Long) -> Unit
) {
    val context = LocalContext.current
    val animationStyle = if (userSettings.lyricsAnimationStyle.startsWith("Static", ignoreCase = true)) 2 else 0

    when (lyricsState) {
        is LyricsState.Idle, is LyricsState.Loading -> {
            LyricsLoadingSkeleton(accentColor = accentColor)
        }
        is LyricsState.Unavailable -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lyrics,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.42f),
                        modifier = Modifier.size(26.dp)
                    )
                    Text(
                        text = "Lyrics not available for this track",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.50f)
                    )
                }
            }
        }
        is LyricsState.Loaded -> {
            val synced = lyricsState.synced
            if (synced != null && synced.lines.isNotEmpty()) {
                val translations by produceState<List<String>?>(
                    initialValue = null,
                    synced,
                    userSettings.lyricsTranslationEnabled
                ) {
                    value = if (userSettings.lyricsTranslationEnabled) {
                        LyricsTranslator.translate(
                            cacheKey = synced.hashCode().toString(),
                            lyrics = synced,
                            targetLang = java.util.Locale.getDefault().language.ifBlank { "en" }
                        )
                    } else null
                }
                SyncedLyricsPane(
                    lyrics = synced,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    isPlaying = isPlaying,
                    source = lyricsState.source,
                    fontScale = userSettings.lyricsFontScale,
                    timeOffsetMs = userSettings.lyricsOffsetMs.toLong(),
                    playbackRate = playbackRate,
                    useBoldFonts = userSettings.useBoldFonts,
                    accentColor = accentColor,
                    flowColor = flowColor,
                    onSeek = onSeek,
                    animationStyle = animationStyle,
                    romanize = userSettings.romanizationEnabled,
                    translations = translations,
                    minFontDp = minFontDp,
                    maxFontDp = maxFontDp,
                    sidePaddingDp = 0f,
                    anchorFraction = anchorFraction,
                    keepPrevLine = keepPrevLine,
                    bottomPaddingFraction = bottomPaddingFraction,
                    depthBlurPerLine = 1.6f,
                    maxBlurLines = 4,
                    fadeWithDistance = true,
                    livePlayback = livePlayback,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // Unsynced plain lyrics fallback
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    lyricsState.text.lines().forEach { lineText ->
                        Text(
                            text = lineText,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = (22f * userSettings.lyricsFontScale).sp,
                                lineHeight = (30f * userSettings.lyricsFontScale).sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.White.copy(alpha = 0.84f)
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}
