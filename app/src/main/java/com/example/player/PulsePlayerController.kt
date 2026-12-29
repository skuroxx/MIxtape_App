package com.example.player

import android.content.ComponentName
import android.content.Context
import com.example.net.hasUsableNetwork
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.recommend.trackContentKey
import com.example.audio.AudioFormatSelector
import com.example.audio.AudioQualityProfile
import com.example.data.fallback.TrackUnavailableException
import com.example.data.innertube.InnerTubeRepository
import com.example.data.model.ArtworkRegistry
import com.example.data.model.LyricsState
import com.example.data.model.PlaybackState
import com.example.data.model.PlaybackTransitionState
import com.example.data.model.RepeatModeState
import com.example.data.model.TrackItem
import com.example.data.recommend.firstArtistOf
import com.example.queue.toQueueItem
import com.example.security.SafeLog
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Observable next-track prefetch lifecycle so callers never confuse URL resolution with audio readiness. */
enum class PrefetchReadiness {
    NONE,
    STREAM_RESOLVED,
    CACHE_WARMING,
    AUDIO_CACHE_READY,
    UNWARMED_MANIFEST,
    PLAYER_PREPARING,
    PLAYER_READY,
    FAILED
}

data class PrefetchStatus(
    val videoId: String? = null,
    val readiness: PrefetchReadiness = PrefetchReadiness.NONE,
    val warmedBytes: Long = 0L,
    val transportLabel: String = "",
    val failureReason: String? = null
)

/**
 * Coordinates pure native Media3 [MediaController] playback with InnerTubeX stream resolution,
 * DASH/HLS/Direct transport selection, per-stream HTTP header injection, queue management,
 * Up Next radio continuations, and lyrics loading — completely WebView-free.
 */
