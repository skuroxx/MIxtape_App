package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.canvas.CanvasArtwork
import com.example.canvas.CanvasArtworkPlayer
import com.example.canvas.CanvasServices
import com.example.data.model.LyricsState
import com.example.data.model.PlaybackState
import com.example.data.model.RepeatModeState
import com.example.data.model.TrackItem
import com.example.data.model.UserSettings
import com.example.data.model.displayArtists
import com.example.data.playlist.SavedPlaylist
import com.example.lyrics.ui.FluidLyricsBackground
import com.example.lyrics.ui.LyricsLineSelectSheet
import com.example.lyrics.ui.LyricsShareDialog
import com.example.ui.components.ArtworkImage
import com.example.ui.components.AudioPipelineDialog
import com.example.ui.components.PlayerBackdrop
import com.example.ui.components.TrackActionsSheet
import com.example.ui.components.mxMarquee
import com.example.ui.components.openAlbumOnTap
import com.example.ui.components.openArtistOnTap
import com.example.ui.components.rememberArtPalette
import com.example.ui.theme.LocalAlbumColorState
import com.example.ui.theme.playerInk
import com.example.ui.theme.playerPaper
import com.example.ui.theme.rememberDeviceCapabilities
import com.example.ui.theme.rememberSongAccentColor
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class PlayerPane {
    PLAYER,
    VIDEO,
    LYRICS
}

/** How much the background grows on a full bass hit (3.5 %): enough to feel, never enough to look like zoom. */

/**
 * Now Playing, laid out like YouTube Music with SimpMusic-style glass:
 *  - glass top bar (collapse, Player/Lyrics switch, more-like-this, menu)
 *  - big title, thin white seek bar, white round play button
 *  - a drag-up "<song> mix" queue panel at the bottom: drag it (or scroll its list) up to expand it, grab the
 *    handle on the right of a row to reorder, swipe a row sideways to remove it
 *  - the queue panel, the playing row and the chips are tinted with the colour of the current cover and
 *    cross-fade whenever the song changes
 */
