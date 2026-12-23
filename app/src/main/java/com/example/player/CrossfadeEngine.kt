package com.example.player

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure equal-power crossfade math with anti-clipping headroom.
 *
 * Uses `cos(p * PI/2)` for outgoing and `sin(p * PI/2)` for incoming, modulated by a smooth
 * `1 - 0.16 * sin(p * PI)` ceiling envelope so combined output stays perceptually smooth without
 * exceeding mixer headroom when two normalized tracks overlap.
 */
enum class CrossfadeCurve(val label: String) {
    SMOOTH_S_CURVE("Smooth S-Curve"),
    DJ_EQ_CUT("DJ EQ Cut"),
    QUICK_FADE("Quick Fade");

    companion object {
        val labels: List<String> = entries.map { it.label }
        fun fromLabel(label: String?): CrossfadeCurve =
            entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: SMOOTH_S_CURVE
    }
}

object CrossfadeVolumeCurve {
    const val MIN_TRACK_DURATION_MS = 6_000L
    const val MIN_TRIGGER_REMAINING_MS = 400L
    const val MAX_CROSSFADE_DURATION_MS = 12_000L

    data class Gains(val outgoing: Float, val incoming: Float)

    fun computeGains(progress: Float, curve: CrossfadeCurve = CrossfadeCurve.SMOOTH_S_CURVE): Gains {
        val p = progress.coerceIn(0f, 1f)
        val shaped = when (curve) {
            CrossfadeCurve.SMOOTH_S_CURVE -> (0.5 - 0.5 * cos(p * PI)).toFloat()
            CrossfadeCurve.DJ_EQ_CUT -> {
                // Punchier mid-point handoff so DJ sweep keeps rhythmic punch across the swap.
                val t = if (p < 0.5f) 2f * p * p else 1f - 2f * (1f - p) * (1f - p)
                t.coerceIn(0f, 1f)
            }
            CrossfadeCurve.QUICK_FADE -> {
                // Quick asymmetrical dip-free curve: incoming blooms fast while outgoing gracefully clears.
                val outLinear = ((1f - p) / 0.85f).coerceIn(0f, 1f)
                val inLinear = (p / 0.72f).coerceIn(0f, 1f)
                return Gains(outgoing = outLinear * outLinear, incoming = sin(inLinear * (PI / 2.0)).toFloat().coerceIn(0f, 1f))
            }
        }
        val angle = shaped * (PI / 2.0)
        val headroom = 1.0 - 0.16 * sin(shaped * PI)
        val outGain = (cos(angle) * headroom).toFloat().coerceIn(0f, 1f)
        val inGain = (sin(angle) * headroom).toFloat().coerceIn(0f, 1f)
        return Gains(outgoing = outGain, incoming = inGain)
    }

    /**
     * Computes a safe crossfade duration bounded by track length and remaining time.
     * Returns 0 if the track is too short or crossfade is disabled.
     */
    fun computeEffectiveFadeDurationMs(
        configuredFadeMs: Long,
        trackDurationMs: Long,
        remainingMs: Long
    ): Long {
        if (configuredFadeMs <= 0L) return 0L
        if (trackDurationMs < MIN_TRACK_DURATION_MS) return 0L
        if (remainingMs < MIN_TRIGGER_REMAINING_MS) return 0L
        val maxForTrack = (trackDurationMs / 3L).coerceAtLeast(1_000L)
        return minOf(configuredFadeMs, maxForTrack, remainingMs)
            .coerceIn(400L, MAX_CROSSFADE_DURATION_MS)
    }
}

/** How long the incoming deck takes to reach full volume once the outgoing deck has ended early. */
private const val TAIL_RAMP_MS = 140L

data class CrossfadeCommitResult(
    val durationMs: Long,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val formatDescription: String?
)

/**
 * Abstraction over dual-deck playback owned by [MusicPlaybackService] (or fakes in unit tests).
 *
 * Outgoing tracks stay untouched on their current deck and simply fade out; incoming tracks are
 * prepared from 0 ms on the standby deck and swapped to active atomically at crossfade start.
 */
interface CrossfadeDeckHost {
    /** Id the native DSP stages of the active / standby deck report under (see NativeStageTracker). Hosts without DSP: defaults. */
    val activeDeckId: Int get() = 0
    val standbyDeckId: Int? get() = null
    val activeMediaId: String?
    val activePositionMs: Long
    val activeDurationMs: Long
    val activeIsPlaying: Boolean
    val activePlayWhenReady: Boolean
    val activePlaybackState: Int

