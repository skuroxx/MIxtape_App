package com.example.viewmodel

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.audio.eq.OutputFormatStatus
import com.example.audio.eq.OutputKind
import com.example.audio.eq.defaultEqProfile
import com.example.audio.eq.deviceEqProfiles
import com.example.audio.eq.eqRouting
import com.example.audio.eq.withDefaultEqProfile
import com.example.data.model.ExperimentalSettings
import com.example.data.model.UserSettings
import com.example.player.ExperimentalAudioEngine
import com.example.player.PlaybackTuning
import com.example.player.PulsePlayerController
import com.example.player.PulseServices
import com.example.player.SoundEngine
import com.example.player.dsp.SoundEqTestFixtures
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Integration tests for the REAL [PulseViewModel].
 *
 * Every test builds a PulseViewModel, changes settings only through its public updateSettings(), and then checks the
 * live objects the ViewModel configures: [SoundEngine] (what the audio engine is given), the player controller's applied
 * tuning (crossfade / normalisation / volume), [ExperimentalAudioEngine] (sound effects) and [PlaybackTuning] (32-bit
 * output). Nothing here re-implements ViewModel logic. The player controller is the real class, built with
 * createForTest (no service binding) and injected through PulseServices.
 *
 * Not covered: ExoPlayer audio output itself, the foreground service, Compose UI.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PulseViewModelSoundEqIntegrationTest {

    private lateinit var app: Application
    private var controller: PulsePlayerController? = null
    private var vm: PulseViewModel? = null

    private val prefs get() = PulseServices.preferences(app)
    private val rich get() = SoundEqTestFixtures.richConfiguredSettings()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        wipeProcessState()
        runBlocking { PulseServices.preferences(app).updateSettings { UserSettings() } }
    }

    @After
    fun tearDown() {
        wipeProcessState()
    }

    // ------------------------------------------------------------------------------------------ process helpers

    /** Forget everything the app keeps in memory, exactly as a new process would start. Stored settings stay. */
    private fun wipeProcessState() {
        controller?.release()
        controller = null
        vm = null
        PlaybackTuning.endPlayerLifetime()
        PulseServices.resetForTest()
        SoundEngine.update(SoundEngine.Config())
        ExperimentalAudioEngine.update(ExperimentalSettings())
        PlaybackTuning.persist(app, 1f, true, false)
    }

    /** "Launch the app": real repository, real controller (no service), real ViewModel. */
    private fun startApp() {
        val repo = PulseServices.repository(app)
        controller = PulsePlayerController.createForTest(app, repo)
        PulseServices.installControllerForTest(controller!!)
        vm = PulseViewModel(app)
    }

    private fun saved(): UserSettings = runBlocking { prefs.userSettings.first() }

    private fun store(settings: UserSettings) = runBlocking { prefs.updateSettings { settings } }

    private fun tuning() = controller!!.tuningSnapshot()

    private fun await(what: String, timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Timed out waiting for: $what", condition())
    }

    private fun awaitSavedConfigurationApplied(s: UserSettings) = await("the saved configuration is live") {
        val c = SoundEngine.config.value
        c.routing == s.eqRouting(null) && !c.originalQuality && !c.direct &&
            tuning().crossfadeMs == s.crossfadeSeconds * 1000L &&
            tuning().normalizationEnabled == s.audioNormalization &&
            tuning().masterVolume == s.inAppGlassVolume &&
            ExperimentalAudioEngine.config.value.masterEnabled == s.experimental.masterEnabled
    }

    private fun awaitBypassed() = await("Original quality bypass is live") {
        val c = SoundEngine.config.value
        c.originalQuality && c.direct &&
            tuning().crossfadeMs == 0L && !tuning().normalizationEnabled && tuning().masterVolume == 1f &&
            !ExperimentalAudioEngine.config.value.masterEnabled && PlaybackTuning.floatOutput
    }

    // ------------------------------------------------------------------------------------------ tests

    @Test
    fun enablingOriginalQualityChangesTheLivePlaybackConfigurationAndKeepsEverythingSaved() {
        val s = rich
        assertTrue("fixture must really have these on", s.audioNormalization && s.crossfadeSeconds > 0 && s.experimental.masterEnabled)
        store(s)
        startApp()
        awaitSavedConfigurationApplied(s)

        vm!!.updateSettings(s.copy(soundOriginalQuality = true))
        awaitBypassed()

        // the audio engine really is told to bypass: no gain, no normalisation, unity volume, effects off
        assertEquals(1f, SoundEngine.preampLinear(), 0f)
        // ...and not one saved value changed: the stored settings are the old ones plus the single flag
        assertEquals(s.copy(soundOriginalQuality = true), saved())
        // profiles still reach the engine (the publisher bypasses them; they are not removed from the configuration)
        assertEquals(s.eqRouting(null), SoundEngine.config.value.routing)
    }

    @Test
    fun disablingOriginalQualityRestoresTheSavedConfigurationExactly() {
        val s = rich
        store(s)
        startApp()
        awaitSavedConfigurationApplied(s)
        val before = SoundEngine.config.value

        vm!!.updateSettings(s.copy(soundOriginalQuality = true))
        awaitBypassed()
        vm!!.updateSettings(s.copy(soundOriginalQuality = false))
        awaitSavedConfigurationApplied(s)

        assertEquals(before, SoundEngine.config.value)
        assertEquals(s.crossfadeSeconds * 1000L, tuning().crossfadeMs)
        assertEquals(s.audioNormalization, tuning().normalizationEnabled)
        assertEquals(s.inAppGlassVolume, tuning().masterVolume, 0f)
        assertEquals(s.soundHiResOutput, PlaybackTuning.floatOutput)
        assertEquals(s, saved())
    }

    @Test
    fun sharedAndDeviceSpecificProfilesSurviveToggleAndSharedEditsNeverTouchThem() {
        val s = rich
        store(s)
        startApp()
        awaitSavedConfigurationApplied(s)
        val devicesBefore = s.deviceEqProfiles()
        assertEquals(setOf(OutputKind.BLUETOOTH, OutputKind.USB), devicesBefore.keys)

        vm!!.updateSettings(s.copy(soundOriginalQuality = true))
        awaitBypassed()
        // while bypassed the profiles are untouched in memory and in storage
        assertEquals(s.eqRouting(null).devices, SoundEngine.config.value.routing!!.devices)
        assertEquals(devicesBefore, saved().deviceEqProfiles())

        vm!!.updateSettings(s.copy(soundOriginalQuality = false))
        awaitSavedConfigurationApplied(s)

        // change ONLY the shared profile: every device profile must stay exactly as the user left it
        val editedShared = s.withDefaultEqProfile(s.defaultEqProfile().copy(eqPreset = "Bass Boost", preampDb = -4f))
        vm!!.updateSettings(editedShared)
        await("shared edit applied") { SoundEngine.config.value.routing?.default?.eqPreset == "Bass Boost" }
        assertEquals(devicesBefore, saved().deviceEqProfiles())
        assertEquals(s.eqRouting(null).devices, SoundEngine.config.value.routing!!.devices)
        assertEquals(-4f, SoundEngine.config.value.routing!!.default.preampDb, 0f)
    }

    @Test
    fun hiResOutputFollowsRequestOrOriginalQualityWithoutChangingTheSetting() {
        for (requested in listOf(false, true)) {
            wipeProcessState()
            val s = rich.copy(soundHiResOutput = requested, soundOriginalQuality = false)
            store(s)
            startApp()
            awaitSavedConfigurationApplied(s)
            assertEquals("requested=$requested, Original quality off", requested, PlaybackTuning.floatOutput)

            vm!!.updateSettings(s.copy(soundOriginalQuality = true))
            awaitBypassed()
            assertTrue("Original quality always asks for 32-bit output", PlaybackTuning.floatOutput)
            assertEquals("the user's own switch must not change", requested, saved().soundHiResOutput)

            vm!!.updateSettings(s.copy(soundOriginalQuality = false))
            awaitSavedConfigurationApplied(s)
            assertEquals("back to the user's request", requested, PlaybackTuning.floatOutput)
        }
    }

    @Test
    fun aRunningPlayerKeepsItsOutputModeSoTheUiAsksForARestartInsteadOfClaimingItIsActive() {
        val s = rich.copy(soundHiResOutput = false)
        store(s)
        startApp()
        awaitSavedConfigurationApplied(s)
        PlaybackTuning.beginPlayerLifetime() // the playback service has started its players without float output

        vm!!.updateSettings(s.copy(soundOriginalQuality = true))
        awaitBypassed()

        assertEquals("the live players were built without it and stay that way", false, PlaybackTuning.activeFloatOutput)
        val status = OutputFormatStatus.of(
            saved().soundHiResOutput, saved().soundOriginalQuality, PlaybackTuning.activeFloatOutput, OutputFormatStatus.ENCODING_PCM_16BIT
        )
        assertTrue(status.forcedByOriginalQuality)
        assertTrue(status.restartNeeded)
        assertFalse("must not claim float output is active", status.actualIsFloat() || status.headline().contains("is active"))
    }

    @Test
    fun repeatedTogglingAlwaysEndsInTheSameCleanState() {
        val s = rich
        store(s)
        startApp()
        awaitSavedConfigurationApplied(s)
        val baseline = SoundEngine.config.value
        repeat(5) { round ->
            vm!!.updateSettings(s.copy(soundOriginalQuality = true))
            awaitBypassed()
            vm!!.updateSettings(s.copy(soundOriginalQuality = false))
            awaitSavedConfigurationApplied(s)
            assertEquals("round $round", baseline, SoundEngine.config.value)
        }
        assertEquals(s, saved())
    }

    @Test
    fun applicationRestartWhileOriginalQualityIsOnComesBackBypassedAndLeavesEverythingSaved() {
        val s = rich
        store(s)
        startApp()
        awaitSavedConfigurationApplied(s)
        vm!!.updateSettings(s.copy(soundOriginalQuality = true))
        awaitBypassed()

        // the process dies: all in-memory state is gone, only the stored settings remain
        wipeProcessState()
        assertFalse(SoundEngine.config.value.originalQuality)
        assertNull(SoundEngine.config.value.routing)
        assertEquals(s.copy(soundOriginalQuality = true), saved())

        startApp() // relaunch
        await("bypass re-applied after restart") {
            val c = SoundEngine.config.value
            c.originalQuality && c.direct && tuning().crossfadeMs == 0L && !tuning().normalizationEnabled &&
                !ExperimentalAudioEngine.config.value.masterEnabled
        }
        assertEquals(s.eqRouting(null), SoundEngine.config.value.routing)

        // the user turns it off after the restart: the saved configuration comes back in full
        vm!!.updateSettings(s)
        awaitSavedConfigurationApplied(s)
        assertEquals(s, saved())
    }

    @Test
    fun enablingPureDirectOrBitPerfectBypassesEffectsVolumeNormalizationAndCrossfadeWithoutLoss() {
        for (modeName in listOf("pureDirect", "bitPerfect")) {
            wipeProcessState()
            val s = rich
            store(s)
            startApp()
            awaitSavedConfigurationApplied(s)

            val directSettings = if (modeName == "pureDirect") {
                s.copy(soundPureDirect = true)
            } else {
                s.copy(bitPerfectDac = true)
            }
            vm!!.updateSettings(directSettings)
            await("$modeName bypass applied") {
                val c = SoundEngine.config.value
                c.direct &&
                    tuning().crossfadeMs == 0L &&
                    !tuning().normalizationEnabled &&
                    tuning().masterVolume == 1f &&
                    !ExperimentalAudioEngine.config.value.masterEnabled
            }
            assertEquals(1f, SoundEngine.preampLinear(), 0f)
            assertEquals(directSettings, saved())

            vm!!.updateSettings(s)
            awaitSavedConfigurationApplied(s)
            assertEquals(s, saved())
        }
    }
}
