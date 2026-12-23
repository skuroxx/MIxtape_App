package com.example.ui.screens

import androidx.compose.material.icons.filled.AllInclusive
import com.example.ui.components.mxMarquee
import androidx.compose.foundation.basicMarquee
import androidx.compose.ui.graphics.luminance
import com.example.ui.theme.playerPaper
import com.example.ui.theme.playerInk
import com.example.data.model.displayArtists
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import android.content.Intent
import android.media.AudioDeviceInfo
import android.provider.Settings
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.glass.GlassOptics
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import com.example.ui.components.AudioPipelineDialog
import com.example.ui.components.lightPressScale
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
import com.example.ui.components.rememberDebouncedFlag
import com.example.ui.components.translucentLiquidGlass
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.example.ui.components.openAlbumOnTap
import com.example.ui.components.openArtistOnTap
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.audio.TrackMetadataFormatter
import com.example.canvas.CanvasArtwork
import com.example.canvas.CanvasArtworkPlayer
import com.example.canvas.CanvasServices
import com.example.data.model.LyricsState
import com.example.data.model.PlaybackState
import com.example.data.model.RepeatModeState
import com.example.data.model.TrackItem
import com.example.data.model.UserSettings
import com.example.data.playlist.SavedPlaylist
import com.example.lyrics.engine.LyricsEngine
import com.example.lyrics.engine.LyricsNormalizer
import com.example.lyrics.engine.LyricsRomanizer
import com.example.lyrics.engine.SyncClock
import com.example.lyrics.ui.AnimatedWordLine
import com.example.lyrics.ui.FluidLyricsBackground
import com.example.lyrics.ui.LyricsLoadingSkeleton
import com.example.lyrics.ui.LyricsLineSelectSheet
import com.example.lyrics.ui.LyricsShareDialog
import com.example.ui.components.AnimatedEqualizerBars
import com.example.ui.components.ArtworkImage
import com.example.ui.components.PlayerBackdrop
import com.example.ui.components.QueueActionRow
import com.example.ui.components.QueueDragState
import com.example.ui.components.QueueEmptyState
import com.example.ui.components.QueueNowPlayingCard
import com.example.ui.components.QueueSectionLabel
import com.example.ui.components.QueueTrackRow
import com.example.ui.components.formatQueueLength
import com.example.ui.components.TrackActionsSheet
import com.example.ui.components.YtSeekBar
import com.example.ui.components.glassSurface
import com.example.ui.components.rememberArtPalette
import com.example.ui.theme.LocalAlbumColorState
import com.example.ui.theme.rememberDeviceCapabilities
import com.example.ui.theme.rememberSongAccentColor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@androidx.compose.runtime.Immutable
private data class QueueRowEntry(val index: Int, val value: TrackItem)