    fun setActiveVolume(volume: Float)
    fun setOutgoingVolume(volume: Float)
    fun setPlaybackParameters(params: PlaybackParameters)
    fun setRepeatMode(repeatMode: Int)
    fun playActive()
    fun pauseActive()
    fun seekActive(positionMs: Long)
    fun loadAndPlayOnActive(item: MediaItem, startPositionMs: Long)
    /**
     * Loads [item] at [startPositionMs] and prepares it (buffering starts) but does NOT play and does NOT take audio
     * focus. A later [playActive] then starts instantly. Used to pre-load the song restored from the last session.
     */
    fun loadPausedOnActive(item: MediaItem, startPositionMs: Long) {}
    fun stopAndClearActive()
    fun addGaplessNextItem(item: MediaItem)
    fun clearGaplessNextItems()
    /** Trims any played/stale items on the active deck so only the current item remains. */
    fun trimToCurrentItem() {}
    /** Instantly advances in-process to the preloaded gapless item on the active deck if present. */
    fun seekToGaplessNext(): Boolean = false

    suspend fun prepareStandby(
        item: MediaItem,
        playbackParameters: PlaybackParameters,
        timeoutMs: Long = 6_000L // slow streams / hi-res need more than 2.5 s to reach READY, or crossfade silently skips them
    ): Boolean

    fun isStandbyReady(mediaId: String): Boolean
    fun commitStandbyToActive(expectedMediaId: String): CrossfadeCommitResult?
    fun pauseBothDecks()
    fun resumeBothDecks()
    fun stopAndClearOutgoing()
    fun clearStandby()

    /** Frees the idle standby deck's player (crossfade turned off, memory pressure). Never touches the active deck. */
    fun releaseStandby(reason: String) {}

    /**
     * If the active deck already holds exactly [item] (same id and URI) and is healthy, seeks to [startPositionMs]
     * and plays (or stays paused) without creating a new media source or preparing again. True = handled.
     */
    fun tryReuseLoaded(item: MediaItem, startPositionMs: Long, startPaused: Boolean): Boolean = false

    fun setEventListener(listener: Listener?)

    /**
     * DJ-style transition: filter for the fading-out deck and the fading-in deck. A null spec = that deck is
     * unfiltered; both null = every deck is unfiltered. Default no-op (hosts without DSP, unit-test fakes).
     */
    fun setDjFilters(outgoing: DjFilterSpec?, incoming: DjFilterSpec?) {}

    interface Listener {
        fun onActiveIsPlayingChanged(isPlaying: Boolean)
        fun onActivePlaybackStateChanged(playbackState: Int)
        fun onActiveAudioFormatChanged(bitrateKbps: Int, sampleRateHz: Int, formatDescription: String?)
        fun onActiveMediaItemTransition(mediaItem: MediaItem?, reason: Int)
        fun onActivePlayerError(error: androidx.media3.common.PlaybackException)
        fun onOutgoingEndedOrError()
        fun onFocusPauseRequested()
        fun onFocusResumeRequested()
        fun onAudioDuckChanged(duckFactor: Float)
    }
}

/**
 * Deterministic dual-deck crossfade coordinator.
 *
 * Guarantees:
 * - Zero repetition/duplication: the outgoing track never seeks or re-opens on another player.
 * - Single-flight transition guard: duplicate callbacks/ticks cannot start the same crossfade twice.
 * - Pause/resume/duck/master-volume safe: elapsed fade time only advances while playing.
 */
