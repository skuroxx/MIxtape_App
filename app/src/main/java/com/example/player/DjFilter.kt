package com.example.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

enum class DjFilterType { LOW_PASS, HIGH_PASS }

/** One filter setting for one deck. A deck with no spec is passed through untouched. */
data class DjFilterSpec(val type: DjFilterType, val cutoffHz: Float)

/**
 * Pure maths for the DJ-style transition (no Android, unit-testable).
 *
 * The outgoing song runs through a LOW-pass whose cutoff closes (highs fade out, the song gets "muffled"),
 * while the incoming song runs through a HIGH-pass whose cutoff opens (it arrives thin and the bass comes in last).
 * Both sweeps are exponential in frequency because pitch perception is logarithmic: a linear sweep would do
 * nothing audible for most of the transition and then jump.
 */
object DjSweepCurve {
    const val FULLY_OPEN_LOW_PASS_HZ = 20_000f
    const val CLOSED_LOW_PASS_HZ = 240f
    const val CLOSED_HIGH_PASS_HZ = 1_600f
    const val FULLY_OPEN_HIGH_PASS_HZ = 20f

    /** Shape of the sweep: slow start, fast middle, slow end, so there is no audible "step" at either end. */
    private fun ease(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return p * p * (3f - 2f * p)
    }

    private fun expLerp(from: Float, to: Float, t: Float): Float = from * (to / from).pow(t)

    fun outgoingLowPassHz(progress: Float): Float =
        expLerp(FULLY_OPEN_LOW_PASS_HZ, CLOSED_LOW_PASS_HZ, ease(progress))

    fun incomingHighPassHz(progress: Float): Float =
        expLerp(CLOSED_HIGH_PASS_HZ, FULLY_OPEN_HIGH_PASS_HZ, ease(progress))

    /** Filter settings for both decks at [progress] (0 = fade starts, 1 = fade over). */
    fun specs(progress: Float): Pair<DjFilterSpec, DjFilterSpec> =
        DjFilterSpec(DjFilterType.LOW_PASS, outgoingLowPassHz(progress)) to
            DjFilterSpec(DjFilterType.HIGH_PASS, incomingHighPassHz(progress))
}

/**
 * Real-time filter inside ExoPlayer's audio sink: two cascaded biquads (4th order, 24 dB/octave, Butterworth) so the
 * sweep is clearly audible. Coefficients follow the public Audio EQ Cookbook (R. Bristow-Johnson).
 *
 * - [apply] / [bypass] may be called from any thread; the audio thread reads one immutable snapshot per buffer.
 * - While bypassed the buffer is copied through unchanged, so normal playback is bit-exact.
 * - 16-bit and 32-bit float PCM are filtered; any other encoding makes the processor inactive (volume crossfade
 *   still works, only the filter sweep is skipped).
 */
@UnstableApi
class DjFilterAudioProcessor : BaseAudioProcessor() {

    @Volatile private var spec: DjFilterSpec? = null

    private var encoding = C.ENCODING_INVALID
    private var channels = 0
    private var sampleRate = 0

    // [channel][stage] -> z1, z2 (transposed direct form II)
    private var z1 = Array(0) { DoubleArray(STAGES) }
    private var z2 = Array(0) { DoubleArray(STAGES) }
    private val b0 = DoubleArray(STAGES)
    private val b1 = DoubleArray(STAGES)
    private val b2 = DoubleArray(STAGES)
    private val a1 = DoubleArray(STAGES)
    private val a2 = DoubleArray(STAGES)

    private var running = false
    private var appliedType: DjFilterType? = null
    private var appliedHz = -1f

    fun apply(spec: DjFilterSpec?) {
        this.spec = spec?.copy(cutoffHz = spec.cutoffHz.coerceIn(MIN_HZ, MAX_HZ))
    }

    fun bypass() {
        spec = null
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        if (inputAudioFormat.channelCount !in 1..MAX_CHANNELS) return AudioProcessor.AudioFormat.NOT_SET
        encoding = inputAudioFormat.encoding
        channels = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        z1 = Array(channels) { DoubleArray(STAGES) }
        z2 = Array(channels) { DoubleArray(STAGES) }
        running = false
        appliedType = null
        appliedHz = -1f
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val s = spec
        if (s == null || sampleRate <= 0) {
            running = false
            out.put(inputBuffer)
            out.flip()
            return
        }
        if (!running || appliedType != s.type) {
            clearState()
            running = true
        }
        if (appliedType != s.type || appliedHz != s.cutoffHz) {
            computeCoefficients(s)
            appliedType = s.type
            appliedHz = s.cutoffHz
        }

        inputBuffer.order(ByteOrder.nativeOrder())
        out.order(ByteOrder.nativeOrder())
        val frameBytes = channels * if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        while (inputBuffer.remaining() >= frameBytes) {
            for (ch in 0 until channels) {
                if (encoding == C.ENCODING_PCM_FLOAT) {
                    out.putFloat(filter(ch, inputBuffer.float.toDouble()).toFloat())
                } else {
                    val x = inputBuffer.short / 32768.0
                    val y = filter(ch, x).coerceIn(-1.0, 32767.0 / 32768.0)
                    out.putShort((y * 32768.0).roundToInt().coerceIn(-32768, 32767).toShort())
                }
            }
        }
        if (inputBuffer.hasRemaining()) out.put(inputBuffer) // partial frame: pass through, never drop bytes
        out.flip()
    }

    override fun onFlush() {
        clearState()
        running = false
    }

    override fun onReset() {
        spec = null
        clearState()
        running = false
        appliedType = null
        appliedHz = -1f
    }

    private fun clearState() {
        for (ch in z1.indices) {
            z1[ch].fill(0.0)
            z2[ch].fill(0.0)
        }
    }

    private fun filter(ch: Int, input: Double): Double {
        var x = input
        val s1 = z1[ch]
        val s2 = z2[ch]
        for (st in 0 until STAGES) {
            val y = b0[st] * x + s1[st]
            s1[st] = b1[st] * x - a1[st] * y + s2[st]
            s2[st] = b2[st] * x - a2[st] * y
            x = y
        }
        return x
    }

    private fun computeCoefficients(s: DjFilterSpec) {
        val nyquistSafe = (sampleRate * 0.45).toFloat()
        val hz = s.cutoffHz.coerceAtMost(nyquistSafe).toDouble()
        val w0 = 2.0 * PI * hz / sampleRate
        val cosW = cos(w0)
        val sinW = sin(w0)
        for (st in 0 until STAGES) {
            val alpha = sinW / (2.0 * Q[st])
            val a0 = 1.0 + alpha
            val nb0: Double
            val nb1: Double
            val nb2: Double
            if (s.type == DjFilterType.LOW_PASS) {
                nb0 = (1.0 - cosW) / 2.0
                nb1 = 1.0 - cosW
                nb2 = (1.0 - cosW) / 2.0
            } else {
                nb0 = (1.0 + cosW) / 2.0
                nb1 = -(1.0 + cosW)
                nb2 = (1.0 + cosW) / 2.0
            }
            b0[st] = nb0 / a0
            b1[st] = nb1 / a0
            b2[st] = nb2 / a0
            a1[st] = (-2.0 * cosW) / a0
            a2[st] = (1.0 - alpha) / a0
        }
    }

    private companion object {
        const val STAGES = 2
        const val MAX_CHANNELS = 8
        const val MIN_HZ = 20f
        const val MAX_HZ = 20_000f

        /** Q of the two sections of a 4th-order Butterworth filter. */
        val Q = doubleArrayOf(0.5412, 1.3066)
    }
}