@Composable
fun NowPlayingSheet(
    playbackState: PlaybackState,
    isLiked: Boolean,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit,
    onRetryStream: () -> Unit,
    onMoreLikeThis: () -> Unit = {},
    onArtistRadio: (TrackItem) -> Unit = {},
    onMoveQueueItem: (from: Int, to: Int) -> Unit = { _, _ -> },
    onClearQueue: () -> Unit = {},
    downloaded: Boolean = false,
    /** 0..1 while downloading, -1 = size not known yet, null = not downloading. */
    downloadProgress: Float? = null,
    onDownload: () -> Unit = {},
    onRemoveDownload: () -> Unit = {},
    savedPlaylists: List<SavedPlaylist> = emptyList(),
    onAddToPlaylist: ((String, TrackItem) -> Unit)? = null,
    onCreatePlaylistWithTrack: ((String, TrackItem) -> Unit)? = null,
    onSetSleepTimer: ((Int) -> Unit)? = null,
    onSetTrackEqPreset: ((videoId: String, preset: String?) -> Unit)? = null,
    onSaveQueueAsPlaylist: ((String, List<TrackItem>) -> Unit)? = null,
    userSettings: UserSettings = UserSettings(),
    playingSourceLabel: String? = null,
    isPlayingFromAlbum: Boolean = false,
    openToLyrics: Boolean = false,
    onConsumedOpenToLyrics: () -> Unit = {},
    /** Lets the lyrics quick-settings sheet change a setting in place (null = the sheet only offers the local look). */
    onUpdateSettings: ((UserSettings) -> UserSettings) -> Unit = {},
    /** Closes the player and opens Settings > Lyrics. */
    onOpenLyricsSettings: () -> Unit = {},
    /** Closes the player and opens Settings > Sound & EQ. */
    onOpenSoundEq: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** Live position-ticking stream read only inside leaf seekbar / lyrics / video scopes. */
    livePlayback: StateFlow<PlaybackState>? = null
) {
    val track = playbackState.currentTrack ?: return
    var activePane by rememberSaveable {
        mutableStateOf(
            if (openToLyrics) PlayerPane.LYRICS
            else PlayerPane.PLAYER
        )
    }
    LaunchedEffect(openToLyrics) {
        if (openToLyrics) {
            activePane = PlayerPane.LYRICS
            onConsumedOpenToLyrics()
        }
    }
    // Theatre mode has no button: turning the phone sideways enters it, turning it back (or Back) leaves it.
    val isLandscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    var theaterDismissed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(isLandscape) { if (!isLandscape) theaterDismissed = false }
    val theaterMode = isLandscape && !theaterDismissed && activePane != PlayerPane.VIDEO
    val sharedAlbumColors = LocalAlbumColorState.current
    val fallbackAccent by rememberSongAccentColor(
        artworkUrl = if (sharedAlbumColors == null) track.thumbnailUrl else null,
        trackId = if (sharedAlbumColors == null) track.videoId else null
    )
    // Settled accent avoids per-frame recomposition of NowPlayingSheet during track-switch colour fades.
    val dynamicAccent = sharedAlbumColors?.targetPalette?.accent ?: fallbackAccent
    var showLyricsShareDialog by remember { mutableStateOf(false) }
    var shareCardSongOnly by remember { mutableStateOf(false) }
    // "Share music" > lyrics: lines picked in the Select lines panel, handed on to the share sheet
    var lyricSelection by remember { mutableStateOf<Set<Int>>(emptySet()) }
    val maxShareLines = 6
    // Long-press a lyric line -> pick lines right inside the lyrics, then Share (Apple Music style)
    var paneSelecting by remember { mutableStateOf(false) }
    var panePicked by remember { mutableStateOf<Set<Int>>(emptySet()) }
    // synced lyrics are picked by pane index (see paneLyrics); plain lyrics by raw line index
    var panePickedSynced by remember { mutableStateOf(true) }
    // lines handed to the share card when it was opened from the pane (null = use the raw provider lines)
    var shareFromPaneLines by remember { mutableStateOf<List<String>?>(null) }
    // timing of the same pane lines, so the share card can show the real timestamp and cut a karaoke clip
    var shareFromPaneSynced by remember { mutableStateOf<List<com.example.lyrics.model.SyncedLine>?>(null) }
    var showTrackActions by remember { mutableStateOf(false) }
    // Lyrics page: "Select lines" panel, style sheet (backdrop + text size), song info, and the controls that tuck
    // away while the lyrics are being scrolled by hand
    var showSelectLines by remember { mutableStateOf(false) }
    var showLyricsStyle by remember { mutableStateOf(false) }
    var showTrackInfo by remember { mutableStateOf(false) }
    var showAddToPlaylistDialog by remember { mutableStateOf(false) }
    var showAudioSheet by remember { mutableStateOf(false) }
    var showAudioPipeline by remember { mutableStateOf(false) }
    var showDevicesSheet by remember { mutableStateOf(false) }
    val lyricsBackdrop = remember(userSettings.lyricsBackdropStyle) {
        LyricsBackdropStyle.fromLabel(userSettings.lyricsBackdropStyle)
    }
    var lyricsScrollStamp by remember { mutableStateOf(0L) }
    var lyricsWakeStamp by remember { mutableIntStateOf(0) }
    var likeBurstStamp by remember(track.videoId) { mutableIntStateOf(0) }
    var brokenHeartBurstStamp by remember(track.videoId) { mutableIntStateOf(0) }
    var lyricsControlsHidden by remember { mutableStateOf(false) }
    // Scrolling the lyrics down (towards earlier lines) pops the controls up and keeps them up until the next scroll up.
    var lyricsControlsPinned by remember { mutableStateOf(false) }
    var controlsSeekDragging by remember(track.videoId) { mutableStateOf(false) }
    val wakeLyricsControls: () -> Unit = {
        lyricsControlsHidden = false
        lyricsWakeStamp++
    }
    val onUserToggleLike: () -> Unit = {
        if (!isLiked) likeBurstStamp++
        onToggleLike(track)
    }
    // A different song ends any half-finished share and briefly wakes controls
    LaunchedEffect(track.videoId) {
        lyricSelection = emptySet()
        showSelectLines = false
        showLyricsShareDialog = false
        paneSelecting = false
        panePicked = emptySet()
        shareFromPaneLines = null
        shareFromPaneSynced = null
        lyricsControlsHidden = false
        lyricsWakeStamp++
    }
    LaunchedEffect(activePane) {
        lyricsControlsPinned = false
        if (activePane != PlayerPane.LYRICS) {
            paneSelecting = false
            panePicked = emptySet()
        }
        lyricsControlsHidden = false
        lyricsWakeStamp++
    }
    // The "Full-Screen Edge-to-Edge Artwork" switch alone decides: on = full-screen artwork, off = classic album card.

    // Motion artwork: resolved in the background (cached); nothing is shown or reported if no source has a video.
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    // Like SimpMusic, motion / HD artwork is only looked up once the song is really playing, so it never competes with
    // the audio stream for the network (that was delaying the first sound).
    val bufferingNow by androidx.compose.runtime.rememberUpdatedState(playbackState.isBuffering)
    // No-login mode (no sp_dc saved): Apple Music loops only. Login mode: Spotify Canvas first, Apple Music as fallback.
    // The fallback on 401/403 happens inside the resolver, so nothing here ever shows an error.
    val spotifyAuth by CanvasServices.session(appContext).state.collectAsStateWithLifecycle()
    val spotifyLoggedIn = spotifyAuth != com.example.canvas.SpotifyAuthState.LOGGED_OUT
    val canvas by produceState<CanvasArtwork?>(
        initialValue = null, track.videoId, userSettings.motionArtwork, userSettings.spotifyCanvas,
        spotifyLoggedIn
    ) {
        value = null
        CanvasServices.spotifyEnabled = userSettings.spotifyCanvas
        CanvasServices.animatedEnabled = userSettings.motionArtwork
        val spotifyOn = spotifyLoggedIn && userSettings.spotifyCanvas
        // Network motion loops always run (the old "Stream motion loops" switch was removed)
        if (userSettings.motionArtwork || spotifyOn) {
            androidx.compose.runtime.snapshotFlow { bufferingNow }.first { !it }
            // a short beat so the cover transition starts first (remembered videos then appear almost at once)
            kotlinx.coroutines.delay(150)
            value = CanvasServices.resolver(appContext).resolve(track).getOrNull()
        }
    }
    val effectiveCanvas = canvas
    // Light theme gets a light player. Video (canvas, music video) and Theater mode keep the dark one.
    val lightPlayer = MaterialTheme.colorScheme.background.luminance() > 0.5f &&
        effectiveCanvas == null && !theaterMode && activePane != PlayerPane.VIDEO &&
        // AMOLED lyrics means black, in the light theme too
        !(activePane == PlayerPane.LYRICS && lyricsBackdrop == LyricsBackdropStyle.AMOLED)
    androidx.compose.runtime.SideEffect {
        com.example.ui.theme.ArtworkPageInk.player =
            if (lightPlayer) com.example.ui.theme.ArtworkPageInk.Dark else Color.White
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { com.example.ui.theme.ArtworkPageInk.player = Color.White }
    }
    // The "Full-Screen Edge-to-Edge Artwork" switch decides, except on the light player, which frames the cover so
    // the title and top bar never sit on the picture.
    // Allow edge-to-edge artwork in both dark and light modes when enabled.
    val fullArt = userSettings.fullScreenArtwork
    val classicAmoled = !fullArt && userSettings.classicAmoledBackground
    // Find the next song's video while this one plays; the answer is cached, so it is ready at the skip.
    val upNext = playbackState.queue.getOrNull(playbackState.currentIndex + 1)
    androidx.compose.runtime.LaunchedEffect(upNext?.videoId, userSettings.motionArtwork, userSettings.spotifyCanvas) {
        val next = upNext ?: return@LaunchedEffect
        if (userSettings.motionArtwork || (spotifyLoggedIn && userSettings.spotifyCanvas)) {
            kotlinx.coroutines.delay(4_000)
            CanvasServices.resolver(appContext).resolve(next)
        }
    }
    var canvasReady by remember(effectiveCanvas?.videoUrl) { mutableStateOf(false) }
    var canvasFailed by remember(effectiveCanvas?.videoUrl) { mutableStateOf(false) }
    // A video that errors is retried twice (a dropped connection is common) before it is given up on for this song.
    var canvasAttempt by remember(effectiveCanvas?.videoUrl) { androidx.compose.runtime.mutableIntStateOf(0) }
    var canvasRetryWaiting by remember(effectiveCanvas?.videoUrl) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(canvasRetryWaiting) {
        if (canvasRetryWaiting) {
            kotlinx.coroutines.delay(2_500)
            canvasAttempt++
            canvasRetryWaiting = false
        }
    }
    androidx.compose.runtime.LaunchedEffect(canvasFailed) {
        // Given up: forget the remembered video so the next visit looks it up again instead of replaying a broken one
        // (a remembered video is trusted for a week).
        if (canvasFailed) {
            CanvasServices.resolver(appContext).forget(
                com.example.canvas.CanvasQuery(track.title, track.artist, track.album, track.durationSeconds)
            )
        }
    }
    val isSpotifyCanvas = !classicAmoled && effectiveCanvas != null &&
        (effectiveCanvas.source.equals("spotify", ignoreCase = true) || effectiveCanvas.aspectRatio < 0.70f)
    var canvasControlsHidden by remember(track.videoId, effectiveCanvas?.videoUrl) { mutableStateOf(false) }

    // The chosen picture size. A fixed-size source is re-resolved for the new size; an HLS source is adjusted in place.
    val videoQualityState = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("Auto") }
    var videoQuality by videoQualityState
    val videoResolveHeight = com.example.ui.components.videoResolveHeight(videoQuality)
    val lastResolvedVideoTrack = remember { arrayOfNulls<String>(1) }
    val videoState by produceState<Result<com.example.data.innertube.InnerTubeRepository.MusicVideoSource>?>(
        initialValue = null, track.videoId, activePane == PlayerPane.VIDEO, videoResolveHeight
    ) {
        if (activePane != PlayerPane.VIDEO) {
            value = null
            lastResolvedVideoTrack[0] = null
        } else {
            // a new song starts from nothing; a new size keeps the current picture until the new stream is ready
            if (lastResolvedVideoTrack[0] != track.videoId) value = null
            lastResolvedVideoTrack[0] = track.videoId
            val app = appContext as? android.app.Application
            value = if (app != null) {
                com.example.player.PulseServices.repository(app).resolveMusicVideo(track, videoResolveHeight).also { r ->
                    r.exceptionOrNull()?.let { com.example.security.SafeLog.w("MusicVideo", "resolve failed for ${track.videoId}", it) }
                }
            } else {
                Result.failure(IllegalStateException("Video unavailable"))
            }
        }
    }
    // How far ahead of the song the video is (an intro). Measured in the background; 0 until it is known or when it cannot be.
    val videoSyncOffsetMs by produceState(0L, track.videoId, videoState?.getOrNull()?.resolvedVideoId) {
        value = 0L
        val src = videoState?.getOrNull()
        val app = appContext as? android.app.Application
        if (src != null && app != null) {
            value = com.example.player.PulseServices.repository(app).measureMusicVideoOffsetMs(track, src) ?: 0L
        }
    }
    val videoReadyState = remember(track.videoId, activePane) { mutableStateOf(false) }
    val videoFailedState = remember(track.videoId, activePane) { mutableStateOf(false) }
    val videoFullscreenState = remember(track.videoId, activePane) { mutableStateOf(false) }
    // The container follows the video's real shape (16:9, 4:3, vertical) instead of letter-boxing inside a fixed 16:9 box
    val videoAspectState = remember(track.videoId) { mutableFloatStateOf(16f / 9f) }

    // One cover per song everywhere: the canonical image the mini player, queue and notification use, at a larger
    // size, shown immediately. Once the song is really playing, the catalogue master (Apple 3000px -> Deezer -> Tidal)
    // is looked up; it is checked against artist + title + album by the resolver, downloaded in the background and
    // swapped in only when it is fully loaded, so the picture never flashes or goes blank.
    val deviceCaps = rememberDeviceCapabilities()
    val artworkResPx = minOf(
        com.example.ui.theme.LocalArtworkResolutionPx.current,
        deviceCaps.recommendedHeroArtworkPx
    )
    val baseArtworkUrl = remember(track.videoId, track.thumbnailUrl, artworkResPx, com.example.data.model.ArtworkRegistry.version.intValue) {
        val canonical = com.example.data.model.ArtworkRegistry.peekUrl(track)
        if (canonical.contains("ytimg.com")) canonical
        else com.example.data.model.ArtworkRegistry.hdFromUrl(canonical, artworkResPx)
    }
    val effectiveArtworkUrl by produceState(initialValue = baseArtworkUrl, track.videoId, baseArtworkUrl, artworkResPx) {
        value = baseArtworkUrl
        androidx.compose.runtime.snapshotFlow { bufferingNow }.first { !it }
        val shouldTryCatalogue = when {
            com.example.data.model.ArtworkRegistry.isCatalogueCover(baseArtworkUrl) -> false
            // Only a video frame is replaced by a text-matched catalogue cover. A square album cover supplied by the
            // track's own source is kept, so the player always shows the same picture as the lists.
            baseArtworkUrl.contains("ytimg.com") -> true
            else -> false
        }
        if (!shouldTryCatalogue) return@produceState
        // Stagger background HD catalogue upgrade after initial song playback & cover decode finish.
        kotlinx.coroutines.delay(450)
        val master = runCatching { CanvasServices.hdResolver(appContext).resolve(track).getOrNull() }.getOrNull()
        if (master.isNullOrBlank() || !com.example.data.model.ArtworkRegistry.isCatalogueCover(master)) return@produceState
        val sized = com.example.data.model.ArtworkRegistry.capAppleSize(master, artworkResPx)
        // Decode using the same capped Size policy as PlayerBackdrop (up to 1080px / 720px on low-RAM) so the swap is a memory-cache hit.
        val loaded = runCatching {
            coil.Coil.imageLoader(appContext).execute(
                coil.request.ImageRequest.Builder(appContext)
                    .data(sized)
                    .size(artworkResPx.coerceAtMost(1080))
                    .allowRgb565(deviceCaps.isLowRam)
                    .build()
            )
        }.getOrNull() is coil.request.SuccessResult
        if (loaded) {
            value = sized
            // one cover per song everywhere: mini player, queue and notification upgrade to it too
            com.example.data.model.ArtworkRegistry.remember(track.videoId, sized)
        }
    }

    // Reuse the centralized album palette (zero duplicate bitmap decode / extraction).
    val fallbackPalette = if (sharedAlbumColors == null) {
        rememberArtPalette(effectiveArtworkUrl, track.videoId)
    } else {
        com.example.ui.components.DefaultArtPalette
    }
    val palette = if (sharedAlbumColors != null) {
        val t = sharedAlbumColors.targetPalette
        com.example.ui.components.ArtPalette(t.c1, t.c2, t.c3)
    } else {
        fallbackPalette
    }

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    // 0 = queue peeking at the bottom, 1 = queue pulled up over the player
    val expansionState = remember { mutableFloatStateOf(0f) }
    var expansion by expansionState
    var settleJob by remember { mutableStateOf<Job?>(null) }
    fun settle(target: Float, velocity: Float = 0f) {
        settleJob?.cancel()
        settleJob = scope.launch {
            animate(
                initialValue = expansion,
                targetValue = target,
                initialVelocity = velocity,
                // v70: critically damped and a little softer: carries the finger's velocity into a long, even glide
                // with no wobble or late snap at the end
                animationSpec = spring(dampingRatio = 1f, stiffness = 360f)
            ) { value, _ -> expansion = value.coerceIn(0f, 1f) }
        }
    }
    val isResumed = com.example.ui.components.rememberIsResumed()
    val miniHeaderVisible by remember { derivedStateOf { expansion > 0.02f } }
    val queueAtRest by remember { derivedStateOf { expansion <= 0.02f } }
    val queueExpanded by remember { derivedStateOf { expansion > 0.08f } }
    val queueCoversScreen by remember { derivedStateOf { expansion > 0.96f } }
    val backdropActive = isResumed && !theaterMode && !queueCoversScreen
    val hasLyricsOverlay = showSelectLines || showLyricsStyle || showTrackInfo || showTrackActions || showLyricsShareDialog || showAddToPlaylistDialog || showAudioSheet || showAudioPipeline || showDevicesSheet
    val canAutoSinkControls = shouldAutoSinkLyricsControls(
        isLyricsPane = activePane == PlayerPane.LYRICS,
        isPlaying = playbackState.isPlaying,
        hasError = playbackState.errorMessage != null,
        isDraggingSeek = controlsSeekDragging,
        hasOverlayOpen = hasLyricsOverlay,
        queueExpanded = queueExpanded
    )
    // Back from a call / another app: a touch the system cut off must not leave a scrub or the pin stuck, or the
    // controls would never sink again. Wake them so the idle countdown starts fresh.
    LaunchedEffect(isResumed) {
        if (isResumed) {
            controlsSeekDragging = false
            lyricsControlsPinned = false
            lyricsWakeStamp++
        }
    }
    // Apple Music effect: while playing on Lyrics with no open overlay/scrubbing, sink controls on
    // manual scroll immediately or gently after idle playback, and rise immediately on pause/tap.
    LaunchedEffect(lyricsScrollStamp, canAutoSinkControls) {
        if (lyricsScrollStamp != 0L && canAutoSinkControls && !lyricsControlsPinned) {
            lyricsControlsHidden = true
        }
    }
    // A scroll-down pin keeps the controls up only while the user keeps interacting: after 3 s idle they sink anyway.
    LaunchedEffect(canAutoSinkControls, lyricsWakeStamp, lyricsControlsPinned, lyricsScrollStamp) {
        if (!canAutoSinkControls) {
            lyricsControlsHidden = false
        } else {
            if (lyricsControlsPinned) lyricsControlsHidden = false
            delay(3000)
            lyricsControlsHidden = true
            lyricsControlsPinned = false
        }
    }

    // Lyrics page: pulling down while the list is already at its top (or dragging the song header) returns to the
    // Now Playing card. Only a deliberate pull counts (past ~110 dp, or a quick flick that started at the top).
    val lyricsDismissPx = with(density) { 110.dp.toPx() }
    var lyricsPullPx by remember { mutableFloatStateOf(0f) }
    val lyricsDismissConnection = remember(lyricsDismissPx) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0f && consumed.y == 0f) lyricsPullPx += available.y      // list already at its top
                else if (consumed.y != 0f || available.y < 0f) lyricsPullPx = 0f
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val pulled = lyricsPullPx
                lyricsPullPx = 0f
                if (pulled >= lyricsDismissPx || (pulled > 24f && available.y > 1800f)) activePane = PlayerPane.PLAYER
                return Velocity.Zero
            }
        }
    }

    BackHandler {
        when {
            paneSelecting -> {
                paneSelecting = false
                panePicked = emptySet()
            }
            theaterMode -> theaterDismissed = true
            expansion > 0.5f -> settle(0f)
            activePane != PlayerPane.PLAYER -> activePane = PlayerPane.PLAYER
            else -> onCollapse()
        }
    }

    // Edge-to-edge: the root draws under the status and navigation bars.
    // Consume unhandled background taps so touches on the artwork never leak through to screens underneath (e.g. Search bar).
    val dismissDragY = remember { androidx.compose.animation.core.Animatable(0f) }
    val canSwipeDismissPlayer = activePane == PlayerPane.PLAYER &&
        queueAtRest && !theaterMode && !hasLyricsOverlay && !controlsSeekDragging
    val dismissThresholdPx = with(density) { 120.dp.toPx() }
    val touchSlopPx = androidx.compose.ui.platform.LocalViewConfiguration.current.touchSlop
    var touches by remember { mutableStateOf(0) }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val h = size.height.coerceAtLeast(1f)
                val drag = dismissDragY.value.coerceAtLeast(0f)
                val progress = (drag / h).coerceIn(0f, 1f)
                translationY = drag
                alpha = 1f - progress * 0.25f
                val s = 1f - progress * 0.05f
                scaleX = s
                scaleY = s
            }
            .background(playerPaper)
            // counts touches without consuming them, to restart the full-screen canvas countdown
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); touches++ }
                }
            }
            .pointerInput(canSwipeDismissPlayer, dismissThresholdPx) {
                if (!canSwipeDismissPlayer) return@pointerInput
                val vt = androidx.compose.ui.input.pointer.util.VelocityTracker()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    vt.resetTracking()
                    vt.addPosition(down.uptimeMillis, down.position)
                    var draggingDown = false
                    var totalDx = 0f
                    var totalDy = 0f
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (draggingDown) {
                                val vy = vt.calculateVelocity().y
                                val h = size.height.toFloat().coerceAtLeast(600f)
                                val currentY = dismissDragY.value
                                scope.launch {
                                    if (currentY >= dismissThresholdPx || vy > 1100f) {
                                        dismissDragY.animateTo(
                                            targetValue = h,
                                            // carries the flick's speed on instead of restarting from rest (was a fixed 250 ms tween)
                                            animationSpec = spring(dampingRatio = 1f, stiffness = 500f),
                                            initialVelocity = vy.coerceAtLeast(0f)
                                        )
                                        onCollapse()
                                    } else {
                                        dismissDragY.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(dampingRatio = 1f, stiffness = 380f)
                                        )
                                    }
                                }
                            }
                            break
                        }
                        if (change.isConsumed) {
                            if (draggingDown) {
                                scope.launch {
                                    dismissDragY.animateTo(0f, spring(dampingRatio = 1f, stiffness = 380f))
                                }
                            }
                            break
                        }
                        val delta = change.position - change.previousPosition
                        totalDx += delta.x
                        totalDy += delta.y
                        vt.addPosition(change.uptimeMillis, change.position)
                        if (!draggingDown) {
                            if (totalDy > touchSlopPx && totalDy > kotlin.math.abs(totalDx) * 1.15f) {
                                draggingDown = true
                            } else if (kotlin.math.abs(totalDx) > touchSlopPx || totalDy < -touchSlopPx) {
                                // Horizontal skip or upward queue pull: hand back cleanly to child handlers.
                                break
                            }
                        }
                        if (draggingDown) {
                            change.consume()
                            scope.launch {
                                dismissDragY.snapTo((dismissDragY.value + delta.y).coerceAtLeast(0f))
                            }
                        }
                    }
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .testTag("now_playing_sheet")
    ) {
        val heightPx = constraints.maxHeight.toFloat()
        val statusPx = WindowInsets.statusBars.getTop(density).toFloat()
        val navPx = WindowInsets.navigationBars.getBottom(density).toFloat()
        // Old collapsed "Up Next" bar removed: the new 4-tab pill bar anchors at the bottom, and the Queue sheet
        // opens on demand when tapping Queue.
        val peekPx = 0f
        val miniHeaderDp = 76.dp
        val expandedTopPx = 0f // the queue is its own full page
        val collapsedTopPx = heightPx
        val travel = (collapsedTopPx - expandedTopPx).coerceAtLeast(1f)
        val bottomInsetDp = with(density) { navPx.toDp() }

        // The frosted queue panel samples whatever is registered as a haze source (the cover backdrop)
        val hazeState = remember { HazeState() }

        val solidUi = com.example.ui.theme.LocalSolidMaterial.current
        if (classicAmoled) {
            Box(Modifier.fillMaxSize().background(playerPaper).hazeSource(hazeState))
        } else {
            PlayerBackdrop(
                url = effectiveArtworkUrl,
                fallbackUrl = com.example.data.model.ArtworkRegistry.hdUrl(track, artworkResPx),
                isPlaying = playbackState.isPlaying && activePane != PlayerPane.LYRICS && !solidUi && backdropActive,
                // the static cover steps aside only once the video is really rendering
                showHero = fullArt && activePane == PlayerPane.PLAYER && !canvasReady,
                animated = false,
                gradientBlur = userSettings.gradientBlurCanvas && !solidUi && !isSpotifyCanvas,
                trackId = track.videoId,
                useActiveAlbumColors = true,
                modifier = Modifier.fillMaxSize().hazeSource(hazeState)
            )
        }
        // The blurred mesh is an opaque full-screen layer: drawn while the video is still loading it hid the real
        // cover and the whole artwork area looked like one blurred smear. It now fades in only once the video is
        // really rendering (the static cover stays visible until then) and fades back out if the video drops.
        var immersive by remember { mutableStateOf(false) }
        val canvasPlaying = effectiveCanvas != null && canvasReady && !canvasFailed
        // Full screen is strictly for tracks that have an active Canvas or motion artwork video.
        val canImmerse = !theaterMode &&
            activePane == PlayerPane.PLAYER && expansion < 0.1f && canvasPlaying
        val canImmerseNow by androidx.compose.runtime.rememberUpdatedState(canImmerse)
        androidx.compose.runtime.LaunchedEffect(canImmerse) { if (!canImmerse) immersive = false }
        // Full screen keeps the same video running underneath: the controls just fade out and the song name stays.
        val chromeAlpha by animateFloatAsState(if (immersive && canImmerse) 0f else 1f, tween(350), label = "chrome_alpha")
        androidx.compose.animation.AnimatedVisibility(
            visible = immersive && canImmerse,
            enter = fadeIn(tween(350)),
            exit = fadeOut(tween(350)),
            modifier = Modifier.fillMaxSize().zIndex(50f)
        ) {
            BackHandler { immersive = false }
            Box(
                Modifier.fillMaxSize()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { immersive = false }
            ) {
                Column(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(24.dp)) {
                    InlineKaraokeLyricBar(
                        lyricsState = playbackState.lyricsState,
                        positionMs = playbackState.positionMs,
                        isPlaying = playbackState.isPlaying && !playbackState.isBuffering,
                        timeOffsetMs = userSettings.lyricsOffsetMs.toLong(),
                        playbackRate = 1f,
                        romanize = userSettings.romanizationEnabled,
                        livePlayback = livePlayback,
                        onOpenLyrics = { immersive = false; activePane = PlayerPane.LYRICS },
                        ink = Color.White // over video, whatever the theme
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(track.title, color = Color.White, style = MaterialTheme.typography.headlineSmall, maxLines = 2)
                    Text(track.artist, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                }
            }
        }
        // Lyrics: the fluid backdrop covers the WHOLE screen so lyrics, controls and bars share one background,
        // fading smoothly in and out as the user switches between Player and Lyrics.
        AnimatedVisibility(
            visible = activePane == PlayerPane.LYRICS,
            enter = fadeIn(com.example.ui.components.MxMotion.screen()),
            exit = fadeOut(com.example.ui.components.MxMotion.screen()),
            modifier = Modifier.fillMaxSize()
        ) {
            androidx.compose.animation.Crossfade(
                targetState = when {
                    lyricsBackdrop == LyricsBackdropStyle.AMOLED -> LyricsBackdropStyle.AMOLED
                    solidUi -> LyricsBackdropStyle.COLOUR
                    else -> lyricsBackdrop
                },
                animationSpec = com.example.ui.components.MxMotion.artwork(),
                modifier = Modifier.fillMaxSize().hazeSource(hazeState),
                label = "lyrics_backdrop"
            ) { style ->
                when (style) {
                    LyricsBackdropStyle.AMOLED -> Box(
                        Modifier.fillMaxSize().background(Color.Black)
                    )
                    LyricsBackdropStyle.COLOUR -> Box(
                        Modifier.fillMaxSize().drawBehind {
                            val c1 = sharedAlbumColors?.animatedC1?.value ?: palette.c1
                            val c3 = sharedAlbumColors?.animatedC3?.value ?: palette.c3
                            drawRect(
                                Brush.verticalGradient(
                                    listOf(lerp(Color.Black, c1, 0.62f), lerp(Color.Black, c3, 0.30f))
                                )
                            )
                        }
                    )
                    LyricsBackdropStyle.FLUID -> {
                        // Glass UI: the real Apple-style fluid mesh (AGSL shader). It holds still while the song is
                        // paused or the app is not in the foreground, and the "animated artwork" setting turns the motion off.
                        val meshArt = com.example.ui.applemusic.rememberArtworkBitmap(effectiveArtworkUrl, 160)
                        val motionAllowed = com.example.ui.components.rememberMotionAllowed()
                        if (meshArt != null) {
                            com.example.ui.applemusic.FluidMeshBackground(
                                artwork = meshArt,
                                modifier = Modifier.fillMaxSize(),
                                spec = com.example.ui.applemusic.FluidMeshSpec(scrimAlpha = 0.34f),
                                animate = playbackState.isPlaying && backdropActive &&
                                    userSettings.animatedFluidLyricsArtwork &&
                                    motionAllowed
                            )
                        } else {
                            FluidLyricsBackground(
                                accentColor = dynamicAccent,
                                paletteColors = listOf(palette.c1, palette.c2, palette.c3),
                                artworkUrl = effectiveArtworkUrl,
                                showRotatingArtwork = false,
                                isPlaying = false,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    else -> FluidLyricsBackground(
                        accentColor = dynamicAccent,
                        paletteColors = listOf(palette.c1, palette.c2, palette.c3),
                        artworkUrl = effectiveArtworkUrl,
                        showRotatingArtwork = style == LyricsBackdropStyle.FLUID && userSettings.animatedFluidLyricsArtwork,
                        isPlaying = playbackState.isPlaying && backdropActive,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            // Readability scrims live here, full-bleed: inside the 20 dp-inset lyrics pane they ended in hard edges
            // (a dark rectangle). Flat tint so white text stays crisp over bright waves, plus a scrim behind the controls.
            val scrimAlpha by animateFloatAsState(if (lyricsControlsHidden) 0f else 1f, tween(300), label = "lyrics_scrim")
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (lightPlayer) 0f else 0.25f)))
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(300.dp)
                        .graphicsLayer { alpha = scrimAlpha }
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = if (lightPlayer) 0f else 0.5f))))
                )
            }
        }

        // Light player: a soft white wash over whichever backdrop is showing keeps the cover's colour but lets
        // dark text read. Thinner behind the lyrics, so the chosen background option stays visible.
        val washAlpha by animateFloatAsState(
            when {
                activePane != PlayerPane.LYRICS -> 0.82f
                solidUi || lyricsBackdrop == LyricsBackdropStyle.COLOUR -> 0.58f
                else -> 0.66f
            },
            tween(300), label = "light_wash"
        )
        // With the full-screen cover on the player page, only the title and controls are washed: a flat wash over
        // everything turned the artwork white. A thin fade at the top keeps the dark top-bar icons readable.
        val coverIsHero = fullArt && activePane == PlayerPane.PLAYER
        if (lightPlayer) Box(
            Modifier.fillMaxSize().then(
                if (coverIsHero) Modifier.background(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.62f),
                        0.14f to Color.Transparent,
                        0.46f to Color.Transparent,
                        0.64f to Color.White.copy(alpha = washAlpha),
                        1f to Color.White.copy(alpha = washAlpha)
                    )
                ) else Modifier.background(Color.White.copy(alpha = washAlpha))
            )
        )

        if (!classicAmoled && !theaterMode && effectiveCanvas != null && !canvasFailed && activePane == PlayerPane.PLAYER) {
            // The video fills the whole player, sharp: no blur layers and no cut-off fade.
            Box(Modifier.fillMaxSize()) {
                // key(): every retry builds a brand-new player (the old one is released)
                androidx.compose.runtime.key(canvasAttempt) {
                    CanvasArtworkPlayer(
                        artwork = effectiveCanvas,
                        isMusicPlaying = playbackState.isPlaying,
                        active = backdropActive && activePane == PlayerPane.PLAYER,
                        onReadyChange = { canvasReady = it },
                        // silent: the static cover simply stays. Two quiet retries first, then give up for this song.
                        onError = { if (canvasAttempt < 2) canvasRetryWaiting = true else canvasFailed = true },
                        blendColor = palette.c3,
                        gradientBlur = false,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                // LastWave-style smooth colour-tinted melt under the title and controls (crisp video above ~52%).
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .graphicsLayer { alpha = (1f - expansion * 1.6f).coerceIn(0f, 1f) * chromeAlpha }
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar: plain transparent icons. On the lyrics page it becomes the song header (cover, title, like, share).
            androidx.compose.animation.Crossfade(
                targetState = activePane == PlayerPane.LYRICS,
                animationSpec = com.example.ui.components.MxMotion.screen(),
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(activePane) {
                        if (activePane != PlayerPane.LYRICS) return@pointerInput
                        var total = 0f
                        detectDragGestures(
                            onDragStart = { total = 0f },
                            onDrag = { change, dragAmount ->
                                if (kotlin.math.abs(dragAmount.y) > kotlin.math.abs(dragAmount.x)) {
                                    change.consume()
                                    total += dragAmount.y
                                }
                            },
                            onDragEnd = {
                                if (total >= lyricsDismissPx * 0.6f) activePane = PlayerPane.PLAYER
                                total = 0f
                            },
                            onDragCancel = { total = 0f }
                        )
                    },
                label = "player_top_bar"
            ) { lyricsHeader ->
            if (lyricsHeader) {
                LyricsPageHeader(
                    track = track,
                    artworkUrl = effectiveArtworkUrl,
                    isLiked = isLiked,
                    accentColor = dynamicAccent,
                    onToggleLike = onUserToggleLike,
                    onShare = {
                        if (playbackState.lyricsState is LyricsState.Loaded) showSelectLines = true
                        else showTrackActions = true
                    },
                    onMore = { showTrackActions = true },
                    onArtworkClick = { activePane = PlayerPane.PLAYER }
                )
            } else
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                IconButton(
                    onClick = onCollapse,
                    modifier = Modifier.align(Alignment.CenterStart).testTag("player_collapse_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.cd_collapse_player),
                        modifier = Modifier.size(32.dp),
                        tint = playerInk
                    )
                }

                // Center header: "PLAYING FROM ALBUM" or "NOW PLAYING" in bold header typography over contextual source.
                val topTag = if (isPlayingFromAlbum) "PLAYING FROM ALBUM" else "NOW PLAYING"
                val sourceTitle = if (isPlayingFromAlbum) {
                    playingSourceLabel?.takeIf { it.isNotBlank() } ?: track.album.ifBlank { track.title }
                } else {
                    playingSourceLabel?.takeIf { it.isNotBlank() } ?: track.title
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 52.dp)
                ) {
                    Text(
                        text = topTag,
                        color = playerInk.copy(alpha = 0.96f),
                        fontFamily = com.example.ui.theme.MontserratFamily,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.6.sp,
                        maxLines = 1,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    Text(
                        text = sourceTitle,
                        color = playerInk.copy(alpha = 0.80f),
                        fontFamily = com.example.ui.theme.MontserratFamily,
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = androidx.compose.ui.Modifier.mxMarquee()
                    )
                }

                Row(
                    modifier = Modifier.align(Alignment.CenterEnd),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Three dots: a little bigger, springs on press and turns a quarter on tap
                    val dotsSource = remember { MutableInteractionSource() }
                    val dotsPressed by dotsSource.collectIsPressedAsState()
                    var dotsTurns by remember { mutableIntStateOf(0) }
                    val dotsScale by animateFloatAsState(
                        if (dotsPressed) 0.82f else 1f,
                        spring(dampingRatio = 0.86f, stiffness = 500f), label = "dots_scale"
                    )
                    val dotsRotation by animateFloatAsState(
                        dotsTurns * 90f, spring(dampingRatio = 0.86f, stiffness = 260f), label = "dots_rotation"
                    )
                    IconButton(
                        onClick = { dotsTurns++; showTrackActions = true },
                        interactionSource = dotsSource,
                        modifier = Modifier.size(52.dp)
                    ) {
                        Icon(
                            Icons.Filled.MoreVert, "More", tint = playerInk,
                            modifier = Modifier.size(34.dp).graphicsLayer {
                                scaleX = dotsScale; scaleY = dotsScale; rotationZ = dotsRotation
                            }
                        )
                    }
                }
            }
            }   // end Crossfade (lyrics header / regular top bar)

            // Centre: the cover card (only when full-screen artwork is off) or the lyrics.
            // Swipe sideways = Next/Prev, Slide up = Open Lyrics, Slide down = Close Now Playing (root dismiss), Double-tap = Add to Liked.
            val swipeThresholdPx = with(density) { 96.dp.toPx() }
            val lyricsSlideThresholdPx = with(density) { 72.dp.toPx() }
            val swipeHaptics = androidx.compose.ui.platform.LocalHapticFeedback.current
            val swipeTactile = com.example.ui.theme.LocalTactileHaptics.current
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(activePane, track.videoId, touchSlopPx) {
                        if (activePane == PlayerPane.LYRICS) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var mode = 0 // 0 = undecided, 1 = horizontal skip, 2 = slide up to lyrics
                            var totalX = 0f
                            var totalY = 0f
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (mode == 1 && kotlin.math.abs(totalX) >= swipeThresholdPx) {
                                        if (swipeTactile) swipeHaptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.ContextClick)
                                        if (totalX <= -swipeThresholdPx) onSkipNext() else onSkipPrevious()
                                    } else if (mode == 2 && totalY <= -lyricsSlideThresholdPx) {
                                        if (swipeTactile) swipeHaptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.ContextClick)
                                        activePane = PlayerPane.LYRICS
                                    }
                                    break
                                }
                                if (change.isConsumed) break
                                val delta = change.position - change.previousPosition
                                totalX += delta.x
                                totalY += delta.y
                                if (mode == 0) {
                                    val ax = kotlin.math.abs(totalX)
                                    val ay = kotlin.math.abs(totalY)
                                    when {
                                        ax > touchSlopPx && ax > ay * 1.1f -> mode = 1
                                        totalY < -touchSlopPx && ay > ax * 1.15f -> mode = 2
                                        // Downward slide: hand back unconsumed so root sheet collapse runs seamlessly.
                                        totalY > touchSlopPx && ay > ax * 1.15f -> break
                                    }
                                }
                                if (mode != 0) change.consume()
                            }
                        }
                    }
                    .pointerInput(activePane, isSpotifyCanvas, isLiked, track.videoId) {
                        if (activePane == PlayerPane.PLAYER) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (swipeTactile) swipeHaptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.ContextClick)
                                    if (!isLiked) {
                                        likeBurstStamp++
                                    } else {
                                        brokenHeartBurstStamp++
                                    }
                                    onToggleLike(track)
                                },
                                onTap = { if (canImmerseNow) immersive = true }
                            )
                        }
                    }
            ) {
                AnimatedContent(
                    targetState = activePane,
                    transitionSpec = {
                        // Apple's "ease-out-expo" style curve: fast start, long soft landing. Same curve for every
                        // part of the swap so the cover/lyrics change feels like one motion.
                        val ease = androidx.compose.animation.core.CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
                        val slideOffsetY: (Int) -> Int = { fullHeight ->
                            when {
                                targetState == PlayerPane.LYRICS -> fullHeight / 14
                                initialState == PlayerPane.LYRICS -> -fullHeight / 16
                                else -> 0
                            }
                        }
                        val exitOffsetY: (Int) -> Int = { fullHeight ->
                            when {
                                targetState == PlayerPane.LYRICS -> -fullHeight / 18
                                initialState == PlayerPane.LYRICS -> fullHeight / 14
                                else -> 0
                            }
                        }
                        // The page that arrives fades up a beat after the old one starts leaving (fade-through), so the two
                        // never show at half opacity on top of each other. Scale stays tiny: scaling the lyrics pane
                        // re-rasterises every blurred line each frame.
                        val enter = fadeIn(tween(340, delayMillis = 90, easing = ease)) +
                            slideInVertically(tween(520, easing = ease), initialOffsetY = slideOffsetY) +
                            scaleIn(tween(520, easing = ease), initialScale = 0.985f)
                        val exit = fadeOut(tween(160, easing = ease)) +
                            slideOutVertically(tween(320, easing = ease), targetOffsetY = exitOffsetY) +
                            scaleOut(tween(320, easing = ease), targetScale = 0.985f)
                        (enter togetherWith exit).using(SizeTransform(clip = false))
                    },
                    label = "now_playing_pane_transition",
                    modifier = Modifier.fillMaxSize()
                ) { pane ->
                    when (pane) {
                        PlayerPane.PLAYER -> {
                            val showCard = !fullArt &&
                                (classicAmoled || !(effectiveCanvas != null && !canvasFailed && canvasReady))
                            if (showCard) {
                                BoxWithConstraints(
                                    modifier = Modifier.fillMaxSize().padding(bottom = 12.dp),
                                    // centred between the top bar and the title
                                    contentAlignment = Alignment.Center
                                ) {
                                    // 24 dp from the screen edge (the page column already pads 20 dp)
                                    val side = min(maxWidth - 8.dp, maxHeight * 0.96f)
                                    val playing = playbackState.isPlaying || playbackState.isBuffering
                                    val cardScale by animateFloatAsState(
                                        if (playing) 1f else 0.8f,
                                        spring(dampingRatio = 0.9f, stiffness = 300f),
                                        label = "classic_art_scale"
                                    )
                                    val cardShape = RoundedCornerShape(3.dp)
                                    Surface(
                                        shape = cardShape,
                                        shadowElevation = if (playing) 20.dp else 6.dp,
                                        color = Color.Transparent,
                                        border = BorderStroke(0.5.dp, playerInk.copy(alpha = 0.12f)),
                                        modifier = Modifier
                                            .size(side)
                                            .graphicsLayer { scaleX = cardScale; scaleY = cardScale }
                                    ) {
                                        ArtworkImage(
                                            url = effectiveArtworkUrl,
                                            contentDescription = stringResource(R.string.cd_album_art),
                                            shape = cardShape,
                                            decodeSizePx = artworkResPx,
                                            retainPreviousOnLoad = true,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            } else {
                                Spacer(Modifier.fillMaxSize())
                            }
                        }
                        PlayerPane.VIDEO -> {
                            MusicVideoPane(
                                videoState = videoState,
                                playbackState = playbackState,
                                livePlayback = livePlayback,
                                dynamicAccent = dynamicAccent,
                                videoSyncOffsetMs = videoSyncOffsetMs,
                                videoQualityState = videoQualityState,
                                videoReadyState = videoReadyState,
                                videoFailedState = videoFailedState,
                                videoFullscreenState = videoFullscreenState,
                                videoAspectState = videoAspectState,
                                onShowArtwork = { activePane = PlayerPane.PLAYER }
                            )
                        }
                        PlayerPane.LYRICS -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .nestedScroll(lyricsDismissConnection)
                                    .pointerInput(Unit) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                            lyricsWakeStamp++ // any touch restarts the 3 s inactivity timer
                                            val up = waitForUpOrCancellation(pass = PointerEventPass.Initial)
                                            if (up != null) {
                                                val dx = up.position.x - down.position.x
                                                val dy = up.position.y - down.position.y
                                                if (dx * dx + dy * dy <= viewConfiguration.touchSlop * viewConfiguration.touchSlop) {
                                                    wakeLyricsControls()
                                                }
                                            }
                                        }
                                    }
                            ) {
                                val lyricsFlowColor = com.example.ui.theme.resolveLyricsFlowColor(
                                    mode = userSettings.lyricsFlowColorMode,
                                    songColor = palette.c1,
                                    appThemeColor = com.example.ui.theme.LocalAppThemePrimary.current
                                )
                                LyricsPane(
                                    lyricsState = playbackState.lyricsState,
                                    positionMs = playbackState.positionMs,
                                    durationMs = playbackState.durationMs,
                                    isPlaying = playbackState.isPlaying && !playbackState.isBuffering,
                                    fontScale = userSettings.lyricsFontScale,
                                    timeOffsetMs = userSettings.lyricsOffsetMs.toLong(),
                                    playbackRate = userSettings.playbackSpeed,
                                    useBoldFonts = userSettings.useBoldFonts,
                                    accentColor = dynamicAccent,
                                    // a white or pale highlight disappears on the light page
                                    flowColor = when {
                                        !lightPlayer || lyricsFlowColor.luminance() < 0.18f -> lyricsFlowColor
                                        lyricsFlowColor == Color.White -> playerInk
                                        else -> lerp(lyricsFlowColor, playerInk, 0.55f)
                                    },
                                    track = track,
                                    showRotatingArtwork = userSettings.animatedFluidLyricsArtwork,
                                    animationStyle = if (userSettings.lyricsAnimationStyle.startsWith("Static", ignoreCase = true)) 2 else 0,
                                    romanize = userSettings.romanizationEnabled,
                                    translationsEnabled = userSettings.lyricsTranslationEnabled,
                                    livePlayback = livePlayback,
                                    active = backdropActive && activePane == PlayerPane.LYRICS,
                                    selectionMode = paneSelecting,
                                    selectedIndices = panePicked,
                                    maxSelectable = maxShareLines,
                                    onLongPressLine = { index, synced ->
                                        // pick the pressed line and let the player controls tuck away
                                        panePickedSynced = synced
                                        panePicked = setOf(index)
                                        paneSelecting = true
                                    },
                                    onToggleLine = { index ->
                                        panePicked = when {
                                            index in panePicked -> panePicked - index
                                            panePicked.size >= maxShareLines -> panePicked
                                            else -> panePicked + index
                                        }
                                    },
                                    onCancelSelection = {
                                        paneSelecting = false
                                        panePicked = emptySet()
                                    },
                                    onConfirmSelection = {
                                        val loaded = playbackState.lyricsState as? LyricsState.Loaded
                                        val synced = loaded?.synced
                                        val paneSynced = if (panePickedSynced && synced != null) {
                                            com.example.lyrics.ui.paneLyrics(
                                                lyrics = synced,
                                                romanize = userSettings.romanizationEnabled,
                                                animationStyle = if (userSettings.lyricsAnimationStyle.startsWith("Static", ignoreCase = true)) 2 else 0
                                            ).lines
                                        } else null
                                        shareFromPaneSynced = paneSynced
                                        shareFromPaneLines = paneSynced?.map { it.text }
                                        lyricSelection = panePicked
                                        paneSelecting = false
                                        shareCardSongOnly = false
                                        showLyricsShareDialog = true
                                    },
                                    onUserScrollDelta = { dy ->
                                        // finger down (earlier lines): pop the controls up; finger up (later lines): let them sink
                                        if (dy > 2f) {
                                            if (!lyricsControlsPinned) lyricsControlsPinned = true
                                            if (lyricsControlsHidden) lyricsControlsHidden = false
                                        } else if (dy < -2f && lyricsControlsPinned) {
                                            lyricsControlsPinned = false
                                        }
                                    },
                                    onUserScroll = {
                                        // throttled: the lyrics report every scroll event, the sheet should not recompose for each
                                        val now = System.currentTimeMillis()
                                        if (now - lyricsScrollStamp > 300L) lyricsScrollStamp = now
                                    },
                                    onSeek = { lyricMs ->
                                        // lyric time = player position + offset, so undo the offset when seeking
                                        wakeLyricsControls()
                                        onSeekTo((lyricMs - userSettings.lyricsOffsetMs).coerceAtLeast(0L))
                                    }
                                )
                                // palette button: backdrop + text size
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = !lyricsControlsHidden && !paneSelecting,
                                    enter = fadeIn(tween(320, delayMillis = 40, easing = FastOutSlowInEasing)) +
                                        slideInVertically(tween(340, easing = FastOutSlowInEasing)) { it / 2 } +
                                        scaleIn(tween(320, easing = FastOutSlowInEasing), initialScale = 0.85f),
                                    exit = fadeOut(tween(200, easing = FastOutSlowInEasing)) +
                                        slideOutVertically(tween(280, easing = FastOutSlowInEasing)) { it / 2 } +
                                        scaleOut(tween(220, easing = FastOutSlowInEasing), targetScale = 0.85f),
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 10.dp)
                                ) {
                                    LyricsStyleButton(
                                        accentColor = dynamicAccent,
                                        onClick = {
                                            wakeLyricsControls()
                                            showLyricsStyle = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            PlayerControlsBlock(
                // the player only overlaps songs outside the bit-perfect modes and repeat-one
                crossfadeMs = if (userSettings.soundOriginalQuality || userSettings.soundPureDirect || userSettings.bitPerfectDac ||
                    userSettings.usbDirectOutput || playbackState.repeatMode == RepeatModeState.ONE ||
        (playbackState.repeatMode == RepeatModeState.OFF && playbackState.currentIndex >= playbackState.queue.lastIndex)
                ) 0L else userSettings.crossfadeSeconds * 1000L,
                track = track,
                playbackState = playbackState,
                isLiked = isLiked,
                accentColor = dynamicAccent,
                onTogglePlayPause = onTogglePlayPause,
                onSeekTo = onSeekTo,
                onSkipNext = onSkipNext,
                onSkipPrevious = onSkipPrevious,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeat = onCycleRepeat,
                onToggleLike = onUserToggleLike,
                onOpenAddToPlaylist = { showAddToPlaylistDialog = true },
                onRetryStream = onRetryStream,
                lyricsActive = activePane == PlayerPane.LYRICS,
                showInlineLyrics = activePane == PlayerPane.PLAYER,
                classicMeta = !fullArt,
                timeOffsetMs = userSettings.lyricsOffsetMs.toLong(),
                playbackRate = userSettings.playbackSpeed,
                romanizeLyrics = userSettings.romanizationEnabled,
                onToggleLyrics = {
                    activePane = if (activePane == PlayerPane.LYRICS) PlayerPane.PLAYER else PlayerPane.LYRICS
                },
                onMoreLikeThis = onMoreLikeThis,
                onArtistRadio = { onArtistRadio(track) },
                onOpenTrackActions = { showTrackActions = true },
                lyricsLayout = activePane == PlayerPane.LYRICS,
                controlsHidden = lyricsControlsHidden || paneSelecting || (isSpotifyCanvas && activePane == PlayerPane.PLAYER && canvasControlsHidden),
                onOpenQueue = { settle(1f) },
                onShowInfo = { showTrackInfo = true },
                onOpenAudioPipeline = { showAudioPipeline = true },
                onControlsInteraction = wakeLyricsControls,
                onSeekDraggingChange = { dragging ->
                    controlsSeekDragging = dragging
                    if (dragging) wakeLyricsControls()
                },
                livePlayback = livePlayback,
                isVisiblyActive = backdropActive
            )
            // Bottom 4-tab pill bar (Queue, Lyrics, Audio, Devices): Haze Liquid Glass in Glass UI, M3 pill in M3 Expressive UI.
            val pillVisible = !(activePane == PlayerPane.LYRICS && (lyricsControlsHidden || paneSelecting)) &&
                !(isSpotifyCanvas && activePane == PlayerPane.PLAYER && canvasControlsHidden)
            AnimatedVisibility(
                visible = pillVisible,
                enter = fadeIn(tween(260, easing = FastOutSlowInEasing)) +
                    slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 2 } +
                    expandVertically(tween(300, easing = FastOutSlowInEasing), expandFrom = Alignment.Top),
                exit = fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                    slideOutVertically(tween(260, easing = FastOutSlowInEasing)) { it / 2 } +
                    shrinkVertically(tween(260, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top)
            ) {
                PlayerBottomPillBar(
                    hazeState = hazeState,
                    queueOpen = queueExpanded,
                    lyricsOpen = activePane == PlayerPane.LYRICS && !queueExpanded,
                    audioOpen = showAudioSheet,
                    devicesOpen = showDevicesSheet,
                    onSelectQueue = {
                        wakeLyricsControls()
                        settle(if (expansion < 0.5f) 1f else 0f)
                    },
                    onSelectLyrics = {
                        wakeLyricsControls()
                        activePane = if (activePane == PlayerPane.LYRICS) PlayerPane.PLAYER else PlayerPane.LYRICS
                    },
                    onSelectAudio = {
                        wakeLyricsControls()
                        showAudioSheet = true
                    },
                    onSelectDevices = {
                        wakeLyricsControls()
                        showDevicesSheet = true
                    },
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                )
            }
            // SimpMusic Unfocused Canvas Idle Overlay: shows compact title/artist over bottom scrim; tap restores controls
            AnimatedVisibility(
                visible = isSpotifyCanvas && activePane == PlayerPane.PLAYER && canvasControlsHidden && canvasReady,
                enter = fadeIn(tween(260)),
                exit = fadeOut(tween(200))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.56f))
                        .clickable { canvasControlsHidden = false }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            com.example.ui.components.MarqueeText(
                                text = track.title,
                                color = playerInk,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f, fill = false).openAlbumOnTap(track)
                            )
                            if (track.isExplicit) {
                                com.example.ui.components.ExplicitBadge(
                                    size = 12.5.dp,
                                    fontSize = 7.8.sp,
                                    containerColor = playerInk.copy(alpha = 0.10f),
                                    contentColor = playerInk.copy(alpha = 0.80f)
                                )
                            }
                        }
                        com.example.ui.components.MarqueeText(
                            text = displayArtists(track.artist),
                            color = playerInk.copy(alpha = 0.72f),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth().openArtistOnTap(track)
                        )
                    }
                    Text(
                        text = "Tap to show controls",
                        color = Color(0xFF40D96A),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Full-screen heart / broken-heart overlay when double-tapping to like or unlike the current track
        com.example.ui.components.HeroLikeHeartsOverlay(
            burstTrigger = likeBurstStamp,
            accentColor = dynamicAccent,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - expansion * 1.6f).coerceIn(0f, 1f) }
        )
        com.example.ui.components.HeroBrokenHeartOverlay(
            burstTrigger = brokenHeartBurstStamp,
            accentColor = dynamicAccent,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - expansion * 1.6f).coerceIn(0f, 1f) }
        )

        // ---------------------------------------------------------------- queue panel (NowPlayingQueue.kt)
        QueuePanel(
            playbackState = playbackState,
            track = track,
            expansionState = expansionState,
            travel = travel,
            heightPx = heightPx,
            expandedTopPx = expandedTopPx,
            peekPx = peekPx,
            bottomInsetDp = bottomInsetDp,
            density = density,
            dynamicAccent = dynamicAccent,
            playingSourceLabel = playingSourceLabel,
            savedPlaylists = savedPlaylists,
            onSettle = { target, velocity -> settle(target, velocity) },
            onCancelSettle = { settleJob?.cancel() },
            onToggleShuffle = onToggleShuffle,
            onCycleRepeat = onCycleRepeat,
            onSelectQueueIndex = onSelectQueueIndex,
            onRemoveQueueIndex = onRemoveQueueIndex,
            onMoreLikeThis = onMoreLikeThis,
            onArtistRadio = onArtistRadio,
            onMoveQueueItem = onMoveQueueItem,
            onClearQueue = onClearQueue,
            onSaveQueueAsPlaylist = onSaveQueueAsPlaylist,
            onAddToPlaylist = onAddToPlaylist,
            onCreatePlaylistWithTrack = onCreatePlaylistWithTrack
        )

        // ---------------------------------------------------------------- dialogs
        // Share music -> lyrics: 1) pick the lines, 2) restyle the card and share it (with the song link if wanted)
        val shareLines = when (val s = playbackState.lyricsState) {
            is LyricsState.Loaded -> s.synced?.lines?.map { it.text } ?: s.text.lines()
            else -> emptyList()
        }
        if (showSelectLines && shareLines.isNotEmpty()) {
            val selectPosMs = livePlayback?.value?.positionMs ?: playbackState.positionMs
            val sungLine = (playbackState.lyricsState as? LyricsState.Loaded)?.synced?.lines
                ?.indexOfLast { it.t * 1000f <= (selectPosMs + userSettings.lyricsOffsetMs) }
                ?.coerceAtLeast(0) ?: 0
            LyricsLineSelectSheet(
                lines = shareLines,
                initialLineIndex = sungLine,
                accentColor = dynamicAccent,
                maxLines = maxShareLines,
                onDismiss = { showSelectLines = false },
                onContinue = { picked ->
                    lyricSelection = picked.toSet()
                    shareFromPaneLines = null
                    shareFromPaneSynced = null
                    showSelectLines = false
                    shareCardSongOnly = false
                    showLyricsShareDialog = true
                }
            )
        }
        if (showLyricsShareDialog && (shareCardSongOnly || shareLines.isNotEmpty())) {
            LyricsShareDialog(
                trackTitle = track.title,
                trackArtist = track.artist,
                trackThumbnailUrl = effectiveArtworkUrl,
                videoId = track.videoId,
                lines = shareFromPaneLines ?: shareLines,
                preselected = lyricSelection.sorted(),
                accentColor = dynamicAccent,
                startInSongMode = shareCardSongOnly,
                positionMs = playbackState.positionMs,
                durationMs = playbackState.durationMs,
                synced = if (shareFromPaneLines != null) shareFromPaneSynced
                else (playbackState.lyricsState as? LyricsState.Loaded)?.synced?.lines,
                lyricsOffsetMs = userSettings.lyricsOffsetMs.toLong(),
                isLiked = isLiked,
                isExplicit = track.isExplicit,
                onDismiss = {
                    showLyricsShareDialog = false
                    shareCardSongOnly = false
                    lyricSelection = emptySet()
                    shareFromPaneLines = null
                    shareFromPaneSynced = null
                    panePicked = emptySet()
                }
            )
        }
        if (showLyricsStyle) {
            LyricsQuickSettingsSheet(
                settings = userSettings,
                backdrop = lyricsBackdrop,
                onBackdrop = { chosen ->
                    onUpdateSettings { it.copy(lyricsBackdropStyle = chosen.label) }
                },
                onUpdate = onUpdateSettings,
                accentColor = dynamicAccent,
                onOpenAll = {
                    showLyricsStyle = false
                    onOpenLyricsSettings()
                },
                onDismiss = { showLyricsStyle = false }
            )
        }
        if (showTrackInfo) {
            TrackInfoDialog(track = track, formatLine = playbackState.activeFormatBadge, onDismiss = { showTrackInfo = false })
        }
        if (showAddToPlaylistDialog) {
            QuickAddToPlaylistDialog(
                track = track,
                savedPlaylists = savedPlaylists,
                onAddToPlaylist = onAddToPlaylist,
                onCreatePlaylistWithTrack = onCreatePlaylistWithTrack,
                onDismiss = { showAddToPlaylistDialog = false }
            )
        }
        if (showAudioSheet) {
            QuickAudioSheet(
                track = track,
                playbackState = playbackState,
                userSettings = userSettings,
                accentColor = dynamicAccent,
                onUpdateSettings = onUpdateSettings,
                onOpenSoundEq = {
                    showAudioSheet = false
                    onOpenSoundEq()
                },
                onShowSongInfo = {
                    showAudioSheet = false
                    showTrackInfo = true
                },
                onDismiss = { showAudioSheet = false }
            )
        }
        if (showAudioPipeline) {
            AudioPipelineDialog(
                track = track,
                playbackState = playbackState,
                onDismiss = { showAudioPipeline = false }
            )
        }
        if (showDevicesSheet) {
            QuickDevicesSheet(
                userSettings = userSettings,
                accentColor = dynamicAccent,
                onUpdateSettings = onUpdateSettings,
                onDismiss = { showDevicesSheet = false }
            )
        }

        if (showTrackActions) {
            TrackActionsSheet(
                track = track,
                isLiked = isLiked,
                onDismiss = { showTrackActions = false },
                onPlayNext = {},
                onAddToQueue = {},
                onToggleLike = onUserToggleLike,
                onStartRadio = onMoreLikeThis,
                onArtistRadio = { onArtistRadio(track) },
                showRadioAction = false,
                showQueueActions = false,
                showLike = false,
                savedPlaylists = savedPlaylists,
                onAddToPlaylist = onAddToPlaylist,
                onCreatePlaylistWithTrack = onCreatePlaylistWithTrack,
                sleepTimerMinutes = userSettings.sleepTimerMinutes,
                onSetSleepTimer = onSetSleepTimer,
                trackEqPreset = userSettings.trackEqPresets[track.videoId],
                onSetTrackEqPreset = onSetTrackEqPreset?.let { set -> { preset: String? -> set(track.videoId, preset) } },
                downloaded = downloaded,
                onDownload = onDownload,
                onRemoveDownload = onRemoveDownload,
                onShareLyrics = {
                    if (playbackState.lyricsState is LyricsState.Loaded && shareLines.isNotEmpty()) {
                        shareCardSongOnly = false
                        showSelectLines = true
                    } else {
                        shareCardSongOnly = true
                        showLyricsShareDialog = true
                    }
                },
                isVideoMode = activePane == PlayerPane.VIDEO,
                onToggleVideoMode = {
                    activePane = if (activePane == PlayerPane.VIDEO) PlayerPane.PLAYER else PlayerPane.VIDEO
                }
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = theaterMode,
            enter = androidx.compose.animation.fadeIn(tween(280)),
            exit = androidx.compose.animation.fadeOut(tween(220)),
            modifier = Modifier.fillMaxSize()
        ) {
            TheaterModeScreen(
                track = track,
                artworkUrl = effectiveArtworkUrl,
                playbackState = playbackState,
                accentColor = dynamicAccent,
                userSettings = userSettings,
                onExit = { theaterDismissed = true },
                onTogglePlayPause = onTogglePlayPause,
                onSeekTo = onSeekTo,
                onSkipNext = onSkipNext,
                onSkipPrevious = onSkipPrevious,
                canvasArtwork = effectiveCanvas.takeIf { !canvasFailed },
                livePlayback = livePlayback,
                sourceLabel = playingSourceLabel,
                onMore = { showTrackActions = true },
                onOpenDevices = { showDevicesSheet = true },
                // the queue lives in the regular player: leave theater mode to reach it
                onOpenQueue = { theaterDismissed = true },
                isLiked = isLiked,
                onToggleLike = onUserToggleLike
            )
        }
    }
}

