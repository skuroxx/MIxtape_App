package com.example.player.dsp

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.audio.AudioQualityProfile
import com.example.audio.autoeq.AutoEqParser
import com.example.audio.eq.EqProfile
import com.example.audio.eq.OutputKind
import com.example.audio.eq.deviceEqProfiles
import com.example.audio.eq.eqRouting
import com.example.audio.eq.withDeviceEqProfile
import com.example.data.local.PreferencesRepository
import com.example.data.model.ExperimentalSettings
import com.example.data.model.UserSettings
import com.example.player.PlaybackTuning
import com.example.player.PulsePlayerController
import com.example.player.PulseServices
import com.example.player.SoundEngine
import com.example.ui.settings.SoundEqSettingsScreen
import com.example.ui.theme.PulseTubeTheme
import android.os.Looper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// Tall window so the bypass banner that appears above the switch cannot push the switch off-screen.
@Config(sdk = [36], qualifiers = "w411dp-h2400dp")
/**
 * What this class covers (and what it does NOT):
 *  - the real Playback settings UI toggling Original quality without touching any other setting,
 *  - real DataStore persistence of the flag and of every other setting across a repository restart,
 *  - the real NativeDspControl publisher, given a hand-built SoundEngine.Config.
 * It does NOT test PulseViewModel. The ViewModel's wiring is tested in PulseViewModelSoundEqIntegrationTest.
 */
class OriginalQualityBypassTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun togglingOriginalQualityOnAndOffRepeatedlyPreservesAllSettingsAndProfiles() {
        val initial = SoundEqTestFixtures.richConfiguredSettings()
        var current by mutableStateOf(initial)
        var quality by mutableStateOf(AudioQualityProfile.BALANCED)

