package com.example.player

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CrossfadeEngineTest {

    private class FakeCrossfadeDeckHost : CrossfadeDeckHost {
        var currentActiveVolume: Float = 1f
        var currentOutgoingVolume: Float = 0f
        var standbyPreparedId: String? = null
        var standbyReady: Boolean = false
        var shouldFailPrepare: Boolean = false

        var activeSeeks: Int = 0
        var outgoingSeeks: Int = 0
        var commitCount: Int = 0
        var stopOutgoingCount: Int = 0
        var clearStandbyCount: Int = 0
        var pauseBothCount: Int = 0
        var resumeBothCount: Int = 0
        var outgoingCleared: Boolean = true

        override var activeMediaId: String? = "trackA"
        override var activePositionMs: Long = 175_000L
        override var activeDurationMs: Long = 180_000L
        override var activeIsPlaying: Boolean = true
        override var activePlayWhenReady: Boolean = true
        override var activePlaybackState: Int = Player.STATE_READY

        var outgoingMediaId: String? = null
        var outgoingIsPlaying: Boolean = false

        override fun setActiveVolume(volume: Float) {
            currentActiveVolume = volume
        }

        override fun setOutgoingVolume(volume: Float) {
            currentOutgoingVolume = volume
        }

        override fun setPlaybackParameters(params: PlaybackParameters) {}
        override fun setRepeatMode(repeatMode: Int) {}
        override fun playActive() { activeIsPlaying = true; activePlayWhenReady = true }
        override fun pauseActive() { activeIsPlaying = false; activePlayWhenReady = false }
        override fun seekActive(positionMs: Long) { activeSeeks++; activePositionMs = positionMs }
        override fun loadAndPlayOnActive(item: MediaItem, startPositionMs: Long) {
            activeMediaId = item.mediaId
            activePositionMs = startPositionMs
            activeIsPlaying = true
        }
        override fun stopAndClearActive() { activeMediaId = null; activeIsPlaying = false }
        override fun addGaplessNextItem(item: MediaItem) {}
        override fun clearGaplessNextItems() {}

        override suspend fun prepareStandby(
            item: MediaItem,
            playbackParameters: PlaybackParameters,
            timeoutMs: Long
        ): Boolean {
            if (shouldFailPrepare) {
                standbyPreparedId = null
                standbyReady = false
                return false
            }
            standbyPreparedId = item.mediaId
            standbyReady = true
            return true
        }

        override fun isStandbyReady(mediaId: String): Boolean =
            standbyReady && standbyPreparedId == mediaId && outgoingCleared

        override fun commitStandbyToActive(expectedMediaId: String): CrossfadeCommitResult? {
            if (!isStandbyReady(expectedMediaId)) return null
            commitCount++
            // Outgoing track stays untouched (never seeked or restarted).
            outgoingMediaId = activeMediaId
            outgoingIsPlaying = activeIsPlaying
            outgoingCleared = false

            activeMediaId = expectedMediaId
            activePositionMs = 0L
            activeDurationMs = 200_000L
            activeIsPlaying = true
            activePlayWhenReady = true
            activePlaybackState = Player.STATE_READY

            standbyPreparedId = null
            standbyReady = false
            return CrossfadeCommitResult(
                durationMs = 200_000L,
                bitrateKbps = 158,
                sampleRateHz = 48_000,
                formatDescription = "OPUS \u2022 158 kbps \u2022 48 kHz"
            )
        }

        override fun pauseBothDecks() {
            pauseBothCount++
            activeIsPlaying = false
            outgoingIsPlaying = false
        }

        override fun resumeBothDecks() {
            resumeBothCount++
            activeIsPlaying = true
            if (!outgoingCleared) outgoingIsPlaying = true
        }

        override fun stopAndClearOutgoing() {
            stopOutgoingCount++
            outgoingCleared = true
            outgoingIsPlaying = false
            outgoingMediaId = null
            currentOutgoingVolume = 0f
        }

        override fun clearStandby() {
            clearStandbyCount++
            standbyPreparedId = null
            standbyReady = false
        }

        override fun setEventListener(listener: CrossfadeDeckHost.Listener?) {}
    }

    private fun mediaItem(id: String): MediaItem =
        MediaItem.Builder().setMediaId(id).setUri("https://example.com/$id").build()

    @Test
    fun volumeCurve_isMonotonicEqualPowerWithoutClippingOrSuddenJumps() {
        val start = CrossfadeVolumeCurve.computeGains(0f)
        assertEquals(1f, start.outgoing, 0.0001f)
        assertEquals(0f, start.incoming, 0.0001f)

        val end = CrossfadeVolumeCurve.computeGains(1f)
        assertEquals(0f, end.outgoing, 0.0001f)
        assertEquals(1f, end.incoming, 0.0001f)

        var prevOut = start.outgoing
        var prevIn = start.incoming
        for (i in 1..100) {
            val g = CrossfadeVolumeCurve.computeGains(i / 100f)
            assertTrue("Outgoing must decrease monotonically at step $i", g.outgoing <= prevOut + 1e-5f)
            assertTrue("Incoming must increase monotonically at step $i", g.incoming >= prevIn - 1e-5f)
            assertTrue("Combined peak must stay bounded below clipping ceiling", g.outgoing + g.incoming <= 1.25f)
            val power = g.outgoing * g.outgoing + g.incoming * g.incoming
            assertTrue("Combined power must stay smooth (no silence dip)", power >= 0.68f)
            prevOut = g.outgoing
            prevIn = g.incoming
        }
    }

    @Test
    fun effectiveDuration_skipsVeryShortTracksAndClampsLongConfiguredFades() {
        assertEquals(0L, CrossfadeVolumeCurve.computeEffectiveFadeDurationMs(5_000L, 4_500L, 2_000L))
        assertEquals(0L, CrossfadeVolumeCurve.computeEffectiveFadeDurationMs(0L, 180_000L, 5_000L))
        // 18s track -> capped at 18s/3 = 6s
        assertEquals(6_000L, CrossfadeVolumeCurve.computeEffectiveFadeDurationMs(12_000L, 18_000L, 8_000L))
        // Remaining time 2.5s -> clamped to 2.5s
        assertEquals(2_500L, CrossfadeVolumeCurve.computeEffectiveFadeDurationMs(8_000L, 180_000L, 2_500L))
    }

    @Test
    fun normalCrossfade_neverSeeksOutgoingAndCompletesCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engineScope = TestScope(dispatcher)
        var nowMs = 1_000L
        val host = FakeCrossfadeDeckHost()
        val engine = CrossfadeEngine(engineScope) { nowMs }

        engine.prepareIncoming(host, "trackA", mediaItem("trackB"), PlaybackParameters.DEFAULT)
        engineScope.runCurrent()
        assertEquals("trackB", engine.preparedTrackId)
        assertTrue(host.isStandbyReady("trackB"))

        var committedResult: CrossfadeCommitResult? = null
        var finished = false
        val started = engine.beginCrossfade(
            host = host,
            outgoingTrackId = "trackA",
            incomingTrackId = "trackB",
            outgoingBase = 0.9f,
            incomingBase = 0.8f,
            configuredFadeMs = 1_000L,
            outgoingDurationMs = 180_000L,
            remainingMs = 1_000L,
            masterProvider = { 1f },
            onCommitted = { committedResult = it },
            onFinished = { finished = true }
        )

        assertTrue(started)
        assertEquals(1, host.commitCount)
        assertEquals(0, host.outgoingSeeks) // outgoing track was NEVER re-seeked or restarted
        assertEquals("trackB", host.activeMediaId)
        assertEquals("trackA", host.outgoingMediaId)
        assertEquals(0.9f, host.currentOutgoingVolume, 0.01f)
        assertEquals(0f, host.currentActiveVolume, 0.01f)
        assertEquals(158, committedResult?.bitrateKbps)

        // Duplicate trigger while fading must be rejected
        assertFalse(
            engine.beginCrossfade(
                host, "trackA", "trackB", 0.9f, 0.8f, 1_000L, 180_000L, 900L,
                masterProvider = { 1f }, onCommitted = {}
            )
        )

        // Advance virtual time + test scheduler through the 1000 ms fade
        repeat(70) {
            nowMs += 16L
            engineScope.advanceTimeBy(16L)
            engineScope.runCurrent()
        }

        assertTrue(finished)
        assertFalse(engine.isFading)
        assertTrue(host.outgoingCleared)
        assertEquals(0f, host.currentOutgoingVolume, 0.001f)
        assertEquals(0.8f, host.currentActiveVolume, 0.001f)
    }

    @Test
    fun consecutiveCrossfades_swapDecksWithoutCorruption() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engineScope = TestScope(dispatcher)
        var nowMs = 10_000L
        val host = FakeCrossfadeDeckHost()
        val engine = CrossfadeEngine(engineScope) { nowMs }

        // A -> B
        engine.prepareIncoming(host, "trackA", mediaItem("trackB"), PlaybackParameters.DEFAULT)
        engineScope.runCurrent()
        assertTrue(
            engine.beginCrossfade(
                host, "trackA", "trackB", 1f, 1f, 500L, 180_000L, 500L, { 1f }, {}
            )
        )
        repeat(40) { nowMs += 16L; engineScope.advanceTimeBy(16L); engineScope.runCurrent() }
        assertEquals("trackB", host.activeMediaId)
        assertTrue(host.outgoingCleared)

        // B -> C
        engine.prepareIncoming(host, "trackB", mediaItem("trackC"), PlaybackParameters.DEFAULT)
        engineScope.runCurrent()
        assertTrue(
            engine.beginCrossfade(
                host, "trackB", "trackC", 1f, 0.75f, 500L, 200_000L, 500L, { 1f }, {}
            )
        )
        repeat(40) { nowMs += 16L; engineScope.advanceTimeBy(16L); engineScope.runCurrent() }
        assertEquals("trackC", host.activeMediaId)
        assertEquals(2, host.commitCount)
        assertEquals(0.75f, host.currentActiveVolume, 0.001f)
        assertTrue(host.outgoingCleared)
    }

    @Test
    fun outgoingFactorFollowsAMidFadeChangeAndStaysWithinBounds() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engineScope = TestScope(dispatcher)
        var nowMs = 0L
        val host = FakeCrossfadeDeckHost()
        val engine = CrossfadeEngine(engineScope) { nowMs }

        engine.prepareIncoming(host, "trackA", mediaItem("trackB"), PlaybackParameters.DEFAULT)
        engineScope.runCurrent()
        // outgoing starts at unity, incoming at 0.5 (its own track's gain)
        engine.beginCrossfade(host, "trackA", "trackB", 1f, 0.5f, 4_000L, 180_000L, 4_000L, { 1f }, {})
        repeat(30) { nowMs += 16L; engineScope.advanceTimeBy(16L); engineScope.runCurrent() }
        assertTrue(engine.isFading)
        val before = host.currentOutgoingVolume
        assertTrue(before > 0f)

        // a route / preamp change halves the outgoing deck's factor: the very next mix must reflect it, with no jump elsewhere
        val inBefore = host.currentActiveVolume
        engine.updateOutgoingFactor(0.5f)
        assertEquals(before * 0.5f, host.currentOutgoingVolume, 0.01f)
        assertEquals(inBefore, host.currentActiveVolume, 0.001f)

        // an out-of-range factor is clamped, never a boost
        engine.updateOutgoingFactor(7f)
        assertTrue(host.currentOutgoingVolume <= 1f)
        engine.updateOutgoingFactor(-3f)
        assertEquals(0f, host.currentOutgoingVolume, 0f)

        // outside a fade it does not touch the (idle) outgoing deck's volume path
        repeat(400) { nowMs += 16L; engineScope.advanceTimeBy(16L); engineScope.runCurrent() }
        assertFalse(engine.isFading)
        engine.updateOutgoingFactor(0.9f)
        assertEquals(0f, host.currentOutgoingVolume, 0f)
    }

    @Test
    fun pauseAndResume_preservesFadeProgressWithoutWallClockJump() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engineScope = TestScope(dispatcher)
        var nowMs = 0L
        val host = FakeCrossfadeDeckHost()
        val engine = CrossfadeEngine(engineScope) { nowMs }

        engine.prepareIncoming(host, "trackA", mediaItem("trackB"), PlaybackParameters.DEFAULT)
        engineScope.runCurrent()
        engine.beginCrossfade(host, "trackA", "trackB", 1f, 1f, 1_000L, 180_000L, 1_000L, { 1f }, {})

        // Fade 400 ms
        repeat(25) { nowMs += 16L; engineScope.advanceTimeBy(16L); engineScope.runCurrent() }
        assertTrue(engine.isFading)
        val midOutVol = host.currentOutgoingVolume
        val midInVol = host.currentActiveVolume

        // Pause for 5 seconds of wall-clock time
        engine.pauseFade()
        assertEquals(1, host.pauseBothCount)
        repeat(50) { nowMs += 100L; engineScope.advanceTimeBy(100L); engineScope.runCurrent() }

        // Still mid-fade and volumes did not jump!
        assertTrue(engine.isFading)
        assertFalse(host.outgoingCleared)
        assertEquals(midOutVol, host.currentOutgoingVolume, 0.01f)
        assertEquals(midInVol, host.currentActiveVolume, 0.01f)

        // Resume and complete remaining ~600 ms
        engine.resumeFade()
        assertEquals(1, host.resumeBothCount)
        repeat(45) { nowMs += 16L; engineScope.advanceTimeBy(16L); engineScope.runCurrent() }
        assertFalse(engine.isFading)
        assertTrue(host.outgoingCleared)
    }

    @Test
    fun masterVolumeAndDucking_areRespectedDuringCrossfade() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engineScope = TestScope(dispatcher)
        var nowMs = 0L
        var master = 0.5f
        val host = FakeCrossfadeDeckHost()
        val engine = CrossfadeEngine(engineScope) { nowMs }

        engine.prepareIncoming(host, "trackA", mediaItem("trackB"), PlaybackParameters.DEFAULT)
        engineScope.runCurrent()
        engine.beginCrossfade(host, "trackA", "trackB", 1f, 1f, 1_000L, 180_000L, 1_000L, { master }, {})

        repeat(30) { nowMs += 16L; engineScope.advanceTimeBy(16L); engineScope.runCurrent() }
        assertTrue(host.currentOutgoingVolume <= 0.5f)
        assertTrue(host.currentActiveVolume <= 0.5f)

        // Ducking for navigation/notification prompt scales both decks down cleanly
        engine.onDuckChanged(0.25f)
        assertTrue(host.currentOutgoingVolume <= 0.15f)
        assertTrue(host.currentActiveVolume <= 0.15f)

        engine.onDuckChanged(1f)
        master = 0.8f
        repeat(45) { nowMs += 16L; engineScope.advanceTimeBy(16L); engineScope.runCurrent() }
        assertFalse(engine.isFading)
        assertEquals(0.8f, host.currentActiveVolume, 0.001f)
    }

    @Test
    fun cancelDuringCrossfade_cleansOutgoingAndRestoresIncomingGain() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engineScope = TestScope(dispatcher)
        var nowMs = 0L
        val host = FakeCrossfadeDeckHost()
        val engine = CrossfadeEngine(engineScope) { nowMs }

        engine.prepareIncoming(host, "trackA", mediaItem("trackB"), PlaybackParameters.DEFAULT)
        engineScope.runCurrent()
        engine.beginCrossfade(host, "trackA", "trackB", 1f, 0.9f, 1_000L, 180_000L, 1_000L, { 1f }, {})

        repeat(10) { nowMs += 16L; engineScope.advanceTimeBy(16L); engineScope.runCurrent() }
        engine.cancel(clearStandby = true, resetIncomingGain = true)

        assertFalse(engine.isActive)
        assertTrue(host.outgoingCleared)
        assertEquals(1, host.stopOutgoingCount)
        assertEquals(0.9f, host.currentActiveVolume, 0.001f)
    }

    @Test
    fun incomingPreparationFailure_leavesActiveTrackPlayingUntouched() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engineScope = TestScope(dispatcher)
        val host = FakeCrossfadeDeckHost().apply { shouldFailPrepare = true }
        val engine = CrossfadeEngine(engineScope) { 0L }

        var prepCallbackResult: Boolean? = null
        engine.prepareIncoming(host, "trackA", mediaItem("trackB"), PlaybackParameters.DEFAULT) {
            prepCallbackResult = it
        }
        engineScope.runCurrent()

        assertEquals(false, prepCallbackResult)
        assertNull(engine.preparedTrackId)
        assertFalse(engine.beginCrossfade(host, "trackA", "trackB", 1f, 1f, 5_000L, 180_000L, 4_000L, { 1f }, {}))
        assertEquals("trackA", host.activeMediaId)
        assertEquals(0, host.commitCount)
    }

    @Test
    fun outgoingEndsEarlyDuringCrossfade_smoothlyFinishesIncomingRamp() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engineScope = TestScope(dispatcher)
        var nowMs = 0L
        val host = FakeCrossfadeDeckHost()
        val engine = CrossfadeEngine(engineScope) { nowMs }

        engine.prepareIncoming(host, "trackA", mediaItem("trackB"), PlaybackParameters.DEFAULT)
        engineScope.runCurrent()
        engine.beginCrossfade(host, "trackA", "trackB", 1f, 1f, 4_000L, 180_000L, 4_000L, { 1f }, {})

        repeat(20) { nowMs += 16L; engineScope.advanceTimeBy(16L); engineScope.runCurrent() }
        val inVolBeforeEnd = host.currentActiveVolume
        assertTrue(inVolBeforeEnd < 0.5f)

        // Outgoing tail ends early: outgoing deck is stopped, incoming finishes smooth ramp without abrupt jump
        engine.onOutgoingEndedOrError()
        assertTrue(host.outgoingCleared)
        assertTrue(engine.isFading)

        repeat(15) { nowMs += 16L; engineScope.advanceTimeBy(16L); engineScope.runCurrent() }
        assertFalse(engine.isFading)
        assertEquals(1f, host.currentActiveVolume, 0.001f)
    }

    @Test
    fun rapidRepeatedPrepare_cancelsOldPrepAndKeepsLatestTrackOnly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engineScope = TestScope(dispatcher)
        val host = FakeCrossfadeDeckHost()
        val engine = CrossfadeEngine(engineScope) { 0L }

        engine.prepareIncoming(host, "trackA", mediaItem("trackB"), PlaybackParameters.DEFAULT)
        engine.prepareIncoming(host, "trackA", mediaItem("trackC"), PlaybackParameters.DEFAULT)
        engineScope.runCurrent()

        assertEquals("trackC", engine.preparedTrackId)
        assertFalse(host.isStandbyReady("trackB"))
        assertTrue(host.isStandbyReady("trackC"))
    }

    @Test
    fun outgoingEndsEarly_incomingGainRampsWithoutJumping() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engineScope = TestScope(dispatcher)
        var nowMs = 0L
        val host = FakeCrossfadeDeckHost()
        val engine = CrossfadeEngine(engineScope) { nowMs }

        engine.prepareIncoming(host, "trackA", mediaItem("trackB"), PlaybackParameters.DEFAULT)
        engineScope.runCurrent()
        engine.beginCrossfade(host, "trackA", "trackB", 1f, 1f, 4_000L, 180_000L, 4_000L, { 1f }, {})
        repeat(20) { nowMs += 16L; engineScope.advanceTimeBy(16L); engineScope.runCurrent() }

        var prev = host.currentActiveVolume
        var maxStep = 0f
        engine.onOutgoingEndedOrError()
        repeat(15) {
            nowMs += 16L; engineScope.advanceTimeBy(16L); engineScope.runCurrent()
            maxStep = maxOf(maxStep, host.currentActiveVolume - prev)
            prev = host.currentActiveVolume
        }
        assertTrue("incoming gain jumped by $maxStep in one tick", maxStep < 0.25f)
        assertEquals(1f, host.currentActiveVolume, 0.001f)
    }
}
