package com.example.lyrics.engine

/**
 * High-resolution interpolation clock that smoothly tracks playback position at 60fps+
 * from coarse ~4Hz time updates (e.g. Media3's position polling).
 *
 * Implements drift blending (small corrections smoothed over 250ms with cubic ease-out)
 * and immediate snapping for seeks/jumps > 120ms.
 */
class SyncClock {

    private var baseTime: Float = 0f       // last reported playback position (seconds)
    private var wallTime: Long = 0L         // System.nanoTime() when baseTime was set
    private var playing: Boolean = false
    private var playbackRate: Float = 1f

    // Drift correction state
    private var corrAmount: Float = 0f
    private var corrStart: Long = 0L
    private val corrDuration: Long = 250_000_000L // 250ms in nanos

    // Stall / monotonic guards (the cause of the lyric flicker: the player position stalls while the clock keeps
    // extrapolating, then every 250 ms sample snapped the clock BACK, a sawtooth the word sweep drew as flicker).
    private var lastSample: Float = Float.NaN
    private var stalled: Boolean = false
    private var floorTime: Float = Float.NEGATIVE_INFINITY // highest value handed out since the last real seek

    // Optimistic seek (tap on a lyric line): the player keeps echoing the requested target until the seek lands.
    private var seekTargetSec: Float = Float.NaN
    private var seekEchoUntil: Long = 0L

    // Configurable timing offset: +60ms audio buffer lead + per-track user offset
    var bufferLeadMs: Float = 60f
    var userOffsetMs: Float = 0f

    private companion object {
        const val DRIFT_THRESHOLD = 0.12f  // seconds
        const val LATE_SAMPLE_GAIN = 0.2f  // how much a sample that is BEHIND the prediction moves the clock
        const val SEEK_BACK_SEC = 0.15f    // a sample this far below the PREVIOUS sample is a real backward seek
        const val SAME_SAMPLE_SEC = 0.002f // samples closer than this are "the position did not move"
        const val MAX_HOLD_SEC = 0.6f      // never hold the displayed time longer than this behind the real one
        const val SEEK_ECHO_WINDOW_NANOS = 4_000_000_000L // same 4 s the player controller keeps a pending seek
    }

    /**
     * The user asked for [positionSec] (lyric time). Jump there at once and run from it while the player catches up.
     * Repeats of that exact target are not mistaken for a stall, and the first different sample is trusted fully.
     */
    fun seekTo(positionSec: Float) {
        val now = System.nanoTime()
        baseTime = positionSec
        wallTime = now
        corrAmount = 0f
        stalled = false
        lastSample = Float.NaN
        floorTime = Float.NEGATIVE_INFINITY
        seekTargetSec = positionSec
        seekEchoUntil = now + SEEK_ECHO_WINDOW_NANOS
    }

    /**
     * Feed a new coarse time update from the player.
     */
    fun update(positionSec: Float, isPlaying: Boolean, rate: Float = 1f) {
        val now = System.nanoTime()
        val predicted = currentTimeInternal(now)
        val drift = positionSec - predicted

        if (!seekTargetSec.isNaN()) {
            if (now > seekEchoUntil) {
                seekTargetSec = Float.NaN
            } else if (isPlaying) {
                this.playing = true
                this.playbackRate = rate
                if (kotlin.math.abs(positionSec - seekTargetSec) >= SAME_SAMPLE_SEC) {
                    // first real position after the seek: trust it, no gentle nudge and no hold on the old floor
                    seekTargetSec = Float.NaN
                    baseTime = positionSec
                    wallTime = now
                    corrAmount = 0f
                    stalled = false
                    lastSample = positionSec
                    floorTime = Float.NEGATIVE_INFINITY
                }
                return
            }
        }

        val previousSample = lastSample
        lastSample = positionSec
        this.playing = isPlaying
        this.playbackRate = rate

        if (!isPlaying) {
            // Paused: snap immediately (a scrub while paused may go backwards, so the floor resets too)
            baseTime = positionSec
            wallTime = now
            corrAmount = 0f
            stalled = false
            floorTime = Float.NEGATIVE_INFINITY
            return
        }

        // A real backward seek: the player's own position went back compared with its previous report. A merely
        // late sample is never lower than the one before it.
        if (!previousSample.isNaN() && positionSec < previousSample - SEEK_BACK_SEC) {
            baseTime = positionSec
            wallTime = now
            corrAmount = 0f
            stalled = false
            floorTime = Float.NEGATIVE_INFINITY
            return
        }

        // The player reports the same position again while "playing": it is buffering / stalled. Extrapolating
        // would run ahead and then be dragged back by the next sample, so hold the clock on the real position.
        if (!previousSample.isNaN() && kotlin.math.abs(positionSec - previousSample) < SAME_SAMPLE_SEC) {
            baseTime = positionSec
            wallTime = now
            corrAmount = 0f
            stalled = true
            return
        }
        stalled = false

        if (drift > DRIFT_THRESHOLD) {
            // Ahead of us by a lot (forward seek / track change / resumed after a stall): jump forward
            baseTime = positionSec
            wallTime = now
            corrAmount = 0f
        } else if (kotlin.math.abs(drift) > 0.005f) {
            // Small drift, or a late sample that is well behind the prediction. A position sample only ever
            // arrives LATE (polling + scheduling delay), never early, so a sample that is behind our prediction is
            // usually just a late one, while a sample that is ahead means we really are running slow. Trust
            // "ahead" fully and "behind" only a little. Behind-ness used to SNAP the clock back when it was over
            // 120 ms; it now only nudges it, and currentTime() never moves backwards between seeks.
            val gain = if (drift > 0f) 1f else LATE_SAMPLE_GAIN
            val target = predicted + drift * gain
            baseTime = target
            wallTime = now
            corrAmount = predicted - target // start from what is on screen, ease into the target over 250 ms
            corrStart = now
        } else {
            // Negligible drift: just update reference
            baseTime = positionSec
            wallTime = now
            corrAmount = 0f
        }
    }

    /**
     * Get the high-precision interpolated current time in seconds,
     * including buffer lead and user offset.
     */
    fun currentTime(nanos: Long = System.nanoTime()): Float {
        val raw = currentTimeInternal(nanos)
        val offset = (bufferLeadMs + userOffsetMs) / 1000f
        val t = raw + offset
        if (!playing) {
            floorTime = Float.NEGATIVE_INFINITY
            return t
        }
        // Monotonic while playing: late or stalled samples must never make the word sweep go backwards.
        if (t < floorTime && floorTime - t <= MAX_HOLD_SEC) return floorTime
        floorTime = t
        return t
    }

    private fun currentTimeInternal(nanos: Long): Float {
        if (!playing || stalled) return baseTime

        val elapsed = (nanos - wallTime) / 1_000_000_000.0f
        var time = baseTime + elapsed * playbackRate

        // Apply drift correction with cubic ease-out
        if (corrAmount != 0f) {
            val corrElapsed = nanos - corrStart
            if (corrElapsed < corrDuration) {
                val progress = corrElapsed.toFloat() / corrDuration
                val eased = easeOutCubic(progress)
                time += corrAmount * (1f - eased)
            }
            // After corrDuration, correction naturally decays to 0
        }

        return time
    }

    private fun easeOutCubic(t: Float): Float {
        val t1 = t - 1f
        return t1 * t1 * t1 + 1f
    }

    fun reset() {
        seekTargetSec = Float.NaN
        baseTime = 0f
        wallTime = System.nanoTime()
        playing = false
        corrAmount = 0f
        stalled = false
        lastSample = Float.NaN
        floorTime = Float.NEGATIVE_INFINITY
    }
}