private val QueueRowShape = RoundedCornerShape(16.dp)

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
    var showSaveQueueDialog by remember { mutableStateOf(false) }
    var saveQueueTitle by remember { mutableStateOf("") }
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
    val fullArt = userSettings.fullScreenArtwork && !lightPlayer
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
    var videoQuality by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("Auto") }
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
    var videoReady by remember(track.videoId, activePane) { mutableStateOf(false) }
    var videoFailed by remember(track.videoId, activePane) { mutableStateOf(false) }
    var videoFullscreen by remember(track.videoId, activePane) { mutableStateOf(false) }
    // The container follows the video's real shape (16:9, 4:3, vertical) instead of letter-boxing inside a fixed 16:9 box
    var videoAspect by remember(track.videoId) { mutableFloatStateOf(16f / 9f) }

    // One cover per song everywhere: the canonical image the mini player, queue and notification use, at a larger
    // size, shown immediately. Once the song is really playing, the catalogue master (Apple 3000px -> Deezer -> Tidal)
    // is looked up; it is checked against artist + title + album by the resolver, downloaded in the background and
    // swapped in only when it is fully loaded, so the picture never flashes or goes blank.
    val deviceCaps = rememberDeviceCapabilities()
    val artworkResPx = minOf(
        com.example.ui.theme.LocalArtworkResolutionPx.current,
        deviceCaps.recommendedHeroArtworkPx
    )
    val baseArtworkUrl = remember(track.videoId, track.thumbnailUrl, artworkResPx) {
        val canonical = com.example.data.model.ArtworkRegistry.canonicalUrl(track)
        if (canonical.contains("ytimg.com")) canonical
        else com.example.data.model.ArtworkRegistry.hdUrl(track, artworkResPx)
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
    var expansion by remember { mutableFloatStateOf(0f) }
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
        val expandedTopPx = statusPx + with(density) { miniHeaderDp.toPx() }
        val collapsedTopPx = heightPx
        val travel = (collapsedTopPx - expandedTopPx).coerceAtLeast(1f)
        val bottomInsetDp = with(density) { navPx.toDp() }

        // The frosted queue panel samples whatever is registered as a haze source (the cover backdrop)
        val hazeState = remember { HazeState() }

        val solidUi = com.example.ui.theme.LocalSolidMaterial.current
        val showAppleMeshAnimatedArtwork = !theaterMode &&
            effectiveCanvas != null &&
            !canvasFailed &&
            !isSpotifyCanvas &&
            !classicAmoled &&
            activePane == PlayerPane.PLAYER &&
            !solidUi
        val appleMesh = com.example.ui.components.rememberAppleMusicMesh(
            artworkUrl = effectiveArtworkUrl,
            seed = track.videoId.hashCode(),
            enabled = showAppleMeshAnimatedArtwork
        )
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
                gradientBlur = userSettings.gradientBlurCanvas && !solidUi,
                trackId = track.videoId,
                useActiveAlbumColors = true,
                modifier = Modifier.fillMaxSize().hazeSource(hazeState)
            )
        }
        // The blurred mesh is an opaque full-screen layer: drawn while the video is still loading it hid the real
        // cover and the whole artwork area looked like one blurred smear. It now fades in only once the video is
        // really rendering (the static cover stays visible until then) and fades back out if the video drops.
        val meshBaseAlpha by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (showAppleMeshAnimatedArtwork && canvasReady) 1f else 0f,
            animationSpec = androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 220f),
            label = "mesh_base_alpha"
        )
        if (meshBaseAlpha > 0.01f) {
            val meshSeamDp = (com.example.ui.components.edgeArtHeightDp(
                constraints.maxWidth / density.density, constraints.maxHeight / density.density,
                effectiveCanvas?.aspectRatio
            ) * 0.97f).dp
            com.example.ui.components.AppleMusicMeshBackdrop(
                mesh = appleMesh,
                seam = meshSeamDp,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = meshBaseAlpha }
                    .hazeSource(hazeState)
            )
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
        if (lightPlayer) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = washAlpha)))

        if (!classicAmoled && !theaterMode && effectiveCanvas != null && !canvasFailed && activePane == PlayerPane.PLAYER) {
            val animatedArtHeightDp = com.example.ui.components.edgeArtHeightDp(
                constraints.maxWidth / density.density, constraints.maxHeight / density.density,
                effectiveCanvas.aspectRatio
            ).dp
            // key(): every retry builds a brand-new player (the old one is released)
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(animatedArtHeightDp)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        // Crisp edge-to-edge video through ~76% of the artwork frame (~44% of screen height),
                        // then a smooth, dark feathered melt above the title & controls (matching Kill Bill framing).
                        drawRect(
                            brush = if (userSettings.gradientBlurCanvas) {
                                Brush.verticalGradient(
                                    0.0f to Color.Black,
                                    0.78f to Color.Black,
                                    0.90f to Color.Black.copy(alpha = 0.55f),
                                    0.97f to Color.Black.copy(alpha = 0.16f),
                                    1.0f to Color.Transparent
                                )
                            } else {
                                // gradient blur off: a short, plain fade
                                Brush.verticalGradient(
                                    0.0f to Color.Black,
                                    0.94f to Color.Black,
                                    1.0f to Color.Transparent
                                )
                            },
                            blendMode = BlendMode.DstIn
                        )
                    }
            ) {
                androidx.compose.runtime.key(canvasAttempt) {
                    CanvasArtworkPlayer(
                        artwork = effectiveCanvas,
                        isMusicPlaying = playbackState.isPlaying,
                        active = backdropActive && activePane == PlayerPane.PLAYER,
                        onReadyChange = { canvasReady = it },
                        // silent: the static cover simply stays. Two quiet retries first, then give up for this song.
                        onError = { if (canvasAttempt < 2) canvasRetryWaiting = true else canvasFailed = true },
                        blendColor = palette.c3,
                        gradientBlur = userSettings.gradientBlurCanvas,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                // Gradient Blur on Canvas: the lower part of the video softens into a blurred cover, then the background.
                if (userSettings.gradientBlurCanvas && !solidUi && canvasReady) {
                    com.example.ui.components.CanvasBottomBlur(
                        url = effectiveArtworkUrl,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // ---------------------------------------------------------------- player page (fades as the queue rises)
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .graphicsLayer { alpha = (1f - expansion * 1.6f).coerceIn(0f, 1f) }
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
            Box(modifier = Modifier.fillMaxWidth().height(52.dp)) {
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
                                onTap = {
                                    if (isSpotifyCanvas && !canvasFailed && canvasReady) {
                                        canvasControlsHidden = !canvasControlsHidden
                                    }
                                }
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
                                    val cardShape = RoundedCornerShape(14.dp)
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
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                val resolved = videoState
                                val source = resolved?.getOrNull()
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = Color.Black,
                                    shadowElevation = 20.dp,
                                    border = BorderStroke(1.dp, playerInk.copy(alpha = 0.14f)),
                                    modifier = (if (videoAspect >= 1f) Modifier.fillMaxWidth() else Modifier.fillMaxHeight())
                                        .aspectRatio(videoAspect.coerceIn(0.45f, 2.4f))
                                ) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        when {
                                            resolved == null -> {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    com.example.ui.components.WavyLoadingIndicator(
                                                        size = 44.dp,
                                                        contained = true,
                                                        alwaysWavy = true
                                                    )
                                                    Text(
                                                        text = "Loading music video…",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = playerInk.copy(alpha = 0.72f)
                                                    )
                                                }
                                            }
                                            source == null || videoFailed -> {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                                    modifier = Modifier.padding(horizontal = 20.dp)
                                                ) {
                                                    Text(
                                                        text = "No music video available for this track",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = playerInk.copy(alpha = 0.80f),
                                                        textAlign = TextAlign.Center
                                                    )
                                                    TextButton(onClick = { activePane = PlayerPane.PLAYER }) {
                                                        Text("Show album art", color = dynamicAccent)
                                                    }
                                                }
                                            }
                                            else -> {
                                                if (videoFullscreen) {
                                                    androidx.compose.ui.window.Dialog(
                                                        onDismissRequest = { videoFullscreen = false },
                                                        properties = androidx.compose.ui.window.DialogProperties(
                                                            usePlatformDefaultWidth = false,
                                                            decorFitsSystemWindows = false
                                                        )
                                                    ) {
                                                        Box(Modifier.fillMaxSize().background(Color.Black)) {
                                                            com.example.ui.components.MusicVideoStage(
                                                                videoUrl = source.url,
                                                                isMusicPlaying = playbackState.isPlaying,
                                                                positionMs = playbackState.positionMs,
                                                                livePlayback = livePlayback,
                                                                fullscreen = true,
                                                                onToggleFullscreen = { videoFullscreen = false },
                                                                onReadyChange = { videoReady = it },
                                                                onError = { videoFailed = true },
                                                                onVideoAspectChanged = { videoAspect = it },
                                                                quality = videoQuality,
                                                                onQualityChange = { videoQuality = it },
                                                                syncOffsetMs = videoSyncOffsetMs
                                                            )
                                                        }
                                                    }
                                                } else {
                                                    com.example.ui.components.MusicVideoStage(
                                                        videoUrl = source.url,
                                                        isMusicPlaying = playbackState.isPlaying,
                                                        positionMs = playbackState.positionMs,
                                                        livePlayback = livePlayback,
                                                        fullscreen = false,
                                                        onToggleFullscreen = { videoFullscreen = true },
                                                        onReadyChange = { videoReady = it },
                                                        onError = { videoFailed = true },
                                                        onVideoAspectChanged = { videoAspect = it },
                                                        quality = videoQuality,
                                                        onQualityChange = { videoQuality = it },
                                                        syncOffsetMs = videoSyncOffsetMs
                                                    )
                                                }
                                                if (!videoReady) {
                                                    com.example.ui.components.WavyLoadingIndicator(
                                                        size = 44.dp,
                                                        contained = true,
                                                        alwaysWavy = true
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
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

        // ---------------------------------------------------------------- queue panel
        val entries = remember(
            playbackState.queue, playbackState.currentIndex, playbackState.shuffleEnabled, playbackState.playedQueueIds
        ) { playbackState.upNext.map { QueueRowEntry(it.index, it.value) } }
        // stable per-row keys (a song can appear twice), so a row keeps its identity while it is dragged
        val keys = remember(entries) {
            val seen = HashMap<String, Int>()
            entries.map { e ->
                val n = (seen[e.value.videoId] ?: 0) + 1
                seen[e.value.videoId] = n
                if (n == 1) e.value.videoId else "${e.value.videoId}#$n"
            }
        }
        val latestEntries by rememberUpdatedState(entries)
        val latestCurrentIndex by rememberUpdatedState(playbackState.currentIndex)
        val latestMove by rememberUpdatedState(onMoveQueueItem)
        val listState = rememberLazyListState()
        val drag = remember(listState) {
            QueueDragState(
                listState = listState,
                onMove = { from, to ->
                    val list = latestEntries
                    if (from in list.indices && to in list.indices) latestMove(list[from].index, list[to].index)
                },
                canTarget = { i -> latestEntries.getOrNull(i)?.index.let { it != null && it != latestCurrentIndex } }
            )
        }
        LaunchedEffect(drag.draggingKey) {
            if (drag.draggingKey != null) {
                while (isActive) {
                    drag.autoScrollStep()
                    delay(16)
                }
            }
        }

        val nested = remember(travel) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (drag.draggingKey != null) return Offset.Zero
                    val dy = available.y
                    if (dy < 0f && expansion < 1f) {          // finger moving up: pull the panel up first
                        val next = (expansion - dy / travel).coerceIn(0f, 1f)
                        val used = (expansion - next) * travel
                        settleJob?.cancel()
                        expansion = next
                        return Offset(0f, used)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (drag.draggingKey != null) return Offset.Zero
                    val dy = available.y
                    if (dy > 0f && expansion > 0f) {          // list already at its top: push the panel down
                        val next = (expansion - dy / travel).coerceIn(0f, 1f)
                        val used = (expansion - next) * travel
                        settleJob?.cancel()
                        expansion = next
                        return Offset(0f, used)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (drag.draggingKey != null) return Velocity.Zero
                    val e = expansion
                    if (e > 0f && e < 1f) {
                        val v = available.y
                        val target = when {
                            v < -600f -> 1f
                            v > 600f -> 0f
                            e > 0.5f -> 1f
                            else -> 0f
                        }
                        settle(target, -v / travel)
                        return available
                    }
                    return Velocity.Zero
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    val e = expansion
                    if (available.y > 600f && e > 0f) {
                        settle(0f, -available.y / travel)
                        return available
                    }
                    if (e > 0f && e < 1f) settle(if (e > 0.5f) 1f else 0f)
                    return Velocity.Zero
                }
            }
        }

        val panelShape = com.example.ui.theme.MxShape.sheet
        val expandedHeightDp = with(density) { (heightPx - expandedTopPx).coerceAtLeast(peekPx).toDp() }
        if (expansion > 0.002f) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(expandedHeightDp)
                // GPU-only translation: zero relayout/remeasure while dragging or flinging the queue
                .graphicsLayer {
                    translationY = (1f - expansion) * travel
                }
                .clip(panelShape)
                // The M3 tonal panel in both themes: one opaque surface, no glass, no border.
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                // swallow taps so nothing behind the panel reacts
                .pointerInput(Unit) { detectTapGestures { } }
                .nestedScroll(nested)
                .testTag("queue_panel")
        ) {
            // header: handle + "<song> mix" + add. Dragging it, or tapping it, moves the panel.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .draggable(
                        state = rememberDraggableState { dy ->
                            settleJob?.cancel()
                            expansion = (expansion - dy / travel).coerceIn(0f, 1f)
                        },
                        orientation = Orientation.Vertical,
                        onDragStopped = { v ->
                            val target = when {
                                v < -700f -> 1f
                                v > 700f -> 0f
                                expansion > 0.5f -> 1f
                                else -> 0f
                            }
                            settle(target, -v / travel)
                        }
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { settle(if (expansion < 0.5f) 1f else 0f) }
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 10.dp, bottom = 6.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
                )
                Box(modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    // expanded: big left-aligned title with remaining count, save-as-playlist & close button
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 22.dp, end = 12.dp)
                            .graphicsLayer {
                                val p = ((expansion - 0.15f) / 0.85f).coerceIn(0f, 1f)
                                alpha = p
                                translationY = (1f - p) * 8.dp.toPx()
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Playing Next",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val upcoming = entries.count { it.index != playbackState.currentIndex }
                            val remaining = formatQueueLength(
                                entries.filter { it.index != playbackState.currentIndex }.sumOf { it.value.durationSeconds }
                            )
                            Text(
                                text = when {
                                    upcoming == 0 -> "Nothing queued after this"
                                    remaining.isBlank() -> if (upcoming == 1) "1 song" else "$upcoming songs"
                                    else -> (if (upcoming == 1) "1 song" else "$upcoming songs") + " \u2022 " + remaining
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                        if (onSaveQueueAsPlaylist != null && entries.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    if (expansion > 0.5f) {
                                        saveQueueTitle = "${track.title.take(24)} Mix"
                                        showSaveQueueDialog = true
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                                    contentDescription = "Save queue as playlist",
                                    tint = dynamicAccent,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        IconButton(onClick = { settle(0f) }) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = "Close queue",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }
            }

            QueueActionRow(
                expansion = { expansion },
                shuffleOn = playbackState.shuffleEnabled,
                repeatMode = playbackState.repeatMode,
                accent = dynamicAccent,
                canClear = entries.size > 1,
                onShuffle = { if (expansion > 0.5f) onToggleShuffle() },
                onRepeat = { if (expansion > 0.5f) onCycleRepeat() },
                onRefill = { if (expansion > 0.5f) onMoreLikeThis() },
                onClear = { if (expansion > 0.5f && entries.size > 1) onClearQueue() }
            )

            Spacer(Modifier.height(4.dp))

            // plain values (not the whole playbackState, which changes every tick) so the list isn't rebuilt on each
            // position update
            val queueCurrentIndex = playbackState.currentIndex
            val queueIsPlaying = playbackState.isPlaying
            val queueReasons = playbackState.queueReasons
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .graphicsLayer { alpha = ((expansion - 0.05f) / 0.25f).coerceIn(0f, 1f) },
                contentPadding = PaddingValues(top = 4.dp, bottom = bottomInsetDp + 24.dp)
            ) {
                itemsIndexed(
                    entries,
                    key = { i, _ -> keys[i] },
                    contentType = { _, e -> if (e.index == queueCurrentIndex) "now" else "row" }
                ) { lazyIndex, entry ->
                    val key = keys[lazyIndex]
                    val item = entry.value
                    val isCurrent = entry.index == queueCurrentIndex
                    val dragging = drag.draggingKey == key
                    // the dragged row eases up (scale + shadow) and settles back with a soft spring
                    val lift by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (dragging) 1f else 0f,
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = 520f),
                        label = "queue_row_lift"
                    )

                    val rowModifier = Modifier
                        .then(if (dragging) Modifier.zIndex(1f) else Modifier)
                        // no fade-out (a removed row must vanish at once, not leave a ghost) and no placement
                        // animation on the row under the finger (it is positioned by the drag itself)
                        .animateItem(placementSpec = if (dragging) null else androidx.compose.animation.core.spring(
                            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                            visibilityThreshold = IntOffset.VisibilityThreshold
                        ), fadeOutSpec = null)
                        .graphicsLayer {
                            // rows rise into place one after another while the panel is pulled up (state read in the
                            // draw phase only: no recomposition while the panel moves)
                            val reveal = ((expansion - 0.04f - minOf(lazyIndex, 8) * 0.03f) / 0.30f).coerceIn(0f, 1f)
                            translationY = drag.translationFor(key) + (1f - reveal) * 26.dp.toPx()
                            alpha = reveal
                            val sc = 1f + 0.03f * lift
                            scaleX = sc
                            scaleY = sc
                            shadowElevation = 8.dp.toPx() * lift
                            shape = QueueRowShape
                            clip = false
                        }

                    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
                    val handleModifier = if (isCurrent) Modifier else Modifier.pointerInput(key) {
                        try {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                    drag.start(key)
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    drag.dragBy(amount.y)
                                },
                                onDragEnd = {
                                    drag.end()
                                    // never leave the panel parked half-way after a reorder
                                    if (expansion in 0.01f..0.99f) settle(if (expansion > 0.5f) 1f else 0f)
                                },
                                onDragCancel = { drag.end() }
                            )
                        } finally {
                            // the gesture coroutine was cancelled (recomposition, item left the list): release the row
                            drag.end()
                        }
                    }

                    if (isCurrent) {
                        Column(modifier = rowModifier) {
                            QueueNowPlayingCard(
                                item = item,
                                isPlaying = queueIsPlaying,
                                accent = dynamicAccent,
                                onClick = { onSelectQueueIndex(entry.index) }
                            )
                        }
                    } else {
                        val removeIndex by rememberUpdatedState(entry.index)
                        com.example.ui.components.SwipeToRemoveRow(
                            modifier = rowModifier,
                            onRemove = { onRemoveQueueIndex(removeIndex) }
                        ) {
                            QueueTrackRow(
                                item = item,
                                dragging = dragging,
                                handleModifier = handleModifier,
                                onClick = { onSelectQueueIndex(entry.index) },
                                reason = queueReasons[item.videoId],
                                accent = dynamicAccent,
                                onRemove = { onRemoveQueueIndex(removeIndex) }
                            )
                        }
                    }
                }

                if (entries.size <= 1) {
                    item(key = "queue_empty", contentType = "queue_empty") {
                        QueueEmptyState(onRefill = { if (expansion > 0.5f) onMoreLikeThis() })
                    }
                }
            }
        }
        }

        // ---------------------------------------------------------------- mini header (shown once the queue is up)
        if (miniHeaderVisible) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(miniHeaderDp)
                    .graphicsLayer { alpha = ((expansion - 0.35f) / 0.65f).coerceIn(0f, 1f) }
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { settle(0f) }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtworkImage(
                    url = effectiveArtworkUrl,
                    contentDescription = stringResource(R.string.cd_album_art),
                    shape = RoundedCornerShape(8.dp),
                    retainPreviousOnLoad = true,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        com.example.ui.components.MarqueeText(
                            text = track.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
                            color = playerInk,
                            modifier = Modifier.weight(1f, fill = false).openAlbumOnTap(track)
                        )
                        if (track.isExplicit) {
                            com.example.ui.components.ExplicitBadge(
                                size = 13.dp,
                                fontSize = 8.sp,
                                containerColor = playerInk.copy(alpha = 0.10f),
                                contentColor = playerInk.copy(alpha = 0.80f)
                            )
                        }
                    }
                    com.example.ui.components.MarqueeText(
                        text = displayArtists(track.artist),
                        style = MaterialTheme.typography.bodyMedium,
                        color = playerInk.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth().openArtistOnTap(track)
                    )
                }
                IconButton(onClick = { com.example.ui.components.AutoplaySwitch.toggle() }) {
                    val on = com.example.ui.components.AutoplaySwitch.enabled
                    Icon(Icons.Filled.AllInclusive, if (on) "Autoplay on" else "Autoplay off",
                        tint = playerInk.copy(alpha = if (on) 1f else 0.4f), modifier = Modifier.size(28.dp))
                }
                IconButton(onClick = onTogglePlayPause) {
                    if (rememberDebouncedFlag(playbackState.isBuffering)) {
                        com.example.ui.components.WavyLoadingIndicator(
                            size = 24.dp,
                            color = playerInk,
                            strokeWidth = 2.5.dp,
                            alwaysWavy = true
                        )
                    } else {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.cd_play_pause),
                            tint = playerInk,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }
        }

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

        if (showSaveQueueDialog && onSaveQueueAsPlaylist != null) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { showSaveQueueDialog = false },
                title = { Text("Save Queue as Playlist") },
                text = {
                    androidx.compose.material3.OutlinedTextField(
                        value = saveQueueTitle,
                        onValueChange = { saveQueueTitle = it },
                        label = { Text("Playlist name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            onSaveQueueAsPlaylist(
                                saveQueueTitle.trim().ifBlank { "${track.title} Mix" },
                                entries.map { it.value }
                            )
                            showSaveQueueDialog = false
                        }
                    ) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = { showSaveQueueDialog = false }) { Text("Cancel") }
                }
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