internal class CrossfadeEngine(
    private val scope: CoroutineScope,
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() }
) {
    enum class Phase {
        IDLE,
        PREPARING,
        FADING
    }

    var phase: Phase = Phase.IDLE
        private set

    val isActive: Boolean
        get() = phase != Phase.IDLE

    val isFading: Boolean
        get() = phase == Phase.FADING

    var preparedTrackId: String? = null
        private set

    var incomingTrackId: String? = null
        private set

    var outgoingTrackId: String? = null
        private set

    var lastCommittedAtMs: Long = 0L
        private set

    private var transitionToken: Long = 0L
    private var prepareJob: Job? = null
    private var fadeJob: Job? = null

    private var isPaused: Boolean = false
    private var fadeElapsedMs: Long = 0L
    private var fadeDurationMs: Long = 0L
    private var currentProgress: Float = 0f
    /** >= 0 once the outgoing deck ended early: progress ramps from here to 1 over [TAIL_RAMP_MS] instead of jumping. */
    private var tailFromProgress: Float = -1f
    private var tailStartElapsedMs: Long = 0L

    private var outgoingBaseFactor: Float = 1f
    private var incomingBaseFactor: Float = 1f
    private var duckFactor: Float = 1f
    private var masterGainProvider: () -> Float = { 1f }
    private var hostRef: CrossfadeDeckHost? = null

    /** DJ-style filter sweep during the fade (outgoing low-pass closes, incoming high-pass opens). */
    @Volatile var djMode: Boolean = false
        set(value) {
            // Switching it off in the middle of a fade must not leave the filters stuck on.
            if (field && !value && phase == Phase.FADING) hostRef?.setDjFilters(null, null)
            field = value
        }
    @Volatile var curve: CrossfadeCurve = CrossfadeCurve.SMOOTH_S_CURVE

    fun attachHost(host: CrossfadeDeckHost?) {
        hostRef = host
    }

    fun isWithinCommitGrace(windowMs: Long = 250L): Boolean =
        lastCommittedAtMs > 0L && (clockMs() - lastCommittedAtMs) <= windowMs

    fun updateMasterAndTrackFactors(
        incomingBase: Float,
        masterProvider: () -> Float
    ) {
        incomingBaseFactor = incomingBase.coerceIn(0f, 1f)
        masterGainProvider = masterProvider
        applyMixVolumes()
    }

    /** A fade is running: keep the outgoing deck's base factor current (route/preamp edit, native stage change). */
    fun updateOutgoingFactor(outgoingBase: Float) {
        outgoingBaseFactor = outgoingBase.coerceIn(0f, 1f)
        applyMixVolumes()
    }

    fun onDuckChanged(duck: Float) {
        duckFactor = duck.coerceIn(0.1f, 1f)
        applyMixVolumes()
    }

    fun prepareIncoming(
        host: CrossfadeDeckHost,
        outgoingId: String,
        incomingItem: MediaItem,
        playbackParameters: PlaybackParameters,
        onPrepared: (Boolean) -> Unit = {}
    ) {
        val targetId = incomingItem.mediaId
        if (targetId.isBlank()) return
        if (phase == Phase.FADING) return
        if (preparedTrackId == targetId && host.isStandbyReady(targetId)) {
            onPrepared(true)
            return
        }
        prepareJob?.cancel()
        val token = ++transitionToken
        hostRef = host
        phase = Phase.PREPARING
        outgoingTrackId = outgoingId
        incomingTrackId = targetId
        preparedTrackId = null

        prepareJob = scope.launch {
            val ready = try {
                host.prepareStandby(incomingItem, playbackParameters)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                false
            }
            if (!currentCoroutineContext().isActive || transitionToken != token) return@launch
            phase = Phase.IDLE
            if (ready) {
                preparedTrackId = targetId
            } else {
                preparedTrackId = null
                outgoingTrackId = null
                incomingTrackId = null
            }
            onPrepared(ready)
        }
    }

    fun beginCrossfade(
        host: CrossfadeDeckHost,
        outgoingTrackId: String,
        incomingTrackId: String,
        outgoingBase: Float,
        incomingBase: Float,
        configuredFadeMs: Long,
        outgoingDurationMs: Long,
        remainingMs: Long,
        masterProvider: () -> Float,
        onCommitted: (CrossfadeCommitResult) -> Unit,
        onFinished: () -> Unit = {}
    ): Boolean {
        if (phase == Phase.FADING) return false
        if (preparedTrackId != incomingTrackId || !host.isStandbyReady(incomingTrackId)) return false
        val safeFadeMs = CrossfadeVolumeCurve.computeEffectiveFadeDurationMs(
            configuredFadeMs = configuredFadeMs,
            trackDurationMs = outgoingDurationMs,
            remainingMs = remainingMs
        )
        if (safeFadeMs <= 0L) return false

        prepareJob?.cancel()
        prepareJob = null
        fadeJob?.cancel()
        fadeJob = null

        val token = ++transitionToken
        hostRef = host

        val commit = host.commitStandbyToActive(incomingTrackId) ?: run {
            preparedTrackId = null
            phase = Phase.IDLE
            return false
        }
        masterGainProvider = masterProvider
        outgoingBaseFactor = outgoingBase.coerceIn(0f, 1f)
        incomingBaseFactor = incomingBase.coerceIn(0f, 1f)

        phase = Phase.FADING
        this.outgoingTrackId = outgoingTrackId
        this.incomingTrackId = incomingTrackId
        preparedTrackId = null
        isPaused = false
        fadeElapsedMs = 0L
        fadeDurationMs = safeFadeMs
        currentProgress = 0f
        tailFromProgress = -1f
        lastCommittedAtMs = clockMs()

        // Commit initial gains (out=1, in=0) synchronously on the main thread before any UI/tick reads
        applyMixVolumes()
        onCommitted(commit)

        fadeJob = scope.launch {
            var lastTickMs = clockMs()
            try {
                while (currentCoroutineContext().isActive && transitionToken == token) {
                    delay(16L)
                    if (!currentCoroutineContext().isActive || transitionToken != token) break
                    val now = clockMs()
                    val dt = if (isPaused) 0L else (now - lastTickMs).coerceIn(0L, 60L)
                    lastTickMs = now
                    if (!isPaused) {
                        fadeElapsedMs += dt
                        currentProgress = if (tailFromProgress >= 0f) {
                            tailFromProgress + (1f - tailFromProgress) * ((fadeElapsedMs - tailStartElapsedMs) / TAIL_RAMP_MS.toFloat()).coerceIn(0f, 1f)
                        } else {
                            (fadeElapsedMs.toFloat() / fadeDurationMs.toFloat()).coerceIn(0f, 1f)
                        }
                        applyMixVolumes()
                        if (currentProgress >= 1f) break
                    }
                }
            } finally {
                if (transitionToken == token && currentCoroutineContext().isActive) {
                    finishFadeInternal(host)
                    onFinished()
                }
            }
        }
        return true
    }

    fun pauseFade() {
        if (phase != Phase.FADING || isPaused) return
        isPaused = true
        hostRef?.pauseBothDecks()
    }

    fun resumeFade() {
        if (phase != Phase.FADING || !isPaused) return
        isPaused = false
        hostRef?.resumeBothDecks()
        applyMixVolumes()
    }

    /**
     * Called when the outgoing tail player ends slightly early or errors during a fade:
     * stops the outgoing deck and smoothly finishes ramping the incoming deck over ~140 ms.
     */
    fun onOutgoingEndedOrError() {
        if (phase != Phase.FADING) return
        hostRef?.stopAndClearOutgoing()
        if (tailFromProgress < 0f && fadeDurationMs - fadeElapsedMs > TAIL_RAMP_MS) {
            tailFromProgress = currentProgress
            tailStartElapsedMs = fadeElapsedMs
        }
    }

    fun cancel(
        clearStandby: Boolean = true,
        resetIncomingGain: Boolean = true
    ) {
        transitionToken++
        prepareJob?.cancel()
        prepareJob = null
        fadeJob?.cancel()
        fadeJob = null
        val wasFading = phase == Phase.FADING
        phase = Phase.IDLE
        isPaused = false
        tailFromProgress = -1f
        preparedTrackId = null
        outgoingTrackId = null
        incomingTrackId = null
        if (wasFading) {
            hostRef?.setDjFilters(null, null)
            hostRef?.stopAndClearOutgoing()
        }
        if (clearStandby) {
            hostRef?.clearStandby()
        }
        if (resetIncomingGain) {
            currentProgress = 1f
            applyMixVolumes()
        }
    }

    private fun finishFadeInternal(host: CrossfadeDeckHost) {
        phase = Phase.IDLE
        isPaused = false
        tailFromProgress = -1f
        outgoingTrackId = null
        incomingTrackId = null
        currentProgress = 1f
        host.setDjFilters(null, null)
        host.stopAndClearOutgoing()
        applyMixVolumes()
    }

    private fun applyMixVolumes() {
        val host = hostRef ?: return
        val master = masterGainProvider().coerceIn(0f, 1f)
        if (phase == Phase.FADING) {
            val gains = CrossfadeVolumeCurve.computeGains(currentProgress, curve)
            host.setOutgoingVolume((outgoingBaseFactor * master * duckFactor * gains.outgoing).coerceIn(0f, 1f))
            host.setActiveVolume((incomingBaseFactor * master * duckFactor * gains.incoming).coerceIn(0f, 1f))
            if (djMode) {
                val (outSpec, inSpec) = DjSweepCurve.specs(currentProgress)
                host.setDjFilters(outSpec, inSpec)
            }
        } else {
            host.setActiveVolume((incomingBaseFactor * master * duckFactor).coerceIn(0f, 1f))
        }
    }
}