class PulsePlayerController private constructor(
    context: Context,
    private val repository: InnerTubeRepository,
    private val autoConnectService: Boolean
) {
    constructor(context: Context, repository: InnerTubeRepository) : this(context, repository, autoConnectService = true)

    /** What the last applyTuning() set. For tests and diagnostics; reading it changes nothing. */
    internal data class TuningSnapshot(val crossfadeMs: Long, val normalizationEnabled: Boolean, val masterVolume: Float)

    internal fun tuningSnapshot() = TuningSnapshot(crossfadeMs, normalizationEnabled, masterVolume)

    internal companion object TestFactory {
        internal fun createForTest(context: Context, repository: InnerTubeRepository): PulsePlayerController =
            PulsePlayerController(context, repository, autoConnectService = false)
    }
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    private val _prefetchStatus = MutableStateFlow(PrefetchStatus())
    val prefetchStatus: StateFlow<PrefetchStatus> = _prefetchStatus.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var deckHost: CrossfadeDeckHost? = null
    @Volatile private var hostOrControllerSignal = CompletableDeferred<Unit>()

    private val trackGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private val resolveGeneration = java.util.concurrent.atomic.AtomicLong(0L)

    private var resolveJob: Job? = null
    private var retryJob: Job? = null
    private var autoplayJob: Job? = null
    private var localMetaJob: Job? = null
    private var sessionSaveJob: Job? = null
    private var queueWarmJob: Job? = null
    @Volatile private var preferredQuality: AudioQualityProfile = AudioQualityProfile.HIGH
    /** Dolby Atmos setup from Settings (null = off). Applied per stream by [atmosForPlayback]. */
    @Volatile private var atmosConfig: com.example.data.atmos.AtmosConfig? = null
    private var connectivityCallback: android.net.ConnectivityManager.NetworkCallback? = null

    @Volatile private var pendingSeekTargetMs: Long = -1L
    @Volatile private var pendingSeekSetAtMs: Long = 0L
    /** [trackGeneration] the pending seek was made for; a seek made on one track never applies to the next. */
    @Volatile private var pendingSeekGeneration: Long = -1L
    @Volatile private var pendingInitialSeekMs: Long = 0L

    // ---- "Continue where you left off": the last queue + song + position is saved and shown paused on the next start.
    private val sessionStore = PlaybackSessionStore(appContext)
    /** Settings > Playback > "Resume last song on start". Turning it off also forgets the saved session. */
    @Volatile var resumeLastSession: Boolean = true
        set(value) {
            field = value
            if (!value) sessionStore.clear()
        }
    @Volatile private var sessionRestoreDone = false
    /** true while a restored song is shown but nothing is loaded in the player yet: the first Play starts it at the saved spot. */
    @Volatile private var restoredSessionPending = false
    private var lastSessionSaveAt = 0L
    private var sessionWasPlaying = false
    private var sessionHadTrack = false

    // ---- Instant resume: the restored song is loaded PAUSED in the background right at start-up (like SimpMusic does),
    // so by the time the user taps Play the stream is already resolved and buffered and Play is just play().
    /** The background pre-load of the restored song is running. Only valid together with [prewarmGen]. */
    @Volatile private var prewarmRunning = false
    @Volatile private var prewarmGen = -1L
    /** Play was tapped while the pre-load was still running: start the instant it is ready (no second resolve). */
    @Volatile private var playWhenPrewarmed = false
    /** A song sits loaded-but-paused (from restore or a stale-stream refresh); a failure must not start it playing. */
    @Volatile private var pausedPrepared = false
    /** The restored song has not been "started" yet: the first real play runs [onTrackStarted] once. */
    @Volatile private var prewarmedAwaitingFirstPlay = false

    private fun isActiveTrackMedia(mediaId: String?): Boolean {
        val expectedId = _playbackState.value.currentTrack?.videoId ?: return false
        return mediaId == expectedId
    }

    private fun activeMediaId(): String? = runOnMainSync { deckHost?.activeMediaId ?: mediaController?.currentMediaItem?.mediaId }
    private fun activePositionMs(): Long = runOnMainSync { deckHost?.activePositionMs ?: mediaController?.currentPosition?.coerceAtLeast(0L) ?: 0L }
    private fun activeDurationMs(): Long = runOnMainSync { deckHost?.activeDurationMs?.takeIf { it > 0L } ?: mediaController?.duration?.takeIf { it > 0L } ?: 0L }
    private fun activeIsPlaying(): Boolean = runOnMainSync { deckHost?.activeIsPlaying ?: mediaController?.isPlaying ?: false }
    private fun activePlayWhenReady(): Boolean = runOnMainSync { deckHost?.activePlayWhenReady ?: mediaController?.playWhenReady ?: false }
    private fun activePlaybackState(): Int = runOnMainSync { deckHost?.activePlaybackState ?: mediaController?.playbackState ?: Player.STATE_IDLE }

    /** Lyrics provider chosen in Settings ("Auto" = best available). */
    @Volatile
    var preferredLyricsSource: String = "Auto"

    /** InnerTubeX profile that minted the URL currently loaded in the player. */
    @Volatile
    private var activeProfileId: String? = null

    /** Video that already got its one automatic re-resolve after a playback error. */
    private var autoRetriedVideoId: String? = null
    private var autoRetryCount = 0
    private var lastRetryPositionMs = 0L
    private var lastRetryAtMs = 0L

    /**
     * Silent retries are limited per trouble spot. The count starts over for another song, once playback has got well
     * past (or away from) the last failure, or after a long quiet spell.
     */
    private fun refreshRetryBudget(videoId: String, positionMs: Long) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (autoRetriedVideoId != videoId ||
            kotlin.math.abs(positionMs - lastRetryPositionMs) > RETRY_SPOT_MS ||
            now - lastRetryAtMs > RETRY_QUIET_MS
        ) {
            autoRetriedVideoId = videoId
            autoRetryCount = 0
        }
        lastRetryPositionMs = positionMs
        lastRetryAtMs = now
    }

    private var warmAheadJob: Job? = null
    private val warmAheadTracker = WarmAheadTracker()

    /**
     * Seamless skipping: once the NEXT song is preloaded, also resolve the one after it (URL only; nothing is handed
     * to the player and the existing gapless preload is untouched). The resolver cache keeps it for 20 minutes, so
     * when that song becomes "next" its prefetch is instant and a quick Next, Next, Next never waits on the network.
     * Sequential queues only (shuffle picks its next song at random), and it waits so the current and next song own
     * the connection first.
     */
    private var thirdAheadJob: kotlinx.coroutines.Job? = null

    /** On unmetered networks, when the listener is not skipping a lot, also look up the third song ahead. */
    private fun resolveThirdAhead(nextIndex: Int) {
        val st = _playbackState.value
        if (st.shuffleEnabled || st.repeatMode == RepeatModeState.ONE || isMeteredNow() || skippedRecentTracks.size >= 3) return
        if (!OfflinePolicy.allowsNetworkLookahead(com.example.net.OfflineMode.enabled)) return
        val track = st.queue.getOrNull(nextIndex + 2) ?: return
        if (com.example.data.local.LocalMusic.uriFor(track.videoId) != null ||
            com.example.download.TrackDownloads.fileFor(track.videoId) != null
        ) return
        thirdAheadJob?.cancel()
        thirdAheadJob = scope.launch {
            delay(4_000L)
            repository.resolveAudioStream(
                track.videoId, effectiveQuality(),
                trackTitle = track.title, trackArtist = track.artist, trackDurationSec = track.durationSeconds,
                allowJioSaavn = true
            ).getOrNull()?.let { AudioCache.recordResolvedStream(appContext, track.videoId, it) }
        }
    }

    private fun warmSongAfter(nextIndex: Int) {
        resolveThirdAhead(nextIndex)
        val st = _playbackState.value
        if (st.shuffleEnabled || st.repeatMode == RepeatModeState.ONE) return
        if (!OfflinePolicy.allowsNetworkLookahead(com.example.net.OfflineMode.enabled)) return
        if (!PrefetchPolicyRules.allowsLookaheadResolve(prefetchDataPolicy, isMeteredNow())) return
        val track = st.queue.getOrNull(nextIndex + 1) ?: return
        if (!warmAheadTracker.tryBegin(track.videoId)) return
        warmAheadJob?.cancel()
        warmAheadJob = scope.launch {
            try {
                delay(800L)
                val now = _playbackState.value
                if (now.queue.getOrNull(nextIndex + 1)?.videoId != track.videoId) {
                    warmAheadTracker.clearIfMatches(track.videoId)
                    return@launch   // queue changed meanwhile
                }
                if (com.example.download.TrackDownloads.fileFor(track.videoId) != null ||
                    com.example.data.local.LocalMusic.uriFor(track.videoId) != null
                ) {
                    return@launch
                }
                val result = repository.resolveAudioStream(
                    track.videoId, effectiveQuality(),
                    trackTitle = track.title, trackArtist = track.artist, trackDurationSec = track.durationSeconds,
                    atmos = atmosForPlayback(), allowJioSaavn = true
                )
                if (result.isFailure) {
                    warmAheadTracker.clearIfMatches(track.videoId)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                warmAheadTracker.clearIfMatches(track.videoId)
                throw e
            }
        }
    }

    /** Songs skipped in a row because they were unavailable everywhere; caps a queue made only of dead tracks. */
    private var consecutiveUnavailableSkips = 0

    /** The "Reconnecting, attempt N of M" line, from string resources so it can be translated. */
    private fun retryStatusText(attempt: Int, maxAttempts: Int, waitingForNetwork: Boolean): String {
        val max = maxAttempts.coerceAtLeast(1)
        val n = attempt.coerceIn(1, max)
        return appContext.getString(
            if (waitingForNetwork) com.example.R.string.retry_waiting_connection else com.example.R.string.retry_reconnecting,
            n, max
        )
    }

    /** The current song cannot play offline: skip to the next one that can, or say why nothing plays. */
    private fun handleOfflineUnavailable(track: TrackItem, startPaused: Boolean) {
        PlaybackDiagnostics.recordLifecycle("offline_unavailable track=${track.videoId}")
        if (startPaused) { onPrewarmFailed(track); return }
        if (skipUnavailableTrack(track)) return
        _playbackState.update {
            it.copy(isBuffering = false, isPlaying = false, statusMessage = null, errorMessage = appContext.getString(com.example.R.string.error_not_available_offline))
        }
    }

    /** Settings > Playback > Offline mode was switched. On: stop all look-ahead work. Off: pick the preload back up. */
    fun onOfflineModeChanged(on: Boolean) {
        if (on) {
            warmAheadJob?.cancel()
            prefetchJob?.cancel()
            decorativePrefetchJob?.cancel()
        } else {
            refreshPreload()
        }
    }

    /** @return true when the problem was handled (skipped, or the user already moved on); false = show the error. */
    private fun skipUnavailableTrack(track: TrackItem): Boolean {
        val state = _playbackState.value
        if (state.currentTrack?.videoId != track.videoId) return true
        val hasNext = peekNextIndex(state, ignoreRepeatOne = true) != null
        if (!hasNext || consecutiveUnavailableSkips >= MAX_CONSECUTIVE_UNAVAILABLE_SKIPS) return false
        consecutiveUnavailableSkips++
        SafeLog.w("StreamFallback", "Skipping unavailable track (${track.videoId})")
        advance(userInitiated = false)
        return true
    }

    /** Queue indices played before the current song (most recent last): what Previous walks back through. */
    private val playHistory = ArrayDeque<Int>()
    /** Songs already played in this queue; shuffle only picks from the rest, so nothing repeats. */
    private val queuePlayed = HashSet<String>()
    private var lyricsJob: Job? = null
    private var extendJob: Job? = null
    private var prefetchJob: Job? = null
    private var decorativePrefetchJob: Job? = null
    private var lastPrefetchedId: String? = null
    private var progressJob: Job? = null

    // ---- settings that change how the controller behaves (pushed from Settings by the ViewModel)
    /** Settings > "Background playback": off = pause as soon as the app leaves the screen. */
    @Volatile var backgroundPlaybackEnabled: Boolean = true
    /** Settings > "Retry on network loss": wait for the network and resume by itself. */
    @Volatile var autoRetryOnNetwork: Boolean = true
    /** Settings > Playback > Prefetch on mobile data. Only consulted while the active network is metered. */
    @Volatile var prefetchDataPolicy: PrefetchDataPolicy = PrefetchDataPolicy.SMALLER_LOOKAHEAD

    /**
     * The single place that answers "does the listener want sound right now". Read it where a delayed job decides
     * whether it may start audio. It is derived on demand and not stored: a pause during an error backoff produces no
     * player callback (isPlaying was already false), so a stored flag would go stale exactly when it matters.
     */
    fun userIntent(): PlaybackIntent =
        PlaybackIntentPolicy.resolve(_playbackState.value.currentTrack != null, activePlayWhenReady())

    private fun isMeteredNow(): Boolean = runCatching {
        (appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered
    }.getOrDefault(false)
    /** Settings > "Shuffle unplayed first": shuffle never repeats a song until every song played once. */
    @Volatile var shuffleUnplayedFirst: Boolean = true
    /** Settings > "Auto-clear played": drop finished songs from the queue (one is kept so Previous works). */
    @Volatile var autoClearPlayed: Boolean = true

    // ---- gapless / crossfade preload state
    private var preloadedNextId: String? = null
    private var preloadedNextIndex: Int = -1
    private var preloadedMediaItem: MediaItem? = null
    private var preloadedLoudnessDb: Double? = null
    private var preloadedProfileId: String? = null
    private var preloadedModuleId: String? = null
    private var preloadedBadge: String = ""
    private var preloadedBitrateKbps: Int = 0
    private var preloadedSampleRateHz: Int = 0
    private var preloadedHeaders: Map<String, String> = emptyMap()
    @Volatile private var preloadedCacheKey: String = ""
    private var preloadedMimeType: String? = null
    private var preloadedTransportLabel: String = "DIRECT"
    private var preloadedPlaybackUri: String = ""
    private var preloadedContentLength: Long = 0L
    private var preloadedUseRangeChunks: Boolean = false
    private var preloadedRangeChunkSizeBytes: Long = 0L
    private var preloadedResolvedAtMs: Long = 0L
    private var workedNotedFor: String? = null
    private var plannedShuffleIndex: Int = -1
    private var prefetchFailedAtMs: Long = 0L
    private var prefetchFailedForId: String? = null
    /** Consecutive failed prefetch attempts for [prefetchFailedForId]; drives the retry back-off. */
    private var prefetchFailureCount: Int = 0
    /**
     * True only when the committed preload ([preloadedNextId]) has real audio behind it: a local file, or stream bytes
     * verified in the disk cache. A manifest-only preload (MPD / HLS) is committed with this false, because no audio
     * segment was prepared for it.
     */
    private var preloadedAudioReady: Boolean = false
    /** Songs whose preloaded stream errored: they are played through the normal (re-resolving) path instead. */
    private val badPreloadIds = HashSet<String>()
    private val standbyFailures = HashMap<String, Int>()

    /** One slow standby prepare must not cost that song its crossfade for the whole session: blacklist on the 2nd miss. */
    private fun noteStandbyFailure(id: String) {
        val n = (standbyFailures[id] ?: 0) + 1
        standbyFailures[id] = n
        if (n >= 2) badPreloadIds += id
    }

    // ---- stuck-buffering watchdog & active stream metadata (persisted for Continue Listening & replay)
    private var bufferingSinceMs: Long = 0L
    private var stuckRetries: Int = 0
    private var stuckRecoveredAtMs: Long = 0L
    @Volatile private var activeModuleId: String? = null
    @Volatile private var activeStreamUrl: String? = null
    @Volatile private var activePlaybackUri: String = ""
    @Volatile private var activeCacheKey: String = ""
    @Volatile private var activeMimeType: String? = null
    @Volatile private var activeTransportLabel: String = "DIRECT"
    @Volatile private var activeHeaders: Map<String, String> = emptyMap()
    @Volatile private var activeContentLengthBytes: Long = 0L
    /** Bounded Range chunks are needed to read the active stream; saved with the session so a cold start reads it the same way. */
    @Volatile private var activeUseRangeChunks: Boolean = false
    @Volatile private var activeRangeChunkSizeBytes: Long = 0L
    @Volatile private var activeStreamResolvedAtMs: Long = 0L
    @Volatile private var activeTrackLoudnessDb: Double? = null
    @Volatile private var preloadedStreamUrl: String? = null
    @Volatile private var restoredStreamEntry: AudioCache.PersistedStreamEntry? = null
    /**
     * Streams resolved before this moment are not trusted after an in-process active network switch
     * (googlevideo URLs are bound to the IP that resolved them). Initialized to 0L so cold app restarts
     * can reuse still-unexpired persisted stream URLs on the same network at 0ms resolve cost.
     */
    @Volatile private var lastNetworkChangeAtMs: Long = 0L
    /** Videos whose reused saved URL failed to play; they resolve fresh until a new resolve succeeds. */
    private val reuseBlockedIds: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** The video that was started from a saved URL (not a fresh resolve), to blame the saved URL if it errors. */
    @Volatile private var reusedStartVideoId: String? = null
    @Volatile private var pendingTransitionStartMs: Long = 0L
    @Volatile private var pendingResumeStartMs: Long = 0L
    @Volatile internal var streamResolverOverrideForTest: (suspend (String, AudioQualityProfile, Boolean) -> Result<com.example.data.innertube.ResolvedAudioStream>)? = null

    /** "Autoplay similar songs" from Settings: keep the music going with songs like what's playing. */
    @Volatile
    var autoplayEnabled: Boolean = true

    // ---- true overlapping crossfade + volume shaping (loudness normalisation x master volume x crossfade gain)
    private val crossfadeEngine = CrossfadeEngine(scope)
    @Volatile private var crossfadeMs: Long = 0L
    private var crossfadedTrackId: String? = null
    @Volatile private var normalizationEnabled: Boolean = true
    @Volatile private var loudnessTargetLufs: Int = -14
    @Volatile private var skipIntrosOutros: Boolean = false
    @Volatile private var skipSegmentsForTrack: Pair<String, List<SkipSegment>>? = null
    private val skippedSegmentKeys = HashSet<String>()
    private var sponsorJob: Job? = null
    /** Video the running SponsorBlock request belongs to: a tick must never cancel and restart that same request. */
    private var sponsorFetchingId: String? = null
    /** After a failed request: (videoId, earliest retry time) so a dead network is not hammered every 250 ms. */
    private var sponsorRetryAfter: Pair<String, Long>? = null
    private var sponsorSkipTrackId: String? = null
    private var sponsorLastPosMs: Long = 0L
    @Volatile private var masterVolume: Float = 1f
    private var baseVolume: Float = 1f
    private var lastAppliedVolume: Float = -1f

    private fun currentMasterGainFactor(): Float {
        if (SoundEngine.config.value.direct) return 1f
        return currentGain().masterAndPreampLinear
    }

    /** The single gain calculation (see [GainOwnership]); every controller-side volume below reads it. */
    private fun currentGain(): GainOwnership.Snapshot = GainOwnership.snapshot(
        GainOwnership.Inputs(
            direct = SoundEngine.config.value.direct,
            normalizationEnabled = normalizationEnabled,
            frontActive = SoundEngine.frontPcmActive.value,
            loudnessDb = activeTrackLoudnessDb,
            targetLufs = loudnessTargetLufs,
            // the ACTIVE output profile's preamp (device override or shared), the same value the native DSP publishes
            preampDb = SoundEngine.effectivePreampDb(),
            masterVolume = masterVolume,
            sleepFade = sleepFadeGain,
            usbDirectStreaming = com.example.player.usb.UsbDirectConfig.streaming ||
                com.example.player.aaudio.AAudioConfig.activeMode != null
        )
    )

    /**
     * The PLAYER-volume factor the gain owner assigns to [loudnessDb]'s track, independent of master volume and sleep
     * fade. Computed as if not in a direct mode (the caller ignores it there) so leaving direct needs no extra refresh.
     */
    private fun fallbackPlayerLinearFor(
        loudnessDb: Double?,
        /** Whether FRONT applies the gain on THIS deck's stream: the active deck's by default, a specific deck's during a fade. */
        frontActive: Boolean = SoundEngine.frontPcmActive.value
    ): Float = GainOwnership.compute(
        GainOwnership.Inputs(
            direct = false,
            normalizationEnabled = normalizationEnabled,
            frontActive = frontActive,
            loudnessDb = loudnessDb,
            targetLufs = loudnessTargetLufs,
            preampDb = SoundEngine.effectivePreampDb(),
            masterVolume = 1f,
            sleepFade = 1f,
            usbDirectStreaming = com.example.player.usb.UsbDirectConfig.streaming ||
                com.example.player.aaudio.AAudioConfig.activeMode != null
        )
    ).fallbackPlayerLinear

    /** Direct USB holds the DAC exclusively, so two decks cannot overlap on it. */
    private fun usbDirectEngaged(): Boolean = com.example.player.usb.UsbDirectConfig.enabled && SoundEngine.usbDac.value != null

    private fun isCrossfadeEligibleMode(state: PlaybackState): Boolean =
        TransitionPolicy.isCrossfadeEligible(
            crossfadeMs = crossfadeMs,
            directMode = SoundEngine.config.value.direct,
            usbDirectEngaged = usbDirectEngaged(),
            repeatOne = state.repeatMode == RepeatModeState.ONE,
            activeModuleId = activeModuleId,
            preloadedModuleId = preloadedModuleId,
            atmosModuleId = com.example.data.atmos.AtmosProvider.MODULE_ID
        )

    /** Pushes the playback settings (Settings > Audio & Playback) into the player. */
    fun applyTuning(
        crossfadeSeconds: Int,
        normalization: Boolean,
        masterVolume: Float,
        startBufferMs: Int,
        djTransition: Boolean = false,
        loudnessTargetLufs: Int = -14,
        crossfadeCurve: String = "Smooth S-Curve",
        skipIntrosOutros: Boolean = false
    ) {
        val parsedCurve = CrossfadeCurve.fromLabel(crossfadeCurve)
        crossfadeEngine.curve = parsedCurve
        // The switch alone decides the filter sweep (the DJ EQ Cut curve turns it on from Settings), so it can really be turned off.
        crossfadeEngine.djMode = djTransition
        val prevCrossfadeMs = crossfadeMs
        crossfadeMs = crossfadeSeconds.coerceIn(0, 12) * 1000L
        if (crossfadeMs <= 0L && (crossfadeEngine.isActive || prevCrossfadeMs > 0L)) {
            cancelCrossfade()
            deckHost?.releaseStandby("crossfade_off")   // an idle second player is pure memory when nothing will fade
            refreshPreload()
        } else if (prevCrossfadeMs == 0L && crossfadeMs > 0L) {
            deckHost?.clearGaplessNextItems()
            refreshPreload()
        }
        normalizationEnabled = normalization
        this.loudnessTargetLufs = loudnessTargetLufs
        this.skipIntrosOutros = skipIntrosOutros
        val curTrack = _playbackState.value.currentTrack
        if (skipIntrosOutros && curTrack != null && skipSegmentsForTrack?.first != curTrack.videoId) {
            fetchSponsorSegments(curTrack.videoId)
        }
        this.masterVolume = masterVolume.coerceIn(0f, 1f)
        PlaybackTuning.startBufferMs = startBufferMs
        refreshNormalizationOutput()
        applyVolume(force = true)
    }

    private fun fetchSponsorSegments(videoId: String) {
        if (!skipIntrosOutros || videoId.isBlank() || videoId.startsWith("local:")) return
        if (skipSegmentsForTrack?.first == videoId) return
        // The progress ticker asks every 250 ms. Re-launching here used to cancel the in-flight request each time.
        if (sponsorFetchingId == videoId && sponsorJob?.isActive == true) return
        sponsorRetryAfter?.let { (id, at) ->
            if (id == videoId && android.os.SystemClock.elapsedRealtime() < at) return
        }
        sponsorFetchingId = videoId
        sponsorJob?.cancel()
        sponsorJob = scope.launch(Dispatchers.IO) {
            val segments = SponsorBlockClient.fetchSegmentsOrNull(videoId)
            if (segments != null) {
                skipSegmentsForTrack = videoId to segments
                sponsorRetryAfter = null
            } else {
                // failed (offline / timeout): do not remember it as "no segments", try again in 20 s
                sponsorRetryAfter = videoId to (android.os.SystemClock.elapsedRealtime() + 20_000L)
            }
            if (sponsorFetchingId == videoId) sponsorFetchingId = null
        }
    }

    /** Loads the last saved session (queue, song, position) as a paused song. Safe to call more than once. */
    fun restoreLastSession() {
        if (sessionRestoreDone) return
        scope.launch {
            val saved = if (resumeLastSession) {
                kotlinx.coroutines.withContext(Dispatchers.IO) { sessionStore.load() }
            } else null
            sessionRestoreDone = true
            if (saved == null || !resumeLastSession) return@launch
            // The user already started something while the file was being read: that wins.
            if (_playbackState.value.currentTrack != null) return@launch
            val queue = saved.items.map { ArtworkRegistry.canonical(it.toTrackItem()) }
            if (queue.isEmpty()) return@launch
            val idx = saved.index.coerceIn(0, queue.lastIndex)
            val track = queue[idx]
            val durMs = saved.durationMs.takeIf { it > 0L } ?: (track.durationSeconds * 1000L)
            val pos = PlaybackSessionStore.safeRestorePosition(saved.positionMs, durMs)
            val repeat = runCatching { RepeatModeState.valueOf(saved.repeatMode) }.getOrDefault(RepeatModeState.OFF)
            queuePlayed.clear()
            queuePlayed += track.videoId
            pendingInitialSeekMs = pos
            restoredSessionPending = true
            restoredStreamEntry = if (saved.activeStreamUrl.isNotBlank()) {
                AudioCache.PersistedStreamEntry(
                    videoId = track.videoId,
                    playbackUri = saved.activePlaybackUri.ifBlank { saved.activeStreamUrl },
                    mediaStreamUrl = saved.activeStreamUrl,
                    cacheKey = saved.activeCacheKey.ifBlank {
                        AudioCache.cacheKey(
                            androidx.media3.datasource.DataSpec.Builder()
                                .setUri(saved.activeStreamUrl)
                                .build()
                        )
                    },
                    mimeTypeOverride = saved.activeMimeType,
                    transportLabel = saved.activeTransportLabel,
                    headers = saved.activeHeaders,
                    profileId = saved.activeProfileId,
                    moduleId = saved.activeModuleId,
                    bitrateBps = saved.activeBitrateKbps * 1000,
                    sampleRateHz = saved.activeSampleRateHz,
                    contentLengthBytes = saved.activeContentLengthBytes,
                    technicalBadge = saved.activeFormatBadge,
                    resolvedAtMs = saved.activeStreamResolvedAtMs,
                    useRangeChunks = saved.activeUseRangeChunks,
                    rangeChunkSizeBytes = saved.activeRangeChunkSizeBytes
                ).also { entry ->
                    if (entry.headers.isNotEmpty()) {
                        StreamHeaderRegistry.register(entry.mediaStreamUrl, entry.headers, setAsActive = false)
                        if (entry.playbackUri != entry.mediaStreamUrl) {
                            StreamHeaderRegistry.register(entry.playbackUri, entry.headers, setAsActive = false)
                        }
                    }
                    if (entry.cacheKey.isNotBlank()) {
                        val identityKey = AudioCache.registerStreamIdentity(
                            videoId = track.videoId,
                            url = entry.mediaStreamUrl,
                            itag = 0,
                            contentLengthBytes = entry.contentLengthBytes
                        ).ifBlank { entry.cacheKey }
                        // the player opens playbackUri: it must hit the same cache entry as mediaStreamUrl
                        AudioCache.registerPlaybackAlias(
                            identityKey, entry.mediaStreamUrl, entry.playbackUri, entry.transportLabel
                        )
                    }
                    if (entry.useRangeChunks) {
                        // a cold start has no in-memory chunk marks; restore them now so no path reads this URL unchunked
                        ChunkedReads.mark(
                            entry.mediaStreamUrl,
                            entry.playbackUri,
                            chunkSizeBytes = entry.rangeChunkSizeBytes
                        )
                    }
                }
            } else {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    AudioCache.getPersistedStream(appContext, track.videoId)
                }
            }
            // Mark the pre-load as running BEFORE the song is visible: a Play tap right after it appears must find it
            // already in flight (it then plays as soon as it is ready) instead of starting a second, competing load.
            prewarmGen = trackGeneration.get()
            prewarmRunning = true
            // Process was recreated while music was playing, recently, and nobody paused it: carry on. The stream URL goes
            // through the normal reuse check, so an expired one is resolved fresh first.
            val autoResume = saved.resumeIntent && System.currentTimeMillis() - saved.savedAtEpochMs in 0L..AUTO_RESUME_MAX_AGE_MS
            playWhenPrewarmed = autoResume
            PlaybackDiagnostics.recordLifecycle("restore_start track=${track.videoId} posMs=$pos autoResume=$autoResume")
            _playbackState.update {
                it.copy(
                    currentTrack = track,
                    queue = queue,
                    currentIndex = idx,
                    positionMs = pos,
                    durationMs = durMs,
                    isPlaying = false,
                    isBuffering = false,
                    shuffleEnabled = saved.shuffle,
                    repeatMode = repeat,
                    playedQueueIds = queuePlayed.toSet(),
                    activeFormatBadge = saved.activeFormatBadge,
                    audioBitrateKbps = saved.activeBitrateKbps,
                    audioSampleRateHz = saved.activeSampleRateHz,
                    errorMessage = null,
                    lyricsState = LyricsState.Loading
                )
            }
            loadLyricsForTrack(track.videoId)
            // Resolve + buffer the song now, paused, instead of waiting for the first Play tap.
            prewarmRestoredSession(track, pos)
        }
    }

    /** Loads the restored [track] paused at [posMs] in the background. Falls back silently to resolve-on-Play on failure. */
    private fun prewarmRestoredSession(track: TrackItem, posMs: Long) {
        resolveAndPlayCurrent(track, resumePositionMs = posMs, startPaused = true)
    }

    /** The paused pre-load finished: from here Play is instant. Starts playing now if Play was tapped meanwhile. */
    private fun onPrewarmLoaded(track: TrackItem) {
        prewarmRunning = false
        if (_playbackState.value.currentTrack?.videoId != track.videoId) return
        if (activeIsPlaying() || _playbackState.value.isPlaying) {
            // Playback was started (headset / notification) in the instant between the load and here.
            if (restoredSessionPending) { restoredSessionPending = false; onTrackStarted(track) }
            return
        }
        pausedPrepared = true
        if (restoredSessionPending) {
            PlaybackDiagnostics.recordLifecycle("restore_ready track=${track.videoId}")
            restoredSessionPending = false
            prewarmedAwaitingFirstPlay = true
        }
        if (playWhenPrewarmed) {
            playWhenPrewarmed = false
            pendingResumeStartMs = android.os.SystemClock.elapsedRealtime()
            deckHost?.playActive() ?: mediaController?.play()
        }
    }

    /** The paused pre-load failed (offline, no stream, ...): no error, no retry loop. Play does the normal full start. */
    private fun onPrewarmFailed(track: TrackItem) {
        PlaybackDiagnostics.recordLifecycle("prewarm_failed track=${track.videoId} restorePending=$restoredSessionPending")
        prewarmRunning = false
        _playbackState.update { it.copy(isBuffering = false) }
        if (playWhenPrewarmed) {
            playWhenPrewarmed = false
            startRestoredSession(track)   // the user already asked for sound: do the normal start (with its retry / error UI)
        }
    }

    /** First time the pre-loaded song really plays: do what the old "first Play" did. */
    private fun noteFirstPlayAfterPrewarm() {
        pausedPrepared = false
        if (!prewarmedAwaitingFirstPlay) return
        prewarmedAwaitingFirstPlay = false
        _playbackState.value.currentTrack?.let { onTrackStarted(it) }
    }

    private fun startRestoredSession(track: TrackItem) {
        if (pausedPrepared ||
            (activeMediaId() == track.videoId &&
                activePlaybackState() != Player.STATE_IDLE &&
                _playbackState.value.errorMessage == null)
        ) {
            pausedPrepared = false
            restoredSessionPending = false
            noteFirstPlayAfterPrewarm()
            pendingResumeStartMs = android.os.SystemClock.elapsedRealtime()
            _playbackState.update { it.copy(isPlaying = true, isBuffering = false, errorMessage = null) }
            deckHost?.playActive() ?: mediaController?.play()
            return
        }
        // Already being loaded in the background: don't resolve a second time, just play when it is ready.
        if (prewarmRunning && prewarmGen == trackGeneration.get()) {
            playWhenPrewarmed = true
            _playbackState.update { it.copy(isBuffering = !hasImmediateAudioForTrack(track), errorMessage = null) }
            return
        }
        prewarmRunning = false
        playWhenPrewarmed = false
        prewarmedAwaitingFirstPlay = false
        restoredSessionPending = false
        val pos = pendingInitialSeekMs.takeIf { it > 0L } ?: _playbackState.value.positionMs
        pendingTransitionStartMs = android.os.SystemClock.elapsedRealtime()
        trackGeneration.incrementAndGet()
        autoRetriedVideoId = null
        stuckRetries = 0
        _playbackState.update { it.copy(isBuffering = !hasImmediateAudioForTrack(track), errorMessage = null) }
        // pendingInitialSeekMs (set on restore, or by a seek made while paused) is consumed by resolveAndPlayCurrent
        resolveAndPlayCurrent(track, resumePositionMs = pos)
        onTrackStarted(track)
    }

    private fun hasImmediateAudioForTrack(track: TrackItem): Boolean {
        if (track.videoId.startsWith("local:") || com.example.download.TrackDownloads.fileFor(track.videoId) != null) {
            return true
        }
        val entry = AudioCache.getPersistedStream(appContext, track.videoId) ?: return false
        val fullyCached = AudioCache.isFullyCached(appContext, entry.cacheKey, entry.contentLengthBytes)
        val startPos = pendingInitialSeekMs.takeIf { it > 0L } ?: _playbackState.value.positionMs
        // the same decision the real start makes, so the spinner never disagrees with what actually happens
        val decision = reuseDecisionFor(track, entry, startPos, fullyCached)
        if (!decision.reuse) return false
        return fullyCached || AudioCache.cachedBytesAt(appContext, entry.cacheKey, 0L, 1L) > 0L
    }

    /** The one place that decides whether a saved stream starts with zero resolve. */
    private fun reuseDecisionFor(
        track: TrackItem,
        entry: AudioCache.PersistedStreamEntry?,
        startPosMs: Long,
        fullyCached: Boolean
    ): ReuseDecision {
        if (entry == null || entry.mediaStreamUrl.isBlank() || entry.playbackUri.isBlank()) {
            return ReuseDecision(false, ReuseReason.NO_ENTRY)
        }
        val durMs = track.durationSeconds * 1000L
        var safePos = startPosMs.coerceAtLeast(0L)
        if (durMs > SEEK_TAIL_MIN_DURATION_MS) safePos = safePos.coerceAtMost(durMs - SEEK_TAIL_MS)
        val needed = neededUrlValiditySec(durMs, safePos)
        return decideStreamReuse(
            hasEntry = true,
            transportLabel = entry.transportLabel,
            playbackUri = entry.playbackUri,
            fullyCached = fullyCached,
            blockedAfterFailure = track.videoId in reuseBlockedIds,
            urlValidLongEnough = AudioCache.isStreamUrlUnexpired(entry.mediaStreamUrl, minRemainingSec = needed),
            resolvedAtMs = entry.resolvedAtMs,
            lastNetworkChangeAtMs = lastNetworkChangeAtMs,
            online = isOnline()
        )
    }

    private var baseVolumeRampJob: Job? = null

    /**
     * The gain owner or an input of the fallback gain changed: native FRONT took over / gave back ReplayGain + preamp,
     * or the active output profile's preamp moved (route change, settings edit). The DSP gain reaches the speaker a
     * buffer later than a player volume change does, so the player volume is eased over ~120 ms instead of stepping,
     * which keeps the swap from clicking or jumping.
     */
    private fun onNormalizationOwnerChanged() {
        val from = baseVolume
        refreshNormalizationOutput()
        val to = baseVolume
        baseVolumeRampJob?.cancel()
        if (kotlin.math.abs(from - to) < 0.02f) { applyVolume(force = true); return }
        baseVolumeRampJob = scope.launch {
            val steps = 6
            for (i in 1..steps) {
                baseVolume = from + (to - from) * i / steps
                applyVolume(force = true)
                kotlinx.coroutines.delay(20)
            }
            refreshNormalizationOutput()   // settle on the exact value even if metadata changed mid-ramp
            applyVolume(force = true)
        }
    }

    /** Media button / system resume after the process was killed: restore the saved song and start it. */
    fun resumeSavedSessionAndPlay(onDone: (started: Boolean) -> Unit = {}) {
        if (_playbackState.value.currentTrack == null) restoreLastSession()
        scope.launch {
            val st = kotlinx.coroutines.withTimeoutOrNull(3_000L) { _playbackState.first { it.currentTrack != null } }
            if (st == null) { onDone(false); return@launch }
            if (!st.isPlaying) togglePlayPause()
            onDone(true)
        }
    }

    private fun onDirectModeChanged(direct: Boolean) {
        baseVolumeRampJob?.cancel()
        if (direct) {
            cancelCrossfade(clearStandby = true)
            deckHost?.releaseStandby("direct_mode")
            deckHost?.clearGaplessNextItems()
        } else {
            refreshNormalizationOutput()
            refreshPreload()
        }
        applyVolume(force = true)
    }

    private fun refreshNormalizationOutput() {
        val lufsDb = activeTrackLoudnessDb
        SoundEngine.setTrackNormalizationDb(NormalizationPolicy.nativeGainDb(normalizationEnabled, lufsDb, loudnessTargetLufs))
        // computed even in direct mode (where applyVolume ignores it) so leaving direct needs no extra refresh
        baseVolume = fallbackPlayerLinearFor(lufsDb)
    }

    private fun commitActiveStreamMetadata(
        profileId: String?,
        moduleId: String?,
        streamUrl: String?,
        playbackUri: String,
        cacheKey: String,
        mimeType: String?,
        transportLabel: String,
        headers: Map<String, String>,
        contentLengthBytes: Long,
        resolvedAtMs: Long,
        loudnessDb: Double?,
        useRangeChunks: Boolean = false,
        rangeChunkSizeBytes: Long = 0L
    ) {
        activeProfileId = profileId
        activeModuleId = moduleId
        com.example.player.atmos.AtmosPlaybackEngine.onActiveStream(moduleId == com.example.data.atmos.AtmosProvider.MODULE_ID)
        activeStreamUrl = streamUrl
        activePlaybackUri = playbackUri
        activeCacheKey = cacheKey
        activeMimeType = mimeType
        activeTransportLabel = transportLabel
        activeHeaders = headers
        activeContentLengthBytes = contentLengthBytes
        activeUseRangeChunks = useRangeChunks
        activeRangeChunkSizeBytes = rangeChunkSizeBytes
        activeStreamResolvedAtMs = resolvedAtMs
        activeTrackLoudnessDb = loudnessDb
        restoredStreamEntry = null
        refreshNormalizationOutput()
        applyVolume(force = true)
    }

    /** Writes the session to disk: at most every 5 s while playing, at once on [force] (pause, new song, app stop). */
    private fun persistSession(force: Boolean = false) {
        if (!sessionRestoreDone || !resumeLastSession) return
        val st = _playbackState.value
        val track = st.currentTrack
        if (track == null) {
            // the queue was cleared on purpose: forget the old session
            if (sessionHadTrack) { sessionHadTrack = false; sessionStore.clear() }
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastSessionSaveAt < 5_000L) return
        lastSessionSaveAt = now
        sessionHadTrack = true
        val pos = if (restoredSessionPending) {
            pendingInitialSeekMs.takeIf { it > 0L } ?: st.positionMs
        } else {
            activePositionMs().takeIf { isActiveTrackMedia(activeMediaId()) } ?: st.positionMs
        }
        val snapUrl = activeStreamUrl.orEmpty()
        val snapUri = activePlaybackUri
        val snapKey = activeCacheKey
        val snapMime = activeMimeType
        val snapTransport = activeTransportLabel
        val snapHeaders = activeHeaders
        val snapClen = activeContentLengthBytes
        val snapUseChunks = activeUseRangeChunks
        val snapChunkBytes = activeRangeChunkSizeBytes
        val snapResolvedAt = activeStreamResolvedAtMs
        val snapBaseVol = baseVolume
        val snapProfile = activeProfileId
        val snapModule = activeModuleId
        // a restored song that has not started yet keeps its pending auto-resume decision
        val snapIntent = if (restoredSessionPending) playWhenPrewarmed else st.isPlaying || activePlayWhenReady()
        // Coalesce disk writes off the main thread so rapid state changes never queue overlapping I/O.
        sessionSaveJob?.cancel()
        sessionSaveJob = scope.launch(Dispatchers.Default) {
            sessionStore.save(
                SavedPlaybackSession(
                    items = st.queue.map { it.toQueueItem() },
                    index = st.currentIndex.coerceAtLeast(0),
                    positionMs = pos,
                    durationMs = st.durationMs,
                    shuffle = st.shuffleEnabled,
                    repeatMode = st.repeatMode.name,
                    savedAtEpochMs = System.currentTimeMillis(),
                    resumeIntent = snapIntent,
                    activeStreamUrl = snapUrl,
                    activePlaybackUri = snapUri,
                    activeCacheKey = snapKey,
                    activeMimeType = snapMime,
                    activeTransportLabel = snapTransport,
                    activeHeaders = snapHeaders,
                    activeContentLengthBytes = snapClen,
                    activeBitrateKbps = st.audioBitrateKbps,
                    activeSampleRateHz = st.audioSampleRateHz,
                    activeFormatBadge = st.activeFormatBadge,
                    activeBaseVolume = snapBaseVol,
                    activeStreamResolvedAtMs = snapResolvedAt,
                    activeProfileId = snapProfile,
                    activeModuleId = snapModule,
                    activeUseRangeChunks = snapUseChunks,
                    activeRangeChunkSizeBytes = snapChunkBytes
                )
            )
        }
    }

    /** Called when the app goes to the background / is closed: the exact spot is saved right now. */
    fun persistSessionNow() = persistSession(force = true)

    private var fadeOutgoingLoudnessDb: Double? = null
    private var fadeOutgoingDeckId: Int? = null

    private fun clearFadeOutgoing() {
        fadeOutgoingDeckId?.let { SoundEngine.pinDeckNormalization(it, null) }
        fadeOutgoingDeckId = null
        fadeOutgoingLoudnessDb = null
    }

    private fun cancelCrossfade(clearStandby: Boolean = true) {
        clearFadeOutgoing()
        val wasTransitioning = crossfadeEngine.isActive ||
            _playbackState.value.transitionState !is PlaybackTransitionState.Idle
        crossfadeEngine.cancel(clearStandby = clearStandby, resetIncomingGain = true)
        if (wasTransitioning) {
            _playbackState.update { st ->
                if (st.transitionState is PlaybackTransitionState.Idle) st
                else st.copy(transitionState = PlaybackTransitionState.Idle)
            }
        }
        applyVolume(force = true)
    }

    /**
     * Triggers a zero-repetition dual-deck equal-power crossfade when the active song enters the
     * final [crossfadeMs] window and the incoming track is prepared on standby at 0 ms.
     */
    private fun maybeStartOverlapCrossfade(posMs: Long, durMs: Long) {
        val host = deckHost ?: return
        val state = _playbackState.value
        val wantMs = crossfadeMs
        if (wantMs <= 0L || SoundEngine.config.value.direct) return
        if (!host.activeIsPlaying || host.activePlaybackState != Player.STATE_READY) return
        if (crossfadeEngine.isFading || sleepAtEndOfTrack) return
        if (state.repeatMode == RepeatModeState.ONE) return
        if (resolveJob?.isActive == true) return
        val currentTrack = state.currentTrack ?: return
        if (crossfadedTrackId == currentTrack.videoId) return
        if (!isActiveTrackMedia(host.activeMediaId)) return
        if (durMs < CrossfadeVolumeCurve.MIN_TRACK_DURATION_MS || posMs <= 0L) return

        val nextIdx = peekNextIndex(state) ?: return
        val nextTrack = state.queue.getOrNull(nextIdx) ?: return
        val nextId = nextTrack.videoId
        if (nextId == currentTrack.videoId && state.queue.size <= 1) return
        if (nextId != preloadedNextId || nextIdx != preloadedNextIndex) return
        // A Dolby bitstream cannot be mixed: passthrough ignores the volume the fade drives, and two decks would open two
        // compressed streams at once. Transitions that involve an Atmos track stay gapless instead of crossfading.
        if (TransitionPolicy.involvesAtmos(activeModuleId, preloadedModuleId, com.example.data.atmos.AtmosProvider.MODULE_ID)) return

        val effectiveFadeMs = minOf(wantMs, durMs / 3L).coerceAtLeast(1_000L)
        val remainingMs = durMs - posMs
        val isDjCut = crossfadeEngine.curve == CrossfadeCurve.DJ_EQ_CUT
        val harmonic = if (isDjCut) LocalBeatGridScanner.harmonicMultiplier(currentTrack.videoId, nextId, effectiveFadeMs) ?: 1f else 1f

        // Prepare standby deck well ahead of the crossfade window so the very first track is STATE_READY at 0 ms.
        val prepareLeadMs = effectiveFadeMs + 12_000L
        if (remainingMs in (effectiveFadeMs + BeatGridAnalyzer.MAX_NUDGE_MS + 1L)..prepareLeadMs &&
            !host.isStandbyReady(nextId) &&
            crossfadeEngine.phase == CrossfadeEngine.Phase.IDLE
        ) {
            if (isDjCut && LocalBeatGridScanner.cachedTriggerRemainingMs(currentTrack.videoId, nextId, effectiveFadeMs) == null) {
                scope.launch {
                    LocalBeatGridScanner.analyzeAndCache(
                        context = appContext,
                        outgoingId = currentTrack.videoId,
                        incomingId = nextId,
                        outgoingDurationMs = durMs,
                        nominalFadeMs = effectiveFadeMs
                    )
                }
            }
            val item = preloadedMediaItem ?: return
            val params = androidx.media3.common.PlaybackParameters(desiredSpeed, desiredPitch)
            StreamHeaderRegistry.setStandby(preloadedStreamUrl, preloadedHeaders)
            _prefetchStatus.update { cur ->
                if (cur.videoId == nextId) cur.copy(readiness = PrefetchReadiness.PLAYER_PREPARING)
                else PrefetchStatus(videoId = nextId, readiness = PrefetchReadiness.PLAYER_PREPARING)
            }
            _playbackState.update {
                if (it.currentTrack?.videoId == currentTrack.videoId) {
                    it.copy(transitionState = PlaybackTransitionState.Preparing(currentTrack.videoId, nextId))
                } else it
            }
            crossfadeEngine.prepareIncoming(
                host = host,
                outgoingId = currentTrack.videoId,
                incomingItem = item,
                playbackParameters = params,
                onPrepared = { ready ->
                    if (ready) {
                        _prefetchStatus.update { cur ->
                            if (cur.videoId == nextId) cur.copy(readiness = PrefetchReadiness.PLAYER_READY) else cur
                        }
                    } else if (_playbackState.value.currentTrack?.videoId == currentTrack.videoId) {
                        noteStandbyFailure(nextId)
                        _prefetchStatus.value = PrefetchStatus(
                            videoId = nextId,
                            readiness = PrefetchReadiness.FAILED,
                            failureReason = "Standby player preparation failed"
                        )
                        invalidatePreload()
                        _playbackState.update { it.copy(transitionState = PlaybackTransitionState.Idle) }
                    }
                }
            )
            return
        }

        val triggerFadeMs = if (isDjCut) {
            LocalBeatGridScanner.cachedTriggerRemainingMs(currentTrack.videoId, nextId, effectiveFadeMs)
                ?: (effectiveFadeMs * harmonic).toLong()
        } else {
            effectiveFadeMs
        }

        if (remainingMs !in CrossfadeVolumeCurve.MIN_TRIGGER_REMAINING_MS..triggerFadeMs) return
        if (!host.isStandbyReady(nextId)) {
            if (crossfadeEngine.phase == CrossfadeEngine.Phase.IDLE) {
                val item = preloadedMediaItem ?: return
                val params = androidx.media3.common.PlaybackParameters(desiredSpeed, desiredPitch)
                StreamHeaderRegistry.setStandby(preloadedStreamUrl, preloadedHeaders)
                _prefetchStatus.update { cur ->
                    if (cur.videoId == nextId) cur.copy(readiness = PrefetchReadiness.PLAYER_PREPARING) else cur
                }
                crossfadeEngine.prepareIncoming(host, currentTrack.videoId, item, params) { ready ->
                    if (ready) {
                        _prefetchStatus.update { cur ->
                            if (cur.videoId == nextId) cur.copy(readiness = PrefetchReadiness.PLAYER_READY) else cur
                        }
                    } else {
                        noteStandbyFailure(nextId)
                        invalidatePreload()
                    }
                }
            }
            return
        }

        val outgoingBase = if (SoundEngine.config.value.direct) 1f else baseVolume
        val nextLoudnessDb = preloadedLoudnessDb
        // each deck's own native stage decides who applies ITS gain: the incoming deck is judged by its own FRONT state
        val incomingFront = host.standbyDeckId?.let { SoundEngine.frontActiveFor(it) } ?: SoundEngine.frontPcmActive.value
        val incomingBase = if (SoundEngine.config.value.direct) {
            1f
        } else {
            fallbackPlayerLinearFor(nextLoudnessDb, incomingFront)
        }
        // remember the outgoing deck so its factor can follow route / preamp edits for the whole fade
        fadeOutgoingLoudnessDb = activeTrackLoudnessDb
        fadeOutgoingDeckId = host.activeDeckId
        SoundEngine.pinDeckNormalization(
            host.activeDeckId, NormalizationPolicy.nativeGainDb(normalizationEnabled, fadeOutgoingLoudnessDb, loudnessTargetLufs)
        )
        val nextProfile = preloadedProfileId
        val nextModule = preloadedModuleId
        val nextStreamUrl = preloadedStreamUrl
        val nextPlaybackUri = preloadedPlaybackUri
        val nextCacheKey = preloadedCacheKey
        val nextMime = preloadedMimeType
        val nextTransport = preloadedTransportLabel
        val nextHeaders = preloadedHeaders
        val nextClen = preloadedContentLength
        val nextUseChunks = preloadedUseRangeChunks
        val nextChunkBytes = preloadedRangeChunkSizeBytes
        val nextResolvedAt = preloadedResolvedAtMs
        val nextBadge = preloadedBadge
        val nextKbps = preloadedBitrateKbps
        val nextHz = preloadedSampleRateHz

        pendingTransitionStartMs = android.os.SystemClock.elapsedRealtime()
        crossfadedTrackId = currentTrack.videoId
        val started = crossfadeEngine.beginCrossfade(
            host = host,
            outgoingTrackId = currentTrack.videoId,
            incomingTrackId = nextId,
            outgoingBase = outgoingBase,
            incomingBase = incomingBase,
            configuredFadeMs = maxOf((wantMs * harmonic).toLong(), triggerFadeMs),
            outgoingDurationMs = durMs,
            remainingMs = (remainingMs / desiredSpeed).toLong(), // wall-clock: at 1.5x the outgoing track ends sooner than its media time says
            masterProvider = ::currentMasterGainFactor,
            onCommitted = { commit ->
                // Clear preload state atomically now that standby has become active.
                resetPreloadState()
                AudioCache.cancelWarm(nextStreamUrl)
                StreamHeaderRegistry.activate(nextStreamUrl, nextHeaders)
                commitActiveStreamMetadata(
                    profileId = nextProfile,
                    moduleId = nextModule,
                    streamUrl = nextStreamUrl,
                    playbackUri = nextPlaybackUri,
                    cacheKey = nextCacheKey,
                    mimeType = nextMime,
                    transportLabel = nextTransport,
                    headers = nextHeaders,
                    contentLengthBytes = nextClen,
                    resolvedAtMs = nextResolvedAt,
                    loudnessDb = nextLoudnessDb,
                    useRangeChunks = nextUseChunks,
                    rangeChunkSizeBytes = nextChunkBytes
                )
                goToIndex(
                    index = nextIdx,
                    recordHistory = true,
                    fromPreload = true,
                    crossfadeFromTrack = currentTrack,
                    commitResult = commit,
                    fallbackBadge = nextBadge,
                    fallbackKbps = nextKbps,
                    fallbackHz = nextHz
                )
            },
            onFinished = {
                clearFadeOutgoing()
                _playbackState.update { st ->
                    if (st.transitionState is PlaybackTransitionState.Crossfading) {
                        st.copy(transitionState = PlaybackTransitionState.Idle)
                    } else st
                }
                refreshPreload()
            }
        )
        if (!started) {
            crossfadedTrackId = null
            clearFadeOutgoing()
        }
    }

    /** 1 normally; ramps to 0 during the sleep timer's last seconds so music fades out instead of cutting off. */
    @Volatile private var sleepFadeGain = 1f

    private fun applyVolume(force: Boolean = false) {
        val activeBase = if (SoundEngine.config.value.direct) 1f else baseVolume
        crossfadeEngine.updateMasterAndTrackFactors(
            incomingBase = activeBase,
            masterProvider = ::currentMasterGainFactor
        )
        val outId = fadeOutgoingDeckId
        if (outId != null && crossfadeEngine.isFading) {
            // the outgoing deck keeps playing ITS track: follow route / preamp / ownership changes instead of the factor
            // captured when the fade began
            val outFront = SoundEngine.frontActiveFor(outId)
            crossfadeEngine.updateOutgoingFactor(
                when {
                    SoundEngine.config.value.direct -> 1f
                    outFront -> GainOwnership.outgoingFrontCompensationLinear(
                        NormalizationPolicy.nativeGainDb(normalizationEnabled, fadeOutgoingLoudnessDb, loudnessTargetLufs),
                        SoundEngine.trackNormalizationDb.value
                    )
                    else -> fallbackPlayerLinearFor(fadeOutgoingLoudnessDb, false)
                }
            )
        }
        val host = deckHost
        if (host == null) {
            val controller = mediaController ?: return
            val volume = if (SoundEngine.config.value.direct) 1f else (activeBase * currentMasterGainFactor()).coerceIn(0f, 1f)
            if (force || kotlin.math.abs(volume - lastAppliedVolume) > 0.005f) {
                lastAppliedVolume = volume
                controller.volume = volume
            }
        }
    }

    /** What this session has played / skipped, so autoplay doesn't repeat songs or push skipped artists. */
    private val sessionPlayed = LinkedHashSet<String>()
    /** Song identities (title + artist) heard this session: the same song under another videoId is never "new". */
    private val sessionPlayedKeys = LinkedHashSet<String>()
    private val sessionRecentTracks = ArrayDeque<TrackItem>()
    /** Songs left within 20 s this session: autoplay also pushes down what plays next to them. */
    private val skippedRecentTracks = ArrayDeque<TrackItem>()
    private val skippedArtists = HashMap<String, Int>()

    private val deckHostListener = object : CrossfadeDeckHost.Listener {
        override fun onActiveIsPlayingChanged(isPlaying: Boolean) {
            val host = deckHost ?: return
            if (!isActiveTrackMedia(host.activeMediaId)) return
            // Avoid a 1-frame pause flicker immediately at dual-deck handoff while the incoming deck starts.
            if (!isPlaying && crossfadeEngine.isFading && crossfadeEngine.isWithinCommitGrace() && host.activePlayWhenReady) {
                return
            }
            if (isPlaying && pendingResumeStartMs > 0L) {
                val elapsed = android.os.SystemClock.elapsedRealtime() - pendingResumeStartMs
                pendingResumeStartMs = 0L
                PlaybackDiagnostics.recordResume(elapsed)
            }
            if (isPlaying) noteFirstPlayAfterPrewarm()
            _playbackState.update { it.copy(isPlaying = isPlaying, statusMessage = if (isPlaying) null else it.statusMessage) }
        }

        override fun onActivePlaybackStateChanged(playbackState: Int) {
            val host = deckHost ?: return
            handleActivePlaybackState(playbackState, host.activeMediaId, host.activeDurationMs)
        }

        override fun onActiveAudioFormatChanged(bitrateKbps: Int, sampleRateHz: Int, formatDescription: String?) {
            handleActiveFormatUpdate(bitrateKbps, sampleRateHz, formatDescription)
        }

        override fun onActiveMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            handleControllerOrHostTransition(mediaItem, reason)
        }

        override fun onActivePlayerError(error: PlaybackException) {
            handleActivePlayerError(error)
        }

        override fun onOutgoingEndedOrError() {
            crossfadeEngine.onOutgoingEndedOrError()
        }

        override fun onFocusPauseRequested() {
            if (crossfadeEngine.isFading) {
                crossfadeEngine.pauseFade()
            } else {
                deckHost?.pauseActive() ?: mediaController?.pause()
            }
            _playbackState.update { it.copy(isPlaying = false) }
        }

        override fun onFocusResumeRequested() {
            if (crossfadeEngine.isFading) {
                crossfadeEngine.resumeFade()
            } else {
                deckHost?.playActive() ?: mediaController?.play()
            }
            _playbackState.update { it.copy(isPlaying = true) }
        }

        override fun onAudioDuckChanged(duckFactor: Float) {
            crossfadeEngine.onDuckChanged(duckFactor)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (deckHost != null) return
            val controller = mediaController ?: return
            if (!isActiveTrackMedia(controller.currentMediaItem?.mediaId)) return
            if (isPlaying && pendingResumeStartMs > 0L) {
                val elapsed = android.os.SystemClock.elapsedRealtime() - pendingResumeStartMs
                pendingResumeStartMs = 0L
                PlaybackDiagnostics.recordResume(elapsed)
            }
            if (isPlaying) noteFirstPlayAfterPrewarm()
            _playbackState.update { it.copy(isPlaying = isPlaying, statusMessage = if (isPlaying) null else it.statusMessage) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (deckHost != null) return
            val controller = mediaController ?: return
            handleActivePlaybackState(playbackState, controller.currentMediaItem?.mediaId, controller.duration)
        }

        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            if (deckHost != null) return
            val (kbps, hz, desc) = MusicPlaybackService.extractAudioFormat(tracks)
            if (kbps > 0 || hz > 0 || !desc.isNullOrBlank()) {
                handleActiveFormatUpdate(kbps, hz, desc)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (deckHost != null) return
            handleControllerOrHostTransition(mediaItem, reason)
        }

        override fun onPlayerError(error: PlaybackException) {
            if (deckHost != null) return
            handleActivePlayerError(error)
        }
    }

    private fun handleActivePlaybackState(playbackState: Int, mediaId: String?, playerDurationMs: Long) {
        when (playbackState) {
            Player.STATE_BUFFERING -> {
                if (!isActiveTrackMedia(mediaId)) return
                _playbackState.update { it.copy(isBuffering = true) }
            }
            Player.STATE_READY -> {
                if (!isActiveTrackMedia(mediaId)) return
                bufferingSinceMs = 0L
                if (pendingTransitionStartMs > 0L) {
                    val transitionMs = android.os.SystemClock.elapsedRealtime() - pendingTransitionStartMs
                    pendingTransitionStartMs = 0L
                    PlaybackDiagnostics.recordTransition(transitionMs)
                }
                val dur = playerDurationMs.takeIf { it > 0L }
                    ?: ((_playbackState.value.currentTrack?.durationSeconds ?: 0) * 1000L)
                _playbackState.update {
                    it.copy(
                        isBuffering = false,
                        durationMs = dur,
                        errorMessage = null,
                        statusMessage = null
                    )
                }
                if (preloadedNextId == null && prefetchJob?.isActive != true) {
                    prefetchNext()
                }
            }
            Player.STATE_ENDED -> {
                if (!isActiveTrackMedia(mediaId)) return
                handleTrackCompleted()
            }
            Player.STATE_IDLE -> {
                _playbackState.update { it.copy(isBuffering = false) }
            }
        }
    }

    private fun handleActiveFormatUpdate(bitrateKbps: Int, sampleRateHz: Int, formatDescription: String?) {
        val track = _playbackState.value.currentTrack ?: return
        val isFile = com.example.data.local.LocalMusic.isLocal(track.videoId) ||
            com.example.download.TrackDownloads.fileFor(track.videoId) != null
        _playbackState.update { state ->
            if (state.currentTrack?.videoId != track.videoId) return@update state
            state.copy(
                activeFormatBadge = if (isFile && !formatDescription.isNullOrBlank()) formatDescription else state.activeFormatBadge,
                audioBitrateKbps = chooseBitrateKbps(isFile, state.audioBitrateKbps, bitrateKbps),
                audioSampleRateHz = if (sampleRateHz > 0) sampleRateHz else state.audioSampleRateHz
            )
        }
        if (isFile && bitrateKbps <= 0) {
            fetchLocalAudioBitrateAsync(track)
        }
    }

    private fun handleControllerOrHostTransition(mediaItem: MediaItem?, reason: Int) {
        val stopHere = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && consumeEndOfTrackSleep()
        if (stopHere) {
            deckHost?.pauseActive() ?: mediaController?.pause()
        }
        try {
            handleMediaItemTransition(mediaItem, reason)
        } finally {
            if (stopHere) {
                deckHost?.pauseActive() ?: mediaController?.pause()
                _playbackState.update { it.copy(isPlaying = false) }
            }
        }
    }

    private fun handleMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // ExoPlayer moved on to the song we preloaded (gapless auto end, or user instant Next).
        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && reason != Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) return
        val id = mediaItem?.mediaId ?: return
        if (id != preloadedNextId) return
        val index = preloadedNextIndex
        val state = _playbackState.value
        if (state.queue.getOrNull(index)?.videoId != id) { resetPreloadState(); return }
        val nextLoudnessDb = preloadedLoudnessDb
        val nextProfile = preloadedProfileId
        val nextModule = preloadedModuleId
        val nextStream = preloadedStreamUrl
        val nextUri = preloadedPlaybackUri
        val nextKey = preloadedCacheKey
        val nextMime = preloadedMimeType
        val nextTransport = preloadedTransportLabel
        val nextHeaders = preloadedHeaders
        val nextClen = preloadedContentLength
        val nextUseChunks = preloadedUseRangeChunks
        val nextChunkBytes = preloadedRangeChunkSizeBytes
        val nextResolvedAt = preloadedResolvedAtMs
        val nextBadge = preloadedBadge
        val nextKbps = preloadedBitrateKbps
        val nextHz = preloadedSampleRateHz
        pendingTransitionStartMs = android.os.SystemClock.elapsedRealtime()
        resetPreloadState()
        AudioCache.cancelWarm(nextStream)
        StreamHeaderRegistry.activate(nextStream, nextHeaders)
        deckHost?.trimToCurrentItem() ?: run {
            val controller = mediaController
            if (controller != null && controller.currentMediaItemIndex > 0) {
                controller.removeMediaItems(0, controller.currentMediaItemIndex)
            }
        }
        commitActiveStreamMetadata(
            profileId = nextProfile,
            moduleId = nextModule,
            streamUrl = nextStream,
            playbackUri = nextUri,
            cacheKey = nextKey,
            mimeType = nextMime,
            transportLabel = nextTransport,
            headers = nextHeaders,
            contentLengthBytes = nextClen,
            resolvedAtMs = nextResolvedAt,
            loudnessDb = nextLoudnessDb,
            useRangeChunks = nextUseChunks,
            rangeChunkSizeBytes = nextChunkBytes
        )
        goToIndex(
            index = index,
            recordHistory = true,
            fromPreload = true,
            fallbackBadge = nextBadge,
            fallbackKbps = nextKbps,
            fallbackHz = nextHz
        )
    }

    /** True if the disk cache holds any bytes of the stream playing now (true when that cannot be determined). */
    private fun activeStreamHasCachedBytes(): Boolean {
        val key = activeCacheKey
        if (key.isBlank()) return true
        return runCatching { AudioCache.cachedBytesAt(appContext, key, 0L, 1L) > 0L }.getOrDefault(true)
    }

    private fun handleActivePlayerError(error: PlaybackException) {
        // A saved URL that errors is not trusted again for this song until a fresh resolve succeeds.
        reusedStartVideoId?.let { reused ->
            if (reused == _playbackState.value.currentTrack?.videoId) reuseBlockedIds.add(reused)
            reusedStartVideoId = null
        }
        // A song that was only pre-loaded (paused) must never start playing by itself through the silent-retry path
        // below, and must not show an error before the user asked for sound: drop it; the next Play starts it normally.
        if (pausedPrepared && !activePlayWhenReady() && !_playbackState.value.isPlaying) {
            pausedPrepared = false
            prewarmedAwaitingFirstPlay = false   // startRestoredSession runs onTrackStarted itself
            restoredSessionPending = true
            pendingInitialSeekMs = _playbackState.value.positionMs
            deckHost?.stopAndClearActive() ?: mediaController?.let { it.stop(); it.clearMediaItems() }
            _playbackState.update { it.copy(isBuffering = false, errorMessage = null) }
            return
        }
        cancelCrossfade()
        val category = StreamFailureClassifier.classify(error, cacheHadBytes = activeStreamHasCachedBytes())
        val networkProblem = category == StreamFailureCategory.NETWORK_INTERRUPTION
        val shouldEvictCache = StreamFailureClassifier.shouldEvictCachedAudio(category)
        if (!networkProblem) (preloadedNextId ?: lastPrefetchedId)?.let { badPreloadIds += it }
        if (preloadedNextId != null || prefetchJob?.isActive == true) invalidatePreload()
        val currentTrack = _playbackState.value.currentTrack
        val activeMediaId = activeMediaId()
        if (activeMediaId != null && activeMediaId != currentTrack?.videoId) {
            return
        }
        if (currentTrack != null) {
            if (activeModuleId == com.example.data.atmos.AtmosProvider.MODULE_ID && !networkProblem) {
                // Decoder / audio-track / format failures do not "blame the stream" for YouTube, but for Atmos they mean
                // this device cannot play it: without this the retry would resolve the same Atmos stream again.
                repository.reportAtmosFailure(
                    currentTrack.videoId,
                    hard = category == StreamFailureCategory.DECODER_FAILURE ||
                        category == StreamFailureCategory.AUDIO_RENDERER_FAILURE ||
                        category == StreamFailureCategory.UNSUPPORTED_MEDIA_FORMAT ||
                        category == StreamFailureCategory.MALFORMED_MEDIA
                )
            } else if (StreamFailureClassifier.blamesStream(category)) {
                repository.reportPlaybackFailure(
                    currentTrack.videoId, activeProfileId, activeModuleId,
                    httpStatus = if (category == StreamFailureCategory.HTTP_AUTH_OR_EXPIRED_URL) 403 else null
                )
            }
            if (networkProblem && !autoRetryOnNetwork && !isOnline()) {
                deckHost?.pauseActive() ?: mediaController?.pause()
                _playbackState.update {
                    it.copy(isBuffering = false, isPlaying = false, statusMessage = null, errorMessage = appContext.getString(com.example.R.string.error_unable_to_connect))
                }
                return
            }
            refreshRetryBudget(currentTrack.videoId, activePositionMs().takeIf { it > 0L } ?: _playbackState.value.positionMs)
            if (autoRetryCount < MAX_AUTO_RETRIES) {
                autoRetryCount++
                val attempt = autoRetryCount
                val resumeAt = activePositionMs().takeIf { it > 0L } ?: _playbackState.value.positionMs
                val trackGen = trackGeneration.get()
                val resolveGen = resolveGeneration.get()
                SafeLog.i(
                    "PulsePlayer",
                    "Silent playback retry #$attempt for ${currentTrack.videoId} (category=$category, evictCache=$shouldEvictCache)"
                )
                _playbackState.update {
                    it.copy(
                        isBuffering = true,
                        errorMessage = null,
                        statusMessage = retryStatusText(attempt, MAX_AUTO_RETRIES, networkProblem && !isOnline())
                    )
                }
                // A broken stream must not be reused by the retry: drop it and resolve a fresh one.
                val brokenStream = com.example.audio.isImplausibleBitrate(_playbackState.value.audioBitrateKbps * 1000)
                if (brokenStream) repository.reportPlaybackFailure(currentTrack.videoId, activeProfileId, activeModuleId, httpStatus = null)
                retryJob?.cancel()
                if (networkProblem) PlaybackDiagnostics.recordNetworkRecovery("retry_after_error")
                retryJob = scope.launch {
                    delay(RETRY_BACKOFF_MS.getOrElse(attempt - 1) { 8_000L })
                    if (networkProblem) waitForNetwork(20_000L)
                    com.example.net.NetworkResilience.onNetworkChanged()
                    val intent = userIntent()
                    val sameTrack = trackGeneration.get() == trackGen &&
                        resolveGeneration.get() == resolveGen &&
                        _playbackState.value.currentTrack?.videoId == currentTrack.videoId
                    if (sameTrack && intent == PlaybackIntent.PAUSED) {
                        // Paused (user, headset, or audio focus) while backing off: do not restart audio out loud. The
                        // next Play resolves the track from the saved position, so just drop the retry spinner.
                        _playbackState.update { it.copy(isBuffering = false, statusMessage = null) }
                    } else if (TransitionPolicy.shouldResumeAfterRetry(sameTrack, intent == PlaybackIntent.PLAYING)) {
                        resolveAndPlayCurrent(
                            currentTrack,
                            forceRefresh = brokenStream || !networkProblem || attempt > 1,
                            resumePositionMs = resumeAt,
                            evictCacheFirst = (brokenStream || shouldEvictCache) && attempt == 1
                        )
                    }
                }
                return
            }
        }
        SafeLog.w("PulsePlayer", "Playback failed: ${error.errorCodeName}", error)
        deckHost?.pauseActive() ?: mediaController?.pause()
        val offline = !isOnline()
        _playbackState.update {
            it.copy(
                isBuffering = false,
                isPlaying = false,
                statusMessage = null,
                errorMessage = if (offline) appContext.getString(com.example.R.string.error_no_connection_resumes) else appContext.getString(com.example.R.string.error_unable_to_play),
                canTryAlternate = !offline && currentTrack != null
            )
        }
    }

    init {
        // Notification / lock-screen / headset Next and Previous land here (see MusicPlaybackService).
        PlaybackBridge.onSkipNext = { skipNext() }
        PlaybackBridge.onSkipPrevious = { skipPrevious() }
        PlaybackDiagnostics.cachedBytesProbe = { AudioCache.cachedBytesAt(appContext, activeCacheKey) }
        PlaybackBridge.onDeckHostAttached = { host ->
            scope.launch(Dispatchers.Main.immediate) { attachDeckHost(host) }
        }
        com.example.download.TrackDownloads.ensureLoaded(appContext)
        // native FRONT DSP going active / inactive moves ReplayGain between the DSP and the player volume
        scope.launch {
            SoundEngine.frontPcmActive.collect { onNormalizationOwnerChanged() }
        }
        // the outgoing deck's own native stage can change during a fade without the headline flag moving
        scope.launch {
            SoundEngine.stageVersion.collect { if (fadeOutgoingDeckId != null) applyVolume(force = true) }
        }
        // a settings edit, a different saved device profile, or a route change moves the ACTIVE preamp: recompute the
        // player volume at once (eased like an ownership change) instead of waiting for the next track
        scope.launch {
            SoundEngine.effectivePreampChanges().collect { onNormalizationOwnerChanged() }
        }
        // Pure Direct, Bit-perfect, or Original quality toggle must immediately force unity gain and drop crossfade/standby.
        var lastDirect = SoundEngine.config.value.direct
        scope.launch {
            SoundEngine.config.map { it.direct }.distinctUntilChanged().collect { direct ->
                if (direct != lastDirect || direct) {
                    lastDirect = direct
                    onDirectModeChanged(direct)
                }
            }
        }
        // PCM going to the DAC directly bypasses FRONT and every platform effect: re-derive who can apply the gain
        scope.launch {
            com.example.player.usb.UsbDirectConfig.streamingState.collect { onNormalizationOwnerChanged() }
        }
        scope.launch {
            com.example.player.aaudio.AAudioConfig.modeState.collect { onNormalizationOwnerChanged() }
        }
        scope.launch {
            repository.atmosConfig.collect { newConfig ->
                val changed = atmosConfig != newConfig
                atmosConfig = newConfig
                // The first probe walks the codec list: do it here, off the playback path.
                if (newConfig != null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    com.example.player.atmos.AtmosPlaybackEngine.refresh(appContext)
                }
                // A preloaded next track was resolved under the old setting.
                if (changed && (preloadedNextId != null || prefetchJob?.isActive == true)) {
                    invalidatePreload()
                    refreshPreload()
                }
            }
        }
        scope.launch {
            repository.audioQuality.collect { newQuality ->
                val changed = preferredQuality != newQuality
                preferredQuality = newQuality
                if (changed && (preloadedNextId != null || prefetchJob?.isActive == true)) {
                    invalidatePreload()
                    refreshPreload()
                }
            }
        }
        if (autoConnectService) {
            connectToService()
        } else {
            PlaybackBridge.deckHost?.let { attachDeckHost(it) }
        }
        startProgressTicker()
        setupNetworkConnectivityListener()
        // Clear Cache must never remove the stream that is playing or the prepared next one, even in a moment when no
        // data source happens to have it open (seek, rebuffer, chunk hand-over).
        AudioCache.protectedKeysProvider = { setOf(activeCacheKey, preloadedCacheKey) }
        if (autoConnectService) {
            // Prewarm extraction engine and open audio cache index immediately without artificial delay.
            scope.launch(Dispatchers.IO) {
                AudioCache.preInit(appContext)
                repository.prewarmEngine()
            }
        }
    }

    /** The stream profile to resolve with right now ("Auto" = best on Wi-Fi, normal on mobile data). */
    /**
     * The Atmos setup to use for a playback resolve, or null: setting off, or this device / output cannot play Atmos
     * (then the addon is not even asked, so nothing is slowed down). Not used for downloads or offline caching.
     */
    private fun atmosForPlayback(): com.example.data.atmos.AtmosConfig? =
        atmosConfig?.takeIf { com.example.player.atmos.AtmosPlaybackEngine.isEligible(appContext) }

    internal fun effectiveQuality(): AudioQualityProfile {
        if (SoundEngine.config.value.originalQuality) return AudioQualityProfile.HIGH
        val chosen = preferredQuality
        val wanted = if (chosen == AudioQualityProfile.AUTO) autoProfile() else chosen
        val weak = PlaybackExtras.current.weakNetworkFallback && System.currentTimeMillis() < weakNetworkUntilMs
        return if (weak && wanted == AudioQualityProfile.HIGH) AudioQualityProfile.BALANCED else wanted
    }

    // ---- weak network: two stalls close together step High down to Normal for a few minutes
    private var weakNetworkUntilMs = 0L
    private var stallStartedMs = 0L
    private var stallCounted = false
    private var previousStallMs = 0L
    private var lastSeekMs = 0L

    private fun watchForWeakNetwork(playbackState: Int, currentPosMs: Long) {
        val stalled = playbackState == Player.STATE_BUFFERING && activePlayWhenReady() &&
            resolveJob?.isActive != true && retryJob?.isActive != true
        if (!stalled) {
            stallStartedMs = 0L
            stallCounted = false
            return
        }
        val now = System.currentTimeMillis()
        if (stallStartedMs == 0L) { stallStartedMs = now; return }
        // the first load and the wait after a seek are not signs of a weak network
        if (stallCounted || now - stallStartedMs < 1_500L || currentPosMs < 5_000L || now - lastSeekMs < 6_000L) return
        stallCounted = true
        if (!PlaybackExtras.current.weakNetworkFallback || !isOnline()) return
        val again = now - previousStallMs < 90_000L
        previousStallMs = now
        if (!again) return
        val wasHigh = effectiveQuality() == AudioQualityProfile.HIGH && !SoundEngine.config.value.originalQuality
        weakNetworkUntilMs = now + 5 * 60_000L
        val track = _playbackState.value.currentTrack ?: return
        if (!wasHigh || com.example.download.TrackDownloads.fileFor(track.videoId) != null ||
            com.example.data.local.LocalMusic.uriFor(track.videoId) != null
        ) return
        SafeLog.i("PulsePlayer", "Weak network: continuing ${track.videoId} at Normal quality")
        resolveAndPlayCurrent(track, forceRefresh = true, resumePositionMs = currentPosMs, evictCacheFirst = false)
    }

    // ---- deeper preload: on unmetered networks keep the next three songs whole on disk
    private var deepPreloadJob: Job? = null

    private fun deepPreload(nextIndex: Int) {
        deepPreloadJob?.cancel()
        val st = _playbackState.value
        if (!PlaybackExtras.current.deepPreload || st.shuffleEnabled || st.repeatMode == RepeatModeState.ONE ||
            atmosForPlayback() != null
        ) return
        val upcoming = st.queue.drop(nextIndex.coerceAtLeast(0)).take(3)
        deepPreloadJob = scope.launch {
            delay(15_000L) // the playing song and the gapless preload get the connection first
            for (track in upcoming) {
                if (isMeteredNow() || com.example.net.OfflineMode.enabled || !isOnline()) return@launch
                if (com.example.download.TrackDownloads.fileFor(track.videoId) != null ||
                    com.example.data.local.LocalMusic.uriFor(track.videoId) != null
                ) continue
                runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        if (AudioCache.getPersistedStream(appContext, track.videoId) == null) {
                            repository.resolveAudioStream(
                                track.videoId, effectiveQuality(),
                                trackTitle = track.title, trackArtist = track.artist,
                                trackDurationSec = track.durationSeconds, allowJioSaavn = true
                            ).getOrNull()?.let { AudioCache.recordResolvedStream(appContext, track.videoId, it) }
                        }
                        SmartCache.writeFully(appContext, track.videoId)
                    }
                }
            }
        }
    }

    /**
     * The index of the song that follows the current one, or null when the queue ends (or repeat-one loops).
     * In shuffle the pick is made once and remembered ([plannedShuffleIndex]) so what gets preloaded into the player
     * is exactly what the next skip / end of song plays.
     */
    private fun peekNextIndex(state: PlaybackState, ignoreRepeatOne: Boolean = false): Int? {
        if (state.queue.isEmpty()) return null
        // repeat-one loops inside the player: nothing to preload, and the song ending never "advances" ...
        // ... but a Next press by the user still moves on (ignoreRepeatOne)
        if (!ignoreRepeatOne && state.repeatMode == RepeatModeState.ONE) return null
        if (state.shuffleEnabled && state.queue.size > 1) {
            val planned = plannedShuffleIndex
            if (planned in state.queue.indices && planned != state.currentIndex &&
                (!shuffleUnplayedFirst || state.queue[planned].videoId !in queuePlayed)
            ) return planned
            var candidates = state.queue.indices.filter {
                it != state.currentIndex && (!shuffleUnplayedFirst || state.queue[it].videoId !in queuePlayed)
            }
            if (candidates.isEmpty() && state.repeatMode == RepeatModeState.ALL) {
                candidates = state.queue.indices.filter { it != state.currentIndex }
            }
            val pick = candidates.randomOrNull() ?: return null
            plannedShuffleIndex = pick
            return pick
        }
        return when {
            state.currentIndex + 1 < state.queue.size -> state.currentIndex + 1
            state.repeatMode == RepeatModeState.ALL -> 0
            else -> null
        }
    }

    /** Forgets the preload bookkeeping (the player's playlist was replaced, so nothing is left to remove). */
    private fun resetPreloadState() {
        preloadedNextId = null
        preloadedNextIndex = -1
        preloadedMediaItem = null
        preloadedLoudnessDb = null
        preloadedStreamUrl = null
        preloadedPlaybackUri = ""
        preloadedCacheKey = ""
        preloadedMimeType = null
        preloadedTransportLabel = "DIRECT"
        preloadedHeaders = emptyMap()
        preloadedContentLength = 0L
        preloadedUseRangeChunks = false
        preloadedRangeChunkSizeBytes = 0L
        preloadedResolvedAtMs = 0L
        preloadedBitrateKbps = 0
        preloadedSampleRateHz = 0
        preloadedAudioReady = false
        lastPrefetchedId = null
        prefetchJob?.cancel()
        decorativePrefetchJob?.cancel()
        warmAheadTracker.reset()
        warmAheadJob?.cancel()
        _prefetchStatus.value = PrefetchStatus()
    }

    /** Removes the preloaded next item from the player and forgets it. */
    private fun invalidatePreload() {
        val had = preloadedNextId != null
        resetPreloadState()
        if (!had) return
        if (!crossfadeEngine.isFading) {
            crossfadeEngine.cancel(clearStandby = true, resetIncomingGain = false)
            _playbackState.update { st ->
                if (st.transitionState is PlaybackTransitionState.Preparing) {
                    st.copy(transitionState = PlaybackTransitionState.Idle)
                } else st
            }
        }
        deckHost?.clearGaplessNextItems() ?: run {
            val c = mediaController ?: return
            if (c.currentMediaItemIndex == 0 && c.mediaItemCount > 1) c.removeMediaItems(1, c.mediaItemCount)
        }
    }

    /** Call after any queue / shuffle / repeat change: keeps the preloaded song equal to what really plays next. */
    private fun refreshPreload() {
        val st = _playbackState.value
        val want = peekNextIndex(st)
        val wantId = want?.let { st.queue.getOrNull(it)?.videoId }
        if (preloadedNextId != null && (want != preloadedNextIndex || wantId != preloadedNextId)) invalidatePreload()
        prefetchNext()
    }

    /**
     * Records a failed prefetch of [videoId]: nothing of it stays preloaded, the "already prefetched" mark is cleared so
     * the track can be tried again, and a retry back-off (see [prefetchRetryDelayMs]) is armed so retries are
     * controlled instead of immediate.
     */
    private fun notePrefetchFailure(videoId: String) {
        prefetchFailureCount = if (prefetchFailedForId == videoId) prefetchFailureCount + 1 else 1
        prefetchFailedForId = videoId
        prefetchFailedAtMs = System.currentTimeMillis()
        if (lastPrefetchedId == videoId) lastPrefetchedId = null
        PlaybackDiagnostics.recordPrefetchFailed()
    }

    /** 8 s after the first failure, then 16 s, 32 s, and 60 s at most. */
    private fun prefetchRetryDelayMs(): Long =
        (PREFETCH_RETRY_BASE_MS shl (prefetchFailureCount - 1).coerceIn(0, 3)).coerceAtMost(PREFETCH_RETRY_MAX_MS)

    /** Forgets prefetch failures so the next attempt happens immediately (new network, new queue). */
    private fun clearPrefetchFailures() {
        prefetchFailedForId = null
        prefetchFailureCount = 0
        prefetchFailedAtMs = 0L
    }

    /**
     * Gets the next song ready before it is needed: resolves its stream (shared with the resolver cache), pulls
     * its first seconds into the disk cache, warms its artwork in Coil, and prepares it either for gapless
     * playback (when crossfade is off) or for standby dual-deck crossfade.
     */
    private fun prefetchNext() {
        val state = _playbackState.value
        val current = state.currentTrack ?: return
        val nextIndex = peekNextIndex(state) ?: return
        val next = state.queue.getOrNull(nextIndex) ?: return
        if (next.videoId == current.videoId && state.queue.size <= 1) return
        if (next.videoId == lastPrefetchedId) return
        val nextIsLocal = com.example.download.TrackDownloads.fileFor(next.videoId) != null ||
            com.example.data.local.LocalMusic.uriFor(next.videoId) != null
        if (!PrefetchPolicyRules.allowsNextPrefetch(prefetchDataPolicy, isMeteredNow(), nextIsLocal)) return
        if (!nextIsLocal && !OfflinePolicy.allowsNetworkLookahead(com.example.net.OfflineMode.enabled)) return
        if (prefetchFailedForId == next.videoId && System.currentTimeMillis() - prefetchFailedAtMs < prefetchRetryDelayMs()) return
        lastPrefetchedId = next.videoId
        prefetchJob?.cancel()
        decorativePrefetchJob?.cancel()
        PlaybackDiagnostics.recordPrefetchStarted()
        prefetchJob = scope.launch {
          try {
            val localFile = com.example.download.TrackDownloads.fileFor(next.videoId)
            var item: MediaItem? = null
            var loudnessDb: Double? = null
            var profile: String? = null
            var module: String? = null
            var badge = ""
            var kbps = 0
            var hz = 0
            var streamUrl: String? = null
            var playbackUri = ""
            var cacheKey = ""
            var mimeType: String? = null
            var transportLabel = "DIRECT"
            var headers: Map<String, String> = emptyMap()
            var clen = 0L
            var useRangeChunks = false
            var rangeChunkSizeBytes = 0L
            var resolvedAtMs = 0L
            var resolvedStream: com.example.data.innertube.ResolvedAudioStream? = null
            var isLocalReady = false

            val deviceItem = deviceMediaItem(next)
            if (deviceItem != null) {
                item = deviceItem
                badge = "On this device"
                transportLabel = "LOCAL"
                isLocalReady = true
            } else if (localFile != null) {
                item = localMediaItem(next, localFile)
                badge = "Downloaded \u2022 offline"
                transportLabel = "LOCAL"
                isLocalReady = true
            } else {
                val quality = effectiveQuality()
                val resolved = (streamResolverOverrideForTest?.invoke(next.videoId, quality, false)
                    ?: repository.resolveAudioStream(
                        next.videoId,
                        quality,
                        trackTitle = next.title,
                        trackArtist = next.artist,
                        trackDurationSec = next.durationSeconds,
                        atmos = atmosForPlayback(), allowJioSaavn = true
                    )).getOrNull()
                if (resolved != null) {
                    resolvedStream = resolved
                    item = remoteMediaItem(next, resolved)
                    loudnessDb = resolved.candidate.loudnessDb
                    profile = resolved.profileId
                    module = resolved.moduleId
                    streamUrl = resolved.mediaStreamUrl
                    playbackUri = resolved.url
                    cacheKey = AudioCache.canonicalKeyForStream(next.videoId, resolved)
                    mimeType = resolved.mimeTypeOverride
                    transportLabel = resolved.transportLabel
                    headers = resolved.headers
                    clen = resolved.candidate.contentLengthBytes
                    useRangeChunks = resolved.useRangeChunks
                    rangeChunkSizeBytes = resolved.rangeChunkSizeBytes
                    resolvedAtMs = System.currentTimeMillis()
                    badge = resolved.candidate.technicalBadge
                    kbps = (resolved.candidate.bitrateBps / 1000).coerceAtLeast(0)
                    hz = resolved.candidate.sampleRateHz.coerceAtLeast(0)
                    AudioCache.recordResolvedStream(appContext, next.videoId, resolved)
                }
            }
            if (item == null) {
                notePrefetchFailure(next.videoId)
                _prefetchStatus.value = PrefetchStatus(
                    videoId = next.videoId,
                    readiness = PrefetchReadiness.FAILED,
                    failureReason = "Stream resolution returned null"
                )
                return@launch
            }
            val st = _playbackState.value
            val stillNext = peekNextIndex(st) == nextIndex && st.queue.getOrNull(nextIndex)?.videoId == next.videoId
            if (!stillNext || badPreloadIds.contains(next.videoId) || activeMediaId() != st.currentTrack?.videoId) {
                if (!stillNext) lastPrefetchedId = null
                return@launch
            }

            // NOTHING is committed as "preloaded" yet: the stream is resolved but its audio is not verified. The preload
            // state (and preloadedNextId, which goToIndex / crossfade / gapless treat as "ready to consume") is only
            // written below, after the warm has verified the bytes. A failed warm therefore leaves no stale preload.
            val warmResult: AudioCache.WarmResult = if (isLocalReady) {
                _prefetchStatus.value = PrefetchStatus(
                    videoId = next.videoId,
                    readiness = PrefetchReadiness.AUDIO_CACHE_READY,
                    transportLabel = transportLabel
                )
                AudioCache.WarmResult(success = true, cachedBytes = 0L, cacheKey = cacheKey)
            } else {
                val res = resolvedStream!!
                _prefetchStatus.value = PrefetchStatus(
                    videoId = next.videoId,
                    readiness = PrefetchReadiness.STREAM_RESOLVED,
                    transportLabel = transportLabel
                )
                _prefetchStatus.value = PrefetchStatus(
                    videoId = next.videoId,
                    readiness = PrefetchReadiness.CACHE_WARMING,
                    transportLabel = transportLabel
                )
                AudioCache.warmDetailed(
                    appContext, res, videoId = next.videoId,
                    maxWarmBytes = PrefetchPolicyRules.warmByteCap(prefetchDataPolicy, isMeteredNow())
                )
            }

            val stAfterWarm = _playbackState.value
            val stillNextAfter = peekNextIndex(stAfterWarm) == nextIndex &&
                stAfterWarm.queue.getOrNull(nextIndex)?.videoId == next.videoId
            if (!stillNextAfter || badPreloadIds.contains(next.videoId) || activeMediaId() != stAfterWarm.currentTrack?.videoId) {
                if (!stillNextAfter) lastPrefetchedId = null
                return@launch
            }

            val postWarmReadiness = when {
                isLocalReady -> PrefetchReadiness.AUDIO_CACHE_READY
                warmResult.isManifestOnly -> PrefetchReadiness.UNWARMED_MANIFEST
                warmResult.success -> PrefetchReadiness.AUDIO_CACHE_READY
                else -> PrefetchReadiness.FAILED
            }
            _prefetchStatus.value = PrefetchStatus(
                videoId = next.videoId,
                readiness = postWarmReadiness,
                warmedBytes = warmResult.cachedBytes,
                transportLabel = transportLabel,
                failureReason = warmResult.failureReason
            )

            if (!isLocalReady && !warmResult.success) {
                // Failed warm: nothing was committed, so there is no preload to clear. Clear the "already prefetched"
                // mark and arm the back-off so the next prefetchNext() call retries in a controlled way.
                notePrefetchFailure(next.videoId)
                return@launch
            }

            // Verified (local file, or audio bytes confirmed in the disk cache, or a persisted manifest): commit now.
            clearPrefetchFailures()
            preloadedStreamUrl = streamUrl
            preloadedPlaybackUri = playbackUri
            preloadedCacheKey = cacheKey
            preloadedMimeType = mimeType
            preloadedTransportLabel = transportLabel
            preloadedHeaders = headers
            preloadedContentLength = clen
            preloadedUseRangeChunks = useRangeChunks
            preloadedRangeChunkSizeBytes = rangeChunkSizeBytes
            preloadedResolvedAtMs = resolvedAtMs
            preloadedMediaItem = item
            preloadedLoudnessDb = loudnessDb
            preloadedProfileId = profile
            preloadedModuleId = module
            preloadedBadge = badge
            preloadedBitrateKbps = kbps
            preloadedSampleRateHz = hz
            preloadedAudioReady = isLocalReady || (warmResult.success && !warmResult.isManifestOnly)
            preloadedNextIndex = nextIndex
            preloadedNextId = next.videoId

            if (!isCrossfadeEligibleMode(stAfterWarm)) {
                _prefetchStatus.update { it.copy(readiness = PrefetchReadiness.PLAYER_PREPARING) }
                val addedGapless = if (deckHost != null) {
                    deckHost?.addGaplessNextItem(item)
                    true
                } else {
                    runOnMainSync {
                        val controller = mediaController
                        if (controller != null && controller.mediaItemCount == 1) {
                            controller.addMediaItem(item)
                            true
                        } else {
                            false
                        }
                    }
                }
                if (addedGapless && _prefetchStatus.value.videoId == next.videoId) {
                    _prefetchStatus.update { it.copy(readiness = PrefetchReadiness.PLAYER_READY) }
                }
            }

            // Only real audio counts as a ready prefetch; a manifest-only prefetch prepared no audio segment.
            if (preloadedAudioReady) {
                PlaybackDiagnostics.recordPrefetchReady()
            } else {
                PlaybackDiagnostics.recordPrefetchManifestOnly()
            }
            scheduleDecorativePrefetch(next)
            warmSongAfter(nextIndex)
            deepPreload(nextIndex)
          } catch (e: kotlinx.coroutines.CancellationException) {
              // Cancelled mid-flight (queue changed / skip): forget the "already prefetched" mark so this track can be
              // prefetched again later instead of being silently skipped forever.
              PlaybackDiagnostics.recordPrefetchCancelled()
              if (lastPrefetchedId == next.videoId && preloadedNextId != next.videoId) lastPrefetchedId = null
              if (_prefetchStatus.value.videoId == next.videoId) {
                  _prefetchStatus.value = PrefetchStatus()
              }
              throw e
          }
        }
    }

    /**
     * Loads non-essential artwork, motion canvas, and SponsorBlock segments sequentially AFTER audio prefetch,
     * never while playback is buffering, and skips heavy decorative assets on metered connections.
     */
    private fun scheduleDecorativePrefetch(next: TrackItem) {
        decorativePrefetchJob?.cancel()
        decorativePrefetchJob = scope.launch(Dispatchers.IO) {
            delay(350L)
            var spin = 0
            while (spin < 10 && (_playbackState.value.isBuffering || activePlaybackState() == Player.STATE_BUFFERING)) {
                delay(500L)
                spin++
            }
            if (_playbackState.value.isBuffering || activePlaybackState() == Player.STATE_BUFFERING) {
                return@launch
            }
            val metered = runCatching {
                (appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered
            }.getOrDefault(false)
            val lowBandwidthMode = metered || effectiveQuality() == AudioQualityProfile.DATA_SAVER

            runCatchingCancellable {
                val loader = coil.Coil.imageLoader(appContext)
                val sizePx = if (lowBandwidthMode) 400 else 800
                val art = ArtworkRegistry.hdUrl(next, sizePx)
                if (art.isNotBlank()) {
                    loader.execute(
                        coil.request.ImageRequest.Builder(appContext)
                            .data(art)
                            .size(sizePx)
                            .allowRgb565(lowBandwidthMode)
                            .build()
                    )
                }
            }
            if (!lowBandwidthMode && !_playbackState.value.isBuffering) {
                runCatchingCancellable {
                    com.example.canvas.CanvasServices.hdResolver(appContext).resolve(next).getOrNull()?.let { hdUrl ->
                        val sized = ArtworkRegistry.capAppleSize(hdUrl, 1080)
                        ArtworkRegistry.remember(next.videoId, sized)
                    }
                }
                if (com.example.canvas.CanvasServices.animatedEnabled || com.example.canvas.CanvasServices.spotifyEnabled) {
                    runCatchingCancellable {
                        com.example.canvas.CanvasServices.resolver(appContext).resolve(next)
                    }
                }
            }
            if (skipIntrosOutros && !_playbackState.value.isBuffering) {
                runCatchingCancellable { SponsorBlockClient.fetchSegments(next.videoId) }
            }
        }
    }

    private fun localMediaItem(track: TrackItem, file: java.io.File): MediaItem =
        MediaItem.Builder()
            .setMediaId(track.videoId)
            .setUri(Uri.fromFile(file))
            .setMediaMetadata(metadataFor(track))
            .build()

    /** A song from the phone's own storage (Settings > Library > local audio files), opened by content URI. */
    private fun deviceMediaItem(track: TrackItem): MediaItem? {
        val uri = com.example.data.local.LocalMusic.uriFor(track.videoId) ?: return null
        return MediaItem.Builder()
            .setMediaId(track.videoId)
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(com.example.data.model.displayArtists(track.artist))
                    .setAlbumTitle(track.album.ifBlank { "Mixtape" })
                    .apply { if (track.thumbnailUrl.isNotBlank()) setArtworkUri(Uri.parse(track.thumbnailUrl)) }
                    .build()
            )
            .build()
    }

    private fun remoteMediaItem(track: TrackItem, resolved: com.example.data.innertube.ResolvedAudioStream): MediaItem =
        MediaItem.Builder()
            .setMediaId(track.videoId)
            .setUri(resolved.url)
            .apply { if (!resolved.mimeTypeOverride.isNullOrBlank()) setMimeType(resolved.mimeTypeOverride) }
            .setMediaMetadata(metadataFor(track))
            .build()

    /** Same cover for the notification, lock screen and the app: the canonical one (see [ArtworkRegistry]). */
    private fun metadataFor(track: TrackItem): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(com.example.data.model.displayArtists(track.artist))
            .setAlbumTitle(track.album.ifBlank { "Mixtape" })
            .apply {
                val art = ArtworkRegistry.hdUrl(track, 800)
                if (art.isNotBlank()) setArtworkUri(Uri.parse(art))
            }
            .build()

    private fun autoProfile(): AudioQualityProfile = runCatching {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        if (cm.isActiveNetworkMetered) AudioQualityProfile.BALANCED else AudioQualityProfile.HIGH
    }.getOrDefault(AudioQualityProfile.HIGH)

    private fun isOnline(): Boolean = runCatching {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        cm.hasUsableNetwork()
    }.getOrDefault(true)

    private suspend fun waitForNetwork(timeoutMs: Long) {
        var waited = 0L
        while (!isOnline() && waited < timeoutMs) { delay(500); waited += 500 }
    }

    @Volatile
    private var lastActiveNetwork: android.net.Network? = null

    /**
     * After a real network switch the current stream's URL may be dead. A healthy READY deck keeps playing from its
     * buffer (its own error path re-resolves at the saved position if the old socket then fails). Only a deck that is
     * already starved is refreshed now, at its current position, and only when no resolve / retry is in flight.
     */
    private fun recoverStalledActiveStream() {
        scope.launch {
            val track = _playbackState.value.currentTrack ?: return@launch
            if (resolveJob?.isActive == true || retryJob?.isActive == true) return@launch
            if (!isActiveTrackMedia(activeMediaId()) || activePlaybackState() != Player.STATE_BUFFERING || userIntent() != PlaybackIntent.PLAYING) return@launch
            val key = activeCacheKey
            val clen = activeContentLengthBytes
            if (withContext(Dispatchers.IO) { AudioCache.isFullyCached(appContext, key, clen) }) return@launch // plays from disk
            if (resolveJob?.isActive == true || retryJob?.isActive == true) return@launch   // something started meanwhile
            PlaybackDiagnostics.recordNetworkRecovery("stalled_resolve")
            resolveAndPlayCurrent(track, forceRefresh = true, resumePositionMs = activePositionMs(), evictCacheFirst = false)
        }
    }

    /** A song that stopped on an error is retried (and keeps playing) as soon as the connection is back. */
    private fun retryAfterNetworkReturn() {
        val state = _playbackState.value
        val trackId = state.currentTrack?.videoId
        if (autoRetryOnNetwork && state.errorMessage != null && trackId != null && retryJob?.isActive != true) {
            val gen = trackGeneration.get()
            retryJob = scope.launch {
                delay(600)
                val latest = _playbackState.value
                if (trackGeneration.get() == gen &&
                    latest.currentTrack?.videoId == trackId &&
                    latest.errorMessage != null
                ) {
                    retryCurrentTrack()
                }
            }
        }
    }

    private fun setupNetworkConnectivityListener() {
        runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            val request = android.net.NetworkRequest.Builder()
                .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val callback = object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    // New network: forget pooled sockets / DNS answers tied to the old one.
                    com.example.net.NetworkResilience.onNetworkChanged()
                    // Stream URLs are bound to the IP they were resolved on: after a real network switch the cached
                    // ones and the preloaded next song would 403 / stall, so drop them and resolve again.
                    val active = cm?.activeNetwork
                    if (active != null && lastActiveNetwork == null) {
                        // first callback after start: this is the baseline network, not a switch, so streams saved
                        // by an earlier run stay usable (they were resolved on this network)
                        lastActiveNetwork = active
                    } else if (isRealNetworkChange(lastActiveNetwork, active)) {
                        lastActiveNetwork = active
                        lastNetworkChangeAtMs = System.currentTimeMillis()
                        PlaybackDiagnostics.recordNetworkRecovery("network_changed")
                        repository.invalidateAllStreams()
                        recoverStalledActiveStream()
                        scope.launch {
                            invalidatePreload()
                            // don't wait for the song to end: resolve the next one on the new network now
                            lastPrefetchedId = null
                            clearPrefetchFailures()
                            prefetchNext()
                        }
                    }
                    retryAfterNetworkReturn()
                }

                // The same network can come back (or finally validate) without a new onAvailable: a song that gave up while
                // offline must still pick itself up again.
                override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                    if (caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) retryAfterNetworkReturn()
                }
            }
            connectivityCallback = callback
            cm?.registerNetworkCallback(request, callback)
        }
    }

    private fun attachDeckHost(host: CrossfadeDeckHost) {
        if (deckHost !== host) {
            deckHost = host
            host.setEventListener(deckHostListener)
            crossfadeEngine.attachHost(host)
        }
        hostOrControllerSignal.complete(Unit)
        setPlaybackSpeedAndPitch(desiredSpeed, desiredPitch)
        applyVolume(force = true)
    }

    private fun connectToService() {
        if (mediaController?.isConnected == true || controllerFuture != null) {
            PlaybackBridge.deckHost?.let { attachDeckHost(it) }
            return
        }
        val sessionToken = SessionToken(
            appContext,
            ComponentName(appContext, MusicPlaybackService::class.java)
        )
        val future = MediaController.Builder(appContext, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }.onSuccess { controller ->
                    mediaController = controller
                    controller.addListener(playerListener)
                    PlaybackBridge.deckHost?.let { attachDeckHost(it) }
                    hostOrControllerSignal.complete(Unit)
                    setPlaybackSpeedAndPitch(desiredSpeed, desiredPitch)
                    applyVolume(force = true)
                }.onFailure {
                    controllerFuture = null
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val pbState = activePlaybackState()
                val playing = activeIsPlaying()
                var nextDelayMs = if (playing) 250L else 750L
                // just paused / stopped: keep the exact spot
                if (!playing && sessionWasPlaying) { sessionWasPlaying = false; persistSession(force = true) }
                else if (playing) sessionWasPlaying = true

                if (pbState != Player.STATE_IDLE) {
                    if (isActiveTrackMedia(activeMediaId())) {
                        val tickGeneration = trackGeneration.get()
                        val pos = activePositionMs()
                        val dur = activeDurationMs().takeIf { it > 0L }
                            ?: _playbackState.value.durationMs
                        if (pendingSeekTargetMs >= 0L && pendingSeekGeneration != tickGeneration) {
                            pendingSeekTargetMs = -1L // the seek belonged to the previous track
                        }
                        val pendingTarget = pendingSeekTargetMs
                        if (pendingTarget >= 0L) {
                            val ageMs = android.os.SystemClock.elapsedRealtime() - pendingSeekSetAtMs
                            if (kotlin.math.abs(pos - pendingTarget) <= 1_500L || ageMs > 4_000L) {
                                pendingSeekTargetMs = -1L
                            }
                        }
                        val effectivePos = if (pendingSeekTargetMs >= 0L) pendingSeekTargetMs else pos
                        _playbackState.update { state ->
                            // the track changed while this tick was reading the old one: drop its position
                            if (trackGeneration.get() != tickGeneration) return@update state
                            if (state.positionMs != effectivePos || state.durationMs != dur) {
                                state.copy(positionMs = effectivePos, durationMs = dur)
                            } else {
                                state
                            }
                        }
                        applyVolume()
                        // Skip non-musical intro / outro / music_offtopic chapters when enabled (once per segment).
                        val activeId = _playbackState.value.currentTrack?.videoId
                        if (sponsorSkipTrackId != activeId) {
                            // new song: forget what was skipped on the previous one (the set used to grow forever)
                            skippedSegmentKeys.clear()
                            sponsorSkipTrackId = activeId
                            persistSession(force = true)   // a new song started: save it at once
                        } else if (pos < 3_000L && sponsorLastPosMs - pos > 10_000L) {
                            // same song started over (repeat one / replay): its intro must be skipped again
                            skippedSegmentKeys.clear()
                        }
                        sponsorLastPosMs = pos
                        if (playing) persistSession()
                        if (playing && skipIntrosOutros && !activeId.isNullOrBlank()) {
                            val pair = skipSegmentsForTrack
                            if (pair?.first != activeId) {
                                fetchSponsorSegments(activeId)
                            } else {
                                val hit = SponsorBlockClient.findSkip(pair.second, pos)
                                if (hit != null) {
                                    val segKey = "$activeId:${hit.startMs}:${hit.endMs}"
                                    if (skippedSegmentKeys.add(segKey)) {
                                        if (hit.category == "outro" && dur > 0L && hit.endMs >= dur - 2_500L) {
                                            skipNext()
                                        } else {
                                            seekTo(hit.endMs)
                                        }
                                    }
                                }
                            }
                        }
                        // 8 s of real playback = this client works: it becomes the first choice for the next songs
                        if (pos > 8_000L && playing) {
                            val playingId = _playbackState.value.currentTrack?.videoId
                            if (playingId != null && playingId != workedNotedFor) {
                                workedNotedFor = playingId
                                repository.noteStreamWorked(activeProfileId)
                            }
                        }
                        // Ensure the next track is preloaded well before the crossfade window opens
                        val prefetchWindowMs = maxOf(20_000L, crossfadeMs + 12_000L)
                        if (dur > 0L && dur - pos in 1L..prefetchWindowMs) prefetchNext()
                        maybeStartOverlapCrossfade(pos, dur)
                        watchForStuckBuffering(pbState, pos)
                        watchForWeakNetwork(pbState, pos)

                        if (playing && crossfadeMs > 0L && dur >= CrossfadeVolumeCurve.MIN_TRACK_DURATION_MS && !crossfadeEngine.isFading) {
                            val effFade = minOf(crossfadeMs, dur / 3L).coerceAtLeast(1_000L)
                            if (dur - pos <= effFade + 1_500L) {
                                nextDelayMs = 60L
                            }
                        }
                    } else {
                        // Previous media item is still loaded while resolving a newly selected track: keep it silent.
                        if (resolveJob?.isActive == true) {
                            deckHost?.setActiveVolume(0f) ?: mediaController?.let {
                                lastAppliedVolume = 0f
                                it.volume = 0f
                            }
                        }
                        bufferingSinceMs = 0L
                    }
                } else {
                    bufferingSinceMs = 0L
                }
                delay(nextDelayMs)
            }
        }
    }

    /**
     * A song that sits on "buffering" without any error (throttled / stalled stream, dead connection reuse) used to
     * hang forever. If the player has been starved for [STUCK_BUFFERING_MS] while online, throw the stream away, tell
     * the resolver that this extractor served a bad stream, and start again from where it stopped, up to 3 times.
     */
    private fun watchForStuckBuffering(playbackState: Int, currentPosMs: Long) {
        val starving = playbackState == Player.STATE_BUFFERING && activePlayWhenReady() &&
            resolveJob?.isActive != true && retryJob?.isActive != true
        val now = System.currentTimeMillis()
        if (!starving) {
            bufferingSinceMs = 0L
            // Played on healthily since the last recovery: a later, unrelated stall starts a fresh count.
            if (shouldForgetStuckRetries(stuckRetries, playbackState, now, stuckRecoveredAtMs)) stuckRetries = 0
            return
        }
        if (bufferingSinceMs == 0L) { bufferingSinceMs = now; return }
        if (now - bufferingSinceMs < STUCK_BUFFERING_MS) return
        bufferingSinceMs = now
        if (!isOnline()) return // offline: the network callback resumes playback, re-resolving would only fail
        val track = _playbackState.value.currentTrack ?: return
        if (stuckRetries >= 3) {
            SafeLog.w("PulsePlayer", "Stuck buffering retry limit reached for ${track.videoId}")
            _playbackState.update {
                it.copy(isBuffering = false, isPlaying = false, errorMessage = appContext.getString(com.example.R.string.error_unable_to_play))
            }
            deckHost?.pauseActive() ?: mediaController?.pause()
            return
        }
        stuckRetries++
        stuckRecoveredAtMs = now
        SafeLog.i("PulsePlayer", "Stuck buffering recovery #$stuckRetries for ${track.videoId} (preserving cached bytes)")
        // A first stall is usually a slow connection, not a bad client: only a repeat on the same song blames the stream.
        if (stuckRetries >= 2) repository.reportPlaybackFailure(track.videoId, activeProfileId, activeModuleId)
        com.example.net.NetworkResilience.onNetworkChanged()
        _playbackState.update { it.copy(statusMessage = null) }
        // Stall while buffering indicates server throttling/connection stall rather than corrupt cache bytes:
        // preserve valid cached ranges while resolving a fresh stream URL from the current position.
        resolveAndPlayCurrent(track, forceRefresh = true, resumePositionMs = currentPosMs, evictCacheFirst = false)
    }

    /** "Play next": the song goes right after the one playing (moved there if it was already queued). */
    /** Returns false when [track] is the song already playing (nothing to queue). */
    fun playNext(track: TrackItem): Boolean {
        val cur = _playbackState.value
        if (cur.currentTrack == null) { playTrack(track); return true }
        val t = ArtworkRegistry.canonical(track)
        if (t.videoId == cur.currentTrack.videoId) return false
        val list = cur.queue.toMutableList()
        var curIdx = cur.currentIndex
        val existing = list.indexOfFirst { it.videoId == t.videoId }
        if (existing >= 0) {
            list.removeAt(existing)
            if (existing < curIdx) curIdx--
            val shifted = playHistory.filter { it != existing }.map { if (it > existing) it - 1 else it }
            playHistory.clear(); playHistory.addAll(shifted)
        }
        val at = (curIdx + 1).coerceIn(0, list.size)
        list.add(at, t)
        val history = playHistory.map { if (it >= at) it + 1 else it }
        playHistory.clear(); playHistory.addAll(history)
        queuePlayed.remove(t.videoId)
        plannedShuffleIndex = if (cur.shuffleEnabled) at else -1
        _playbackState.update { it.copy(queue = list, currentIndex = curIdx, playedQueueIds = queuePlayed.toSet()) }
        refreshPreload()
        return true
    }

    /** Called when the app leaves the screen: honours Settings > "Background playback". */
    fun onAppBackgrounded() {
        if (!backgroundPlaybackEnabled) pause()
    }

    /**
     * The app came back to the screen. If a song sits paused on a stream URL that has expired (or was resolved on
     * another network), quietly re-resolve it paused in the background, so Play is still instant instead of failing
     * first and then retrying. Does nothing while playing, while loading, or when the stream is still good.
     */
    fun onAppForegrounded() {
        val st = _playbackState.value
        val track = st.currentTrack ?: return
        if (restoredSessionPending || prewarmRunning || st.isPlaying || st.errorMessage != null) return
        if (!isActiveTrackMedia(activeMediaId()) || activeIsPlaying()) return
        if (activePlayWhenReady()) return // buffering mid-song: the user still wants sound, a paused reload would silently stop it
        if (activePlaybackState() == Player.STATE_IDLE) return
        val url = activeStreamUrl?.takeIf { it.isNotBlank() } ?: return   // local / downloaded files have no stream URL
        val pos = activePositionMs()
        val durMs = st.durationMs.takeIf { it > 0L } ?: (track.durationSeconds * 1000L)
        val neededSec = if (durMs > 0L) ((durMs - pos).coerceAtLeast(0L) / 1000L) + 180L else 180L
        val networkChanged = activeStreamResolvedAtMs in 1L until lastNetworkChangeAtMs
        val expired = !AudioCache.isStreamUrlUnexpired(url, minRemainingSec = neededSec)
        if (!networkChanged && !expired) return
        if (!isOnline()) return
        val cacheKey = activeCacheKey
        val clen = activeContentLengthBytes
        val gen = trackGeneration.get()
        scope.launch {
            val fullyCached = withContext(Dispatchers.IO) { AudioCache.isFullyCached(appContext, cacheKey, clen) }
            if (fullyCached) return@launch                                   // plays from disk, the URL is not needed
            val now = _playbackState.value
            if (trackGeneration.get() != gen || now.isPlaying || now.currentTrack?.videoId != track.videoId) return@launch
            if (prewarmRunning || activeIsPlaying() || activePlayWhenReady()) return@launch
            prewarmGen = trackGeneration.get()
            prewarmRunning = true
            playWhenPrewarmed = false
            resolveAndPlayCurrent(track, forceRefresh = true, resumePositionMs = activePositionMs(), startPaused = true)
        }
    }

    /** Returns the genuinely stored resume position for [videoId], or 0 if not resumable. */
    fun savedResumePositionMs(videoId: String): Long =
        sessionStore.getTrackPosition(videoId)

    /**
     * Handles Continue Listening taps without restarting, re-resolving, or wiping the queue/history
     * when [rawTrack] is already the active, paused, or restored track.
     */
    fun continueListeningOrPlay(rawTrack: TrackItem, rawQueue: List<TrackItem> = listOf(rawTrack)) {
        val state = _playbackState.value
        val activeTrack = state.currentTrack
        if (activeTrack?.videoId == rawTrack.videoId) {
            if (restoredSessionPending) {
                startRestoredSession(activeTrack)
                return
            }
            if (activeIsPlaying() || state.isPlaying) {
                return
            }
            if (isActiveTrackMedia(activeMediaId()) &&
                activePlaybackState() != Player.STATE_IDLE &&
                state.errorMessage == null
            ) {
                togglePlayPause()
                return
            }
            pendingTransitionStartMs = android.os.SystemClock.elapsedRealtime()
            resolveAndPlayCurrent(
                activeTrack,
                forceRefresh = state.errorMessage != null,
                resumePositionMs = state.positionMs
            )
            return
        }
        val storedResumePos = sessionStore.getTrackPosition(rawTrack.videoId)
        playTrack(rawTrack, rawQueue, initialPositionMs = storedResumePos)
    }

    fun playTrack(
        rawTrack: TrackItem,
        rawQueue: List<TrackItem> = listOf(rawTrack),
        initialPositionMs: Long = 0L
    ) {
        val prevState = _playbackState.value
        val prevTrack = prevState.currentTrack
        if (prevTrack != null && prevTrack.videoId != rawTrack.videoId) {
            val prevPos = activePositionMs().takeIf { isActiveTrackMedia(activeMediaId()) } ?: prevState.positionMs
            val prevDur = activeDurationMs().takeIf { it > 0L } ?: prevState.durationMs
            sessionStore.saveTrackPosition(prevTrack.videoId, prevPos, prevDur)
        } else if (prevTrack?.videoId == rawTrack.videoId && initialPositionMs <= 0L) {
            if (restoredSessionPending) {
                startRestoredSession(prevTrack)
                return
            }
            if (isActiveTrackMedia(activeMediaId()) &&
                activePlaybackState() != Player.STATE_IDLE &&
                prevState.errorMessage == null
            ) {
                if (!activeIsPlaying() && !prevState.isPlaying) {
                    togglePlayPause()
                }
                return
            }
        }

        cancelCrossfade()
        autoplayJob?.cancel()
        retryJob?.cancel()
        extendJob?.cancel()
        localMetaJob?.cancel()
        decorativePrefetchJob?.cancel()
        trackGeneration.incrementAndGet()
        pendingSeekTargetMs = -1L
        val clampedStartPos = initialPositionMs.coerceAtLeast(0L)
        pendingInitialSeekMs = clampedStartPos
        pendingTransitionStartMs = android.os.SystemClock.elapsedRealtime()
        restoredSessionPending = false
        sessionRestoreDone = true

        val track = ArtworkRegistry.canonical(rawTrack)
        val rawEffective = if (rawQueue.any { it.videoId == track.videoId }) {
            rawQueue
        } else {
            listOf(track) + rawQueue
        }
        val effectiveQueue = if (rawEffective.size <= 25) {
            rawEffective.map { ArtworkRegistry.canonical(it) }
        } else {
            // Avoid blocking track startup with 200+ regex upscales on the main thread; warm registry off-thread.
            queueWarmJob?.cancel()
            queueWarmJob = scope.launch(Dispatchers.Default) {
                rawEffective.forEach { ArtworkRegistry.remember(it.videoId, it.thumbnailUrl) }
            }
            rawEffective
        }
        plannedShuffleIndex = -1
        stuckRetries = 0
        val startIndex = effectiveQueue.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0)

        playHistory.clear()
        queuePlayed.clear()
        queuePlayed += track.videoId

        _playbackState.update {
            it.copy(
                playedQueueIds = queuePlayed.toSet(),
                currentTrack = track,
                queue = effectiveQueue,
                currentIndex = startIndex,
                positionMs = clampedStartPos,
                durationMs = track.durationSeconds * 1000L,
                isBuffering = !hasImmediateAudioForTrack(track),
                errorMessage = null,
                activeFormatBadge = "",
                audioBitrateKbps = 0,
                audioSampleRateHz = 0,
                transitionState = PlaybackTransitionState.Idle,
                lyricsState = LyricsState.Loading
            )
        }

        autoRetriedVideoId = null
        resolveAndPlayCurrent(track, resumePositionMs = clampedStartPos)
        loadLyricsForTrack(track.videoId)
        onTrackStarted(track)
    }

    fun playQueue(tracks: List<TrackItem>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        val ordered = if (shuffle) tracks.shuffled() else tracks
        val safeIndex = startIndex.coerceIn(0, ordered.lastIndex)
        _playbackState.update { it.copy(shuffleEnabled = shuffle) }
        playTrack(ordered[safeIndex], ordered)
    }

    /**
     * Puts [track] at the end of the queue. If it is already queued (e.g. you are playing the whole album it
     * belongs to) it is moved to the end instead of being silently ignored. Returns false only when it is the
     * song that is playing right now.
     */
    fun addToQueue(track: TrackItem): Boolean {
        val current = _playbackState.value
        if (current.currentTrack == null) {
            playTrack(track)
            return true
        }
        val t = ArtworkRegistry.canonical(track)
        if (t.videoId == current.currentTrack.videoId) return false
        val list = current.queue.toMutableList()
        var curIdx = current.currentIndex
        val existing = list.indexOfFirst { it.videoId == t.videoId }
        if (existing >= 0) {
            list.removeAt(existing)
            if (existing < curIdx) curIdx--
            val shifted = playHistory.filter { it != existing }.map { if (it > existing) it - 1 else it }
            playHistory.clear(); playHistory.addAll(shifted)
        }
        list.add(t)
        queuePlayed.remove(t.videoId)
        plannedShuffleIndex = -1
        _playbackState.update { it.copy(queue = list, currentIndex = curIdx, playedQueueIds = queuePlayed.toSet()) }
        refreshPreload()
        return true
    }

    fun removeFromQueue(index: Int) {
        val state = _playbackState.value
        if (index !in state.queue.indices || index == state.currentIndex) return
        val mutable = state.queue.toMutableList()
        mutable.removeAt(index)
        val adjustedCurrent = if (index < state.currentIndex) state.currentIndex - 1 else state.currentIndex
        val shifted = playHistory.filter { it != index }.map { if (it > index) it - 1 else it }
        playHistory.clear(); playHistory.addAll(shifted)
        plannedShuffleIndex = -1
        _playbackState.update { it.copy(queue = mutable, currentIndex = adjustedCurrent) }
        refreshPreload()
    }

    /** Empties "Up Next": only the song that is playing stays in the queue. */
    fun clearUpNext() {
        autoplayJob?.cancel()
        extendJob?.cancel()
        val state = _playbackState.value
        val current = state.queue.getOrNull(state.currentIndex) ?: return
        if (state.queue.size <= 1) return
        playHistory.clear()
        plannedShuffleIndex = -1
        _playbackState.update { it.copy(queue = listOf(current), currentIndex = 0) }
        refreshPreload()
    }

    /**
     * Drag-to-reorder: moves the song at [from] so it ends up at [to]. The playing song keeps playing (its
     * index follows it), and the back-history indices are remapped so Previous still goes to the right song.
     */
    fun moveInQueue(from: Int, to: Int) {
        val state = _playbackState.value
        if (from == to || from !in state.queue.indices || to !in state.queue.indices) return
        val list = state.queue.toMutableList()
        list.add(to, list.removeAt(from))
        fun remap(i: Int): Int = when {
            i == from -> to
            from < to && i in (from + 1)..to -> i - 1
            from > to && i in to until from -> i + 1
            else -> i
        }
        val remapped = playHistory.map { remap(it) }
        playHistory.clear(); playHistory.addAll(remapped)
        plannedShuffleIndex = -1
        _playbackState.update { it.copy(queue = list, currentIndex = remap(it.currentIndex)) }
        refreshPreload()
    }

    fun skipToQueueIndex(index: Int) = goToIndex(index, recordHistory = true)

    private fun goToIndex(
        index: Int,
        recordHistory: Boolean,
        fromPreload: Boolean = false,
        crossfadeFromTrack: TrackItem? = null,
        commitResult: CrossfadeCommitResult? = null,
        fallbackBadge: String = "",
        fallbackKbps: Int = 0,
        fallbackHz: Int = 0
    ) {
        val state = _playbackState.value
        val target = state.queue.getOrNull(index)?.let { ArtworkRegistry.canonical(it) } ?: return
        if (!fromPreload && state.currentTrack != null && state.currentTrack.videoId != target.videoId) {
            val prevPos = activePositionMs().takeIf { isActiveTrackMedia(activeMediaId()) } ?: state.positionMs
            val prevDur = activeDurationMs().takeIf { it > 0L } ?: state.durationMs
            sessionStore.saveTrackPosition(state.currentTrack.videoId, prevPos, prevDur)
        }
        if (!fromPreload) {
            cancelCrossfade()
        }
        autoplayJob?.cancel()
        retryJob?.cancel()
        extendJob?.cancel()
        localMetaJob?.cancel()
        decorativePrefetchJob?.cancel()
        if (fromPreload) {
            resolveJob?.cancel()
            resolveGeneration.incrementAndGet()
        }
        trackGeneration.incrementAndGet()
        pendingSeekTargetMs = -1L
        pendingInitialSeekMs = 0L
        restoredSessionPending = false
        sessionRestoreDone = true
        if (!fromPreload) {
            pendingTransitionStartMs = android.os.SystemClock.elapsedRealtime()
        }

        if (recordHistory && state.currentIndex in state.queue.indices && state.currentIndex != index) {
            playHistory.addLast(state.currentIndex)
            while (playHistory.size > 300) playHistory.removeFirst()
        }
        queuePlayed += target.videoId
        plannedShuffleIndex = -1
        stuckRetries = 0

        val isFile = com.example.data.local.LocalMusic.isLocal(target.videoId) ||
            com.example.download.TrackDownloads.fileFor(target.videoId) != null
        val commitDur = commitResult?.durationMs?.takeIf { it > 0L }
            ?: (target.durationSeconds * 1000L)
        val finalKbps = commitResult?.bitrateKbps?.takeIf { it > 0 } ?: fallbackKbps
        val finalHz = commitResult?.sampleRateHz?.takeIf { it > 0 } ?: fallbackHz
        val commitFormatDesc = commitResult?.formatDescription
        val finalBadge = if (isFile && !commitFormatDesc.isNullOrBlank()) {
            commitFormatDesc
        } else {
            fallbackBadge
        }

        val reusablePreloadItem = if (!fromPreload &&
            target.videoId == preloadedNextId &&
            !badPreloadIds.contains(target.videoId)
        ) preloadedMediaItem else null

        _playbackState.update {
            it.copy(
                playedQueueIds = queuePlayed.toSet(),
                currentTrack = target,
                currentIndex = index,
                positionMs = 0L,
                durationMs = commitDur,
                isPlaying = if (crossfadeFromTrack != null) true else it.isPlaying,
                // A preload is only "ready" (no buffering) when real audio is behind it; a manifest-only preload still has
                // to fetch audio segments, so the UI must show buffering for it.
                isBuffering = !fromPreload && (reusablePreloadItem == null || !preloadedAudioReady),
                errorMessage = null,
                activeFormatBadge = when {
                    fromPreload -> finalBadge
                    reusablePreloadItem != null -> preloadedBadge
                    else -> ""
                },
                audioBitrateKbps = when {
                    fromPreload -> finalKbps
                    reusablePreloadItem != null -> preloadedBitrateKbps
                    else -> 0
                },
                audioSampleRateHz = when {
                    fromPreload -> finalHz
                    reusablePreloadItem != null -> preloadedSampleRateHz
                    else -> 0
                },
                transitionState = if (crossfadeFromTrack != null) {
                    PlaybackTransitionState.Crossfading(outgoingTrack = crossfadeFromTrack, incomingTrack = target)
                } else {
                    PlaybackTransitionState.Idle
                },
                lyricsState = LyricsState.Loading
            )
        }
        autoRetriedVideoId = null
        if (fromPreload) {
            if (crossfadeFromTrack == null) {
                crossfadedTrackId = null
            }
            applyVolume(force = true)
            if (isFile && finalKbps <= 0) fetchLocalAudioBitrateAsync(target)
            scope.launch { repository.recordPlay(target) }
        } else if (reusablePreloadItem != null) {
            // Consume the resolved & warmed prefetched MediaItem directly (zero duplicate extraction or download).
            resolveJob?.cancel()
            resolveGeneration.incrementAndGet()
            val pLoudnessDb = preloadedLoudnessDb
            val pProfile = preloadedProfileId
            val pModule = preloadedModuleId
            val pStream = preloadedStreamUrl
            val pUri = preloadedPlaybackUri
            val pKey = preloadedCacheKey
            val pMime = preloadedMimeType
            val pTransport = preloadedTransportLabel
            val pHeaders = preloadedHeaders
            val pClen = preloadedContentLength
            val pUseChunks = preloadedUseRangeChunks
            val pChunkBytes = preloadedRangeChunkSizeBytes
            val pResolvedAt = preloadedResolvedAtMs
            val pKbps = preloadedBitrateKbps
            resetPreloadState()
            val preloadTrackGen = trackGeneration.get()
            val preloadResolveGen = resolveGeneration.get()
            // Signal any writer still on this stream to stop right away; playback itself waits for it below.
            AudioCache.cancelWarm(pStream)
            StreamHeaderRegistry.activate(pStream, pHeaders)
            commitActiveStreamMetadata(
                profileId = pProfile,
                moduleId = pModule,
                streamUrl = pStream,
                playbackUri = pUri,
                cacheKey = pKey,
                mimeType = pMime,
                transportLabel = pTransport,
                headers = pHeaders,
                contentLengthBytes = pClen,
                resolvedAtMs = pResolvedAt,
                loudnessDb = pLoudnessDb,
                useRangeChunks = pUseChunks,
                rangeChunkSizeBytes = pChunkBytes
            )
            val startPreloadedPlayback = {
                deckHost?.loadAndPlayOnActive(reusablePreloadItem, 0L) ?: mediaController?.let { c ->
                    c.setMediaItem(reusablePreloadItem)
                    c.prepare()
                    c.play()
                }
                Unit
            }
            if (AudioCache.hasActiveWriter(pStream)) {
                // A writer is still unwinding on this stream: ExoPlayer must not open it until that writer has really
                // stopped, or both contend for the same cache span. A newer skip / resolve supersedes this start.
                resolveJob = scope.launch {
                    AudioCache.cancelWarmAndAwait(pStream)
                    if (trackGeneration.get() != preloadTrackGen || resolveGeneration.get() != preloadResolveGen) return@launch
                    startPreloadedPlayback()
                }
            } else {
                startPreloadedPlayback()
            }
            if (isFile && pKbps <= 0) fetchLocalAudioBitrateAsync(target)
            scope.launch { repository.recordPlay(target) }
        } else {
            resolveAndPlayCurrent(target)
        }
        loadLyricsForTrack(target.videoId)
        onTrackStarted(target)
        trimPlayedSongs()
    }

    /** Settings > "Auto-clear played": keeps the queue to what's still ahead (plus one song back for Previous). */
    private fun trimPlayedSongs() {
        if (!autoClearPlayed) return
        val st = _playbackState.value
        if (st.shuffleEnabled || st.repeatMode == RepeatModeState.ALL) return
        val drop = st.currentIndex - 1
        if (drop <= 0) return
        val shifted = playHistory.map { it - drop }.filter { it >= 0 }
        playHistory.clear(); playHistory.addAll(shifted)
        if (preloadedNextIndex >= 0) {
            preloadedNextIndex -= drop
            if (preloadedNextIndex < 0) invalidatePreload()
        }
        _playbackState.update { it.copy(queue = it.queue.drop(drop), currentIndex = it.currentIndex - drop) }
    }

    /**
     * Replaces everything after the current song with [tracks] (used by "More like this" so the song that's
     * playing is not interrupted).
     */
    fun replaceUpcoming(tracks: List<TrackItem>) {
        _playbackState.update { state ->
            if (state.currentTrack == null) return@update state
            val head = state.queue.take(state.currentIndex + 1)
            playHistory.removeAll { it >= head.size }
            val have = head.map { it.videoId }.toSet()
            state.copy(queue = head + tracks.filter { it.videoId !in have }.distinctBy { it.videoId }.map { ArtworkRegistry.canonical(it) })
        }
        plannedShuffleIndex = -1
        refreshPreload()
    }

    /** Adds [tracks] after everything already queued; the current song and Previous history are untouched. */
    fun appendToQueue(tracks: List<TrackItem>) {
        _playbackState.update { state ->
            if (state.currentTrack == null) return@update state
            val have = state.queue.map { it.videoId }.toSet()
            val extra = tracks.filter { it.videoId !in have }.distinctBy { it.videoId }.map { ArtworkRegistry.canonical(it) }
            state.copy(queue = state.queue + extra)
        }
        plannedShuffleIndex = -1
        refreshPreload()
    }

    private var pauseFadeJob: Job? = null

    private fun cancelPauseFadeAndRestoreVolume() {
        val job = pauseFadeJob
        pauseFadeJob = null
        if (job?.isActive == true) {
            job.cancel()
        }
        applyVolume(force = true)
    }

    /**
     * Smoothly fades the active stream down to silence before pausing, then restores the normal
     * volume immediately while paused so resuming or starting playback never fades in.
     */
    private fun pauseWithFade(useDeckHost: Boolean) {
        pauseFadeJob?.cancel()
        val host = if (useDeckHost) deckHost else null
        val controller = if (!useDeckHost) mediaController else null
        if (host == null && controller == null) return
        if (SoundEngine.config.value.direct) {
            host?.pauseActive() ?: controller?.pause()
            _playbackState.update { it.copy(isPlaying = false) }
            return
        }
        val startVol = (baseVolume * currentMasterGainFactor()).coerceIn(0f, 1f)
        if (startVol <= 0.01f) {
            host?.pauseActive() ?: controller?.pause()
            applyVolume(force = true)
            _playbackState.update { it.copy(isPlaying = false) }
            return
        }
        _playbackState.update { it.copy(isPlaying = false) }
        pauseFadeJob = scope.launch {
            try {
                val steps = 16
                val stepMs = 20L
                for (i in 1..steps) {
                    val progress = i.toFloat() / steps
                    val curve = (0.5 * (1.0 + kotlin.math.cos(kotlin.math.PI * progress))).toFloat().coerceIn(0f, 1f)
                    val v = (startVol * curve).coerceIn(0f, 1f)
                    if (host != null) host.setActiveVolume(v) else controller?.volume = v
                    kotlinx.coroutines.delay(stepMs)
                }
                if (host != null) host.pauseActive() else controller?.pause()
            } finally {
                // Always restore full target gain so the next play/resume starts cleanly with NO fade-in.
                pauseFadeJob = null
                if (host != null) host.setActiveVolume(startVol) else controller?.volume = startVol
                applyVolume(force = true)
            }
        }
    }

    fun togglePlayPause() {
        val state = _playbackState.value
        // A song restored from the last session: nothing is loaded yet, so the first Play resolves and starts it
        // from the saved position (instead of doing nothing).
        if (restoredSessionPending && state.currentTrack != null && !isActiveTrackMedia(activeMediaId())) {
            startRestoredSession(state.currentTrack)
            return
        }
        if (state.errorMessage != null && state.currentTrack != null) {
            autoRetriedVideoId = null // asked for by hand: a fresh set of silent retries
            resolveAndPlayCurrent(state.currentTrack, forceRefresh = true, resumePositionMs = state.positionMs)
            return
        }

        if (crossfadeEngine.isFading) {
            if (activeIsPlaying()) {
                crossfadeEngine.pauseFade()
                _playbackState.update { it.copy(isPlaying = false) }
            } else {
                crossfadeEngine.resumeFade()
                _playbackState.update { it.copy(isPlaying = true) }
            }
            return
        }

        val host = deckHost
        if (host != null) {
            if (pauseFadeJob?.isActive == true) {
                // User tapped Play during a pause fade-out: cancel fade, restore full volume instantly (no fade-in).
                cancelPauseFadeAndRestoreVolume()
                host.playActive()
                _playbackState.update { it.copy(isPlaying = true) }
            } else if (host.activeIsPlaying) {
                pauseWithFade(useDeckHost = true)
            } else if (isActiveTrackMedia(host.activeMediaId) &&
                host.activePlaybackState != Player.STATE_IDLE &&
                state.errorMessage == null
            ) {
                cancelPauseFadeAndRestoreVolume()
                pendingResumeStartMs = android.os.SystemClock.elapsedRealtime()
                host.playActive()
            } else if (state.currentTrack != null) {
                cancelPauseFadeAndRestoreVolume()
                pendingTransitionStartMs = android.os.SystemClock.elapsedRealtime()
                resolveAndPlayCurrent(
                    state.currentTrack,
                    forceRefresh = state.errorMessage != null,
                    resumePositionMs = state.positionMs
                )
            }
            return
        }

        val controller = mediaController
        if (controller == null) {
            if (state.currentTrack != null) {
                cancelPauseFadeAndRestoreVolume()
                pendingTransitionStartMs = android.os.SystemClock.elapsedRealtime()
                resolveAndPlayCurrent(
                    state.currentTrack,
                    forceRefresh = state.errorMessage != null,
                    resumePositionMs = state.positionMs
                )
            }
            return
        }
        if (pauseFadeJob?.isActive == true) {
            cancelPauseFadeAndRestoreVolume()
            controller.play()
            _playbackState.update { it.copy(isPlaying = true) }
        } else if (controller.isPlaying) {
            cancelCrossfade()
            pauseWithFade(useDeckHost = false)
        } else if (isActiveTrackMedia(controller.currentMediaItem?.mediaId) &&
            controller.playbackState != Player.STATE_IDLE &&
            state.errorMessage == null
        ) {
            cancelPauseFadeAndRestoreVolume()
            pendingResumeStartMs = android.os.SystemClock.elapsedRealtime()
            if (controller.playbackState == Player.STATE_ENDED) {
                controller.seekTo(0L)
            }
            controller.play()
        } else if (state.currentTrack != null) {
            cancelPauseFadeAndRestoreVolume()
            pendingTransitionStartMs = android.os.SystemClock.elapsedRealtime()
            resolveAndPlayCurrent(
                state.currentTrack,
                forceRefresh = state.errorMessage != null,
                resumePositionMs = state.positionMs
            )
        }
    }

    fun pause() {
        if (retryJob?.isActive == true) {
            // A user pause while a retry is backing off must win: drop the retry and its spinner.
            retryJob?.cancel()
            _playbackState.update { it.copy(isBuffering = false, statusMessage = null) }
        }
        if (crossfadeEngine.isFading) {
            crossfadeEngine.pauseFade()
            _playbackState.update { it.copy(isPlaying = false) }
        } else if (deckHost != null) {
            if (deckHost?.activeIsPlaying == true) pauseWithFade(useDeckHost = true)
            else {
                cancelPauseFadeAndRestoreVolume()
                deckHost?.pauseActive()
                _playbackState.update { it.copy(isPlaying = false) }
            }
        } else {
            if (mediaController?.isPlaying == true) pauseWithFade(useDeckHost = false)
            else {
                cancelPauseFadeAndRestoreVolume()
                mediaController?.pause()
                _playbackState.update { it.copy(isPlaying = false) }
            }
        }
    }

    fun seekTo(positionMs: Long) {
        lastSeekMs = System.currentTimeMillis()
        if (crossfadeEngine.isFading) {
            cancelCrossfade(clearStandby = false)
        } else if (crossfadeEngine.phase == CrossfadeEngine.Phase.PREPARING) {
            cancelCrossfade(clearStandby = true)
        }
        val activeMedia = isActiveTrackMedia(activeMediaId())
        val dur = (if (activeMedia) activeDurationMs().takeIf { it > 0L } else null)
            ?: _playbackState.value.durationMs
        var safePos = positionMs.coerceAtLeast(0L)
        // Dragging the seek bar to the very end used to land on the last instant, so the song ended on the spot and
        // the next one started (it looked like an automatic skip). Always leave a short tail to actually play out.
        if (dur > SEEK_TAIL_MIN_DURATION_MS) safePos = safePos.coerceAtMost(dur - SEEK_TAIL_MS)

        // A user seek into the crossfade window must not fire the overlap crossfade at once (that hands the song over
        // to the next one within seconds). Any seek outside re-arms the crossfade cleanly.
        val track = _playbackState.value.currentTrack
        val fadeWindowMs = if (crossfadeMs > 0L && dur >= CrossfadeVolumeCurve.MIN_TRACK_DURATION_MS) {
            minOf(crossfadeMs, dur / 3L).coerceAtLeast(1_000L)
        } else 0L
        val insideFadeWindow = fadeWindowMs > 0L && dur > 0L && dur - safePos <= fadeWindowMs + 400L
        crossfadedTrackId = if (insideFadeWindow) track?.videoId else null

        pendingSeekTargetMs = safePos
        pendingSeekGeneration = trackGeneration.get()
        pendingSeekSetAtMs = android.os.SystemClock.elapsedRealtime()
        if (!activeMedia || resolveJob?.isActive == true) {
            pendingInitialSeekMs = safePos
        } else {
            deckHost?.seekActive(safePos) ?: mediaController?.seekTo(safePos)
        }
        _playbackState.update { it.copy(positionMs = safePos) }
    }

    fun skipNext() = advance(userInitiated = true)

    private fun advance(userInitiated: Boolean) {
        if (userInitiated) cancelCrossfade()
        val state = _playbackState.value
        if (state.queue.isEmpty()) return
        if (userInitiated) noteSkipIfEarly(state.currentTrack)
        if (state.shuffleEnabled && state.repeatMode == RepeatModeState.ALL && shuffleUnplayedFirst &&
            state.queue.all { it.videoId in queuePlayed }
        ) {
            // everything played once: start a new shuffle round
            queuePlayed.clear()
            state.currentTrack?.let { queuePlayed += it.videoId }
            plannedShuffleIndex = -1
        }
        val nextIndex = peekNextIndex(state, ignoreRepeatOne = true)
        if (nextIndex == null) {
            state.currentTrack?.let { triggerAutoplay(it) }
            return
        }
        // Instant path when gapless playlist item is already queued in ExoPlayer
        val nextId = state.queue.getOrNull(nextIndex)?.videoId
        if (userInitiated && nextId != null && nextId == preloadedNextId && nextIndex == preloadedNextIndex) {
            if (deckHost?.seekToGaplessNext() == true) {
                return
            }
            val controller = mediaController
            if (controller != null && controller.currentMediaItemIndex == 0 && controller.mediaItemCount > 1) {
                controller.seekTo(1, 0L)
                controller.play()
                return
            }
        }
        skipToQueueIndex(nextIndex)
    }

    fun skipPrevious() {
        cancelCrossfade()
        val state = _playbackState.value
        val currentPos = activePositionMs().takeIf { isActiveTrackMedia(activeMediaId()) } ?: state.positionMs
        if (currentPos > 3500L) {
            seekTo(0L)
            return
        }
        if (state.queue.isEmpty()) return
        // Drop stale entries (song removed, or the entry is the song already playing) instead of giving up on them.
        while (playHistory.isNotEmpty()) {
            val last = playHistory.removeLast()
            if (last in state.queue.indices && last != state.currentIndex) {
                goToIndex(last, recordHistory = false)
                return
            }
        }
        val prevIndex = when {
            !state.shuffleEnabled && state.currentIndex > 0 -> state.currentIndex - 1
            !state.shuffleEnabled && state.repeatMode == RepeatModeState.ALL -> state.queue.lastIndex
            else -> {
                seekTo(0L)
                return
            }
        }
        goToIndex(prevIndex, recordHistory = false)
    }

    fun toggleShuffle() {
        plannedShuffleIndex = -1
        _playbackState.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
        refreshPreload()
    }

    fun cycleRepeatMode() {
        _playbackState.update {
            val next = when (it.repeatMode) {
                RepeatModeState.OFF -> RepeatModeState.ALL
                RepeatModeState.ALL -> RepeatModeState.ONE
                RepeatModeState.ONE -> RepeatModeState.OFF
            }
            it.copy(repeatMode = next)
        }
        val repeatModeInt = if (_playbackState.value.repeatMode == RepeatModeState.ONE) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
        deckHost?.setRepeatMode(repeatModeInt) ?: run { mediaController?.repeatMode = repeatModeInt }
        if (_playbackState.value.repeatMode == RepeatModeState.ONE &&
            !(isMeteredNow() && prefetchDataPolicy == PrefetchDataPolicy.WIFI_ONLY)
        ) {
            _playbackState.value.currentTrack?.let { SmartCache.finish(appContext, it.videoId) }
        }
        if (_playbackState.value.repeatMode == RepeatModeState.ONE && crossfadeEngine.phase == CrossfadeEngine.Phase.PREPARING) {
            cancelCrossfade(clearStandby = true)
        }
        refreshPreload()
    }

    /**
     * Caches a whole song for offline playback ("Cache liked songs"). Skips metered connections and songs that are
     * already on the device. Returns true when the song is (now) in the cache.
     */
    suspend fun cacheForOffline(track: TrackItem): Boolean {
        val metered = runCatchingCancellable {
            (appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered
        }.getOrDefault(false)
        if (metered || !isOnline()) return false
        val resolved = repository.resolveAudioStream(
            track.videoId, effectiveQuality(),
            trackTitle = track.title, trackArtist = track.artist, trackDurationSec = track.durationSeconds
        ).getOrNull() ?: return false
        return AudioCache.cacheWhole(appContext, resolved)
    }

    fun retryCurrentTrack() {
        val track = _playbackState.value.currentTrack ?: return
        val alternate = _playbackState.value.canTryAlternate
        autoRetriedVideoId = null // a manual retry, or the network coming back, starts the count again
        _playbackState.update { it.copy(statusMessage = null) }
        pendingTransitionStartMs = android.os.SystemClock.elapsedRealtime()
        if (alternate) {
            // Automatic retries already failed on this stream: blame it (drops a bad substitute, rotates the extractor
            // or client, invalidates the saved URL) and drop its cached bytes, so this start gets a different version.
            PlaybackDiagnostics.recordLifecycle("alternate_version track=${track.videoId}")
            repository.reportPlaybackFailure(track.videoId, activeProfileId, activeModuleId)
        }
        resolveAndPlayCurrent(
            track, forceRefresh = true, resumePositionMs = _playbackState.value.positionMs, evictCacheFirst = alternate
        )
    }

    private var sleepTimerJob: Job? = null

    fun setPlaybackSpeedAndPitch(speed: Float, pitch: Float) {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        val safePitch = pitch.coerceIn(0.5f, 2.0f)
        desiredSpeed = safeSpeed
        desiredPitch = safePitch
        val params = androidx.media3.common.PlaybackParameters(safeSpeed, safePitch)
        deckHost?.setPlaybackParameters(params) ?: run {
            val c = mediaController ?: return
            if (c.playbackParameters != params) c.playbackParameters = params
        }
    }

    private var desiredSpeed = 1f
    private var desiredPitch = 1f

    /** True while "End of track" is armed: playback stops when the current song finishes. */
    @Volatile private var sleepAtEndOfTrack = false
    private var onEndOfTrackSleepDone: (() -> Unit)? = null

    private fun consumeEndOfTrackSleep(): Boolean {
        if (!sleepAtEndOfTrack) return false
        sleepAtEndOfTrack = false
        val done = onEndOfTrackSleepDone
        onEndOfTrackSleepDone = null
        done?.invoke()
        return true
    }

    fun setSleepTimer(minutes: Int, onTimerFinished: (() -> Unit)? = null) {
        sleepTimerJob?.cancel()
        sleepAtEndOfTrack = false
        onEndOfTrackSleepDone = null
        if (minutes == com.example.data.model.SLEEP_TIMER_END_OF_TRACK) {
            sleepAtEndOfTrack = true
            onEndOfTrackSleepDone = onTimerFinished
            return
        }
        if (minutes <= 0) return
        sleepTimerJob = scope.launch {
            val totalMs = minutes * 60 * 1000L
            val fadeMs = SLEEP_FADE_MS.coerceAtMost(totalMs)
            try {
                delay(totalMs - fadeMs)
                // Fade the music out over the last seconds instead of cutting it off.
                val steps = 48
                for (i in 1..steps) {
                    val progress = i.toDouble() / steps.toDouble()
                    // Smooth perceptual cosine fade-out so sleep timer gently disappears into silence.
                    sleepFadeGain = (0.5 * (1.0 + kotlin.math.cos(kotlin.math.PI * progress))).toFloat().coerceIn(0f, 1f)
                    applyVolume(force = true)
                    delay(fadeMs / steps)
                }
                cancelCrossfade()
                deckHost?.pauseActive() ?: mediaController?.pause()
                _playbackState.update { it.copy(isPlaying = false) }
                onTimerFinished?.invoke()
            } finally {
                sleepFadeGain = 1f
                applyVolume(force = true)
            }
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepFadeGain = 1f
        applyVolume(force = true)
        sleepAtEndOfTrack = false
        onEndOfTrackSleepDone = null
    }

    /** The queue ran out: carry on with songs like the one that just finished (if autoplay is on). */
    fun triggerAutoplay(track: TrackItem) {
        if (!autoplayEnabled) {
            _playbackState.update { it.copy(isPlaying = false, isBuffering = false) }
            return
        }
        autoplayJob?.cancel()
        val gen = trackGeneration.get()
        autoplayJob = scope.launch {
            _playbackState.update { it.copy(isBuffering = true) }
            val exclude = HashSet<String>(sessionPlayed).apply {
                addAll(_playbackState.value.queue.map { it.videoId })
            }
            val recommendations = repository.fetchSimilarTracks(
                seed = track,
                limit = 20,
                exclude = exclude,
                skippedArtists = HashMap(skippedArtists),
                excludeKeys = knownSongKeys(),
                extraSeeds = sessionRecentTracks.toList(),
                skippedSeeds = skippedRecentTracks.toList()
            )
            if (trackGeneration.get() != gen) return@launch
            var firstNewIndex = -1
            _playbackState.update { state ->
                val have = state.queue.map { it.videoId }.toSet()
                val haveKeys = knownSongKeys()
                val fresh = recommendations.filter { it.videoId !in have && trackContentKey(it.title, it.artist) !in haveKeys }
                if (fresh.isEmpty()) {
                    firstNewIndex = -1
                    state
                } else {
                    firstNewIndex = state.queue.size
                    state.copy(
                        queue = state.queue + fresh.map { ArtworkRegistry.canonical(it) },
                        queueReasons = withReasons(state.queueReasons, fresh, track)
                    )
                }
            }
            if (trackGeneration.get() != gen) return@launch
            if (firstNewIndex >= 0) {
                skipToQueueIndex(firstNewIndex)
            } else {
                _playbackState.update { it.copy(isPlaying = false, isBuffering = false) }
            }
        }
    }

    /** Adds \"Because you played X\" for songs autoplay just queued (bounded, oldest dropped). */
    private fun withReasons(old: Map<String, String>, added: List<TrackItem>, seed: TrackItem): Map<String, String> {
        val label = "Because you played ${seed.title}"
        val merged = LinkedHashMap(old)
        added.forEach { merged[it.videoId] = label }
        while (merged.size > 80) merged.remove(merged.keys.first())
        return merged
    }

    /** Every song identity already played this session or sitting in the queue. */
    private fun knownSongKeys(): Set<String> {
        val keys = HashSet<String>(sessionPlayedKeys)
        _playbackState.value.queue.forEach { keys += trackContentKey(it.title, it.artist) }
        return keys
    }

    private fun onTrackStarted(track: TrackItem) {
        sessionPlayed += track.videoId
        sessionPlayedKeys += trackContentKey(track.title, track.artist)
        // keep the memory bounded: the last ~200 songs are enough to avoid repeats
        while (sessionPlayedKeys.size > 200) sessionPlayedKeys.remove(sessionPlayedKeys.first())
        while (sessionPlayed.size > 200) sessionPlayed.remove(sessionPlayed.first())
        sessionRecentTracks.removeAll { it.videoId == track.videoId }
        sessionRecentTracks.addLast(track)
        while (sessionRecentTracks.size > 4) sessionRecentTracks.removeFirst()
        maybeExtendQueue(track)
        // Give the current song the network until it resolves & reaches READY (capped at 2.5s)
        // so next-track prefetch never competes with time-to-first-audio.
        prefetchJob?.cancel()
        lastPrefetchedId = null
        prefetchJob = scope.launch {
            delay(400L)
            var waited = 0L
            while (waited < 2_100L && (resolveJob?.isActive == true || activePlaybackState() != Player.STATE_READY)) {
                delay(150L)
                waited += 150L
            }
            prefetchNext()
        }
    }

    /** Leaving the song after under 20 s counts as a skip: autoplay will go easy on that artist. */
    private fun noteSkipIfEarly(track: TrackItem?) {
        if (track == null) return
        val listenedMs = activePositionMs()
        if (listenedMs in 0L..20_000L) {
            CachePriority.noteSkipped(track.videoId)
            val key = firstArtistOf(track.artist)
            if (key.isNotBlank()) skippedArtists[key] = (skippedArtists[key] ?: 0) + 1
            skippedRecentTracks.removeAll { it.videoId == track.videoId }
            skippedRecentTracks.addLast(track)
            while (skippedRecentTracks.size > 4) skippedRecentTracks.removeFirst()
        }
    }

    /**
     * Autoplay: when two or fewer songs are left after the current one, quietly append songs similar to what's
     * playing (ranked by the listener's taste) so the queue never runs dry.
     */
    private fun maybeExtendQueue(current: TrackItem) {
        if (!autoplayEnabled) return
        val state = _playbackState.value
        if (state.queue.size - state.currentIndex - 1 > 2) return
        if (extendJob?.isActive == true) return
        val gen = trackGeneration.get()
        extendJob = scope.launch {
            val exclude = HashSet<String>(sessionPlayed).apply {
                addAll(_playbackState.value.queue.map { it.videoId })
            }
            val more = repository.fetchSimilarTracks(
                seed = current,
                limit = 20,
                exclude = exclude,
                skippedArtists = HashMap(skippedArtists),
                excludeKeys = knownSongKeys(),
                extraSeeds = sessionRecentTracks.toList(),
                skippedSeeds = skippedRecentTracks.toList()
            )
            if (more.isEmpty() || trackGeneration.get() != gen) return@launch
            _playbackState.update { st ->
                if (trackGeneration.get() != gen) return@update st
                val have = st.queue.map { it.videoId }.toSet()
                val haveKeys = knownSongKeys()
                val fresh = more.filter { it.videoId !in have && trackContentKey(it.title, it.artist) !in haveKeys }
                    .distinctBy { trackContentKey(it.title, it.artist) }
                    .map { ArtworkRegistry.canonical(it) }
                if (fresh.isEmpty()) st else st.copy(
                    queue = st.queue + fresh,
                    queueReasons = withReasons(st.queueReasons, fresh, current)
                )
            }
            refreshPreload()
        }
    }

    private fun handleTrackCompleted() {
        // A new song is already being resolved (user pressed Next while the old one was finishing): not our end.
        if (resolveJob?.isActive == true) return
        _playbackState.value.currentTrack?.videoId?.let { sessionStore.clearTrackPosition(it) }
        // Ended without rolling into a preloaded item (it failed or was never ready): the preload is void.
        if (preloadedNextId != null || prefetchJob?.isActive == true) invalidatePreload()
        // Sleep timer "End of track": the song finished, stay stopped (no next song, no repeat, no autoplay).
        if (consumeEndOfTrackSleep()) {
            deckHost?.pauseActive() ?: mediaController?.pause()
            _playbackState.update { it.copy(isPlaying = false, isBuffering = false) }
            return
        }
        val state = _playbackState.value
        if (state.repeatMode == RepeatModeState.ONE) {
            seekTo(0L)
            deckHost?.playActive() ?: mediaController?.play()
            return
        }
        val next = peekNextIndex(state)
        when {
            next == null -> {
                val current = state.currentTrack
                if (current != null) {
                    triggerAutoplay(current)
                } else {
                    _playbackState.update { it.copy(isPlaying = false, isBuffering = false) }
                }
            }
            next == state.currentIndex -> {
                // a one-song queue on repeat-all: just loop it
                seekTo(0L)
                deckHost?.playActive() ?: mediaController?.play()
            }
            else -> advance(userInitiated = false)
        }
    }

    private fun resolveAndPlayCurrent(
        track: TrackItem,
        forceRefresh: Boolean = false,
        resumePositionMs: Long = 0L,
        evictCacheFirst: Boolean = false,
        /** Load and buffer the song but leave it paused (restore / stale-stream refresh): no focus, no sound, no error UI. */
        startPaused: Boolean = false
    ) {
        if (!startPaused) {
            // A real start supersedes any paused pre-load.
            prewarmRunning = false
            playWhenPrewarmed = false
            pausedPrepared = false
        }
        cancelCrossfade()
        crossfadedTrackId = null
        retryJob?.cancel()
        resolveJob?.cancel()
        localMetaJob?.cancel()
        decorativePrefetchJob?.cancel()
        val trackGen = trackGeneration.get()
        val resolveGen = resolveGeneration.incrementAndGet()
        val prevStreamUrlToEvict = activeStreamUrl
        val prevCacheKeyToEvict = activeCacheKey
        val prevContentLengthToEvict = activeContentLengthBytes
        // This replaces the player's playlist, so a preloaded next item (if any) goes away with it.
        resetPreloadState()
        // Silence any old track immediately while resolving the newly selected track, without pausing
        // ExoPlayer (pausing before switching would allow Android to demote the foreground service).
        if (!startPaused && activeMediaId() != track.videoId) {
            deckHost?.setActiveVolume(0f) ?: mediaController?.let { c ->
                lastAppliedVolume = 0f
                c.volume = 0f
            }
        }
        resolveJob = scope.launch {
            _playbackState.update {
                it.copy(
                    isBuffering = !startPaused && !hasImmediateAudioForTrack(track),
                    errorMessage = null,
                    canTryAlternate = false,
                    activeFormatBadge = if (startPaused) it.activeFormatBadge else "",
                    audioBitrateKbps = if (startPaused) it.audioBitrateKbps else 0,
                    audioSampleRateHz = if (startPaused) it.audioSampleRateHz else 0,
                    transitionState = PlaybackTransitionState.Idle
                )
            }
            // Off the critical path: this should not delay the first sound. (A silent pre-load is not a listen.)
            if (resumePositionMs <= 0L && !startPaused) launch { repository.recordPlay(track) }

            // A song stored on the phone, or a downloaded one, plays from its file: no network, no stream resolving.
            val localFile = com.example.download.TrackDownloads.fileFor(track.videoId)
            val deviceItem = deviceMediaItem(track)
            if (deviceItem != null || localFile != null) {
                val controller = awaitController()
                if (trackGeneration.get() != trackGen || resolveGeneration.get() != resolveGen) return@launch
                if (controller != null || deckHost != null) {
                    val localItem = deviceItem ?: localMediaItem(track, localFile!!)
                    val durMs = track.durationSeconds * 1000L
                    var startPos = pendingInitialSeekMs.takeIf { it > 0L } ?: resumePositionMs
                    pendingInitialSeekMs = 0L
                    if (durMs > SEEK_TAIL_MIN_DURATION_MS) startPos = startPos.coerceAtMost(durMs - SEEK_TAIL_MS)
                    commitActiveStreamMetadata(
                        profileId = null,
                        moduleId = null,
                        streamUrl = null,
                        playbackUri = localItem.localConfiguration?.uri?.toString().orEmpty(),
                        cacheKey = "",
                        mimeType = null,
                        transportLabel = "LOCAL",
                        headers = emptyMap(),
                        contentLengthBytes = 0L,
                        resolvedAtMs = 0L,
                        loudnessDb = null
                    )
                    if (startPaused && activeIsPlaying()) { prewarmRunning = false; return@launch }   // the user started something else meanwhile
                    loadOnActive(controller, localItem, startPos, startPaused)
                    _playbackState.update {
                        it.copy(
                            activeFormatBadge = if (deviceItem != null) "On this device" else "Downloaded \u2022 offline",
                            errorMessage = null
                        )
                    }
                    fetchLocalAudioBitrateAsync(track)
                    if (startPaused) onPrewarmLoaded(track)
                    return@launch
                }
            }

            // Offline mode: only a fully cached song may start, and nothing below this point may use the network.
            if (com.example.net.OfflineMode.enabled) {
                val fullyCached = withContext(Dispatchers.IO) {
                    AudioCache.getPersistedStream(appContext, track.videoId)?.let {
                        AudioCache.isFullyCached(appContext, it.cacheKey, it.contentLengthBytes)
                    } ?: false
                }
                if (trackGeneration.get() != trackGen || resolveGeneration.get() != resolveGen) return@launch
                if (OfflinePolicy.canPlay(true, false, fullyCached) && !forceRefresh) {
                    val startPos = pendingInitialSeekMs.takeIf { it > 0L } ?: resumePositionMs
                    if (tryPlayFromReusableStream(track, startPos, trackGen, resolveGen, startPaused)) {
                        pendingInitialSeekMs = 0L
                        return@launch
                    }
                }
                handleOfflineUnavailable(track, startPaused)
                return@launch
            }

            if (forceRefresh && evictCacheFirst) {
                AudioCache.evict(
                    appContext,
                    prevStreamUrlToEvict,
                    prevCacheKeyToEvict,
                    videoId = track.videoId,
                    contentLengthBytes = prevContentLengthToEvict
                )
                if (trackGeneration.get() != trackGen || resolveGeneration.get() != resolveGen) return@launch
            }

            if (!forceRefresh) {
                val targetStartPos = pendingInitialSeekMs.takeIf { it > 0L } ?: resumePositionMs
                if (tryPlayFromReusableStream(track, targetStartPos, trackGen, resolveGen, startPaused)) {
                    pendingInitialSeekMs = 0L
                    return@launch
                }
            }

            val quality = effectiveQuality()
            val controllerDeferred = if (deckHost == null && mediaController == null) {
                async { awaitController() }
            } else {
                null
            }
            val resolveStartedMs = android.os.SystemClock.elapsedRealtime()
            val result = streamResolverOverrideForTest?.invoke(track.videoId, quality, forceRefresh)
                ?: repository.resolveAudioStream(
                    videoId = track.videoId,
                    profile = quality,
                    forceRefresh = forceRefresh,
                    trackTitle = track.title,
                    trackArtist = track.artist,
                    trackDurationSec = track.durationSeconds,
                    atmos = atmosForPlayback(),
                    allowJioSaavn = true
                )
            if (trackGeneration.get() != trackGen || resolveGeneration.get() != resolveGen) {
                controllerDeferred?.cancel()
                return@launch
            }
            val resolveMs = android.os.SystemClock.elapsedRealtime() - resolveStartedMs
            result.onSuccess { resolved ->
                consecutiveUnavailableSkips = 0
                val controller = controllerDeferred?.await() ?: awaitController()
                if (trackGeneration.get() != trackGen || resolveGeneration.get() != resolveGen) return@onSuccess
                if (controller == null && deckHost == null) {
                    SafeLog.w("PulsePlayer", "MediaController unavailable while resolving ${track.videoId}")
                    if (startPaused) { onPrewarmFailed(track); return@onSuccess }
                    _playbackState.update {
                        it.copy(
                            isBuffering = false,
                            isPlaying = false,
                            errorMessage = appContext.getString(com.example.R.string.error_unable_to_play)
                        )
                    }
                    return@onSuccess
                }

                // Abort any active CacheWriter warming this stream AND wait until it has really stopped, so it cannot
                // still hold the cache span when ExoPlayer opens the stream.
                AudioCache.cancelWarmAndAwait(resolved.mediaStreamUrl)
                if (trackGeneration.get() != trackGen || resolveGeneration.get() != resolveGen) return@onSuccess
                StreamHeaderRegistry.register(resolved.mediaStreamUrl, resolved.headers, setAsActive = true)
                if (resolved.url != resolved.mediaStreamUrl) {
                    StreamHeaderRegistry.register(resolved.url, resolved.headers, setAsActive = true)
                }
                PlaybackDiagnostics.recordStreamPrepared(if (forceRefresh) "forced_refresh" else "resolved")

                // Use bounded Range chunks whenever InnerTubeX requires it, or on retry after a stall/error so
                // throttled/short-lived open-ended streams do not cut off mid-song.
                if (resolved.useRangeChunks || (forceRefresh && (stuckRetries > 0 || autoRetryCount > 0))) {
                    ChunkedReads.mark(
                        resolved.mediaStreamUrl,
                        resolved.url,
                        chunkSizeBytes = resolved.rangeChunkSizeBytes
                    )
                    SafeLog.i("StreamRecovery", "${track.videoId}: reading in bounded chunks")
                }

                val mediaItem = remoteMediaItem(track, resolved)

                val durMs = track.durationSeconds * 1000L
                var startPos = pendingInitialSeekMs.takeIf { it > 0L } ?: resumePositionMs
                pendingInitialSeekMs = 0L
                if (durMs > SEEK_TAIL_MIN_DURATION_MS) startPos = startPos.coerceAtMost(durMs - SEEK_TAIL_MS)

                val canonicalKey = AudioCache.canonicalKeyForStream(track.videoId, resolved)
                AudioCache.recordResolvedStream(appContext, track.videoId, resolved)
                reuseBlockedIds.remove(track.videoId)
                if (reusedStartVideoId == track.videoId) reusedStartVideoId = null

                commitActiveStreamMetadata(
                    profileId = resolved.profileId,
                    moduleId = resolved.moduleId,
                    streamUrl = resolved.mediaStreamUrl,
                    playbackUri = resolved.url,
                    cacheKey = canonicalKey,
                    mimeType = resolved.mimeTypeOverride,
                    transportLabel = resolved.transportLabel,
                    headers = resolved.headers,
                    contentLengthBytes = resolved.candidate.contentLengthBytes,
                    resolvedAtMs = System.currentTimeMillis(),
                    loudnessDb = resolved.candidate.loudnessDb,
                    useRangeChunks = resolved.useRangeChunks,
                    rangeChunkSizeBytes = resolved.rangeChunkSizeBytes
                )

                if (startPaused && activeIsPlaying()) { prewarmRunning = false; return@onSuccess }   // the user started something else meanwhile
                loadOnActive(controller, mediaItem, startPos, startPaused)
                SafeLog.i(
                    "StreamTiming",
                    "${track.videoId}: resolve=${resolveMs}ms via ${resolved.profileId ?: resolved.clientName} " +
                        "(${resolved.candidate.mimeType}) -> play() handed over"
                )

                val kbps = (resolved.candidate.bitrateBps / 1000).coerceAtLeast(0)
                val hz = resolved.candidate.sampleRateHz.coerceAtLeast(0)
                _playbackState.update {
                    it.copy(
                        activeFormatBadge = resolved.candidate.technicalBadge,
                        audioBitrateKbps = kbps,
                        audioSampleRateHz = hz,
                        errorMessage = null
                    )
                }
                if (startPaused) onPrewarmLoaded(track)
            }.onFailure { err ->
                controllerDeferred?.cancel()
                if (err is CancellationException) return@onFailure
                if (trackGeneration.get() != trackGen || resolveGeneration.get() != resolveGen) return@onFailure
                SafeLog.w("PulsePlayer", "Stream resolution failed for ${track.videoId}", err)
                if (startPaused) {
                    // Silent pre-load: no error banner, no retry loop. The next Play does the normal full start.
                    onPrewarmFailed(track)
                    return@onFailure
                }
                // Unavailable on YouTube Music AND no fallback match: never retry or hang, move on to the next track.
                if (err is TrackUnavailableException) {
                    if (!skipUnavailableTrack(track)) {
                        stopStaleOrActiveController(track.videoId)
                        _playbackState.update {
                            it.copy(isBuffering = false, isPlaying = false, errorMessage = appContext.getString(com.example.R.string.error_unable_to_play))
                        }
                    }
                    return@onFailure
                }
                // Resolving failed (typically DNS / offline). Retry quietly with backoff before showing an error.
                refreshRetryBudget(track.videoId, resumePositionMs)
                if (autoRetryCount < MAX_AUTO_RETRIES && (autoRetryOnNetwork || isOnline())) {
                    val attempt = ++autoRetryCount
                    val waiting = autoRetryOnNetwork && !isOnline()
                    _playbackState.update {
                        it.copy(isBuffering = true, errorMessage = null, statusMessage = retryStatusText(attempt, MAX_AUTO_RETRIES, waiting))
                    }
                    retryJob?.cancel()
                    retryJob = scope.launch {
                        delay(RETRY_BACKOFF_MS.getOrElse(attempt - 1) { 8_000L })
                        if (autoRetryOnNetwork) waitForNetwork(20_000L)
                        com.example.net.NetworkResilience.onNetworkChanged()
                        if (trackGeneration.get() == trackGen &&
                            resolveGeneration.get() == resolveGen &&
                            _playbackState.value.currentTrack?.videoId == track.videoId
                        ) {
                            resolveAndPlayCurrent(track, forceRefresh = true, resumePositionMs = resumePositionMs)
                        }
                    }
                    return@onFailure
                }
                stopStaleOrActiveController(track.videoId)
                _playbackState.update {
                    it.copy(
                        isBuffering = false,
                        isPlaying = false,
                        statusMessage = null,
                        errorMessage = appContext.getString(com.example.R.string.error_unable_to_play),
                        canTryAlternate = isOnline()
                    )
                }
            }
        }
    }

    private fun stopStaleOrActiveController(expectedVideoId: String) {
        val host = deckHost
        if (host != null) {
            if (host.activeMediaId != expectedVideoId) {
                host.stopAndClearActive()
            } else {
                host.pauseActive()
            }
            return
        }
        val controller = mediaController ?: return
        if (controller.currentMediaItem?.mediaId != expectedVideoId) {
            controller.stop()
            controller.clearMediaItems()
        } else {
            controller.pause()
        }
    }

    /** Extracts bitrate & sample rate from local/downloaded audio files when ExoPlayer's Format omits them. */
    private fun fetchLocalAudioBitrateAsync(track: TrackItem) {
        localMetaJob?.cancel()
        val gen = trackGeneration.get()
        localMetaJob = scope.launch(Dispatchers.IO) {
            val retriever = android.media.MediaMetadataRetriever()
            var kbps = 0
            var hz = 0
            try {
                val localUri = com.example.data.local.LocalMusic.uriFor(track.videoId)
                val localFile = com.example.download.TrackDownloads.fileFor(track.videoId)
                when {
                    localUri != null -> retriever.setDataSource(appContext, localUri)
                    localFile != null -> retriever.setDataSource(localFile.absolutePath)
                    else -> return@launch
                }
                val bitrateStr = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)
                kbps = (bitrateStr?.toIntOrNull()?.div(1000) ?: 0).coerceAtLeast(0)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    val srStr = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                    hz = (srStr?.toIntOrNull() ?: 0).coerceAtLeast(0)
                }
                if (kbps <= 0 && localFile != null) {
                    val durMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                        ?: (track.durationSeconds * 1000L)
                    if (durMs > 0L) {
                        kbps = ((localFile.length() * 8L) / durMs).toInt().coerceAtLeast(0)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { retriever.release() }
            }
            if (trackGeneration.get() != gen || (kbps <= 0 && hz <= 0)) return@launch
            _playbackState.update { st ->
                if (st.currentTrack?.videoId != track.videoId) return@update st
                st.copy(
                    audioBitrateKbps = if (st.audioBitrateKbps <= 0 && kbps > 0) kbps else st.audioBitrateKbps,
                    audioSampleRateHz = if (st.audioSampleRateHz <= 0 && hz > 0) hz else st.audioSampleRateHz
                )
            }
        }
    }

    /** Re-fetches lyrics for the current track (e.g. after the preferred source changed). */
    fun reloadLyrics() {
        _playbackState.value.currentTrack?.let { loadLyricsForTrack(it.videoId) }
    }

    private fun loadLyricsForTrack(videoId: String) {
        lyricsJob?.cancel()
        lyricsJob = scope.launch(Dispatchers.IO) {
            _playbackState.update { it.copy(lyricsState = LyricsState.Loading) }
            val currentTrack = _playbackState.value.currentTrack
            SafeLog.d("PulseLyrics", "Loading lyrics for track (videoId: $videoId)")

            // for a video, search lyrics by the song's own name and length
            val song = currentTrack?.takeIf { it.videoId == videoId }
                ?.let { repository.songFor(videoId, it.title, it.artist, it.durationSeconds) }

            val bestLyrics = try {
                repository.multiSourceLyricsProvider.fetchBestLyrics(
                    title = song?.title ?: currentTrack?.title.orEmpty(),
                    artist = song?.artist?.ifBlank { null } ?: currentTrack?.artist.orEmpty(),
                    album = song?.album?.ifBlank { null } ?: currentTrack?.album.orEmpty(),
                    durationSeconds = song?.durationSeconds?.takeIf { it > 0 }
                        ?: currentTrack?.durationSeconds?.takeIf { it > 0 } ?: (_playbackState.value.durationMs / 1000f).toInt(),
                    innerTubeFallback = null,
                    videoId = videoId,
                    preferred = preferredLyricsSource
                )
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                null
            }

            if (bestLyrics != null) {
                SafeLog.d("PulseLyrics", "Using provider synced lyrics: ${bestLyrics.source} with ${bestLyrics.lines.size} lines")
                _playbackState.update { state ->
                    if (state.currentTrack?.videoId != videoId) return@update state
                    state.copy(
                        lyricsState = LyricsState.Loaded(
                            text = bestLyrics.lines.joinToString("\n") { it.text },
                            source = bestLyrics.source,
                            synced = bestLyrics
                        )
                    )
                }
                return@launch
            }

            // Fallback to InnerTube if external providers didn't return synced lyrics
            SafeLog.d("PulseLyrics", "External providers missed, trying InnerTube fallback")
            val innerTubeFallback = repository.fetchLyrics(videoId).getOrNull()
            _playbackState.update { state ->
                if (state.currentTrack?.videoId != videoId) return@update state
                val nextLyrics = if (innerTubeFallback != null) {
                    val durationSec = (state.durationMs / 1000f).coerceAtLeast(0f)
                    val parsed = com.example.lyrics.parser.LrcParser.parse(
                        raw = innerTubeFallback.first,
                        source = innerTubeFallback.second,
                        trackDurationSec = durationSec
                    )
                    LyricsState.Loaded(
                        text = innerTubeFallback.first,
                        source = innerTubeFallback.second,
                        synced = parsed
                    )
                } else {
                    LyricsState.Unavailable
                }
                state.copy(lyricsState = nextLyrics)
            }
        }
    }

    /**
     * Attempts zero-resolve playback from an unexpired persisted stream OR genuinely cached disk bytes
     * at the saved [startPosMs] byte offset (preserving saved position even if a fresh resolve is needed later).
     */
    private suspend fun tryPlayFromReusableStream(
        track: TrackItem,
        startPosMs: Long,
        trackGen: Long,
        resolveGen: Long,
        startPaused: Boolean = false
    ): Boolean {
        val candidateEntry = (restoredStreamEntry?.takeIf { it.videoId == track.videoId }
            ?: withContext(Dispatchers.IO) { AudioCache.getPersistedStream(appContext, track.videoId) })
            ?: return false
        if (candidateEntry.mediaStreamUrl.isBlank() || candidateEntry.playbackUri.isBlank()) return false
        // The restored-session entry does not come through getPersistedStream, so check it here too.
        if (com.example.audio.isImplausibleBitrate(candidateEntry.bitrateBps)) return false
        // A low-grade copy saved earlier is not replayed on High / Auto while a better one can still be fetched.
        if (!com.example.net.OfflineMode.enabled && isOnline() &&
            com.example.data.plugin.StreamGrade.wantsBest(effectiveQuality()) &&
            com.example.data.plugin.StreamGrade.isLow(
                candidateEntry.transportLabel == "PROGRESSIVE",
                candidateEntry.mimeTypeOverride.orEmpty(),
                candidateEntry.bitrateBps
            )
        ) return false

        val durMs = track.durationSeconds * 1000L
        var safePos = startPosMs.coerceAtLeast(0L)
        if (durMs > SEEK_TAIL_MIN_DURATION_MS) safePos = safePos.coerceAtMost(durMs - SEEK_TAIL_MS)

        // Time does not map linearly to bytes (variable bitrate, segmented / indexed containers), so a byte offset
        // estimated from `position / duration * length` is NOT proof that the audio at that position is cached. The
        // saved URL can therefore only be skipped in two cases, both verifiable without any estimate:
        //  1) the URL is still valid on the current network, or
        //  2) the whole stream is on disk (exact length known), so any position can play without the network.
        // Anything else (e.g. only a partial cache and an expired URL) re-resolves; the cached head is still reused
        // afterwards through the stream's canonical cache key.
        val fullyCachedOnDisk = withContext(Dispatchers.IO) {
            AudioCache.isFullyCached(appContext, candidateEntry.cacheKey, candidateEntry.contentLengthBytes)
        }
        // Same decision the UI hint uses (see reuseDecisionFor): the URL has to outlive the rest of the song plus a
        // margin, have been resolved on the current network, be a reusable transport and not have failed before.
        val decision = reuseDecisionFor(track, candidateEntry, safePos, fullyCachedOnDisk)
        if (!decision.reuse) {
            SafeLog.i("StreamTiming", "${track.videoId}: not reused (${decision.reason}), resolving")
            return false
        }

        val controller = awaitController()
        if (trackGeneration.get() != trackGen || resolveGeneration.get() != resolveGen) return true
        if (controller == null && deckHost == null) return false

        AudioCache.cancelWarmAndAwait(candidateEntry.mediaStreamUrl)
        if (trackGeneration.get() != trackGen || resolveGeneration.get() != resolveGen) return true
        val reuseKey = AudioCache.registerStreamIdentity(
            videoId = track.videoId,
            url = candidateEntry.mediaStreamUrl,
            itag = 0,
            contentLengthBytes = candidateEntry.contentLengthBytes
        ).ifBlank { candidateEntry.cacheKey }
        AudioCache.registerPlaybackAlias(
            reuseKey, candidateEntry.mediaStreamUrl, candidateEntry.playbackUri, candidateEntry.transportLabel
        )
        if (candidateEntry.useRangeChunks) {
            // a cold start has no in-memory chunk marks: restore them or the URL is read the wrong way
            ChunkedReads.mark(
                candidateEntry.mediaStreamUrl,
                candidateEntry.playbackUri,
                chunkSizeBytes = candidateEntry.rangeChunkSizeBytes
            )
        }
        StreamHeaderRegistry.register(candidateEntry.mediaStreamUrl, candidateEntry.headers, setAsActive = true)
        if (candidateEntry.playbackUri != candidateEntry.mediaStreamUrl) {
            StreamHeaderRegistry.register(candidateEntry.playbackUri, candidateEntry.headers, setAsActive = true)
        }

        val item = MediaItem.Builder()
            .setMediaId(track.videoId)
            .setUri(candidateEntry.playbackUri)
            .apply { if (!candidateEntry.mimeTypeOverride.isNullOrBlank()) setMimeType(candidateEntry.mimeTypeOverride) }
            .setMediaMetadata(metadataFor(track))
            .build()

        commitActiveStreamMetadata(
            profileId = candidateEntry.profileId,
            moduleId = candidateEntry.moduleId,
            streamUrl = candidateEntry.mediaStreamUrl,
            playbackUri = candidateEntry.playbackUri,
            cacheKey = candidateEntry.cacheKey,
            mimeType = candidateEntry.mimeTypeOverride,
            transportLabel = candidateEntry.transportLabel,
            headers = candidateEntry.headers,
            contentLengthBytes = candidateEntry.contentLengthBytes,
            resolvedAtMs = candidateEntry.resolvedAtMs,
            loudnessDb = candidateEntry.loudnessDb,
            useRangeChunks = candidateEntry.useRangeChunks,
            rangeChunkSizeBytes = candidateEntry.rangeChunkSizeBytes
        )

        if (startPaused && activeIsPlaying()) { prewarmRunning = false; return true }   // the user started something else meanwhile
        reusedStartVideoId = if (fullyCachedOnDisk) null else track.videoId
        // The deck may still hold this very item (same id + URI): then keep its media source and buffer, just seek.
        val keptLoaded = deckHost?.tryReuseLoaded(item, safePos, startPaused) == true
        if (!keptLoaded) loadOnActive(controller, item, safePos, startPaused)
        PlaybackDiagnostics.recordStreamReused(
            if (keptLoaded) "loaded_item" else if (fullyCachedOnDisk) "disk_cache" else "unexpired_url"
        )
        val kbps = (candidateEntry.bitrateBps / 1000).coerceAtLeast(0)
        val hz = candidateEntry.sampleRateHz.coerceAtLeast(0)
        _playbackState.update {
            it.copy(
                activeFormatBadge = candidateEntry.technicalBadge,
                audioBitrateKbps = kbps,
                audioSampleRateHz = hz,
                errorMessage = null
            )
        }
        SafeLog.i(
            "StreamTiming",
            "${track.videoId}: reused ${if (fullyCachedOnDisk) "fully cached disk audio" else "unexpired stream"} at ${safePos}ms (0ms resolve)"
        )
        if (startPaused) onPrewarmLoaded(track)
        return true
    }

    /** Hands [item] to the player: playing at once, or loaded + buffered but paused ([startPaused], no audio focus). */
    private fun loadOnActive(controller: MediaController?, item: MediaItem, startPosMs: Long, startPaused: Boolean) {
        val host = deckHost
        if (host != null) {
            if (startPaused) host.loadPausedOnActive(item, startPosMs) else host.loadAndPlayOnActive(item, startPosMs)
            return
        }
        controller?.let { c ->
            if (startPosMs > 0L) c.setMediaItem(item, startPosMs) else c.setMediaItem(item)
            c.prepare()
            if (startPaused) c.pause() else c.play()
        }
    }

    private suspend fun awaitController(): MediaController? {
        if (deckHost != null || mediaController != null) return mediaController
        withTimeoutOrNull(2_500L) { hostOrControllerSignal.await() }
        return mediaController
    }

    fun release() {
        PlaybackDiagnostics.cachedBytesProbe = null
        SoundEngine.setTrackNormalizationDb(0f)
        AudioCache.protectedKeysProvider = null
        trackGeneration.incrementAndGet()
        resolveGeneration.incrementAndGet()
        cancelCrossfade()
        deckHost?.setEventListener(null)
        deckHost = null
        connectivityCallback?.let { cb ->
            runCatching {
                val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            }
            connectivityCallback = null
        }
        queueWarmJob?.cancel()
        sessionSaveJob?.cancel()
        resolveJob?.cancel()
        retryJob?.cancel()
        autoplayJob?.cancel()
        warmAheadJob?.cancel()
        sleepTimerJob?.cancel()
        prefetchJob?.cancel()
        decorativePrefetchJob?.cancel()
        lyricsJob?.cancel()
        extendJob?.cancel()
        localMetaJob?.cancel()
        progressJob?.cancel()
        mediaController?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        scope.cancel()
    }
}

private const val MAX_AUTO_RETRIES = 4
private const val RETRY_SPOT_MS = 30_000L
private const val RETRY_QUIET_MS = 5 * 60_000L

/** A session saved while playing resumes by itself only if the app comes back within this time. */
private const val AUTO_RESUME_MAX_AGE_MS = 10L * 60L * 1000L

/** Next-track prefetch retry back-off after a failure: 8 s, doubling per consecutive failure, at most 60 s. */
private const val PREFETCH_RETRY_BASE_MS = 8_000L
private const val PREFETCH_RETRY_MAX_MS = 60_000L

/** How long the sleep timer takes to fade the music out before pausing. */
private const val SLEEP_FADE_MS = 12_000L
private const val MAX_CONSECUTIVE_UNAVAILABLE_SKIPS = 5
/** Seeking never lands closer than this to the end of a song, so the last seconds are always heard. */
private const val SEEK_TAIL_MS = 1_500L
private const val SEEK_TAIL_MIN_DURATION_MS = 8_000L

/** A song stuck in BUFFERING for this long (while online) is re-resolved on the next module. */
private const val STUCK_BUFFERING_MS = 10_000L

/** After a stuck-buffering recovery, this long of READY playback clears the retry count (the cap is per stall, not per song). */
private const val STUCK_FORGET_MS = 45_000L

internal fun shouldForgetStuckRetries(retries: Int, playbackState: Int, nowMs: Long, recoveredAtMs: Long): Boolean =
    retries > 0 && playbackState == Player.STATE_READY && nowMs - recoveredAtMs > STUCK_FORGET_MS
private val RETRY_BACKOFF_MS = longArrayOf(350L, 1_000L, 2_500L, 5_000L)
/** "FLAC • 44.1 kHz • LOSSLESS" / "FLAC • 96 kHz • HI-RES LOSSLESS" / "MP3 • 44.1 kHz • 320 kbps". */
private fun describeAudioFormat(f: androidx.media3.common.Format): String {
    val mime = f.sampleMimeType.orEmpty().lowercase()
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
        else -> mime.substringAfter('/').uppercase().ifBlank { "AUDIO" }
    }
    val lossless = codec == "FLAC" || codec == "ALAC" || codec == "WAV"
    val bits = when (f.pcmEncoding) {
        androidx.media3.common.C.ENCODING_PCM_16BIT -> 16
        androidx.media3.common.C.ENCODING_PCM_24BIT -> 24
        androidx.media3.common.C.ENCODING_PCM_32BIT -> 32
        else -> 0
    }
    val parts = ArrayList<String>()
    parts += codec
    if (bits > 0) parts += "$bits-bit"
    if (f.sampleRate > 0) {
        parts += (if (f.sampleRate % 1000 == 0) "${f.sampleRate / 1000}" else String.format(java.util.Locale.US, "%.1f", f.sampleRate / 1000f)) + " kHz"
    }
    if (f.channelCount > 2) parts += "${f.channelCount}ch"
    if (f.averageBitrate > 0) parts += "${f.averageBitrate / 1000} kbps"
    if (lossless) parts += if (f.sampleRate > 48_000 || bits > 16) "HI-RES LOSSLESS" else "LOSSLESS"
    return parts.joinToString(" \u2022 ")
}

