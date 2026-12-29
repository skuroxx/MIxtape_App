package com.example.ui.components

import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.net.NetworkResilience
import com.example.player.StreamHeaderRegistry
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Silent video surface synchronized to the main audio [com.example.player.PulsePlayerController].
 * Uses its own header-injecting OkHttp data source so video streams never evict cached offline songs.
 */
@OptIn(UnstableApi::class)
@Composable
fun MusicVideoPlayer(
    videoUrl: String,
    isMusicPlaying: Boolean,
    positionMs: Long,
    modifier: Modifier = Modifier,
    livePositionFlow: kotlinx.coroutines.flow.StateFlow<com.example.data.model.PlaybackState>? = null,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    /** Tallest picture to pick, in px (HLS / DASH sources only; a single progressive file has one size). */
    maxVideoHeight: Int = 1080,
    /** True when the person picked one size: an HLS source is then held at that size instead of adapting below it. */
    pinQuality: Boolean = false,
    /** Added to every song position to get the video position (an intro the video has and the song does not). */
    syncOffsetMs: Long = 0L,
    onReadyChange: (Boolean) -> Unit = {},
    onError: () -> Unit = {},
    onVideoAspectChanged: (Float) -> Unit = {}
) {
    val context = LocalContext.current
    val currentOnAspect by rememberUpdatedState(onVideoAspectChanged)
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnReady by rememberUpdatedState(onReadyChange)
    val currentOnError by rememberUpdatedState(onError)

    var ready by remember(videoUrl) { mutableStateOf(false) }
    var foreground by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var lastSeekAtMs by remember(videoUrl) { mutableLongStateOf(0L) }
    val initialPosMs = (livePositionFlow?.value?.positionMs ?: positionMs) + syncOffsetMs

    val player = remember(videoUrl) {
        val okHttp = NetworkResilience.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
        val upstream = OkHttpDataSource.Factory(okHttp)
        val headerAwareFactory = ResolvingDataSource.Factory(upstream) { dataSpec ->
            val headers = StreamHeaderRegistry.getHeaders(dataSpec.uri.toString())
            if (headers.isEmpty()) {
                dataSpec
            } else {
                val merged = LinkedHashMap<String, String>(dataSpec.httpRequestHeaders)
                headers.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) merged[k] = v }
                dataSpec.buildUpon().setHttpRequestHeaders(merged).build()
            }
        }
        val item = MediaItem.Builder()
            .setUri(videoUrl)
            .apply {
                if (videoUrl.contains(".m3u8", ignoreCase = true)) {
                    setMimeType(MimeTypes.APPLICATION_M3U8)
                }
            }
            .build()

        ExoPlayer.Builder(context)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(2_500, 12_000, 1_000, 1_500)
                    .build()
            )
            .setMediaSourceFactory(DefaultMediaSourceFactory(headerAwareFactory))
            .setHandleAudioBecomingNoisy(false)
            .setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus = */ false)
            .build()
            .apply {
                volume = 0f
                playWhenReady = isMusicPlaying
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .setMaxVideoSize(Int.MAX_VALUE, maxVideoHeight)
                    .setMinVideoSize(0, if (pinQuality) maxVideoHeight else 0)
                    .build()
                setMediaItem(item)
                if (initialPosMs > 0L) seekTo(initialPosMs)
                prepare()
            }
    }

    // Picking a size must take effect on the playing video: cap it, and when one size was chosen also floor it, so the
    // adaptive logic cannot quietly stay on a smaller picture. If no variant fits, ExoPlayer falls back to the closest.
    LaunchedEffect(player, maxVideoHeight, pinQuality) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, maxVideoHeight)
            .setMinVideoSize(0, if (pinQuality) maxVideoHeight else 0)
            .build()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                ready = true
                currentOnReady(true)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    currentOnAspect(videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                com.example.security.SafeLog.w("MusicVideo", "playback failed: ${error.errorCodeName}", error)
                ready = false
                currentOnReady(false)
                currentOnError()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
            currentOnReady(false)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) foreground = true
            if (event == Lifecycle.Event.ON_STOP) foreground = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(player, isMusicPlaying, foreground) {
        player.playWhenReady = isMusicPlaying && foreground
    }

    // Keep video aligned when the user scrubs the seek bar or after initial buffering
    LaunchedEffect(player, ready, livePositionFlow, positionMs, syncOffsetMs) {
        if (!ready) return@LaunchedEffect
        fun syncTo(songPositionMs: Long) {
            val targetMs = (songPositionMs + syncOffsetMs).coerceAtLeast(0L)
            val now = System.currentTimeMillis()
            if (now - lastSeekAtMs < 900L) return
            val dur = player.duration
            if (dur > 0L && targetMs in 0L..dur) {
                val behind = targetMs - player.currentPosition
                if (abs(behind) > 1_500L) {
                    lastSeekAtMs = now
                    player.setPlaybackSpeed(1f)
                    player.seekTo(targetMs)
                } else {
                    // small drift: the muted video runs a touch faster or slower until it catches up, with no jump
                    val speed = if (abs(behind) < 120L) 1f else (1f + behind / 4_000f).coerceIn(0.92f, 1.08f)
                    if (player.playbackParameters.speed != speed) player.setPlaybackSpeed(speed)
                }
            }
        }
        if (livePositionFlow != null) {
            livePositionFlow.collect { state -> syncTo(state.positionMs) }
        } else {
            syncTo(positionMs)
        }
    }

    val fade by animateFloatAsState(if (ready) 1f else 0f, tween(320), label = "video_fade")

    Box(modifier.fillMaxSize().graphicsLayer { alpha = fade }) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.canvas_player_view, null) as PlayerView).apply {
                    useController = false
                    this.resizeMode = resizeMode
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    this.player = player
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
                if (view.resizeMode != resizeMode) view.resizeMode = resizeMode
            },
            onRelease = { it.player = null }
        )
    }
}

