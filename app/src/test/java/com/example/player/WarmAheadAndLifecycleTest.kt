package com.example.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WarmAheadAndLifecycleTest {

    @Test
    fun warmAheadTracker_clearsMarkerOnCancellationFailureAndReset() {
        val tracker = WarmAheadTracker()
        assertTrue(tracker.tryBegin("song_b"))
        assertEquals("song_b", tracker.lastWarmAheadId)
        assertFalse(tracker.tryBegin("song_b"))

        // Cancelling or failing must clear the marker so song_b can be warmed again later
        tracker.clearIfMatches("song_other") // must not clear unrelated track
        assertEquals("song_b", tracker.lastWarmAheadId)

        tracker.clearIfMatches("song_b")
        assertNull(tracker.lastWarmAheadId)
        assertTrue(tracker.tryBegin("song_b"))

        tracker.reset()
        assertNull(tracker.lastWarmAheadId)
    }

    @Test
    fun runCatchingCancellable_rethrowsCancellationButCapturesRuntimeFailures() {
        var threwCancellation = false
        try {
            runCatchingCancellable {
                throw CancellationException("aborted")
            }
        } catch (_: CancellationException) {
            threwCancellation = true
        }
        assertTrue(threwCancellation)

        val err = runCatchingCancellable<String> { error("boom") }
        assertTrue(err.isFailure)
        assertEquals("boom", err.exceptionOrNull()?.message)
    }

    @Test
    fun audioVisualizerBus_and_playbackTuning_lifecycleRoundtrip() {
        AudioVisualizerBus.publish(
            metrics = PcmVisualMetrics(overallLevel = 0.8f, bassLevel = 0.7f, midLevel = 0.5f),
            bandSnapshot = FloatArray(AudioVisualizerBus.BAND_COUNT) { 0.6f }
        )
        assertTrue(AudioVisualizerBus.overallLevel > 0f)

        AudioVisualizerBus.acquire()
        AudioVisualizerBus.acquire()
        assertTrue(AudioVisualizerBus.isListening)
        AudioVisualizerBus.release()
        assertTrue(AudioVisualizerBus.isListening)
        AudioVisualizerBus.release()
        assertFalse(AudioVisualizerBus.isListening)
        assertEquals(0f, AudioVisualizerBus.overallLevel, 1e-6f)

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        PlaybackTuning.persist(ctx, cacheGb = 2.0f, backgroundPlayback = false, floatOutput = true)
        PlaybackTuning.cacheLimitBytes = 0L
        PlaybackTuning.backgroundPlayback = true
        PlaybackTuning.floatOutput = false

        PlaybackTuning.restore(ctx)
        assertEquals(2L * 1024 * 1024 * 1024, PlaybackTuning.cacheLimitBytes)
        assertFalse(PlaybackTuning.backgroundPlayback)
        assertTrue(PlaybackTuning.floatOutput)
    }
}
