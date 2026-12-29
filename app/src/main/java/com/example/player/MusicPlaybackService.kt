package com.example.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import androidx.annotation.OptIn
import com.example.security.SafeLog
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity
import com.example.R
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale

/**
 * Immutable snapshot of the active Media3 [ExoPlayer] session state managed by [MusicPlaybackService].
 */
data class ServicePlaybackSnapshot(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val playbackState: Int = Player.STATE_IDLE,
    val currentMediaId: String? = null,
    val currentTitle: String = "",
    val currentArtist: String = "",
    val durationMs: Long = 0L,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffleModeEnabled: Boolean = false,
    val lastErrorCode: String? = null,
    val artworkUri: String? = null
)

/**
 * Wraps the default load control so "Playback start buffering" can raise the initial start target
 * (capped at 4 s). Limits come from [bufferProfileFor] (time AND byte caps, so hi-res streams stay bounded); an idle
 * crossfade standby deck additionally stops loading at its profile's standby cap, so two decks never both fill up.
 */
@OptIn(UnstableApi::class)
private class TunableLoadControl(lowRam: Boolean) : androidx.media3.exoplayer.DefaultLoadControl(
    androidx.media3.exoplayer.upstream.DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    // Media3 1.11 takes a second value for local files; both use the same setting, as before.
    bufferProfileFor(lowRam).minBufferMs,
    bufferProfileFor(lowRam).minBufferMs,
    bufferProfileFor(lowRam).maxBufferMs,
    bufferProfileFor(lowRam).maxBufferMs,
    /* bufferForPlaybackMs = */ 0,
    /* bufferForLocalPlaybackMs = */ 0,
    /* bufferForPlaybackAfterRebufferMs = */ 1_500,
    /* afterRebufferForLocalPlaybackMs = */ 1_500,
    bufferProfileFor(lowRam).targetBytes,
    /* prioritizeTimeOverSizeThresholds = */ true,
    /* prioritizeTimeForLocalPlayback = */ true,
    bufferProfileFor(lowRam).backBufferMs,
    /* retainBackBufferFromKeyframe = */ false
) {
    private val profile = bufferProfileFor(lowRam)

    /** True while this deck is the idle crossfade standby; flipped by the service on commit / clear. */
    @Volatile var standby = false

    override fun shouldContinueLoading(parameters: androidx.media3.exoplayer.LoadControl.Parameters): Boolean =
        !standbyShouldHoldLoading(standby, parameters.bufferedDurationUs, profile) && super.shouldContinueLoading(parameters)

    override fun shouldStartPlayback(parameters: androidx.media3.exoplayer.LoadControl.Parameters): Boolean {
        if (!super.shouldStartPlayback(parameters)) return false
        if (parameters.rebuffering) return true
        val wantMs = PlaybackTuning.startBufferMs.coerceAtMost(MAX_START_BUFFER_MS)
        if (wantMs <= 0) return true
        return parameters.bufferedDurationUs >= wantMs * 1_000L
    }

    private companion object {
        const val MAX_START_BUFFER_MS = 4_000
    }
}

@OptIn(UnstableApi::class)
private class FastFailLoadErrorHandlingPolicy :
    androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(3) {
    override fun getRetryDelayMsFor(
        loadErrorInfo: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
    ): Long {
        val http = (loadErrorInfo.exception as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)
            ?: (loadErrorInfo.exception.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)
        if (http != null && http.responseCode in intArrayOf(401, 403, 404, 410, 416)) {
            return C.TIME_UNSET
        }
        return super.getRetryDelayMsFor(loadErrorInfo).coerceAtMost(2_500L)
    }

    // Short signal drops are ridden out by the loader while the buffer keeps playing, instead of surfacing as an
    // error and a restart of the stream. Refused URLs still fail at once (TIME_UNSET above).
    override fun getMinimumLoadableRetryCount(dataType: Int): Int = 6
}

/** Longest a call / interruption is watched before giving up on automatic resume. */
private const val INTERRUPTION_WATCH_MAX_MS = 3L * 60L * 60L * 1000L

/** After a critical memory callback the standby deck stays released this long, then is rebuilt on the next crossfade. */
private const val STANDBY_BLOCK_MS = 60_000L

/**
 * Background Media3 [MediaSessionService] powered by dual [ExoPlayer] decks for zero-repetition
 * equal-power crossfade transitions.
 */
class MusicPlaybackService : MediaSessionService() {

    private var deckA: ExoPlayer? = null
    private var deckB: ExoPlayer? = null
    private var activeDeck: ExoPlayer? = null
    private var outgoingDeck: ExoPlayer? = null
    /** Per-deck id the native DSP processors report under; the first deck is 0 ([NativeStageTracker.DEFAULT_DECK]). */
    private val deckIds = HashMap<ExoPlayer, Int>()
    private var nextDeckId = 0

    private var mediaSession: MediaSession? = null
    private var artworkLoader: SquareArtworkBitmapLoader? = null
    private var soundBinder: SoundEngine.Binder? = null
    private var experimentalBinder: ExperimentalAudioEngine.Binder? = null

    @Volatile
    private var eventListener: CrossfadeDeckHost.Listener? = null