private val NETWORK_ERROR_CODES = setOf(
    androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    androidx.media3.common.PlaybackException.ERROR_CODE_TIMEOUT
)

internal enum class StreamFailureCategory {
    NETWORK_INTERRUPTION,
    HTTP_AUTH_OR_EXPIRED_URL,
    SERVER_THROTTLING,
    /**
     * The URL or the requested byte range was rejected (404 / 410 / 416, or a read position out of range). That says
     * something about the URL the server was asked for, not about bytes already on disk: the fix is a fresh URL.
     */
    INVALID_OR_GONE_URL,
    /**
     * Evidence that the cached bytes themselves are damaged: a cache I/O exception, or a malformed container / manifest
     * while the cache actually holds bytes for the stream.
     */
    CORRUPT_CACHED_DATA,
    /**
     * A malformed container / manifest when nothing of the stream is cached: the data came straight from the network
     * (a bad or truncated response), so there is no cached audio to blame and nothing to evict.
     */
    MALFORMED_MEDIA,
    UNSUPPORTED_MEDIA_FORMAT,
    DECODER_FAILURE,
    AUDIO_RENDERER_FAILURE,
    UNKNOWN
}

internal object StreamFailureClassifier {
    /**
     * [cacheHadBytes]: whether the disk cache holds any bytes of the stream that failed. Parse errors only count as
     * damaged cache when it does; defaults to true (the conservative reading) for callers that cannot tell.
     */
    fun classify(error: PlaybackException, cacheHadBytes: Boolean = true): StreamFailureCategory {
        var cur: Throwable? = error
        var httpCode = -1
        var hasCacheException = false
        while (cur != null) {
            if (cur is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                httpCode = cur.responseCode
            }
            if (cur is androidx.media3.datasource.cache.Cache.CacheException) {
                hasCacheException = true
            }
            cur = cur.cause
        }
        if (httpCode > 0) {
            return when (httpCode) {
                401, 403 -> StreamFailureCategory.HTTP_AUTH_OR_EXPIRED_URL
                429, 503 -> StreamFailureCategory.SERVER_THROTTLING
                404, 410, 416 -> StreamFailureCategory.INVALID_OR_GONE_URL
                else -> if (error.errorCode in NETWORK_ERROR_CODES) StreamFailureCategory.NETWORK_INTERRUPTION else StreamFailureCategory.UNKNOWN
            }
        }
        // Checked after the HTTP status: a server response that failed is the cause even if a cache exception was
        // also thrown while unwinding it.
        if (hasCacheException) return StreamFailureCategory.CORRUPT_CACHED_DATA
        return when (error.errorCode) {
            in NETWORK_ERROR_CODES -> StreamFailureCategory.NETWORK_INTERRUPTION
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                if (cacheHadBytes) StreamFailureCategory.CORRUPT_CACHED_DATA else StreamFailureCategory.MALFORMED_MEDIA
            // A read position outside the stream is the same family as an HTTP 416: a URL / length problem, not
            // proof that the cached bytes are damaged.
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE -> StreamFailureCategory.INVALID_OR_GONE_URL
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> StreamFailureCategory.UNSUPPORTED_MEDIA_FORMAT
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> StreamFailureCategory.DECODER_FAILURE
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> StreamFailureCategory.AUDIO_RENDERER_FAILURE
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> StreamFailureCategory.HTTP_AUTH_OR_EXPIRED_URL
            else -> StreamFailureCategory.UNKNOWN
        }
    }