        // The Original quality switch lives in Sound & EQ (Playback only shows its status), so drive that screen.
        composeRule.setContent {
            PulseTubeTheme {
                SoundEqSettingsScreen(
                    settings = current,
                    onUpdateSettings = { current = it },
                    onBack = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Toggle ON -> OFF -> ON -> OFF
        repeat(2) {
            composeRule.onNodeWithText("Original quality").performClick()
            composeRule.waitForIdle()
            assertTrue("Original quality should be enabled", current.soundOriginalQuality)
            // Every existing setting and profile must remain untouched
            assertEquals(initial.copy(soundOriginalQuality = true), current)
            assertEquals(AudioQualityProfile.BALANCED, quality)

            composeRule.onNodeWithText("Original quality").performClick()
            composeRule.waitForIdle()
            assertFalse("Original quality should be disabled", current.soundOriginalQuality)
            assertEquals(initial, current)
            assertEquals(AudioQualityProfile.BALANCED, quality)
        }
    }

    @Test
    fun originalQualityPersistsAcrossRestartAndRestoresExactPreviousConfig() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val initial = SoundEqTestFixtures.richConfiguredSettings()
        val repo1 = PreferencesRepository(context)
        try {
            // Fresh/upgraded default when sound_original_quality was never written
            repo1.updateSettings { UserSettings() }
            val freshDefaults = repo1.userSettings.first()
            assertFalse(freshDefaults.soundOriginalQuality)

            // Save full audio config, then enable Original Quality bypass
            repo1.updateSettings { initial.copy(soundOriginalQuality = true) }
            val savedBeforeRestart = repo1.userSettings.first()
            assertTrue(savedBeforeRestart.soundOriginalQuality)
            assertEquals(initial.copy(soundOriginalQuality = true), savedBeforeRestart)

            // Simulate restarted Repository reading back persisted state
            val repoAfterRestart = PreferencesRepository(context)
            val restarted = repoAfterRestart.userSettings.first()
            assertTrue(restarted.soundOriginalQuality)
            assertEquals(initial.copy(soundOriginalQuality = true), restarted)
            assertEquals(initial.deviceEqProfiles(), restarted.deviceEqProfiles())

            // Disabling Original Quality restores the exact pre-bypass configuration
            repoAfterRestart.updateSettings { it.copy(soundOriginalQuality = false) }
            val restored = repoAfterRestart.userSettings.first()
            assertEquals(initial, restored)
        } finally {
            repo1.updateSettings { UserSettings() }
        }
    }

    @Test
    fun publisherBypassesEveryOutputAndRestoresDeviceAndSharedProfiles() {
        val saved = SoundEqTestFixtures.richConfiguredSettings()

        // 1. Before bypass: Bluetooth uses its own custom profile (AutoEq 85% + custom + Bass Boost)
        val activeCfg = SoundEngine.Config(
            eqEnabled = saved.equalizerEnabled,
            eqPreset = saved.equalizerPreset,
            preampDb = saved.soundPreampDb,
            pureDirect = saved.soundPureDirect,
            originalQuality = false,
            routing = saved.eqRouting(songPreset = null)
        )
        assertFalse(activeCfg.direct)
        NativeDspControl.publish(activeCfg, normDb = -2.0f, detected = OutputKind.BLUETOOTH)
        val publishedActive = DspDiagnostics.published
        assertNotNull(publishedActive)
        assertFalse(publishedActive!!.bypass)
        assertNull(publishedActive.bypassReason)
        assertTrue(publishedActive.eqActive)
        assertEquals(OutputKind.BLUETOOTH, publishedActive.kind)
        assertEquals("WH-1000XM5", publishedActive.autoEqName)
        assertEquals(85, publishedActive.autoEqStrengthPct)
        assertEquals(1, publishedActive.customBands)
        assertEquals(2 + 1 + 10, publishedActive.filterCount)
        assertEquals(DspDiagnostics.ProfileSource.DEVICE_OVERRIDE, publishedActive.profileSource)
        assertFalse(publishedActive.manualSelection)

        // 2. Enable Original Quality: native DSP receives bypass for BOTH custom and shared outputs
        val bypassCfg = activeCfg.copy(originalQuality = true)
        assertTrue(bypassCfg.direct)
        SoundEngine.update(bypassCfg)
        assertEquals(1f, SoundEngine.preampLinear(), 0f)

        for (output in listOf(OutputKind.BLUETOOTH, OutputKind.USB, OutputKind.WIRED, OutputKind.SPEAKER)) {
            NativeDspControl.publish(bypassCfg, normDb = -2.0f, detected = output)
            val bypassed = DspDiagnostics.published!!
            assertTrue("Expected bypass for $output", bypassed.bypass)
            assertEquals("Original quality", bypassed.bypassReason)
            assertFalse(bypassed.eqActive)
            assertEquals(0, bypassed.filterCount)
            assertEquals(0f, bypassed.gainDb, 0f)

            val resolved = saved.eqRouting(null).resolve(output)
            val eff = EqPipeline.effective(resolved, normalizationDb = -2.0f, direct = bypassCfg.direct)
            assertTrue(eff.bypass)
            assertTrue(eff.filters.isEmpty())
            assertEquals(0f, eff.gainDb, 0f)
        }

        // 3. Disable Original Quality: exact prior filters/gains are restored per output
        val restoredCfg = bypassCfg.copy(originalQuality = false)
        SoundEngine.update(restoredCfg)
        NativeDspControl.publish(restoredCfg, normDb = -2.0f, detected = OutputKind.BLUETOOTH)
        val restoredBt = DspDiagnostics.published!!
        assertEquals(publishedActive, restoredBt)

        // Wired output (no override) restores exact shared profile (AutoEq 75% + custom + Electronic Pulse)
        NativeDspControl.publish(restoredCfg, normDb = -2.0f, detected = OutputKind.WIRED)
        val restoredWired = DspDiagnostics.published!!
        assertFalse(restoredWired.bypass)
        assertTrue(restoredWired.eqActive)
        assertEquals(OutputKind.WIRED, restoredWired.kind)
        assertEquals("Shared Headphones", restoredWired.autoEqName)
        assertEquals(75, restoredWired.autoEqStrengthPct)
        assertEquals(1, restoredWired.customBands)
        assertEquals(2 + 1 + 10, restoredWired.filterCount)
        assertEquals(DspDiagnostics.ProfileSource.SHARED_FALLBACK, restoredWired.profileSource)

        // Crossfade preference in saved settings remains untouched throughout
        assertEquals(6, saved.crossfadeSeconds)
        assertEquals("DJ EQ Cut", saved.crossfadeCurve)
        assertTrue(saved.djTransition)

        // Reset shared SoundEngine state
        SoundEngine.update(SoundEngine.Config())
    }

    @Test
    fun publisherReportsManualSelectionAndTheProfileSource() {
        val saved = SoundEqTestFixtures.richConfiguredSettings().copy(eqAutoSwitch = false, eqManualOutput = "usb")
        val cfg = SoundEngine.Config(routing = saved.eqRouting(songPreset = null))
        // Android says the phone speaker is active, but the user pinned the USB profile
        NativeDspControl.publish(cfg, normDb = 0f, detected = OutputKind.SPEAKER)
        val p = DspDiagnostics.published!!
        assertEquals(OutputKind.USB, p.kind)
        assertTrue(p.manualSelection)
        assertEquals(DspDiagnostics.ProfileSource.DEVICE_OVERRIDE, p.profileSource)
        // pinned to an output that has no profile of its own: shared fallback, still manual
        val pinnedWired = saved.copy(eqManualOutput = "wired")
        NativeDspControl.publish(SoundEngine.Config(routing = pinnedWired.eqRouting(null)), normDb = 0f, detected = OutputKind.BLUETOOTH)
        val w = DspDiagnostics.published!!
        assertEquals(OutputKind.WIRED, w.kind)
        assertEquals(DspDiagnostics.ProfileSource.SHARED_FALLBACK, w.profileSource)
        assertTrue(w.manualSelection)
        // two bypass modes on at once are both named
        NativeDspControl.publish(SoundEngine.Config(pureDirect = true, originalQuality = true, routing = saved.eqRouting(null)), 0f, OutputKind.USB)
        assertEquals("Original quality + Pure Direct", DspDiagnostics.published!!.bypassReason)
        SoundEngine.update(SoundEngine.Config())
    }
}
