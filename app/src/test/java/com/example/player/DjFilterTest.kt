package com.example.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class DjFilterTest {

    private val rate = 44_100

    /* --------------------------------------------------------------------------------- sweep curve */

    @Test
    fun outgoingLowPassClosesMonotonically() {
        var prev = Float.MAX_VALUE
        for (i in 0..20) {
            val hz = DjSweepCurve.outgoingLowPassHz(i / 20f)
            assertTrue("cutoff must never open again ($hz after $prev)", hz <= prev + 0.01f)
            prev = hz
        }
        assertEquals(DjSweepCurve.FULLY_OPEN_LOW_PASS_HZ, DjSweepCurve.outgoingLowPassHz(0f), 1f)
        assertEquals(DjSweepCurve.CLOSED_LOW_PASS_HZ, DjSweepCurve.outgoingLowPassHz(1f), 1f)
    }

    @Test
    fun incomingHighPassOpensMonotonically() {
        var prev = 0f
        for (i in 0..20) {
            val hz = DjSweepCurve.incomingHighPassHz(i / 20f)
            if (i > 0) assertTrue("cutoff must keep falling", hz <= prev + 0.01f || prev == 0f)
            prev = hz
        }
        assertEquals(DjSweepCurve.CLOSED_HIGH_PASS_HZ, DjSweepCurve.incomingHighPassHz(0f), 1f)
        assertEquals(DjSweepCurve.FULLY_OPEN_HIGH_PASS_HZ, DjSweepCurve.incomingHighPassHz(1f), 0.5f)
    }

    @Test
    fun progressOutsideZeroToOneIsClamped() {
        assertEquals(DjSweepCurve.outgoingLowPassHz(0f), DjSweepCurve.outgoingLowPassHz(-3f), 0.01f)
        assertEquals(DjSweepCurve.outgoingLowPassHz(1f), DjSweepCurve.outgoingLowPassHz(7f), 0.01f)
    }

    /* ------------------------------------------------------------------------------------ processor */

    private fun sine16(hz: Double, frames: Int, channels: Int = 2, amp: Double = 0.5): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.nativeOrder())
        for (n in 0 until frames) {
            val v = (amp * sin(2 * PI * hz * n / rate) * 32767).toInt().toShort()
            repeat(channels) { buf.putShort(v) }
        }
        buf.flip()
        return buf
    }

    private fun run(p: DjFilterAudioProcessor, input: ByteBuffer, channels: Int = 2): ByteBuffer {
        p.configure(AudioProcessor.AudioFormat(rate, channels, C.ENCODING_PCM_16BIT))
        p.flush()
        p.queueInput(input)
        val out = p.getOutput()
        return out
    }

    private fun rmsDb(buf: ByteBuffer, skipFrames: Int, channels: Int = 2): Double {
        val b = buf.duplicate().order(ByteOrder.nativeOrder())
        var sum = 0.0
        var n = 0
        var frame = 0
        while (b.remaining() >= channels * 2) {
            val first = b.short / 32768.0
            repeat(channels - 1) { b.short }
            if (frame++ >= skipFrames) { sum += first * first; n++ }
        }
        return 20 * log10(sqrt(sum / n) + 1e-12)
    }

    @Test
    fun bypassedProcessorIsBitExact() {
        val p = DjFilterAudioProcessor()
        val input = sine16(1_000.0, 2_048)
        val expected = ByteArray(input.remaining()).also { input.duplicate().get(it) }
        val out = run(p, input)
        val actual = ByteArray(out.remaining()).also { out.get(it) }
        assertArrayEquals(expected, actual)
    }

    @Test
    fun lowPassRemovesHighFrequencies() {
        val p = DjFilterAudioProcessor()
        p.apply(DjFilterSpec(DjFilterType.LOW_PASS, 500f))
        val loud = rmsDb(sine16(10_000.0, 8_192), 0)
        val out = run(p, sine16(10_000.0, 8_192))
        assertTrue("10 kHz through a 500 Hz low-pass should lose >40 dB", loud - rmsDb(out, 1_000) > 40)
    }

    @Test
    fun lowPassKeepsLowFrequencies() {
        val p = DjFilterAudioProcessor()
        p.apply(DjFilterSpec(DjFilterType.LOW_PASS, 5_000f))
        val ref = rmsDb(sine16(100.0, 16_384), 0)
        val out = run(p, sine16(100.0, 16_384))
        assertEquals(ref, rmsDb(out, 4_000), 1.0)
    }

    @Test
    fun highPassRemovesBass() {
        val p = DjFilterAudioProcessor()
        p.apply(DjFilterSpec(DjFilterType.HIGH_PASS, 1_600f))
        val ref = rmsDb(sine16(60.0, 16_384), 0)
        val out = run(p, sine16(60.0, 16_384))
        assertTrue("60 Hz through a 1.6 kHz high-pass should lose >40 dB", ref - rmsDb(out, 4_000) > 40)
    }

    @Test
    fun highPassKeepsHighFrequencies() {
        val p = DjFilterAudioProcessor()
        p.apply(DjFilterSpec(DjFilterType.HIGH_PASS, 200f))
        val ref = rmsDb(sine16(8_000.0, 16_384), 0)
        val out = run(p, sine16(8_000.0, 16_384))
        assertEquals(ref, rmsDb(out, 4_000), 1.0)
    }

    @Test
    fun outputLengthAlwaysEqualsInputLength() {
        val p = DjFilterAudioProcessor()
        p.apply(DjFilterSpec(DjFilterType.LOW_PASS, 1_000f))
        val input = sine16(440.0, 1_001, channels = 1)
        val inputSize = input.remaining()
        val out = run(p, input, channels = 1)
        assertEquals(inputSize, out.remaining())
    }

    @Test
    fun unsupportedEncodingMakesProcessorInactive() {
        val p = DjFilterAudioProcessor()
        p.configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_24BIT))
        assertTrue(!p.isActive)
    }
}
