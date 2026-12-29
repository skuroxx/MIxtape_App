package com.example.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Crossfeed, mono and balance for stereo PCM. Passes the bytes through untouched when all three are off, or when a
 * bypass mode (bit-perfect, pure direct, original quality) is on. None of the three can raise the peak level.
 */
@UnstableApi
class StereoToolsAudioProcessor : BaseAudioProcessor() {
    private var encoding = C.ENCODING_INVALID
    private var smoothing = 0.0
    private var lowLeft = 0.0
    private var lowRight = 0.0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val pcm = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT || inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!pcm || inputAudioFormat.channelCount != 2) return AudioProcessor.AudioFormat.NOT_SET
        encoding = inputAudioFormat.encoding
        // one-pole low-pass at 700 Hz: a head shades the far ear from the high frequencies
        smoothing = 1.0 - exp(-2.0 * PI * 700.0 / inputAudioFormat.sampleRate)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val v = PlaybackExtras.current
        val off = !v.crossfeed && !v.mono && v.balance == 0f
        if (off || SoundEngine.config.value.direct) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        inputBuffer.order(ByteOrder.nativeOrder())
        out.order(ByteOrder.nativeOrder())
        val float = encoding == C.ENCODING_PCM_FLOAT
        val leftGain = (1f - v.balance).coerceIn(0f, 1f).toDouble()
        val rightGain = (1f + v.balance).coerceIn(0f, 1f).toDouble()
        val frameBytes = if (float) 8 else 4
        while (inputBuffer.remaining() >= frameBytes) {
            var l = if (float) inputBuffer.float.toDouble() else inputBuffer.short / 32768.0
            var r = if (float) inputBuffer.float.toDouble() else inputBuffer.short / 32768.0
            if (v.mono) {
                l = (l + r) / 2.0
                r = l
            } else if (v.crossfeed) {
                lowLeft += smoothing * (l - lowLeft)
                lowRight += smoothing * (r - lowRight)
                val mixedLeft = (l + FEED * lowRight) / (1.0 + FEED)
                r = (r + FEED * lowLeft) / (1.0 + FEED)
                l = mixedLeft
            }
            l *= leftGain
            r *= rightGain
            if (float) {
                out.putFloat(l.toFloat())
                out.putFloat(r.toFloat())
            } else {
                out.putShort((l * 32768.0).roundToInt().coerceIn(-32768, 32767).toShort())
                out.putShort((r * 32768.0).roundToInt().coerceIn(-32768, 32767).toShort())
            }
        }
        if (inputBuffer.hasRemaining()) out.put(inputBuffer)
        out.flip()
    }

    override fun onFlush() {
        lowLeft = 0.0
        lowRight = 0.0
    }

    private companion object {
        const val FEED = 0.35
    }
}