private val VIDEO_QUALITIES = listOf("Auto" to 1080, "1080p" to 1080, "720p" to 720, "480p" to 480, "360p" to 360, "144p" to 144)

/** Tallest picture, in px, a quality label allows ("Auto" may adapt up to 1080). */
fun videoQualityHeight(label: String): Int = VIDEO_QUALITIES.firstOrNull { it.first == label }?.second ?: 1080

/** The height to look for when the source is one fixed file: "Auto" asks for 720p, which is sharp without being heavy. */
fun videoResolveHeight(label: String): Int = if (label == "Auto") 720 else videoQualityHeight(label)

/**
 * The music video with its own controls: quality picker and full screen. The controls show on tap and fade out
 * after 3 s, like the lyrics chrome.
 */
@Composable
fun MusicVideoStage(
    videoUrl: String,
    isMusicPlaying: Boolean,
    positionMs: Long,
    livePlayback: kotlinx.coroutines.flow.StateFlow<com.example.data.model.PlaybackState>?,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onReadyChange: (Boolean) -> Unit,
    onError: () -> Unit,
    onVideoAspectChanged: (Float) -> Unit,
    /** The chosen size label ("Auto", "1080p", ...). Held by the caller, which re-resolves a fixed-size source on change. */
    quality: String,
    onQualityChange: (String) -> Unit,
    syncOffsetMs: Long = 0L,
    modifier: Modifier = Modifier
) {
    var menuOpen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var wake by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(controlsVisible, wake, menuOpen) {
        if (controlsVisible && !menuOpen) {
            kotlinx.coroutines.delay(3_000L)
            controlsVisible = false
        }
    }
    Box(
        modifier.fillMaxSize().clickable(interactionSource = null, indication = null) {
            controlsVisible = !controlsVisible; wake++
        }
    ) {
        MusicVideoPlayer(
            videoUrl = videoUrl,
            isMusicPlaying = isMusicPlaying,
            positionMs = positionMs,
            livePositionFlow = livePlayback,
            maxVideoHeight = videoQualityHeight(quality),
            pinQuality = quality != "Auto",
            syncOffsetMs = syncOffsetMs,
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT,
            onReadyChange = onReadyChange,
            onError = onError,
            onVideoAspectChanged = onVideoAspectChanged
        )
        androidx.compose.animation.AnimatedVisibility(
            visible = fullscreen && controlsVisible,
            enter = androidx.compose.animation.fadeIn(tween(200)),
            exit = androidx.compose.animation.fadeOut(tween(300)),
            modifier = Modifier.align(androidx.compose.ui.Alignment.TopEnd)
        ) {
            MusicVideoControls(quality, onQualityChange, fullscreen, onToggleFullscreen, Modifier.padding(10.dp)) { menuOpen = it }
        }
    }
}

/** Picture size and full screen: over the video in full screen, in the solid bar under it otherwise. */
@Composable
fun MusicVideoControls(
    quality: String,
    onQualityChange: (String) -> Unit,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    onMenuChange: (Boolean) -> Unit = {}
) {
    var menuOpen by remember { mutableStateOf(false) }
    fun setMenu(open: Boolean) { menuOpen = open; onMenuChange(open) }
    androidx.compose.foundation.layout.Row(
        modifier = modifier,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        Box {
            androidx.compose.material3.FilledTonalButton(
                onClick = { setMenu(true) },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)
            ) {
                androidx.compose.material3.Icon(
                    androidx.compose.material.icons.Icons.Rounded.HighQuality, null,
                    modifier = Modifier.size(18.dp)
                )
                androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                androidx.compose.material3.Text(quality)
            }
            androidx.compose.material3.DropdownMenu(expanded = menuOpen, onDismissRequest = { setMenu(false) }) {
                VIDEO_QUALITIES.forEach { (label, _) ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { androidx.compose.material3.Text(label) },
                        onClick = { onQualityChange(label); setMenu(false) },
                        trailingIcon = {
                            if (label == quality) androidx.compose.material3.Icon(
                                androidx.compose.material.icons.Icons.Rounded.Check, null
                            )
                        }
                    )
                }
            }
        }
        androidx.compose.material3.FilledTonalIconButton(onClick = onToggleFullscreen) {
            androidx.compose.material3.Icon(
                if (fullscreen) androidx.compose.material.icons.Icons.Rounded.FullscreenExit
                else androidx.compose.material.icons.Icons.Rounded.Fullscreen,
                if (fullscreen) "Exit full screen" else "Full screen"
            )
        }
    }
}
