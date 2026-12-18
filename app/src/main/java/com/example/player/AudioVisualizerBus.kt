package com.example.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

internal data class PcmVisualMetrics(
    val overallLevel: Float,
    val bassLevel: Float,
    val midLevel: Float
)

/**
 * Computes smoothed overall RMS, low-frequency bass energy, and mid-frequency activity from
 * mono-summed normalized PCM samples (`-1f..1f`). Pure Kotlin so it is directly unit-testable.
 */
internal fun analyzePcmSamples(samples: FloatArray, sampleCount: Int): PcmVisualMetrics {
    if (sampleCount <= 0) return PcmVisualMetrics(0f, 0f, 0f)
    val n = sampleCount.coerceAtMost(samples.size)
    var sumSq = 0f
    var lp = 0f
    var bassSq = 0f
    var midSq = 0f
    for (i in 0 until n) {
        val x = samples[i]
        sumSq += x * x
        lp += 0.045f * (x - lp)
        val hp = x - lp
        bassSq += lp * lp
        midSq += hp * hp
    }
    val rms = sqrt(sumSq / n).coerceIn(0f, 1f)
    val bass = (sqrt(bassSq / n) * 2.2f).coerceIn(0f, 1f)
    val mid = (sqrt(midSq / n) * 1.8f).coerceIn(0f, 1f)
    return PcmVisualMetrics(
        overallLevel = (rms * 2.0f).coerceIn(0f, 1f),
        bassLevel = bass,
        midLevel = mid
    )
}

/**
 * Bass energy measured on EVERY frame of the buffer using a 1-pole low-pass whose corner
 * is computed from the real sample rate. Pure Kotlin so it is unit-testable off-device.
 */
internal class BassFollower {
    private var lp = 0f
    private var alpha = 0.02f
    private var sumSq = 0f
    private var count = 0

    fun configure(sampleRate: Int, cutoffHz: Float = CUTOFF_HZ) {
        val sr = sampleRate.coerceAtLeast(8_000)
        alpha = (1.0 - exp(-2.0 * PI * cutoffHz / sr)).toFloat()
        lp = 0f
        sumSq = 0f
        count = 0
    }

    fun push(sample: Float) {
        lp += alpha * (sample - lp)
        sumSq += lp * lp
        count++
    }

    /** RMS of the low-passed signal since the last call, scaled to ~0..1; starts a new window. */
    fun levelAndReset(): Float {
        if (count == 0) return 0f
        val rms = sqrt(sumSq / count)
        sumSq = 0f
        count = 0
        return (rms * GAIN).coerceIn(0f, 1f)
    }

    private companion object {
        const val CUTOFF_HZ = 160f
        const val GAIN = 2.6f
    }
}

/**
 * Lock-free audio energy bus fed directly from ExoPlayer's PCM chain ([AudioVisualizerProcessor]).
 * Requires zero `RECORD_AUDIO` runtime permission, performs zero work unless a UI surface is
 * actively attached via [acquire]/[release], and conflates emissions to max 60 Hz.
 */
object AudioVisualizerBus {
    private val consumers = AtomicInteger(0)
    const val BAND_COUNT = 16

    @Volatile var bassLevel: Float = 0f
        private set
    @Volatile var midLevel: Float = 0f
        private set
    @Volatile var overallLevel: Float = 0f
        private set
    val bands: FloatArray = FloatArray(BAND_COUNT)

    internal val isListening: Boolean get() = consumers.get() > 0

    fun acquire() {
        consumers.incrementAndGet()
    }

    fun release() {
        val left = consumers.updateAndGet { cur -> (cur - 1).coerceAtLeast(0) }
        if (left == 0) {
            bassLevel = 0f
            midLevel = 0f
            overallLevel = 0f
            bands.fill(0f)
        }
    }

    internal fun publish(metrics: PcmVisualMetrics, bandSnapshot: FloatArray) {
        publishValues(metrics.overallLevel, metrics.bassLevel, metrics.midLevel, bandSnapshot)
    }

    internal fun publishValues(
        newOverall: Float,
        newBass: Float,
        newMid: Float,
        bandSnapshot: FloatArray
    ) {
        overallLevel = smoothEnvelope(overallLevel, newOverall)
        bassLevel = smoothEnvelope(bassLevel, newBass)
        midLevel = smoothEnvelope(midLevel, newMid)
        for (i in 0 until BAND_COUNT) {
            val target = if (i < bandSnapshot.size) bandSnapshot[i].coerceIn(0f, 1f) else 0f
            bands[i] = smoothEnvelope(bands[i], target)
        }
    }

    private fun smoothEnvelope(prev: Float, target: Float): Float =
        if (target > prev) prev + (target - prev) * 0.45f
        else prev + (target - prev) * 0.14f
}

/**
 * Lossless pass-through [AudioProcessor] that taps PCM magnitudes for visualizers and fluid lyrics
 * backgrounds without modifying a single output sample, with zero heap allocations inside [queueInput]
 * and 60 Hz emission conflation.
 */
