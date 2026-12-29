package com.example.canvas

import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.net.NetworkResilience
import com.example.ui.theme.DevicePerformanceTier

/**
 * Full-screen, silent, endlessly looping motion artwork rendered via [PlayerView] backed by
 * `TextureView` (`R.layout.canvas_player_view`) so sheet drag gestures never suffer Z-order tearing.
 *
 * - Caps maximum video resolution via [DefaultTrackSelector] (`1080x1920` on standard devices,
 *   `720x1280` on low-RAM devices) so 3840x3840 Apple Music loops never exhaust hardware `MediaCodec`s.
 * - Immediately pauses and releases its [ExoPlayer] + hardware codec when [active] becomes false
 *   (sheet collapsed / occluded) or on `ON_STOP`.
 */
@OptIn(UnstableApi::class)
@Composable
fun CanvasArtworkPlayer(
    artwork: CanvasArtwork,
    isMusicPlaying: Boolean,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
    onReadyChange: (Boolean) -> Unit = {},
    onError: () -> Unit = {},
    /** The colour the bottom of the video melts into (the player's background), so there is no visible edge. */
    blendColor: Color = Color.Black,
    /** Longer, eased fade into [blendColor] over the lower half, so the controls sit on a soft blurred-looking floor. */
    gradientBlur: Boolean = true
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnReady by rememberUpdatedState(onReadyChange)
    val currentOnError by rememberUpdatedState(onError)

    var foreground by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) foreground = true
            if (event == Lifecycle.Event.ON_STOP) foreground = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val shouldHoldPlayer = active && foreground
    var ready by remember(artwork.videoUrl, shouldHoldPlayer) { mutableStateOf(false) }

    val scrimBrush = remember(gradientBlur, blendColor) {
        if (gradientBlur) {
            // LastWave-style smooth artwork melt: crisp and sharp down to ~54%,
            // then a velvety color-tinted fade seamlessly into the dark control zone.
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.22f),
                0.12f to Color.Transparent,
                0.52f to Color.Transparent,
                0.66f to blendColor.copy(alpha = 0.38f),
                0.78f to blendColor.copy(alpha = 0.80f),
                0.90f to blendColor.copy(alpha = 0.96f),
                1f to blendColor
            )
        } else {
            // Spotify-style Canvas: the video fills the screen, sharp, with only a soft black fade behind the controls.
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.35f),
                0.14f to Color.Transparent,
                0.52f to Color.Transparent,
                0.72f to Color.Black.copy(alpha = 0.50f),
                0.86f to Color.Black.copy(alpha = 0.80f),
                1f to Color.Black.copy(alpha = 0.92f)
            )
        }
    }

    if (!shouldHoldPlayer) {
        DisposableEffect(Unit) {
            currentOnReady(false)
            onDispose {}
        }
        return
    }

    val caps = remember(context.applicationContext) { DevicePerformanceTier.capabilities(context) }

    val player = remember(artwork.videoUrl, caps.maxCanvasWidth, caps.maxCanvasHeight) {
        val isHls = artwork.videoUrl.contains(".m3u8", ignoreCase = true)
        val initialBitrate = if (caps.isLowRam) 3_000_000L else 8_000_000L
        val bandwidthMeter = DefaultBandwidthMeter.Builder(context)
            .setInitialBitrateEstimate(initialBitrate)
            .build()
        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .setMaxVideoSize(caps.maxCanvasWidth, caps.maxCanvasHeight)
                .setForceHighestSupportedBitrate(!caps.isLowRam)
                .setAllowVideoNonSeamlessAdaptiveness(caps.isLowRam)
                .build()
        }
        val mediaSourceFactory = when {
            !artwork.videoUrl.startsWith("http", ignoreCase = true) ->
                DefaultDataSource.Factory(context)
            isHls ->
                OkHttpDataSource.Factory(NetworkResilience.streamClient)
            else ->
                CanvasMediaCache.lazyCachedFactory(context)
        }
        val maxBufMs = if (caps.isLowRam) 6_000 else 10_000
        ExoPlayer.Builder(context)
            .setBandwidthMeter(bandwidthMeter)
            .setTrackSelector(trackSelector)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(2_500, maxBufMs, 800, 1_200)
                    .build()
            )
            .setMediaSourceFactory(DefaultMediaSourceFactory(mediaSourceFactory))
            .setHandleAudioBecomingNoisy(false)
            .setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus = */ false)
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ALL
                playWhenReady = isMusicPlaying
                val item = MediaItem.Builder()
                    .setUri(artwork.videoUrl)
                    .apply { if (isHls) setMimeType(MimeTypes.APPLICATION_M3U8) }
                    .build()
                setMediaItems(listOf(item, item))
                prepare()
            }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                ready = true
                currentOnReady(true)
            }

            override fun onPlayerError(error: PlaybackException) {
                ready = false
                currentOnReady(false)
                currentOnError()
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    player.seekTo(0, 0L)
                    player.playWhenReady = isMusicPlaying
                    player.prepare()
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.playWhenReady = false
            player.stop()
            player.clearVideoSurface()
            player.release()
            currentOnReady(false)
        }
    }

    LaunchedEffect(player, isMusicPlaying, shouldHoldPlayer) {
        val run = isMusicPlaying && shouldHoldPlayer
        player.playWhenReady = run
        if (!run) player.pause()
    }

    val fade by animateFloatAsState(if (ready) 1f else 0f, tween(550), label = "canvas_fade")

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
            onRelease = { view ->
                view.player = null
            }
        )
        Box(Modifier.fillMaxSize().background(scrimBrush))
    }
}
