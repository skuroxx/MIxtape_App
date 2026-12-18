package com.example.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class AudioVisualizerBusTest {

    @Test
    fun analyzePcmSamples_returnsZeroForSilenceAndPositiveEnergyForSignal() {
        val silence = FloatArray(256)
        val quiet = analyzePcmSamples(silence, silence.size)
        assertEquals(0f, quiet.overallLevel, 0.0001f)
        assertEquals(0f, quiet.bassLevel, 0.0001f)

        val tone = FloatArray(256) { i -> 0.6f * sin(i * 0.08f) }
        val loud = analyzePcmSamples(tone, tone.size)
        assertTrue("Expected positive overall energy (${loud.overallLevel})", loud.overallLevel > 0.2f)
        assertTrue("Expected positive bass energy (${loud.bassLevel})", loud.bassLevel > 0.1f)
        assertTrue(loud.overallLevel <= 1f && loud.bassLevel <= 1f && loud.midLevel <= 1f)
    }

    @Test
    fun busAcquireAndRelease_resetsWhenLastConsumerDetaches() {
        while (AudioVisualizerBus.isListening) AudioVisualizerBus.release()
        AudioVisualizerBus.acquire()
        assertTrue(AudioVisualizerBus.isListening)
        AudioVisualizerBus.publish(
            PcmVisualMetrics(0.8f, 0.9f, 0.7f),
            FloatArray(AudioVisualizerBus.BAND_COUNT) { 0.8f }
        )
        assertTrue(AudioVisualizerBus.overallLevel > 0.1f)

        AudioVisualizerBus.release()
        assertFalse(AudioVisualizerBus.isListening)
        assertEquals(0f, AudioVisualizerBus.overallLevel, 0.0001f)
        assertEquals(0f, AudioVisualizerBus.bassLevel, 0.0001f)
    }
}
