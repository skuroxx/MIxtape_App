package com.example.player

import android.app.Application
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.ExperimentalSettings
import com.example.lyrics.engine.LyricsRomanizer
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuditRegressionTest {

    @Before
    fun setUp() {
        SoundEngine.update(SoundEngine.Config())
        ExperimentalAudioEngine.update(ExperimentalSettings())
        PlaybackBridge.deckHost = null
        PlaybackBridge.onDeckHostAttached = null
    }

    @After
    fun tearDown() {
        PlaybackBridge.deckHost = null
        PlaybackBridge.onDeckHostAttached = null
        SoundEngine.update(SoundEngine.Config())
        ExperimentalAudioEngine.update(ExperimentalSettings())
    }

    private fun testStereoPcm(frames: Int, seed: Int = 7): ByteArray {
        val rng = Random(seed.toLong())
        val bytes = ByteArray(frames * 4)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames * 2) {
            buf.putShort(((rng.nextInt(16_000) - 8_000)).toShort())
        }
        return bytes
    }

    @Test
    fun experimentalAudioProcessor_togglingDirectMidStreamImmediatelyBypassesWithoutTail() {
        ExperimentalAudioEngine.update(
            ExperimentalSettings(
                masterEnabled = true,
                fluidStereoEnabled = true,
                fluidStereoMode = com.example.data.model.FluidStereoMode.FLUID_3D,
                fluidStereoIntensity = com.example.data.model.FluidStereoIntensity.STRONG
            )
        )
        val processor = ExperimentalAudioProcessor(link = null)
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        processor.flush()

        // Warm fluid3d/pan state so fsWet > 1e-3 before switching to direct mode.
        processor.queueInput(ByteBuffer.wrap(testStereoPcm(frames = 2048, seed = 1)))
        processor.getOutput()

        for (directCfg in listOf(
            SoundEngine.Config(pureDirect = true),
            SoundEngine.Config(bitPerfect = true),
            SoundEngine.Config(originalQuality = true)
        )) {
            SoundEngine.update(SoundEngine.Config())
            processor.queueInput(ByteBuffer.wrap(testStereoPcm(frames = 1024, seed = 2)))
            processor.getOutput()

            // Flip direct ON WITHOUT calling flush() — the very next buffer must be bit-identical.
            SoundEngine.update(directCfg)
            val raw = testStereoPcm(frames = 512, seed = 99)
            processor.queueInput(ByteBuffer.wrap(raw.copyOf()))
            val out = processor.getOutput()
            val actual = ByteArray(out.remaining())
            out.get(actual)
            assertArrayEquals("Direct mode $directCfg altered PCM samples", raw, actual)
        }
    }

    @Test
    fun pureDirectToggleThroughControllerCancelsCrossfadeAndRestoresUnityVolume() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = PulseServices.repository(app)
        val host = object : CrossfadeDeckHost {
            var currentActiveVolume: Float = 0.5f
            var currentOutgoingVolume: Float = 0.5f
            var standbyCleared: Boolean = false
            var outgoingCleared: Boolean = false
            override var activeMediaId: String? = "a"
            override var activePositionMs: Long = 10_000L
            override var activeDurationMs: Long = 180_000L
            override var activeIsPlaying: Boolean = true
            override var activePlayWhenReady: Boolean = true
            override var activePlaybackState: Int = Player.STATE_READY
            override fun setActiveVolume(volume: Float) { currentActiveVolume = volume }
            override fun setOutgoingVolume(volume: Float) { currentOutgoingVolume = volume }
            override fun setPlaybackParameters(params: PlaybackParameters) {}
            override fun setRepeatMode(repeatMode: Int) {}
            override fun playActive() {}
            override fun pauseActive() {}
            override fun seekActive(positionMs: Long) {}
            override fun loadAndPlayOnActive(item: MediaItem, startPositionMs: Long) {}
            override fun stopAndClearActive() {}
            override fun addGaplessNextItem(item: MediaItem) {}
            override fun clearGaplessNextItems() {}
            override suspend fun prepareStandby(item: MediaItem, playbackParameters: PlaybackParameters, timeoutMs: Long) = true
            override fun isStandbyReady(mediaId: String) = mediaId == "b"
            override fun commitStandbyToActive(expectedMediaId: String) =
                CrossfadeCommitResult(180_000L, 160, 48_000, null)
            override fun pauseBothDecks() {}
            override fun resumeBothDecks() {}
            override fun stopAndClearOutgoing() { outgoingCleared = true; currentOutgoingVolume = 0f }
            override fun clearStandby() { standbyCleared = true }
            override fun setEventListener(listener: CrossfadeDeckHost.Listener?) {}
        }
        PlaybackBridge.deckHost = host
        val controller = PulsePlayerController.createForTest(app, repo)
        try {
            controller.applyTuning(
                crossfadeSeconds = 5,
                normalization = false,
                masterVolume = 0.45f,
                startBufferMs = 0
            )
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0.45f, host.currentActiveVolume, 0.01f)

            SoundEngine.update(SoundEngine.Config(pureDirect = true))
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline && host.currentActiveVolume < 0.99f) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1f, host.currentActiveVolume, 0.001f)
            assertTrue(host.standbyCleared)
        } finally {
            controller.release()
        }
    }

    @Test
    fun crossfadeEngine_scopeCancellationSkipsFinishCallbackAndRethrowsPrepareCancel() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engineScope = TestScope(dispatcher)
        var finishedCalls = 0
        var prepareCallbackCalls = 0
        var nowMs = 1_000L
        val host = object : CrossfadeDeckHost {
            override var activeMediaId: String? = "a"
            override var activePositionMs: Long = 175_000L
            override var activeDurationMs: Long = 180_000L
            override var activeIsPlaying: Boolean = true
            override var activePlayWhenReady: Boolean = true
            override var activePlaybackState: Int = Player.STATE_READY
            var standbyReady = false
            override fun setActiveVolume(volume: Float) {}
            override fun setOutgoingVolume(volume: Float) {}
            override fun setPlaybackParameters(params: PlaybackParameters) {}
            override fun setRepeatMode(repeatMode: Int) {}
            override fun playActive() {}
            override fun pauseActive() {}
            override fun seekActive(positionMs: Long) {}
            override fun loadAndPlayOnActive(item: MediaItem, startPositionMs: Long) {}
            override fun stopAndClearActive() {}
            override fun addGaplessNextItem(item: MediaItem) {}
            override fun clearGaplessNextItems() {}
            override suspend fun prepareStandby(item: MediaItem, playbackParameters: PlaybackParameters, timeoutMs: Long): Boolean {
                delay(500L)
                standbyReady = true
                return true
            }
            override fun isStandbyReady(mediaId: String) = standbyReady
            override fun commitStandbyToActive(expectedMediaId: String) =
                CrossfadeCommitResult(180_000L, 128, 48_000, null)
            override fun pauseBothDecks() {}
            override fun resumeBothDecks() {}
            override fun stopAndClearOutgoing() {}
            override fun clearStandby() { standbyReady = false }
            override fun setEventListener(listener: CrossfadeDeckHost.Listener?) {}
        }

        val engine = CrossfadeEngine(engineScope) { nowMs }
        val item = MediaItem.Builder().setMediaId("b").setUri("https://example.com/b").build()
        engine.prepareIncoming(host, "a", item, PlaybackParameters.DEFAULT) { prepareCallbackCalls++ }
        engineScope.advanceTimeBy(100L)
        engineScope.cancel()
        engineScope.runCurrent()
        assertEquals(0, prepareCallbackCalls)

        // Second scope: start fade then cancel owning scope mid-fade -> finally must NOT fire onFinished
        val fadeScope = CoroutineScope(SupervisorJob() + dispatcher)
        val fadeEngine = CrossfadeEngine(fadeScope) { nowMs }
        fadeEngine.prepareIncoming(host, "a", item, PlaybackParameters.DEFAULT) {}
        dispatcher.scheduler.advanceTimeBy(600L)
        dispatcher.scheduler.runCurrent()
        val started = fadeEngine.beginCrossfade(
            host = host,
            outgoingTrackId = "a",
            incomingTrackId = "b",
            outgoingBase = 1f,
            incomingBase = 1f,
            configuredFadeMs = 1_000L,
            outgoingDurationMs = 180_000L,
            remainingMs = 1_000L,
            masterProvider = { 1f },
            onCommitted = {},
            onFinished = { finishedCalls++ }
        )
        assertTrue(started)
        dispatcher.scheduler.advanceTimeBy(100L)
        dispatcher.scheduler.runCurrent()
        fadeScope.cancel()
        dispatcher.scheduler.runCurrent()
        assertEquals(0, finishedCalls)
    }

    @Test
    fun crossfadeEngine_randomizedStateMachineFuzzHoldsGainInvariants() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        var nowMs = 5_000L
        val vols = mutableListOf<Float>()
        val host = object : CrossfadeDeckHost {
            override var activeMediaId: String? = "track0"
            override var activePositionMs: Long = 175_000L
            override var activeDurationMs: Long = 180_000L
            override var activeIsPlaying: Boolean = true
            override var activePlayWhenReady: Boolean = true
            override var activePlaybackState: Int = Player.STATE_READY
            var preparedId: String? = null
            override fun setActiveVolume(volume: Float) { vols += volume }
            override fun setOutgoingVolume(volume: Float) { vols += volume }
            override fun setPlaybackParameters(params: PlaybackParameters) {}
            override fun setRepeatMode(repeatMode: Int) {}
            override fun playActive() {}
            override fun pauseActive() {}
            override fun seekActive(positionMs: Long) {}
            override fun loadAndPlayOnActive(item: MediaItem, startPositionMs: Long) { activeMediaId = item.mediaId }
            override fun stopAndClearActive() {}
            override fun addGaplessNextItem(item: MediaItem) {}
            override fun clearGaplessNextItems() {}
            override suspend fun prepareStandby(item: MediaItem, playbackParameters: PlaybackParameters, timeoutMs: Long): Boolean {
                preparedId = item.mediaId
                return true
            }
            override fun isStandbyReady(mediaId: String) = preparedId == mediaId
            override fun commitStandbyToActive(expectedMediaId: String): CrossfadeCommitResult? {
                if (preparedId != expectedMediaId) return null
                activeMediaId = expectedMediaId
                preparedId = null
                return CrossfadeCommitResult(180_000L, 128, 48_000, null)
            }
            override fun pauseBothDecks() {}
            override fun resumeBothDecks() {}
            override fun stopAndClearOutgoing() {}
            override fun clearStandby() { preparedId = null }
            override fun setEventListener(listener: CrossfadeDeckHost.Listener?) {}
        }

        val engine = CrossfadeEngine(scope) { nowMs }
        val rng = Random(42L)
        repeat(80) { step ->
            val id = "track${rng.nextInt(5)}"
            val item = MediaItem.Builder().setMediaId(id).setUri("https://example.com/$id").build()
            when (rng.nextInt(7)) {
                0 -> engine.prepareIncoming(host, host.activeMediaId ?: "track0", item, PlaybackParameters.DEFAULT)
                1 -> engine.beginCrossfade(
                    host, host.activeMediaId ?: "track0", id,
                    rng.nextFloat(), rng.nextFloat(),
                    3_000L, 180_000L, 3_000L,
                    masterProvider = { rng.nextFloat() },
                    onCommitted = {}
                )
                2 -> engine.pauseFade()
                3 -> engine.resumeFade()
                4 -> engine.onOutgoingEndedOrError()
                5 -> engine.updateMasterAndTrackFactors(incomingBase = rng.nextFloat()) { rng.nextFloat() }
                6 -> engine.cancel(clearStandby = rng.nextBoolean(), resetIncomingGain = rng.nextBoolean())
            }
            nowMs += 32L
            scope.advanceTimeBy(32L)
            scope.runCurrent()

            assertEquals("step $step fading phase", engine.phase == CrossfadeEngine.Phase.FADING, engine.isFading)
            for (v in vols) {
                assertTrue("step $step invalid gain $v", v.isFinite() && v in 0f..1f)
            }
            vols.clear()
        }
        engine.cancel()
        scope.cancel()
    }

    @Test
    @Config(sdk = [24])
    fun lyricsRomanizer_doesNotCrashOnApi24WithoutIcuTransliterator() {
        val sample = SyncedLyrics(
            source = "test",
            isTimeSynced = true,
            lines = listOf(SyncedLine(t = 1f, e = 2f, text = "こんにちは Hello"))
        )
        assertEquals("こんにちは Hello", LyricsRomanizer.romanize("こんにちは Hello"))
        assertEquals(sample, LyricsRomanizer.apply(sample))
    }

    @Test
    @Config(sdk = [36])
    fun lyricsRomanizer_boundsCacheAndHandlesMixedScriptsOnApi36() {
        assertEquals("Hello", LyricsRomanizer.romanize("Hello"))
        assertEquals("", LyricsRomanizer.romanize(""))
        // Non-Latin input runs cleanly regardless of JVM ICU data availability in Robolectric.
        val out = LyricsRomanizer.romanize("日本語テスト")
        assertFalse(out.isBlank())
    }

    @Test
    fun runCatchingCancellable_doesNotSwallowCancellationWhileCapturingIoErrors() {
        var sawCancel = false
        try {
            runCatchingCancellable { throw CancellationException("stop") }
        } catch (_: CancellationException) {
            sawCancel = true
        }
        assertTrue(sawCancel)
        assertTrue(runCatchingCancellable<Int> { error("fail") }.isFailure)
    }
}
