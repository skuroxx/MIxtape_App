package com.example.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.example.data.model.ExperimentalSettings
import com.example.player.dsp.DspChainLink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The effects stage must (1) not clip when the final limiter is absent, (2) leave the limiter alone when it is
 * present, and (3) do nothing at all in Pure Direct / Bit-perfect / Original quality.
 * Note: written against the same APIs as DjFilterTest; not executed in the environment that produced it.
 */
class ExperimentalAudioProcessorSafetyTest {

    private val rate = 48_000
    private val frames = 4800

    @Before fun enableSpatialAtMaxWidth() {
        SoundEngine.update(SoundEngine.Config())
        ExperimentalAudioEngine.update(ExperimentalSettings(masterEnabled = true, spatialAudioEnabled = true, spatialWidth = 1f))
    }

    @After fun reset() {
        SoundEngine.update(SoundEngine.Config())
        ExperimentalAudioEngine.update(ExperimentalSettings())
    }

    /** Full-scale, fully out-of-phase noise-free square: all side content, which spatial widening boosts the most. */
    private fun wideSquare(): ByteBuffer {
        val b = ByteBuffer.allocate(frames * 2 * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (n in 0 until frames) {
            val v = if ((n / 48) % 2 == 0) 32767 else -32768
            b.putShort(v.toShort())
            b.putShort((if (v > 0) -32768 else 32767).toShort()) // the opposite full-scale value: pure side content
        }
        b.flip()
        return b
    }

    private fun run(link: DspChainLink?): ShortArray {
        val p = ExperimentalAudioProcessor(link)
        p.configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_16BIT))
        p.flush()
        p.queueInput(wideSquare())
        val out = p.getOutput().order(ByteOrder.LITTLE_ENDIAN)
        return ShortArray(out.remaining() / 2) { out.short }
    }

    @Test fun withoutALimiterNothingExceedsTheCeiling() {
        val peak = run(link = null).maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("peak $peak", peak <= (32768 * 0.98).toInt() + 1)
    }

    @Test fun withTheFinalLimiterRunningTheSafetyStageStaysOut() {
        val link = DspChainLink().also { it.finalActive = true }
        val peak = run(link).maxOf { kotlin.math.abs(it.toInt()) }
        // the native limiter handles overs later, so this stage is allowed to hit full scale
        assertTrue("peak $peak", peak > (32768 * 0.98).toInt())
    }

    @Test fun directModesLeaveTheSignalUntouched() {
        for (config in listOf(
            SoundEngine.Config(pureDirect = true),
            SoundEngine.Config(bitPerfect = true),
            SoundEngine.Config(originalQuality = true)
        )) {
            SoundEngine.update(config)
            val input = wideSquare()
            val expected = ShortArray(input.remaining() / 2) { input.duplicate().order(ByteOrder.LITTLE_ENDIAN).getShort(it * 2) }
            val got = run(link = null)
            assertEquals(expected.size, got.size)
            for (i in expected.indices) assertEquals("sample $i with $config", expected[i], got[i])
        }
    }
}
