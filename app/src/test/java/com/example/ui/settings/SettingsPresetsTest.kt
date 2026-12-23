package com.example.ui.settings

import com.example.data.model.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPresetsTest {
    @Test
    fun applyingAPresetIsDetectedAsThatPreset() {
        for (p in SettingsPreset.values()) {
            assertEquals(p, SettingsPresets.current(SettingsPresets.apply(UserSettings(), p)))
        }
    }

    @Test
    fun aHandChangeAfterAPresetMeansNoPresetMatches() {
        val tweaked = SettingsPresets.apply(UserSettings(), SettingsPreset.BATTERY_SAVER).copy(motionArtwork = true)
        assertNull(SettingsPresets.current(tweaked))
    }

    @Test
    fun presetsNeverTouchTheAudioChain() {
        val base = UserSettings(soundPreampDb = 3f, equalizerEnabled = true, soundPureDirect = true, crossfadeSeconds = 6)
        for (p in SettingsPreset.values()) {
            val out = SettingsPresets.apply(base, p)
            assertEquals(3f, out.soundPreampDb, 0f)
            assertTrue(out.equalizerEnabled && out.soundPureDirect)
            assertEquals(6, out.crossfadeSeconds)
        }
    }

    @Test
    fun batterySaverTurnsTheHeavyEffectsOff() {
        val s = SettingsPresets.apply(UserSettings(), SettingsPreset.BATTERY_SAVER)
        assertTrue(s.lightweightEffects)
        assertEquals(false, s.motionArtwork)
        assertEquals("Wi-Fi only", s.prefetchOnMobileData)
    }
}