    /**
     * Valid cached audio bytes are deleted only when there is evidence that the bytes themselves are damaged
     * ([StreamFailureCategory.CORRUPT_CACHED_DATA]). URL-resolution failures (404 / 410 / 416, expired or forbidden
     * URLs, throttling), unsupported formats and decoder / renderer failures are all recovered by re-resolving a URL
     * or switching stream, and the audio already cached under the stream's canonical key is reused afterwards.
     */
    /**
     * Only failures that say something about the stream itself cool the client that minted it. Our own network,
     * the disk cache, the decoder and the audio output are not the extractor's fault, and blaming it just pushes
     * the retry onto a worse client.
     */
    fun blamesStream(category: StreamFailureCategory): Boolean = when (category) {
        StreamFailureCategory.NETWORK_INTERRUPTION,
        StreamFailureCategory.CORRUPT_CACHED_DATA,
        StreamFailureCategory.DECODER_FAILURE,
        StreamFailureCategory.AUDIO_RENDERER_FAILURE -> false
        else -> true
    }

    fun shouldEvictCachedAudio(category: StreamFailureCategory): Boolean =
        category == StreamFailureCategory.CORRUPT_CACHED_DATA
}

/**
 * Which bitrate the label shows. For a stream the resolver already published the real figure of the chosen format, and
 * the player's own track report (a container average/peak) differs from it, so the label used to flip a moment after
 * loading. A streamed track therefore keeps the resolver value and only takes the player's when it has none.
 * Files have no resolver value: the player's reading wins.
 */
internal fun chooseBitrateKbps(isFile: Boolean, current: Int, reported: Int): Int = when {
    isFile -> if (reported > 0) reported else current
    current > 0 -> current
    else -> reported.coerceAtLeast(0)
}