/**
 * Material 3 Expressive transport button (only used while the M3 UI is on). A tonal container that is a full pill at
 * rest and squishes into a tighter rounded rectangle with a springy scale while it is pressed, like the expressive
 * button groups. Colours animate, so toggles (shuffle / repeat) glide between off and on.
 */
@Composable
private fun ExpressiveTransportButton(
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
private fun ClassicalMetadata(track: TrackItem, modifier: Modifier = Modifier) {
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
private fun PlayerControlsBlock(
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

        if (showInlineLyrics) {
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
private fun SeekBarAndTimeSection(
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

@Composable
private fun LyricsPane(
    lyricsState: LyricsState,
    positionMs: Long = 0L,
    durationMs: Long = 0L,
    isPlaying: Boolean = false,
    fontScale: Float = 1f,
    timeOffsetMs: Long = 0L,
    playbackRate: Float = 1f,
    useBoldFonts: Boolean = true,
    accentColor: Color = Color(0xFFFF0000),
    flowColor: Color = playerInk,
    track: TrackItem,
    showRotatingArtwork: Boolean = true,
    animationStyle: Int = 0,
    romanize: Boolean = false,
    translationsEnabled: Boolean = false,
    onSeek: ((Long) -> Unit)? = null,
    selectionMode: Boolean = false,
    selectedIndices: Set<Int> = emptySet(),
    onToggleLine: (Int) -> Unit = {},
    onCancelSelection: () -> Unit = {},
    onConfirmSelection: () -> Unit = {},
    maxSelectable: Int = 6,
    /** Long press on a line: (index, fromSyncedPane). Synced lines index into paneLyrics(), plain ones into the raw text. */
    onLongPressLine: (Int, Boolean) -> Unit = { _, _ -> },
    /** Called when the finger scrolls the lyrics. */
    onUserScroll: () -> Unit = {},
    onUserScrollDelta: (Float) -> Unit = {},
    livePlayback: StateFlow<PlaybackState>? = null,
    active: Boolean = true
) {
    Box(
        // The page around it has a 20 dp side margin; the lyrics ignore it and use the full screen width, so the
        // text sits close to the screen edge instead of floating ~45 dp in.
        modifier = Modifier
            .fillMaxSize()
            .layout { measurable, c ->
                val extra = 40.dp.roundToPx()
                val w = c.maxWidth + extra
                val placeable = measurable.measure(c.copy(minWidth = w, maxWidth = w))
                layout(c.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
            },
        contentAlignment = Alignment.Center
    ) {
        // The fluid backdrop is drawn full-screen by the player root (see NowPlayingSheet), not inside this padded box.

        when (lyricsState) {
            is LyricsState.Idle, is LyricsState.Loading -> {
                LyricsLoadingSkeleton(accentColor = accentColor)
            }
            is LyricsState.Unavailable -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lyrics,
                        contentDescription = null,
                        tint = Color(0xFFAAAAAA),
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = "Lyrics not available for this track",
                        style = MaterialTheme.typography.titleMedium,
                        color = playerInk,
                        textAlign = TextAlign.Center
                    )
                }
            }
            is LyricsState.Loaded -> {
                val synced = lyricsState.synced
                // Lyrics whose timings cannot be followed at all stay plain, still text (no animation). Lyrics that can only
                // be followed line by line switch to the smooth Static animation inside SyncedLyricsPane.
                if (synced != null && synced.lines.isNotEmpty() &&
                    com.example.lyrics.engine.LyricsSyncQuality.modeOf(synced) != com.example.lyrics.engine.LyricsSyncMode.NONE
                ) {
                    // Translation into the phone's language (only when the setting is on); null until it arrives.
                    val translations by produceState<List<String>?>(null, track.videoId, synced, translationsEnabled) {
                        value = null
                        if (translationsEnabled && synced.isTimeSynced) {
                            value = com.example.lyrics.engine.LyricsTranslator.translate(
                                cacheKey = track.videoId,
                                lyrics = synced,
                                targetLang = java.util.Locale.getDefault().language.ifBlank { "en" }
                            )
                        }
                    }
                    com.example.lyrics.ui.SyncedLyricsPane(
                        animationStyle = animationStyle,
                        romanize = romanize,
                        translations = translations,
                        lyrics = synced,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        isPlaying = isPlaying,
                        source = lyricsState.source,
                        fontScale = fontScale,
                        timeOffsetMs = timeOffsetMs,
                        playbackRate = playbackRate,
                        useBoldFonts = useBoldFonts,
                        accentColor = accentColor,
                        flowColor = flowColor,
                        onSeek = onSeek,
                        selectionMode = selectionMode,
                        selectedIndices = selectedIndices,
                        onToggleLine = onToggleLine,
                        onLongPressLine = { onLongPressLine(it, true) },
                        // Apple Music / SimpMusic look: lines further from the sung one blur and fade more
                        depthBlurPerLine = 1.4f,   // reference blur is flat (~2.5px) for every line but the sung one
                        maxBlurLines = 1,
                        minFontDp = 29.7f,
                        anchorDp = 6f,
                        keepPrevLine = true,
                        inactiveAlpha = 0.38f,
                        fadeWithDistance = false,
                        onUserScroll = onUserScroll,
                        onUserScrollDelta = onUserScrollDelta,
                        livePlayback = livePlayback,
                        active = active,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 50.dp),
                        verticalArrangement = Arrangement.spacedBy(if (selectionMode) 6.dp else 14.dp)
                    ) {
                        // Unsynced lyrics: one row per line so lines can be picked for the share card
                        // (same source and indices as the share card: synced lines when there are any, else `text.lines()`).
                        (synced?.lines?.map { it.text }?.takeIf { it.isNotEmpty() } ?: lyricsState.text.lines())
                            .forEachIndexed { i, lineText ->
                            val picked = i in selectedIndices
                            val plainHaptics = androidx.compose.ui.platform.LocalHapticFeedback.current
                            Text(
                                text = lineText,
                                style = com.example.lyrics.ui.lyricTextStyle(
                                    text = lineText,
                                    fontSize = 24.sp,
                                    weight = if (useBoldFonts) FontWeight.ExtraBold else FontWeight.Bold
                                ),
                                color = if (selectionMode && !picked) playerInk.copy(alpha = 0.78f) else playerInk,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (lineText.isNotBlank()) {
                                            Modifier
                                                .clip(RoundedCornerShape(16.dp))
                                                .combinedClickable(
                                                    onClick = { if (selectionMode) onToggleLine(i) },
                                                    onLongClick = if (selectionMode) null else {
                                                        {
                                                            plainHaptics.performHapticFeedback(
                                                                androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress
                                                            )
                                                            onLongPressLine(i, false)
                                                        }
                                                    }
                                                )
                                                .background(
                                                    when {
                                                        picked -> playerInk.copy(alpha = 0.22f)
                                                        selectionMode -> playerInk.copy(alpha = 0.07f)
                                                        else -> Color.Transparent
                                                    }
                                                )
                                                .padding(horizontal = if (selectionMode) 14.dp else 0.dp, vertical = 4.dp)
                                        } else Modifier
                                    )
                            )
                        }
                    }
                }
            }
        }

        // Share-lyrics selection bar (started from the "..." menu). Replaces the old always-visible share button.
        androidx.compose.animation.AnimatedVisibility(
            visible = selectionMode,
            enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Row(
                modifier = Modifier.padding(bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onCancelSelection,
                    shape = RoundedCornerShape(50),
                    color = (if (playerInk == Color.White) Color(0xFF2A2C31) else Color.White).copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, playerInk.copy(alpha = 0.12f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = playerInk, modifier = Modifier.size(18.dp))
                        Text("Cancel", color = playerInk, fontWeight = FontWeight.SemiBold)
                    }
                }
                val canShare = selectedIndices.isNotEmpty()
                Surface(
                    onClick = onConfirmSelection,
                    enabled = canShare,
                    shape = RoundedCornerShape(50),
                    color = playerInk.copy(alpha = if (canShare) 1f else 0.28f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 30.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, tint = com.example.ui.theme.playerPaper, modifier = Modifier.size(18.dp))
                        Text(
                            text = if (selectedIndices.size > 1) "Share (${selectedIndices.size}/$maxSelectable)" else "Share",
                            color = com.example.ui.theme.playerPaper,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

/**
 * Frosted-glass look for the queue panel: a strong blur of the cover behind it, a soft specular edge and only a
 * gentle refraction (the panel is tall, so a big refraction would smear the cover).
 */
private fun queueFrostStyle() = GlassStyle.regular.then {
    shape(com.example.ui.theme.MxShape.sheet)
    backgroundColor(Color(0xFF0A0A0E))
    tint(playerInk.copy(alpha = 0.08f))
    specularIntensity(0.55f)
    ambientResponse(0.30f)
    edgeSoftness(1.5.dp)
    edgeShadow(Color.Black.copy(alpha = 0.14f))
    optics(
        GlassOptics.regular.copy(
            refractionStrength = 0.25f,
            refractionHeightFraction = 0.08f,
            refractionDisplacement = 10.dp,
            blurRadius = OpticalSizeValue.Fixed(12.dp)
        )
    )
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

/**
 * Compact, non-collapsing inline karaoke lyric line shown directly above the seek bar on the main
 * player view. Reserves a consistent vertical slot whenever synced lyrics exist so the seek bar and
 * transport controls never jump or collapse as lines change.
 */
@Composable
private fun InlineKaraokeLyricBar(
    lyricsState: LyricsState,
    positionMs: Long,
    isPlaying: Boolean,
    timeOffsetMs: Long,
    playbackRate: Float,
    romanize: Boolean,
    livePlayback: StateFlow<PlaybackState>? = null,
    onOpenLyrics: () -> Unit
) {
    val loaded = lyricsState as? LyricsState.Loaded ?: return
    val rawSynced = loaded.synced
    val fallbackPlainText = remember(loaded.text) {
        loaded.text.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("[") }
            .orEmpty()
    }

    val hasSyncedLines = rawSynced != null &&
        rawSynced.isTimeSynced &&
        rawSynced.lines.any { it.kind != "break" && it.text.isNotBlank() }

    if (!hasSyncedLines) {
        val plainPreview = rawSynced?.lines?.firstOrNull { it.kind != "break" && it.text.isNotBlank() }?.text
            ?: fallbackPlainText
        if (plainPreview.isBlank()) return
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpenLyrics
                )
                .clipToBounds()
                .testTag("player_inline_karaoke_lyrics"),
            contentAlignment = Alignment.CenterStart
        ) {
            com.example.ui.components.MarqueeText(
                text = plainPreview,
                style = com.example.lyrics.ui.lyricTextStyle(
                    text = plainPreview,
                    fontSize = 14.5.sp,
                    weight = FontWeight.Bold,
                    tracking = -0.020f
                ),
                color = playerInk.copy(alpha = 0.86f),
                modifier = Modifier.fillMaxWidth()
            )
        }
        return
    }

    val nonNullSynced = rawSynced!!
    val synced = remember(nonNullSynced, romanize) {
        val base = if (romanize) LyricsRomanizer.apply(nonNullSynced) else nonNullSynced
        if (base.lines.any { it.kind != "break" && it.words.isEmpty() && it.text.isNotBlank() }) {
            LyricsNormalizer.normalize(base)
        } else {
            base
        }
    }

    val syncClock = remember(synced) { SyncClock() }
    val engine = remember(synced) { LyricsEngine() }
    var currentTimeSec by remember(synced) { mutableFloatStateOf(0f) }

    LaunchedEffect(synced, livePlayback, timeOffsetMs, isPlaying, playbackRate) {
        if (livePlayback != null) {
            livePlayback.collect { state ->
                syncClock.update(((state.positionMs + timeOffsetMs).coerceAtLeast(0L)) / 1000f, isPlaying, playbackRate)
                if (!isPlaying) {
                    currentTimeSec = syncClock.currentTime()
                }
            }
        } else {
            syncClock.update(((positionMs + timeOffsetMs).coerceAtLeast(0L)) / 1000f, isPlaying, playbackRate)
            if (!isPlaying) {
                currentTimeSec = syncClock.currentTime()
            }
        }
    }

    if (livePlayback == null) {
        LaunchedEffect(synced, positionMs) {
            syncClock.update(((positionMs + timeOffsetMs).coerceAtLeast(0L)) / 1000f, isPlaying, playbackRate)
            if (!isPlaying) {
                currentTimeSec = syncClock.currentTime()
            }
        }
    }

    LaunchedEffect(synced, isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var lastTickNanos = 0L
        while (isActive) {
            withFrameNanos { nanos ->
                if (lastTickNanos == 0L || nanos - lastTickNanos >= 33_000_000L) {
                    lastTickNanos = nanos
                    currentTimeSec = syncClock.currentTime(nanos)
                }
            }
        }
    }

    val activeIndex = remember(synced, currentTimeSec) {
        engine.findActiveLine(synced.lines, currentTimeSec)
    }
    val renderStates = remember(synced, activeIndex, currentTimeSec) {
        if (activeIndex >= 0) engine.computeState(synced, currentTimeSec) else emptyList()
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onOpenLyrics
            )
            .clipToBounds()
            .testTag("player_inline_karaoke_lyrics"),
        contentAlignment = Alignment.CenterStart
    ) {
        AnimatedContent(
            targetState = activeIndex,
            transitionSpec = {
                val ease = FastOutSlowInEasing
                val forward = targetState >= initialState
                val enter = fadeIn(tween(280, easing = ease)) +
                    slideInVertically(tween(300, easing = ease)) { h -> if (forward) h / 2 else -h / 2 }
                val exit = fadeOut(tween(190, easing = ease)) +
                    slideOutVertically(tween(240, easing = ease)) { h -> if (forward) -h / 2 else h / 2 }
                (enter togetherWith exit).using(SizeTransform(clip = false))
            },
            label = "inline_karaoke_line"
        ) { idx ->
            val lineState = renderStates.getOrNull(idx)
            // Long single-line lyrics glide smoothly horizontally in sync with the vocalist's flow.
            val lineFlowProgress = if (lineState != null && lineState.line.kind != "break") {
                val words = lineState.line.words
                val ws = lineState.wordStates
                if (words.isNotEmpty() && ws.size == words.size) {
                    val activeWordIdx = ws.indexOfLast { it.fillProgress > 0f }.coerceAtLeast(0)
                    val activeFrac = ws[activeWordIdx].fillProgress.coerceIn(0f, 1f)
                    ((activeWordIdx + activeFrac) / words.size.toFloat()).coerceIn(0f, 1f)
                } else {
                    val l = lineState.line
                    val span = (l.e - l.t).coerceAtLeast(0.4f)
                    ((currentTimeSec - l.t) / span).coerceIn(0f, 1f)
                }
            } else 0f
            // The fill under the title is static (no word-by-word colour), but a line wider than the box still glides.
            val scrollFraction = ((lineFlowProgress - 0.14f) / 0.74f).coerceIn(0f, 1f)
            val lineHScroll = rememberScrollState()
            val latestScrollFraction by androidx.compose.runtime.rememberUpdatedState(scrollFraction)
            LaunchedEffect(idx) {
                lineHScroll.scrollTo(0)
                androidx.compose.runtime.snapshotFlow { latestScrollFraction to lineHScroll.maxValue }
                    .collect { (fraction, max) ->
                        // maxValue is Int.MAX_VALUE until the row has been measured
                        if (max in 1 until Int.MAX_VALUE) lineHScroll.scrollTo((max * fraction).roundToInt())
                    }
            }
            val firstLyricStartSec = remember(synced) {
                synced.lines.firstOrNull { it.kind != "break" && it.text.isNotBlank() }?.t ?: 0f
            }
            val dotProgress = when {
                lineState?.line?.kind == "break" -> lineState.breakProgress
                firstLyricStartSec > 0.25f -> (currentTimeSec / firstLyricStartSec).coerceIn(0f, 1f)
                else -> 0f
            }
            val showLeftFade = lineHScroll.value > 2
            val showRightFade = lineHScroll.maxValue > 0 && lineHScroll.value < lineHScroll.maxValue - 2
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .then(
                        if (showLeftFade || showRightFade) {
                            Modifier
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    val w = size.width
                                    val fadeW = 16.dp.toPx().coerceAtMost(w * 0.18f)
                                    if (w > 1f && fadeW > 0f) {
                                        val leftFrac = (fadeW / w).coerceIn(0f, 0.45f)
                                        val rightFrac = (1f - fadeW / w).coerceIn(0.55f, 1f)
                                        val startColor = if (showLeftFade) Color.Transparent else Color.Black
                                        val endColor = if (showRightFade) Color.Transparent else Color.Black
                                        drawRect(
                                            brush = Brush.horizontalGradient(
                                                colorStops = arrayOf(
                                                    0f to startColor,
                                                    leftFrac to Color.Black,
                                                    rightFrac to Color.Black,
                                                    1f to endColor
                                                ),
                                                startX = 0f,
                                                endX = w
                                            ),
                                            blendMode = BlendMode.DstIn
                                        )
                                    }
                                }
                        } else Modifier
                    ),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(lineHScroll, enabled = false),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (lineState == null || lineState.line.kind == "break" || lineState.line.text.isBlank()) {
                        InlineBreakDots(
                            progress = dotProgress,
                            isPlaying = isPlaying
                        )
                    } else if (lineState.line.words.isNotEmpty() && lineState.wordStates.size == lineState.line.words.size) {
                        AnimatedWordLine(
                            words = lineState.line.words,
                            wordStates = lineState.wordStates,
                            isDuetRight = false,
                            fontSize = 14.5.sp,
                            onColor = playerInk,
                            offColor = playerInk,
                            fontWeight = FontWeight.Bold,
                            tracking = -0.020f,
                            animation = 2,
                            singleLine = true
                        )
                    } else {
                        Text(
                            text = lineState.line.text,
                            style = com.example.lyrics.ui.lyricTextStyle(
                                text = lineState.line.text,
                                fontSize = 14.5.sp,
                                weight = FontWeight.Bold,
                                tracking = -0.020f
                            ),
                            color = playerInk,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineBreakDots(
    progress: Float,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(26.dp)
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { idx ->
            val fillFactor = if (isPlaying || progress > 0f) (progress * 3f - idx).coerceIn(0f, 1f) else 0f
            val dotAlpha = (0.28f + 0.72f * fillFactor).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .graphicsLayer { alpha = dotAlpha }
                    .background(playerInk, CircleShape)
            )
        }
    }
}

private data class PlayerPillTab(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val selected: Boolean,
    val testTag: String,
    val onClick: () -> Unit
)

/**
 * Bottom 4-tab pill bar (Queue, Lyrics, Audio, Devices):
 * - Glass UI variant: Haze Liquid Glass translucent capsule with hairline dividers matching the reference layout.
 * - Material 3 Expressive variant: floating tonal M3 pill container with spring-animated secondaryContainer selection.
 */
@Composable
private fun PlayerBottomPillBar(
    hazeState: HazeState,
    queueOpen: Boolean,
    lyricsOpen: Boolean,
    audioOpen: Boolean,
    devicesOpen: Boolean,
    onSelectQueue: () -> Unit,
    onSelectLyrics: () -> Unit,
    onSelectAudio: () -> Unit,
    onSelectDevices: () -> Unit,
    modifier: Modifier = Modifier
) {
    val material3Ui = com.example.ui.theme.LocalMaterial3Ui.current
    val tabs = listOf(
        PlayerPillTab("Queue", Icons.AutoMirrored.Filled.QueueMusic, queueOpen, "player_pill_queue", onSelectQueue),
        PlayerPillTab("Lyrics", Icons.Outlined.Lyrics, lyricsOpen, "player_pill_lyrics", onSelectLyrics),
        PlayerPillTab("Audio", Icons.Rounded.GraphicEq, audioOpen, "player_pill_audio", onSelectAudio),
        PlayerPillTab("Devices", Icons.Rounded.Devices, devicesOpen, "player_pill_devices", onSelectDevices)
    )
    if (material3Ui) {
        // Material 3 Expressive capsule bar
        Row(
            modifier = modifier
                .fillMaxWidth()
                .height(62.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f), CircleShape)
                .padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val bg by animateColorAsState(
                    targetValue = if (tab.selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    animationSpec = spring(
                        dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                    ),
                    label = "m3PlayerTabBg"
                )
                val fg by animateColorAsState(
                    targetValue = if (tab.selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(200),
                    label = "m3PlayerTabFg"
                )
                val iconScale by animateFloatAsState(
                    targetValue = if (tab.selected) 1.06f else 1f,
                    animationSpec = spring(
                        dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
                    ),
                    label = "m3PlayerTabScale"
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(bg, CircleShape)
                        .clickable(role = Role.Tab, onClick = tab.onClick)
                        .testTag(tab.testTag),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = fg,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer { scaleX = iconScale; scaleY = iconScale }
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        color = fg,
                        fontSize = 11.sp,
                        fontWeight = if (tab.selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
        }
    } else {
        // Glass UI (v65, reference layout): Devices on the left, a LYRICS pill in the middle, Queue on the right.
        // The Audio shortcut beside Queue was removed; Sound & EQ lives in Settings.
        // No glass panel and no ring behind these: they float straight on the player backdrop.
        val queueTab = tabs[0]
        val lyricsTab = tabs[1]
        val devicesTab = tabs[3]
        Row(
            modifier = modifier
                .fillMaxWidth()
                .height(52.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.Start) {
                PlayerGlassIconTab(devicesTab)
            }
            PlayerLyricsPill(lyricsTab)
            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                PlayerGlassIconTab(queueTab)
            }
        }
    }
}

@Composable
private fun PlayerGlassIconTab(tab: PlayerPillTab) {
    val fg by animateColorAsState(
        targetValue = if (tab.selected) playerInk else playerInk.copy(alpha = 0.55f),
        animationSpec = tween(180),
        label = "player_icon_tab_fg"
    )
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .clickable(role = Role.Tab, onClick = tab.onClick)
            .testTag(tab.testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = tab.label,
            tint = fg,
            modifier = Modifier.size(25.dp)
        )
    }
}

@Composable
private fun PlayerLyricsPill(tab: PlayerPillTab) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    // One spring drives everything (fill, text, chevron, size) so the pill morphs as a single smooth motion.
    val sel by animateFloatAsState(
        targetValue = if (tab.selected) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 260f),
        label = "player_lyrics_sel"
    )
    val press by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 520f),
        label = "player_lyrics_press"
    )
    Row(
        modifier = Modifier
            .graphicsLayer {
                val pop = press * (1f + 0.04f * sel)
                scaleX = pop
                scaleY = pop
            }
            .height(38.dp)
            .clip(CircleShape)
            .drawBehind { drawRect(playerInk.copy(alpha = 0.07f + 0.11f * sel)) }
            .clickable(interactionSource = source, indication = null, role = Role.Tab, onClick = tab.onClick)
            .padding(start = 12.dp + (2 * sel).dp, end = 16.dp + (2 * sel).dp)
            .testTag(tab.testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowUp,
            contentDescription = null,
            tint = playerInk.copy(alpha = 0.7f + 0.2f * sel),
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer { rotationZ = 180f * sel }
        )
        Text(
            text = "LYRICS",
            color = playerInk.copy(alpha = 0.78f + 0.22f * sel),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (1.4f + 0.5f * sel).sp,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun QuickAddToPlaylistDialog(
    track: TrackItem,
    savedPlaylists: List<SavedPlaylist>,
    onAddToPlaylist: ((String, TrackItem) -> Unit)?,
    onCreatePlaylistWithTrack: ((String, TrackItem) -> Unit)?,
    onDismiss: () -> Unit
) {
    var showNewPlaylist by remember { mutableStateOf(false) }
    if (showNewPlaylist) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewPlaylist = false },
            containerColor = com.example.ui.theme.Mx.slab,
            title = { Text("New playlist", color = com.example.ui.theme.Mx.ink, style = MaterialTheme.typography.headlineSmall) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist name") },
                    placeholder = { Text("Late Night Mix") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onCreatePlaylistWithTrack?.invoke(name.ifBlank { "My Playlist" }, track)
                    showNewPlaylist = false
                    onDismiss()
                }) { Text("Create & Add") }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylist = false }) { Text("Cancel") }
            }
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = com.example.ui.theme.Mx.slab,
        title = { Text("Add to playlist", color = com.example.ui.theme.Mx.ink, style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onCreatePlaylistWithTrack != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                            .clickable { showNewPlaylist = true }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.Add, null, tint = com.example.ui.theme.Mx.accentText)
                        Text("New playlist", color = com.example.ui.theme.Mx.ink, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (savedPlaylists.isEmpty()) {
                    Text(
                        text = "No playlists yet. Create one above to save this song.",
                        style = MaterialTheme.typography.bodySmall,
                        color = com.example.ui.theme.Mx.mist,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                } else {
                    savedPlaylists.forEach { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(com.example.ui.theme.Mx.slabHigh)
                                .clickable {
                                    onAddToPlaylist?.invoke(pl.id, track)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Filled.LibraryMusic, null, tint = com.example.ui.theme.Mx.mist)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pl.title, color = com.example.ui.theme.Mx.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee())
                                Text("${pl.tracks.size} songs", style = MaterialTheme.typography.bodySmall, color = com.example.ui.theme.Mx.mist)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickAudioSheet(
    track: TrackItem,
    playbackState: PlaybackState,
    userSettings: UserSettings,
    accentColor: Color,
    onUpdateSettings: ((UserSettings) -> UserSettings) -> Unit,
    onOpenSoundEq: () -> Unit,
    onShowSongInfo: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val audioSpec = formatPlayerAudioSpec(
        bitrateKbps = playbackState.audioBitrateKbps,
        sampleRateHz = playbackState.audioSampleRateHz,
        badge = playbackState.activeFormatBadge
    ).ifBlank { "Standard stream" }
    val presets = com.example.player.SoundEngine.presetNames
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = com.example.ui.components.frostedSlab(com.example.ui.theme.Mx.slab),
        contentColor = com.example.ui.theme.Mx.ink,
        shape = com.example.ui.theme.MxShape.sheet,
        dragHandle = { com.example.ui.theme.MxSheetHandle() }
    ) {
        com.example.ui.components.FrostedWindowBackdrop()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Audio", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = com.example.ui.theme.Mx.ink)
                    Text("${track.title} \u2022 $audioSpec", style = MaterialTheme.typography.bodySmall, color = com.example.ui.theme.Mx.mist, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee())
                }
                TextButton(onClick = onShowSongInfo) { Text("Song info") }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(com.example.ui.theme.Mx.slabHigh)
                    .clickable { onUpdateSettings { it.copy(soundOriginalQuality = !it.soundOriginalQuality) } }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Original Quality", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = com.example.ui.theme.Mx.ink)
                    Text("Temporarily bypass EQ, preamp & normalization", style = MaterialTheme.typography.bodySmall, color = com.example.ui.theme.Mx.mist)
                }
                Switch(
                    checked = userSettings.soundOriginalQuality,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(soundOriginalQuality = v) } }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(com.example.ui.theme.Mx.slabHigh)
                    .clickable { onUpdateSettings { it.copy(equalizerEnabled = !it.equalizerEnabled) } }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Equalizer", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = com.example.ui.theme.Mx.ink)
                    Text(if (userSettings.equalizerEnabled) userSettings.equalizerPreset else "Off", style = MaterialTheme.typography.bodySmall, color = com.example.ui.theme.Mx.mist)
                }
                Switch(
                    checked = userSettings.equalizerEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(equalizerEnabled = v) } }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { preset ->
                    val active = userSettings.equalizerPreset == preset && userSettings.equalizerEnabled
                    Surface(
                        onClick = { onUpdateSettings { it.copy(equalizerEnabled = true, equalizerPreset = preset) } },
                        shape = CircleShape,
                        color = if (active) accentColor.copy(alpha = 0.24f) else com.example.ui.theme.Mx.slabHigh,
                        border = BorderStroke(1.dp, if (active) accentColor else playerInk.copy(alpha = 0.10f))
                    ) {
                        Text(
                            text = preset,
                            color = if (active) accentColor else com.example.ui.theme.Mx.ink,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            Button(
                onClick = onOpenSoundEq,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                shape = CircleShape
            ) {
                Text("Open Sound & EQ settings")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickDevicesSheet(
    userSettings: UserSettings,
    accentColor: Color,
    onUpdateSettings: ((UserSettings) -> UserSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val route by com.example.player.dsp.OutputRouter.route.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = com.example.ui.components.frostedSlab(com.example.ui.theme.Mx.slab),
        contentColor = com.example.ui.theme.Mx.ink,
        shape = com.example.ui.theme.MxShape.sheet,
        dragHandle = { com.example.ui.theme.MxSheetHandle() }
    ) {
        com.example.ui.components.FrostedWindowBackdrop()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Devices", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = com.example.ui.theme.Mx.ink)
            Text(
                text = buildString {
                    append("Active output: ")
                    append(route.activeDeviceName ?: route.kind.label)
                    append(" \u2022 ")
                    append(
                        when (route.source) {
                            com.example.audio.eq.RouteDecision.Source.ANDROID_SELECTED -> "Android selected"
                            com.example.audio.eq.RouteDecision.Source.INFERRED -> "Detected output"
                            com.example.audio.eq.RouteDecision.Source.ASSUMED -> "Default speaker"
                        }
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = com.example.ui.theme.Mx.mist
            )

            val uniqueDevices = remember(route.connected) {
                route.connected.distinctBy { "${it.name}_${it.type}" }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uniqueDevices.forEach { dev ->
                    val isSelected = (route.activeDeviceName != null && dev.name == route.activeDeviceName) ||
                        (route.activeDeviceName == null && dev.kind == route.kind)
                    val icon = when {
                        dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> Icons.Rounded.BluetoothAudio
                        dev.type == AudioDeviceInfo.TYPE_USB_DEVICE || dev.type == 22 -> Icons.Rounded.Usb
                        dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> Icons.Rounded.Headphones
                        else -> Icons.Rounded.Speaker
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isSelected) accentColor.copy(alpha = 0.16f) else com.example.ui.theme.Mx.slabHigh)
                            .border(1.dp, if (isSelected) accentColor.copy(alpha = 0.55f) else Color.Transparent, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(icon, contentDescription = null, tint = if (isSelected) accentColor else com.example.ui.theme.Mx.ink)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(dev.name, color = com.example.ui.theme.Mx.ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee())
                            Text(dev.kind?.label ?: "Audio output", style = MaterialTheme.typography.bodySmall, color = com.example.ui.theme.Mx.mist)
                        }
                        if (isSelected) {
                            Icon(Icons.Filled.Check, contentDescription = "Active", tint = accentColor)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(com.example.ui.theme.Mx.slabHigh)
                    .clickable { onUpdateSettings { it.copy(eqAutoSwitch = !it.eqAutoSwitch) } }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-switch EQ per device", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = com.example.ui.theme.Mx.ink)
                    Text("Apply each output's saved EQ profile automatically", style = MaterialTheme.typography.bodySmall, color = com.example.ui.theme.Mx.mist)
                }
                Switch(
                    checked = userSettings.eqAutoSwitch,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(eqAutoSwitch = v) } }
                )
            }

            Button(
                onClick = {
                    val opened = runCatching {
                        context.startActivity(
                            Intent("com.android.settings.panel.action.MEDIA_OUTPUT")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.isSuccess || runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.isSuccess
                    if (opened) onDismiss()
                },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                shape = CircleShape
            ) {
                Text("Switch output device")
            }
        }
    }
}
