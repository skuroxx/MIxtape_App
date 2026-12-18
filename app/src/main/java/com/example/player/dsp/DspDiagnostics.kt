package com.example.player.dsp

import android.os.SystemClock
import com.example.audio.eq.OutputKind
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray

/**
 * Live facts about the native DSP core for the diagnostics screen. Written by [NativeDspProcessor] and
 * [NativeDspControl] (cheap volatile / atomic writes, never from inside the audio loop's hot path), read by the UI.
 */
object DspDiagnostics {
    /** Format of the PCM stream the DSP is configured for. */
    data class StreamFormat(val sampleRate: Int, val channels: Int, val encoding: String)

    /** What was last handed to the audio engine, and why. */
    data class Published(
        val kind: OutputKind,
        val filterCount: Int,
        val gainDb: Float,
        /** Taken off [gainDb] by the shared headroom planner (0 or negative). */
        val headroomTrimDb: Float = 0f,
        /** Worst-case boost before the trim: gain stage + loudest EQ boost + enabled effects. */
        val predictedBoostDb: Float = 0f,
        val bypass: Boolean,
        /** True while a playing stream has no final limiter; the boost budget is 0 dB until it is back. */
        val limiterMissing: Boolean = false,
        /** Names of the bypass modes that are on ("Original quality", "Pure Direct", ...), or null. */
        val bypassReason: String? = null,
        /** Where the profile that was applied came from. */
        val profileSource: ProfileSource = ProfileSource.SHARED_FALLBACK,
        /** True when automatic switching is off and the profile follows the manual output choice. */
        val manualSelection: Boolean = false,
        val eqActive: Boolean,
        val autoEqName: String?,
        val autoEqStrengthPct: Int,
        val customBands: Int
    )

    enum class ProfileSource(val label: String) {
        DEVICE_OVERRIDE("this output's own settings"),
        SHARED_FALLBACK("the shared settings (this output has none of its own)")
    }

    @Volatile var format: StreamFormat? = null
    @Volatile var published: Published? = null
    @Volatile var lastStatsAtMs: Long = 0L
        private set

    /** Buffers the native call refused (the audio was passed on unchanged instead). */
    val nativeFailures = AtomicLong()
    /** Times a non-direct input buffer had to be copied before processing (should stay at 0). */
    val scratchCopies = AtomicLong()
    /** Times the native engine could not be configured for a stream (the stream then plays unprocessed). */
    val configureFailures = AtomicLong()

    // Mirrors nativeGetStats(): frames in / bypassed / processed, parameter updates, parameter reads that met a
    // writer, cross-fading blocks, wet mix (per mille), active filters, bytes passed through while unprepared,
    // limiter gain reduction now / held (thousandths of a dB), latency in frames.
    private val stats = AtomicLongArray(STAT_COUNT)

    /** Stores [values] from index [from] up to (not including) [until]; the two chain stages each own a slice. */
    fun storeStats(values: LongArray, from: Int = 0, until: Int = STAT_COUNT) {
        for (i in from until minOf(values.size, until, STAT_COUNT)) stats.set(i, values[i])
        lastStatsAtMs = SystemClock.elapsedRealtime()
    }

    class NativeStats(val v: LongArray) {
        val framesIn get() = v[0]
        val framesBypassed get() = v[1]
        val framesProcessed get() = v[2]
        val paramUpdates get() = v[3]
        val paramContention get() = v[4]
        val fadeBlocks get() = v[5]
        val mixPermille get() = v[6]
        val activeFilters get() = v[7]
        val unpreparedBytes get() = v[8]
        /** Limiter gain reduction right now, in dB (0 = untouched). */
        val limiterReductionDb get() = v[9] / 1000.0
        /** Deepest limiter gain reduction over roughly the last 1-2 s, in dB. */
        val limiterReductionHoldDb get() = v[10] / 1000.0
        /** Audio delay in frames: the limiter's look-ahead while processing, 0 when bypassed. */
        val latencyFrames get() = v[11]
    }

    fun nativeStats(): NativeStats = NativeStats(LongArray(STAT_COUNT) { stats.get(it) })

    fun reset() {
        nativeFailures.set(0); scratchCopies.set(0); configureFailures.set(0)
    }

    const val STAT_COUNT = 12
}