@UnstableApi
class AudioVisualizerProcessor : BaseAudioProcessor() {
    private lateinit var sampleScratch: FloatArray
    private lateinit var bandScratch: FloatArray
    private val bassFollower = BassFollower()
    private var lastPublishNanos = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (supported) {
            if (!::sampleScratch.isInitialized) sampleScratch = FloatArray(ANALYSIS_WINDOW)
            if (!::bandScratch.isInitialized) bandScratch = FloatArray(AudioVisualizerBus.BAND_COUNT)
            bassFollower.configure(inputAudioFormat.sampleRate)
            lastPublishNanos = 0L
        }
        return if (supported) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun onFlush() {
        lastPublishNanos = 0L
        if (::sampleScratch.isInitialized) sampleScratch.fill(0f)
        if (::bandScratch.isInitialized) bandScratch.fill(0f)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        if (AudioVisualizerBus.isListening && !SoundEngine.config.value.direct) {
            val nowNanos = System.nanoTime()
            if (lastPublishNanos == 0L || nowNanos - lastPublishNanos >= MIN_EMIT_INTERVAL_NS) {
                lastPublishNanos = nowNanos
                // Read using absolute-index accessors directly on inputBuffer (zero ByteBuffer.duplicate() allocation).
                samplePcmForVisuals(inputBuffer, remaining)
            }
        }

        val out = replaceOutputBuffer(remaining)
        out.put(inputBuffer)
        out.flip()
    }

    private fun samplePcmForVisuals(buf: ByteBuffer, byteCount: Int) {
        if (!::sampleScratch.isInitialized || !::bandScratch.isInitialized) return
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val encoding = inputAudioFormat.encoding
        val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val totalFrames = byteCount / (bytesPerSample * channels)
        if (totalFrames <= 0) return

        val stepFrames = (totalFrames / ANALYSIS_WINDOW).coerceAtLeast(1)
        var collected = 0
        var frameIdx = 0
        val startPos = buf.position()
        val limit = buf.limit()
        while (frameIdx < totalFrames && collected < ANALYSIS_WINDOW) {
            val byteOffset = startPos + frameIdx * channels * bytesPerSample
            if (byteOffset + bytesPerSample > limit) break
            val sample = if (encoding == C.ENCODING_PCM_FLOAT) {
                buf.getFloat(byteOffset).coerceIn(-1f, 1f)
            } else {
                (buf.getShort(byteOffset) / 32768f).coerceIn(-1f, 1f)
            }
            sampleScratch[collected++] = sample
            frameIdx += stepFrames
        }

        if (collected <= 0) return

        // Overall & mid computed inline without allocating PcmVisualMetrics; bass measured at full rate.
        val bass = fullRateBass(buf, startPos, limit, totalFrames, channels, bytesPerSample, encoding)
        var sumSq = 0f
        var lp = 0f
        var midSq = 0f
        for (i in 0 until collected) {
            val x = sampleScratch[i]
            sumSq += x * x
            lp += 0.045f * (x - lp)
            val hp = x - lp
            midSq += hp * hp
        }
        val overallLevel = (sqrt(sumSq / collected) * 2.0f).coerceIn(0f, 1f)
        val midLevel = (sqrt(midSq / collected) * 1.8f).coerceIn(0f, 1f)

        val perBand = (collected / AudioVisualizerBus.BAND_COUNT).coerceAtLeast(1)
        for (b in 0 until AudioVisualizerBus.BAND_COUNT) {
            val start = b * perBand
            if (start >= collected) {
                bandScratch[b] = overallLevel * 0.65f
                continue
            }
            val end = (start + perBand).coerceAtMost(collected)
            var peak = 0f
            var diffSum = 0f
            for (k in start until end) {
                val v = abs(sampleScratch[k])
                if (v > peak) peak = v
                if (k > start) diffSum += abs(sampleScratch[k] - sampleScratch[k - 1])
            }
            val weight = if (b < 4) bass else if (b < 11) overallLevel else midLevel
            val localEnergy = ((peak * 0.65f) + (diffSum / perBand) * 0.45f).coerceIn(0f, 1f)
            bandScratch[b] = (localEnergy * 0.6f + weight * 0.55f).coerceIn(0f, 1f)
        }
        AudioVisualizerBus.publishValues(overallLevel, bass, midLevel, bandScratch)
    }

    private fun fullRateBass(
        buf: ByteBuffer,
        startPos: Int,
        limit: Int,
        totalFrames: Int,
        channels: Int,
        bytesPerSample: Int,
        encoding: Int
    ): Float {
        val frameBytes = channels * bytesPerSample
        for (f in 0 until totalFrames) {
            val at = startPos + f * frameBytes
            if (at + frameBytes > limit) break
            var mono = readSample(buf, at, encoding)
            if (channels > 1) mono = (mono + readSample(buf, at + bytesPerSample, encoding)) * 0.5f
            bassFollower.push(mono)
        }
        return bassFollower.levelAndReset()
    }

    private fun readSample(buf: ByteBuffer, at: Int, encoding: Int): Float =
        if (encoding == C.ENCODING_PCM_FLOAT) buf.getFloat(at).coerceIn(-1f, 1f)
        else buf.getShort(at) / 32768f

    companion object {
        private const val ANALYSIS_WINDOW = 256
        private const val MIN_EMIT_INTERVAL_NS = 16_666_667L // max 60 Hz conflation
    }
}