    // ---- Centralized single audio focus coordinator (never lets Deck B steal focus from Deck A)
    private var audioManager: AudioManager? = null
    private val focusCoordinator = AudioFocusCoordinator()
    @Volatile
    private var transientFocusPauseInProgress: Boolean = false
    private var focusRequest: Any? = null // android.media.AudioFocusRequest on API 26+
    private var noisyReceiverRegistered: Boolean = false

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                eventListener?.onAudioDuckChanged(1f)
                if (focusCoordinator.onFocusGain() && PlaybackTuning.resumeAfterInterruption) {
                    eventListener?.onFocusResumeRequested()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                if (PlaybackTuning.resumeAfterInterruption && isCallLikeAudioMode()) {
                    // Many phones report an incoming / running call as a PERMANENT loss. Treat it like a pause that
                    // ends with the call: remember we were playing and resume by ourselves afterwards.
                    val active = activeDeck
                    val wasPlaying = active?.isPlaying == true || active?.playWhenReady == true
                    focusCoordinator.onTransientFocusLoss(wasPlaying)
                    pauseForInterruption()
                    if (wasPlaying) startInterruptionWatch()
                } else {
                    focusCoordinator.onPermanentFocusLoss(::abandonAudioFocusPlatform)
                    pauseForInterruption()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val active = activeDeck
                val wasPlaying = active?.isPlaying == true || active?.playWhenReady == true
                focusCoordinator.onTransientFocusLoss(wasPlaying)
                pauseForInterruption()
                // a call is the one interruption whose end we can see: back it up in case no GAIN ever arrives
                if (wasPlaying && PlaybackTuning.resumeAfterInterruption && isCallLikeAudioMode()) startInterruptionWatch()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                eventListener?.onAudioDuckChanged(0.25f)
            }
        }
    }

    private fun pauseForInterruption() {
        transientFocusPauseInProgress = true
        try {
            eventListener?.onFocusPauseRequested()
        } finally {
            transientFocusPauseInProgress = false
        }
    }

    // ---- "Resume after calls": watches the phone's audio mode until the call / ringing is over
    private val interruptionHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var interruptionWatchActive = false
    private var interruptionWatchStartedAt = 0L

    private fun isCallLikeAudioMode(): Boolean {
        val mode = audioManager?.mode ?: return false
        return mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_RINGTONE ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mode == AudioManager.MODE_CALL_SCREENING)
    }

    private val interruptionPoll = object : Runnable {
        override fun run() {
            if (!interruptionWatchActive) return
            // user paused for real, another app took over for good, or it is hours later: stop watching
            val timedOut = android.os.SystemClock.elapsedRealtime() - interruptionWatchStartedAt > INTERRUPTION_WATCH_MAX_MS
            if (!PlaybackTuning.resumeAfterInterruption || !focusCoordinator.resumeOnFocusGain || timedOut) {
                interruptionWatchActive = false
                return
            }
            if (isCallLikeAudioMode()) {
                interruptionHandler.postDelayed(this, 1_000L)
                return
            }
            // the call is over
            interruptionWatchActive = false
            if (activeDeck?.isPlaying == true) {
                focusCoordinator.onFocusGain()   // already playing again (focus GAIN did it): just clear the flag
                return
            }
            if (requestAudioFocus()) {
                if (focusCoordinator.onFocusGain()) eventListener?.onFocusResumeRequested()
            }
            // DELAYED grant: the coordinator stays armed and the focus listener resumes on GAIN
        }
    }

    private fun startInterruptionWatch() {
        interruptionHandler.removeCallbacks(interruptionPoll)
        interruptionWatchActive = true
        interruptionWatchStartedAt = android.os.SystemClock.elapsedRealtime()
        // first look a little later: the call may need a moment to switch the audio mode
        interruptionHandler.postDelayed(interruptionPoll, 1_500L)
    }

    private fun stopInterruptionWatch() {
        interruptionWatchActive = false
        interruptionHandler.removeCallbacks(interruptionPoll)
    }

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                focusCoordinator.onExplicitPause(::abandonAudioFocusPlatform)
                eventListener?.onFocusPauseRequested()
            }
        }
    }

    /**
     * Requests focus. Returns true only when focus is held now. A delayed grant (API 26+, e.g. during a call)
     * returns false but arms transient auto-resume so playback starts once focus arrives.
     * One [android.media.AudioFocusRequest] is reused, so repeated requests never leak older ones.
     */
    private fun requestAudioFocus(): Boolean {
        val am = audioManager ?: return true
        return focusCoordinator.requestFocus {
            val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = (focusRequest as? android.media.AudioFocusRequest) ?: run {
                    val attrs = android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                    android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(attrs)
                        .setAcceptsDelayedFocusGain(true)
                        .setOnAudioFocusChangeListener(audioFocusListener)
                        .build()
                        .also { focusRequest = it }
                }
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    audioFocusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
            }
            when (result) {
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                    // A fresh grant sends no AUDIOFOCUS_GAIN callback, so clear any duck left over from before.
                    eventListener?.onAudioDuckChanged(1f)
                    AudioFocusCoordinator.RequestResult.GRANTED
                }
                AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> AudioFocusCoordinator.RequestResult.DELAYED
                else -> AudioFocusCoordinator.RequestResult.FAILED
            }
        }
    }

    private fun abandonAudioFocusPlatform() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            (focusRequest as? android.media.AudioFocusRequest)?.let { am.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(audioFocusListener)
        }
    }

    private fun abandonAudioFocus() {
        focusCoordinator.onExplicitPause(::abandonAudioFocusPlatform)
    }

    private val activeStateListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _servicePlaybackState.update { it.copy(isPlaying = isPlaying) }
            com.example.diagnostics.SessionMarker.noteActivity(
                this@MusicPlaybackService,
                playing = isPlaying,
                trackLoaded = _servicePlaybackState.value.currentMediaId != null,
            )
            com.example.widget.MixtapeWidgetProvider.updateAll(this@MusicPlaybackService)
            eventListener?.onActiveIsPlayingChanged(isPlaying)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = activeDeck ?: return
            _servicePlaybackState.update { current ->
                current.copy(
                    playbackState = playbackState,
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    durationMs = player.duration.takeIf { it > 0L } ?: current.durationMs,
                    lastErrorCode = if (playbackState == Player.STATE_READY) null else current.lastErrorCode
                )
            }
            com.example.widget.MixtapeWidgetProvider.updateAll(this@MusicPlaybackService)
            eventListener?.onActivePlaybackStateChanged(playbackState)
        }

        override fun onTracksChanged(tracks: Tracks) {
            val (kbps, hz, desc) = extractAudioFormat(tracks)
            if (kbps > 0 || hz > 0 || !desc.isNullOrBlank()) {
                eventListener?.onActiveAudioFormatChanged(kbps, hz, desc)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncServiceSnapshotFromActive(mediaItem)
            eventListener?.onActiveMediaItemTransition(mediaItem, reason)
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            _servicePlaybackState.update { it.copy(repeatMode = repeatMode) }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _servicePlaybackState.update { it.copy(shuffleModeEnabled = shuffleModeEnabled) }
        }

        override fun onPlayerError(error: PlaybackException) {
            SafeLog.w(TAG, "ExoPlayer playback error: ${error.errorCodeName}", error)
            _servicePlaybackState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    lastErrorCode = error.errorCodeName
                )
            }
            com.example.widget.MixtapeWidgetProvider.updateAll(this@MusicPlaybackService)
            eventListener?.onActivePlayerError(error)
        }
    }

    private val outgoingTailListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                eventListener?.onOutgoingEndedOrError()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            SafeLog.w(TAG, "Outgoing crossfade deck error (ignored for active): ${error.errorCodeName}")
            eventListener?.onOutgoingEndedOrError()
        }
    }

    private fun syncServiceSnapshotFromActive(mediaItem: MediaItem?) {
        val player = activeDeck
        val metadata = mediaItem?.mediaMetadata
        _servicePlaybackState.update { current ->
            current.copy(
                isPlaying = player?.isPlaying ?: current.isPlaying,
                isBuffering = player?.playbackState == Player.STATE_BUFFERING,
                playbackState = player?.playbackState ?: current.playbackState,
                currentMediaId = mediaItem?.mediaId,
                currentTitle = metadata?.title?.toString().orEmpty(),
                currentArtist = metadata?.artist?.toString().orEmpty(),
                durationMs = player?.duration?.takeIf { it > 0L } ?: current.durationMs,
                lastErrorCode = null,
                artworkUri = metadata?.artworkUri?.toString()
            )
        }
        com.example.widget.MixtapeWidgetProvider.updateAll(this@MusicPlaybackService)
    }

    private fun standbyDeckOrNull(): ExoPlayer? {
        val active = activeDeck ?: return null
        return if (active === deckA) deckB else deckA
    }

    /**
     * The deck already holds exactly this item (same id and same URI, so the same stream URL and cache key) and is
     * not in an error / idle state: its media source, buffered data and cache read position can simply be reused.
     */
    private fun isSameLoadedItem(player: ExoPlayer, item: MediaItem): Boolean {
        val cur = player.currentMediaItem ?: return false
        return player.mediaItemCount == 1 &&
            player.playerError == null &&
            player.playbackState != Player.STATE_IDLE &&
            cur.mediaId == item.mediaId &&
            cur.localConfiguration?.uri == item.localConfiguration?.uri
    }

    private fun deckState(p: ExoPlayer?): String =
        if (p == null) "none" else "state=${p.playbackState} playWhenReady=${p.playWhenReady} bufferedMs=${p.totalBufferedDuration}"

    /** Live values for diagnostics. Main-thread read; called from [PlaybackDiagnostics.live]. */
    private fun liveDiagnostics(): PlaybackDiagnostics.Live {
        val a = activeDeck
        return PlaybackDiagnostics.Live(
            bufferedDurationMs = a?.totalBufferedDuration ?: 0L,
            activeDeck = deckState(a),
            standbyDeck = deckState(standbyDeckOrNull()),
            outgoingDeck = deckState(outgoingDeck)
        )
    }

    /** Set by [onTrimMemory]: no standby deck is built or kept until this time. Crossfade falls back to a normal skip. */
    @Volatile private var standbyBlockedUntilMs = 0L

    private fun standbyBlocked() = android.os.SystemClock.elapsedRealtime() < standbyBlockedUntilMs

    /** Frees the idle deck. The active / outgoing deck and the session are never touched. Main thread only. */
    private fun releaseStandbyDeck(reason: String) {
        val standby = standbyDeckOrNull() ?: return
        if (standby === activeDeck || standby === outgoingDeck) return
        // active / outgoing decks never get here, so an audible deck can never lose its effects through this path
        soundBinder?.detachDeck(standby)
        experimentalBinder?.detachDeck(standby)
        deckIds.remove(standby)
        runCatching { standby.release() }
        djFilters.remove(standby)
        loadControls.remove(standby)
        if (standby === deckA) deckA = null else deckB = null
        PlaybackDiagnostics.recordLifecycle("standby_released reason=$reason")
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        PlaybackDiagnostics.recordLifecycle("trim_memory level=$level playing=${activeDeck?.isPlaying}")
        // 15 = RUNNING_CRITICAL; 20 (UI_HIDDEN) is not pressure, 40+ are background levels
        if (level != android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL &&
            level < android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        ) return
        standbyBlockedUntilMs = android.os.SystemClock.elapsedRealtime() + STANDBY_BLOCK_MS
        artworkLoader?.trim()
        releaseStandbyDeck("trim_$level")
    }

    override fun onLowMemory() {
        super.onLowMemory()
        PlaybackDiagnostics.recordLifecycle("low_memory")
        standbyBlockedUntilMs = android.os.SystemClock.elapsedRealtime() + STANDBY_BLOCK_MS
        artworkLoader?.trim()
        releaseStandbyDeck("low_memory")
    }

    private fun ensureStandbyDeck(): ExoPlayer {
        standbyDeckOrNull()?.let { return it }
        PlaybackDiagnostics.recordLifecycle("standby_created")
        val created = buildExoPlayer(standby = true)
        // The standby deck's audio session gets its platform effects NOW, long before a crossfade can make it audible.
        soundBinder?.attachDeck(created, deckIds[created] ?: NativeStageTracker.DEFAULT_DECK)
        experimentalBinder?.attachDeck(created)
        if (activeDeck === deckA) {
            deckB = created
        } else {
            deckA = created
        }
        return created
    }

    private val dualDeckHost = object : CrossfadeDeckHost {
        override val activeDeckId: Int get() = activeDeck?.let { deckIds[it] } ?: NativeStageTracker.DEFAULT_DECK
        override val standbyDeckId: Int? get() = standbyDeckOrNull()?.let { deckIds[it] }
        override val activeMediaId: String?
            get() = runOnMainSync { activeDeck?.currentMediaItem?.mediaId }

        override val activePositionMs: Long
            get() = runOnMainSync { activeDeck?.currentPosition?.coerceAtLeast(0L) ?: 0L }

        override val activeDurationMs: Long
            get() = runOnMainSync { activeDeck?.duration?.takeIf { it > 0L } ?: 0L }

        override val activeIsPlaying: Boolean
            get() = runOnMainSync { activeDeck?.isPlaying == true }

        override val activePlayWhenReady: Boolean
            get() = runOnMainSync { activeDeck?.playWhenReady == true }

        override val activePlaybackState: Int
            get() = runOnMainSync { activeDeck?.playbackState ?: Player.STATE_IDLE }

        override fun setActiveVolume(volume: Float) {
            runOnMainSync { activeDeck?.volume = volume.coerceIn(0f, 1f) }
        }

        override fun setOutgoingVolume(volume: Float) {
            runOnMainSync { outgoingDeck?.volume = volume.coerceIn(0f, 1f) }
        }

        override fun setPlaybackParameters(params: PlaybackParameters) {
            runOnMainSync {
                activeDeck?.let { if (it.playbackParameters != params) it.playbackParameters = params }
                outgoingDeck?.let { if (it.playbackParameters != params) it.playbackParameters = params }
            }
        }

        override fun setRepeatMode(repeatMode: Int) {
            runOnMainSync { activeDeck?.repeatMode = repeatMode }
        }

        override fun playActive() {
            runOnMainSync {
                val player = activeDeck ?: return@runOnMainSync
                if (!requestAudioFocus()) {
                    // Denied or delayed: do not start without focus. A delayed grant resumes via the focus listener.
                    pauseForInterruption()
                    return@runOnMainSync
                }
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0L)
                } else if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
                    player.prepare()
                }
                player.play()
            }
        }

        override fun pauseActive() {
            runOnMainSync {
                activeDeck?.pause()
                if (!transientFocusPauseInProgress) abandonAudioFocus()
            }
        }

        override fun seekActive(positionMs: Long) {
            runOnMainSync { activeDeck?.seekTo(positionMs.coerceAtLeast(0L)) }
        }

        override fun loadAndPlayOnActive(item: MediaItem, startPositionMs: Long) {
            runOnMainSync {
                val player = activeDeck ?: return@runOnMainSync
                val hasFocus = requestAudioFocus()
                if (startPositionMs > 0L) {
                    player.setMediaItem(item, startPositionMs)
                } else {
                    player.setMediaItem(item)
                }
                player.prepare()
                // Prepare either way (so a delayed focus grant resumes instantly) but only play while holding focus.
                if (hasFocus) player.play() else pauseForInterruption()
            }
        }

        override fun loadPausedOnActive(item: MediaItem, startPositionMs: Long) {
            runOnMainSync {
                val player = activeDeck ?: return@runOnMainSync
                // Paused + prepared: the data source opens and the buffer fills now, so Play later is instant.
                // No audio focus is requested here: nothing is audible until the user presses Play.
                player.playWhenReady = false
                if (startPositionMs > 0L) {
                    player.setMediaItem(item, startPositionMs)
                } else {
                    player.setMediaItem(item)
                }
                player.prepare()
            }
        }

        override fun stopAndClearActive() {
            runOnMainSync {
                activeDeck?.let {
                    it.stop()
                    it.clearMediaItems()
                }
                abandonAudioFocus()
            }
        }

        override fun addGaplessNextItem(item: MediaItem) {
            runOnMainSync {
                val player = activeDeck ?: return@runOnMainSync
                trimToCurrentItem()
                if (player.mediaItemCount == 1 && player.getMediaItemAt(0).mediaId != item.mediaId) {
                    player.addMediaItem(item)
                }
            }
        }

        override fun clearGaplessNextItems() {
            runOnMainSync {
                val player = activeDeck ?: return@runOnMainSync
                val cur = player.currentMediaItemIndex
                if (cur >= 0 && player.mediaItemCount > cur + 1) {
                    player.removeMediaItems(cur + 1, player.mediaItemCount)
                }
            }
        }

        override fun trimToCurrentItem() {
            runOnMainSync {
                val player = activeDeck ?: return@runOnMainSync
                val cur = player.currentMediaItemIndex
                if (cur < 0 || player.mediaItemCount <= 1) return@runOnMainSync
                if (cur + 1 < player.mediaItemCount) {
                    player.removeMediaItems(cur + 1, player.mediaItemCount)
                }
                if (cur > 0) {
                    player.removeMediaItems(0, cur)
                }
            }
        }

        override fun seekToGaplessNext(): Boolean {
            return runOnMainSync {
                val player = activeDeck ?: return@runOnMainSync false
                if (outgoingDeck != null) return@runOnMainSync false
                val cur = player.currentMediaItemIndex
                if (cur >= 0 && cur + 1 < player.mediaItemCount) {
                    val hasFocus = requestAudioFocus()
                    player.seekTo(cur + 1, 0L)
                    if (hasFocus) player.play() else pauseForInterruption()
                    true
                } else {
                    false
                }
            }
        }

        override suspend fun prepareStandby(
            item: MediaItem,
            playbackParameters: PlaybackParameters,
            timeoutMs: Long
        ): Boolean = withContext(Dispatchers.Main.immediate) {
            if (outgoingDeck != null) return@withContext false
            if (standbyBlocked()) return@withContext false   // memory pressure: skip crossfade, keep the active deck
            val standby = ensureStandbyDeck()
            if (standby === activeDeck) return@withContext false

            val readySignal = CompletableDeferred<Boolean>()
            val prepListener = object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY && !readySignal.isCompleted) {
                        readySignal.complete(true)
                    } else if (playbackState == Player.STATE_ENDED && !readySignal.isCompleted) {
                        readySignal.complete(false)
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (!readySignal.isCompleted) readySignal.complete(false)
                }
            }
            standby.addListener(prepListener)
            try {
                standby.stop()
                standby.clearMediaItems()
                standby.volume = 0f
                standby.repeatMode = Player.REPEAT_MODE_OFF
                standby.playbackParameters = playbackParameters
                standby.playWhenReady = false
                standby.setMediaItem(item, 0L)
                standby.prepare()

                val ready = withTimeoutOrNull(timeoutMs) { readySignal.await() } == true
                if (!ready || standby.currentMediaItem?.mediaId != item.mediaId) {
                    runCatching {
                        standby.stop()
                        standby.clearMediaItems()
                    }
                    false
                } else {
                    true
                }
            } finally {
                standby.removeListener(prepListener)
            }
        }

        override fun isStandbyReady(mediaId: String): Boolean {
            return runOnMainSync {
                if (outgoingDeck != null) return@runOnMainSync false
                val standby = standbyDeckOrNull() ?: return@runOnMainSync false
                if (standby === activeDeck) return@runOnMainSync false
                standby.playbackState == Player.STATE_READY &&
                    standby.currentMediaItem?.mediaId == mediaId
            }
        }

        override fun commitStandbyToActive(expectedMediaId: String): CrossfadeCommitResult? {
            return runOnMainSync {
                val prevActive = activeDeck ?: return@runOnMainSync null
                val incoming = standbyDeckOrNull() ?: return@runOnMainSync null
                if (incoming === prevActive || outgoingDeck != null) return@runOnMainSync null
                if (incoming.playbackState != Player.STATE_READY ||
                    incoming.currentMediaItem?.mediaId != expectedMediaId
                ) {
                    return@runOnMainSync null
                }

                requestAudioFocus()
                // Move active listener & audio bindings cleanly from prevActive -> incoming.
                prevActive.removeListener(activeStateListener)
                prevActive.addListener(outgoingTailListener)

                loadControls[incoming]?.standby = false   // now the active deck: buffer to the full profile
                incoming.volume = 0f
                incoming.repeatMode = Player.REPEAT_MODE_OFF
                incoming.playbackParameters = prevActive.playbackParameters
                incoming.addListener(activeStateListener)
                incoming.play()

                outgoingDeck = prevActive
                activeDeck = incoming
                // the audible stream changed: the global gain owner now follows the incoming deck's own native stage
                SoundEngine.setActiveDeck(deckIds[incoming] ?: NativeStageTracker.DEFAULT_DECK)

                soundBinder?.rebindPlayer(incoming)
                experimentalBinder?.rebindPlayer(incoming)
                com.example.integrations.discord.DiscordPresence.attach(incoming)
                mediaSession?.player = QueueAwarePlayer(incoming)
                syncServiceSnapshotFromActive(incoming.currentMediaItem)

                val (kbps, hz, desc) = extractAudioFormat(incoming.currentTracks)
                val dur = incoming.duration.takeIf { it > 0L } ?: 0L
                CrossfadeCommitResult(
                    durationMs = dur,
                    bitrateKbps = kbps,
                    sampleRateHz = hz,
                    formatDescription = desc
                )
            }
        }

        override fun pauseBothDecks() {
            runOnMainSync {
                activeDeck?.pause()
                outgoingDeck?.pause()
                if (!transientFocusPauseInProgress) abandonAudioFocus()
            }
        }

        override fun resumeBothDecks() {
            runOnMainSync {
                requestAudioFocus()
                outgoingDeck?.takeIf { it.playbackState != Player.STATE_ENDED && it.playbackState != Player.STATE_IDLE }?.play()
                activeDeck?.play()
            }
        }

        override fun stopAndClearOutgoing() {
            runOnMainSync {
                val out = outgoingDeck ?: return@runOnMainSync
                outgoingDeck = null
                loadControls[out]?.standby = true         // idle again: capped buffering until it is next needed
                out.removeListener(outgoingTailListener)
                runCatching {
                    out.volume = 0f
                    out.stop()
                    out.clearMediaItems()
                }
            }
        }

        override fun clearStandby() {
            runOnMainSync {
                val standby = standbyDeckOrNull() ?: return@runOnMainSync
                if (standby === outgoingDeck || standby === activeDeck) return@runOnMainSync
                if (standbyBlocked()) { releaseStandbyDeck("clear_under_pressure"); return@runOnMainSync }
                runCatching {
                    standby.volume = 0f
                    standby.stop()
                    standby.clearMediaItems()
                }
            }
        }

        override fun releaseStandby(reason: String) {
            runOnMainSync { releaseStandbyDeck(reason) }
        }

        override fun tryReuseLoaded(item: MediaItem, startPositionMs: Long, startPaused: Boolean): Boolean {
            return runOnMainSync {
                val player = activeDeck ?: return@runOnMainSync false
                if (outgoingDeck != null || !isSameLoadedItem(player, item)) return@runOnMainSync false
                if (startPaused) {
                    player.playWhenReady = false
                } else if (!requestAudioFocus()) {
                    pauseForInterruption()
                    return@runOnMainSync true   // loaded and kept; a delayed focus grant resumes it
                }
                player.seekTo(startPositionMs.coerceAtLeast(0L))
                if (!startPaused) player.play()
                PlaybackDiagnostics.recordLifecycle("deck_item_reused paused=$startPaused state=${player.playbackState}")
                true
            }
        }

        override fun setEventListener(listener: CrossfadeDeckHost.Listener?) {
            eventListener = listener
        }

        @OptIn(UnstableApi::class)
        override fun setDjFilters(outgoing: DjFilterSpec?, incoming: DjFilterSpec?) {
            runOnMainSync {
                if (outgoing == null && incoming == null) {
                    djFilters.values.forEach { it.bypass() }
                    return@runOnMainSync
                }
                outgoingDeck?.let { djFilters[it] }?.apply(outgoing)
                activeDeck?.let { djFilters[it] }?.apply(incoming)
            }
        }
    }

    /** One load control per deck, so a deck's standby / active role can change its buffering without a rebuild. */
    private val loadControls = java.util.IdentityHashMap<ExoPlayer, TunableLoadControl>()

    /** One DJ filter per deck (each ExoPlayer owns its own audio sink, so each needs its own processor). */
    private val djFilters = java.util.IdentityHashMap<ExoPlayer, DjFilterAudioProcessor>()

    private val notificationActions by lazy { com.example.player.notification.NotificationActionController(application) }

    /** Stay foreground while a song is loaded, even paused, so Android is far less likely to kill the player. */
    @OptIn(UnstableApi::class)
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        super.onUpdateNotification(session, startInForegroundRequired || session.player.mediaItemCount > 0)
    }

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            return notificationActions.connectionResult(session, controller)
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: androidx.media3.session.SessionCommand,
            args: android.os.Bundle
        ): ListenableFuture<androidx.media3.session.SessionResult> {
            return notificationActions.handle(session, controller, customCommand)
        }

        // Media button / headset press after Android killed the service. The OS started us with startForegroundService,
        // and Media3 only goes foreground once it has items, so promote the service ourselves right away (otherwise the
        // OS kills the process with ForegroundServiceDidNotStartInTimeException). The controller then restores its saved
        // session and starts it; Media3's own notification replaces this one (same id). With nothing to resume, leave.
        @OptIn(UnstableApi::class)
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            promoteForResume()
            val started = runCatching {
                PulseServices.playerController(application).resumeSavedSessionAndPlay { ok ->
                    if (!ok) leaveForegroundIfIdle()
                }
            }
            if (started.isFailure) leaveForegroundIfIdle()
            return Futures.immediateFailedFuture(UnsupportedOperationException("resumed by PulsePlayerController"))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolvedItems = mediaItems.map { item ->
                if (item.localConfiguration != null) {
                    item
                } else {
                    item.buildUpon()
                        .setUri(item.requestMetadata.mediaUri)
                        .build()
                }
            }.toMutableList()
            return Futures.immediateFuture(resolvedItems)
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        PlaybackDiagnostics.recordLifecycle("service_create")
        PlaybackTuning.restore(this)
        PlaybackTuning.beginPlayerLifetime()   // 32-bit output is fixed for this service's lifetime (see PlaybackTuning)
        AudioCache.preInit(this)   // open the disk cache off the main thread, before the first track needs it
        ensurePlaybackNotificationChannel()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        ContextCompat.registerReceiver(
            this,
            becomingNoisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        noisyReceiverRegistered = true

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(NOTIFICATION_CHANNEL_ID)
            .setChannelName(R.string.playback_channel_name)
            .setNotificationId(NOTIFICATION_ID)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_stat_mixtape)
            }
        setMediaNotificationProvider(notificationProvider)

        setListener(object : Listener {
            override fun onForegroundServiceStartNotAllowedException() {
                PlaybackDiagnostics.recordLifecycle("foreground_start_not_allowed")
                SafeLog.w(TAG, "Foreground service promotion blocked by OS; continuing gracefully.")
            }
        })

        val primary = buildExoPlayer()
        primary.addListener(activeStateListener)
        deckA = primary
        activeDeck = primary
        SoundEngine.setActiveDeck(deckIds[primary] ?: NativeStageTracker.DEFAULT_DECK)

        soundBinder = SoundEngine.Binder(this, primary)
        experimentalBinder = ExperimentalAudioEngine.Binder(this, primary)
        com.example.integrations.discord.DiscordPresence.attach(primary)

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val loader = SquareArtworkBitmapLoader(this).also { artworkLoader = it }
        mediaSession = MediaSession.Builder(this, QueueAwarePlayer(primary))
            .setId(MEDIA_SESSION_ID)
            .setBitmapLoader(loader)
            .setCallback(sessionCallback)
            .setSessionActivity(sessionActivityPendingIntent)
            .build()

        PlaybackDiagnostics.liveProvider = { runOnMainSync { liveDiagnostics() } }
        PlaybackBridge.deckHost = dualDeckHost
        PlaybackBridge.onDeckHostAttached?.invoke(dualDeckHost)
        mediaSession?.let { notificationActions.attach(it) }
    }

    /**
     * Wraps the active [ExoPlayer] for [MediaSession]:
     * - Advertises Next / Previous for notification, lock screen, Bluetooth, and Android Auto via [PlaybackBridge].
     * - Coordinates external pause/play/seek (lock screen, headset) with any ongoing crossfade so both decks stay in sync.
     */
    @OptIn(UnstableApi::class)
    private inner class QueueAwarePlayer(player: Player) : androidx.media3.common.ForwardingPlayer(player) {
        private val queueCommands = intArrayOf(
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
        )

        override fun getAvailableCommands(): Player.Commands =
            super.getAvailableCommands().buildUpon().addAll(*queueCommands).build()

        override fun isCommandAvailable(command: Int): Boolean =
            command in queueCommands || super.isCommandAvailable(command)

        override fun hasNextMediaItem(): Boolean = true
        override fun hasPreviousMediaItem(): Boolean = true

        override fun play() {
            if (outgoingDeck != null) {
                eventListener?.onFocusResumeRequested()
            } else if (requestAudioFocus()) {
                super.play()
            } else {
                pauseForInterruption()   // denied / delayed: stay paused, UI shows paused
            }
        }

        override fun pause() {
            if (outgoingDeck != null) {
                eventListener?.onFocusPauseRequested()
            } else {
                super.pause()
            }
            if (!transientFocusPauseInProgress) abandonAudioFocus()
        }

        override fun setPlayWhenReady(playWhenReady: Boolean) {
            if (outgoingDeck != null) {
                if (playWhenReady) eventListener?.onFocusResumeRequested()
                else {
                    eventListener?.onFocusPauseRequested()
                    if (!transientFocusPauseInProgress) abandonAudioFocus()
                }
            } else {
                if (playWhenReady && !requestAudioFocus()) {
                    pauseForInterruption()
                    return
                }
                super.setPlayWhenReady(playWhenReady)
                if (!playWhenReady && !transientFocusPauseInProgress) abandonAudioFocus()
            }
        }

        override fun seekTo(positionMs: Long) {
            if (outgoingDeck != null) {
                eventListener?.onOutgoingEndedOrError()
            }
            super.seekTo(positionMs)
        }

        override fun seekToNext() = doNext()
        override fun seekToNextMediaItem() = doNext()
        override fun seekToPrevious() = doPrevious()
        override fun seekToPreviousMediaItem() = doPrevious()

        private fun doNext() { PlaybackBridge.onSkipNext?.invoke() ?: super.seekToNext() }
        private fun doPrevious() { PlaybackBridge.onSkipPrevious?.invoke() ?: super.seekToPrevious() }
    }

    /**
     * Media3 drops a cold-start headset-hook / play key ("Ignored unrecognized media button intent") instead of calling
     * onPlaybackResumption, so with nothing loaded those presses resume the saved session here. Every other press, and
     * any press while a song is loaded, goes to Media3 unchanged.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == Intent.ACTION_MEDIA_BUTTON && (activeDeck?.mediaItemCount ?: 0) == 0) {
            val key = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, android.view.KeyEvent::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
            }
            if (key != null && (key.keyCode == android.view.KeyEvent.KEYCODE_HEADSETHOOK || key.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_PLAY)) {
                promoteForResume()          // every startForegroundService must reach startForeground, for key-up too
                if (key.action == android.view.KeyEvent.ACTION_DOWN) {
                    val started = runCatching {
                        PulseServices.playerController(application).resumeSavedSessionAndPlay { ok -> if (!ok) leaveForegroundIfIdle() }
                    }
                    if (started.isFailure) leaveForegroundIfIdle()
                } else {
                    // a lone key-up must not leave the placeholder notification behind if nothing started
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ leaveForegroundIfIdle() }, 8_000L)
                }
                return START_NOT_STICKY
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun promoteForResume() {
        runCatching {
            val notification = androidx.core.app.NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_mixtape)
                .setContentTitle(getString(R.string.app_name))
                .setOngoing(true)
                .setCategory(androidx.core.app.NotificationCompat.CATEGORY_TRANSPORT)
                .build()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { PlaybackDiagnostics.recordLifecycle("resume_promote_failed ${it.javaClass.simpleName}") }
    }

    private fun leaveForegroundIfIdle() {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (activeDeck?.isPlaying != true) {
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                stopSelf()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    /**
     * The user swiped the app away from Recents: playback always stops, whatever "Background playback" says (that
     * setting only decides what happens when the app is merely left or the screen locks, see
     * [com.example.player.PulsePlayerController.onAppBackgrounded]). The position is already saved by the controller
     * when playback stops, so "Resume last song" still works on the next start.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val active = activeDeck
        PlaybackDiagnostics.recordLifecycle(
            "task_removed playing=${active?.isPlaying} playWhenReady=${active?.playWhenReady} " +
                "bg=${PlaybackTuning.backgroundPlayback} -> stopping"
        )
        stopInterruptionWatch()
        pauseForInterruption()
        // a crossfade may be mid-flight: silence both decks, not just the active one
        runCatching { deckA?.pause() }
        runCatching { deckB?.pause() }
        abandonAudioFocus()
        pauseAllPlayersAndStopSelf()
    }

    @OptIn(UnstableApi::class)
    override fun onDestroy() {
        PlaybackDiagnostics.recordLifecycle("service_destroy")
        notificationActions.release()
        artworkLoader?.trim()
        artworkLoader = null
        PlaybackTuning.endPlayerLifetime()
        stopInterruptionWatch()
        PlaybackDiagnostics.liveProvider = null
        PlaybackBridge.deckHost = null
        eventListener = null
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(becomingNoisyReceiver) }
            noisyReceiverRegistered = false
        }
        abandonAudioFocus()

        com.example.integrations.discord.DiscordPresence.detach()
        experimentalBinder?.release()
        experimentalBinder = null
        soundBinder?.release()
        soundBinder = null
        clearListener()

        deckA?.removeListener(activeStateListener)
        deckA?.removeListener(outgoingTailListener)
        deckB?.removeListener(activeStateListener)
        deckB?.removeListener(outgoingTailListener)

        mediaSession?.run {
            release()
            mediaSession = null
        }
        runCatching { deckA?.release() }
        runCatching { deckB?.release() }
        djFilters.clear()
        loadControls.clear()
        deckA = null
        deckB = null
        activeDeck = null
        outgoingDeck = null

        _servicePlaybackState.value = ServicePlaybackSnapshot()
        com.example.widget.MixtapeWidgetProvider.updateAll(this@MusicPlaybackService)
        super.onDestroy()
    }

    @OptIn(UnstableApi::class)
    private fun buildExoPlayer(standby: Boolean = false): ExoPlayer {
        val initStartMs = android.os.SystemClock.elapsedRealtime()
        val compositeFactory = PulseMediaDataSourceFactory(
            AudioCache.lazyCachedFactory(this),
            androidx.media3.datasource.DefaultDataSource.Factory(this)
        )

        val loadControl = TunableLoadControl(com.example.ui.theme.DevicePerformanceTier.isLowRamDevice(this))
            .also { it.standby = standby }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val djFilter = DjFilterAudioProcessor()
        val deckId = nextDeckId++
        val renderers = com.example.player.dsp.NativeDspRenderersFactory(this, djFilter, deckId)
            .setEnableDecoderFallback(true)
            .setEnableAudioFloatOutput(PlaybackTuning.activeFloatOutput ?: PlaybackTuning.floatOutput)

        return ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    compositeFactory,
                    HiResExtractorsFactory(androidx.media3.extractor.DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true))
                )
                    .setLoadErrorHandlingPolicy(FastFailLoadErrorHandlingPolicy())
            )
            .setLoadControl(loadControl)
            // Focus is coordinated centrally across both decks by MusicPlaybackService.
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
            .setHandleAudioBecomingNoisy(false)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .apply {
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                    .build()
                djFilters[this] = djFilter
                deckIds[this] = deckId
                loadControls[this] = loadControl
                addAnalyticsListener(PlaybackDiagnosticsListener(isDeckActive = { this === activeDeck }))
                PlaybackDiagnostics.recordPlayerInit(android.os.SystemClock.elapsedRealtime() - initStartMs)
            }
    }

    private fun ensurePlaybackNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            getString(R.string.playback_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.playback_channel_description)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    @OptIn(UnstableApi::class)
    private class PulseMediaDataSourceFactory(
        private val httpFactory: DataSource.Factory,
        private val localFactory: DataSource.Factory
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            PulseMediaDataSource(httpFactory.createDataSource(), localFactory)
    }

    @OptIn(UnstableApi::class)
    private class PulseMediaDataSource(
        private val httpDataSource: DataSource,
        private val localFactory: DataSource.Factory
    ) : DataSource {

        private var activeSource: DataSource? = null
        private val listeners = mutableListOf<TransferListener>()

        override fun addTransferListener(transferListener: TransferListener) {
            listeners.add(transferListener)
            httpDataSource.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val uriString = dataSpec.uri.toString()
            if (dataSpec.uri.scheme == DashManifestRegistry.SCHEME) {
                val bytes = DashManifestRegistry.getBytes(uriString)
                    ?: throw IOException("Synthetic DASH manifest not found for $uriString")
                val memorySource = ByteArrayDataSource(bytes)
                listeners.forEach { memorySource.addTransferListener(it) }
                activeSource = memorySource
                return memorySource.open(dataSpec)
            }
            val scheme = dataSpec.uri.scheme
            if (scheme == "file" || scheme == "content" || scheme == "android.resource" || scheme.isNullOrEmpty()) {
                val local = localFactory.createDataSource()
                listeners.forEach { local.addTransferListener(it) }
                activeSource = local
                return local.open(dataSpec)
            }
            activeSource = httpDataSource
            return httpDataSource.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val source = activeSource ?: return C.RESULT_END_OF_INPUT
            return source.read(buffer, offset, length)
        }

        override fun getUri() = activeSource?.uri

        override fun getResponseHeaders(): Map<String, List<String>> {
            return activeSource?.responseHeaders ?: emptyMap()
        }

        override fun close() {
            activeSource?.close()
            activeSource = null
        }
    }

    companion object {
        private const val TAG = "MusicPlaybackService"
        private const val MEDIA_SESSION_ID = "pulsetube_media_session"
        private const val NOTIFICATION_CHANNEL_ID = "pulsetube_playback_channel"
        private const val NOTIFICATION_ID = 1001

        private val _servicePlaybackState = MutableStateFlow(ServicePlaybackSnapshot())
        val servicePlaybackState: StateFlow<ServicePlaybackSnapshot> = _servicePlaybackState.asStateFlow()

        @OptIn(UnstableApi::class)
        internal fun extractAudioFormat(tracks: Tracks): Triple<Int, Int, String?> {
            val group = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                ?: return Triple(0, 0, null)
            if (group.length == 0) return Triple(0, 0, null)
            val f = group.getTrackFormat(0)
            val bps = f.averageBitrate.takeIf { it > 0 } ?: f.bitrate.takeIf { it > 0 } ?: 0
            val kbps = if (bps > 0) (bps / 1000).coerceAtLeast(1) else 0
            val hz = f.sampleRate.takeIf { it > 0 } ?: 0
            val desc = describeFormat(f)
            return Triple(kbps, hz, desc)
        }

        @OptIn(UnstableApi::class)
        private fun describeFormat(f: Format): String {
            val mime = f.sampleMimeType.orEmpty().lowercase(Locale.US)
            val codec = when {
                mime.contains("eac3-joc") -> "DOLBY ATMOS"
                mime.contains("eac3") || mime.contains("ec-3") -> "E-AC-3"
                mime.contains("flac") -> "FLAC"
                mime.contains("alac") -> "ALAC"
                mime.contains("mp4a") || mime.contains("aac") -> "AAC"
                mime.contains("mpeg") -> "MP3"
                mime.contains("opus") -> "OPUS"
                mime.contains("vorbis") -> "VORBIS"
                mime.contains("raw") || mime.contains("wav") -> "WAV"
                else -> mime.substringAfter('/').uppercase(Locale.US).ifBlank { "AUDIO" }
            }
            val lossless = codec == "FLAC" || codec == "ALAC" || codec == "WAV"
            val bits = when (f.pcmEncoding) {
                C.ENCODING_PCM_16BIT -> 16
                C.ENCODING_PCM_24BIT -> 24
                C.ENCODING_PCM_32BIT -> 32
                else -> 0
            }
            val parts = ArrayList<String>()
            parts += codec
            if (bits > 0) parts += "$bits-bit"
            if (f.sampleRate > 0) {
                val khz = if (f.sampleRate % 1000 == 0) "${f.sampleRate / 1000}" else String.format(Locale.US, "%.1f", f.sampleRate / 1000f)
                parts += "$khz kHz"
            }
            if (f.channelCount > 2) parts += "${f.channelCount}ch"
            val bps = f.averageBitrate.takeIf { it > 0 } ?: f.bitrate.takeIf { it > 0 } ?: 0
            if (bps > 0) parts += "${bps / 1000} kbps"
            if (lossless) parts += if (f.sampleRate > 48_000 || bits > 16) "HI-RES LOSSLESS" else "LOSSLESS"
            return parts.joinToString(" \u2022 ")
        }
    }
}
