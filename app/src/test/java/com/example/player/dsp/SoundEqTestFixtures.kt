package com.example.player.dsp

import com.example.audio.eq.EqProfile
import com.example.audio.eq.OutputKind
import com.example.audio.eq.withDeviceEqProfile
import com.example.data.model.ExperimentalSettings
import com.example.data.model.UserSettings

/**
 * One fully-customised settings object shared by the Sound & EQ tests: a shared profile (AutoEq + custom bands + preset),
 * its own different profiles for Bluetooth and USB, wired / speaker left on the shared fallback, plus normalisation,
 * crossfade, volume and sound-effect settings that Original quality must bypass without changing.
 */
object SoundEqTestFixtures {
    val hd650AutoEq =
        "Preamp: -6.1 dB\nFilter 1: ON LSC Fc 105 Hz Gain 6.4 dB Q 0.70\nFilter 2: ON PK Fc 8800 Hz Gain 5.1 dB Q 1.42\n"

    val customEqText =
        "Preamp: -1.5 dB\nFilter 1: ON PK Fc 1200 Hz Gain 2.5 dB Q 1.2\n"

    fun richConfiguredSettings(): UserSettings {
        val btProfile = EqProfile(
            eqEnabled = true,
            eqPreset = "Bass Boost",
            preampDb = -2.5f,
            autoEqEnabled = true,
            autoEqName = "WH-1000XM5",
            autoEqPath = "oratory1990/over-ear/Sony%20WH-1000XM5",
            autoEqProfile = hd650AutoEq,
            autoEqStrength = 85,
            customEnabled = true,
            customEq = customEqText
        )
        val usbProfile = EqProfile(
            eqEnabled = true,
            eqPreset = "Vocal Clarity",
            preampDb = -1.0f,
            autoEqEnabled = true,
            autoEqName = "Sennheiser HD 650",
            autoEqProfile = hd650AutoEq,
            autoEqStrength = 60,
            customEnabled = false,
            customEq = ""
        )
        return UserSettings(
            equalizerEnabled = true,
            equalizerPreset = "Electronic Pulse",
            soundPreampDb = -3.0f,
            soundPureDirect = false,
            soundOriginalQuality = false,
            soundHiResOutput = false,
            autoEqEnabled = true,
            autoEqName = "Shared Headphones",
            autoEqPath = "oratory1990/over-ear/Sennheiser%20HD%20650",
            autoEqProfile = hd650AutoEq,
            autoEqStrength = 75,
            customEqEnabled = true,
            customEq = customEqText,
            eqAutoSwitch = true,
            eqManualOutput = "bluetooth",
            trackEqPresets = mapOf("track_1" to "Concert Hall"),
            audioNormalization = true,
            loudnessTargetLufs = -16,
            inAppGlassVolume = 0.75f,
            crossfadeSeconds = 6,
            crossfadeCurve = "DJ EQ Cut",
            djTransition = true,
            experimental = ExperimentalSettings(
                masterEnabled = true,
                spatialAudioEnabled = true,
                spatialWidth = 0.7f
            )
        )
            .withDeviceEqProfile(OutputKind.BLUETOOTH, btProfile)
            .withDeviceEqProfile(OutputKind.USB, usbProfile)
    }
}
