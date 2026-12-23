package com.example.ui.settings

import com.example.data.model.UserSettings

/**
 * One-tap bundles that flip a group of settings together. They only touch visual, artwork and prefetch settings,
 * never the audio chain (EQ, preamp, bypass modes, output), the account, or anything the person typed in.
 */
enum class SettingsPreset(val label: String, val blurb: String) {
    BATTERY_SAVER("Battery saver", "Solid surfaces, smaller artwork, no motion artwork, prefetch on Wi-Fi only"),
    BALANCED("Balanced", "Glass effects, 1080p artwork, motion artwork on, small lookahead on mobile data"),
    MAX_QUALITY("Max quality", "Everything on: original-size artwork, motion artwork, Canvas, Hi-Res upgrades")
}

object SettingsPresets {
    fun apply(s: UserSettings, preset: SettingsPreset): UserSettings = when (preset) {
        SettingsPreset.BATTERY_SAVER -> s.copy(
            lightweightEffects = true,
            artworkResolution = "Balanced (720px)",
            animatedArtwork = false,
            motionArtwork = false,
            streamMotionArtwork = false,
            gradientBlurCanvas = false,
            spotifyCanvas = false,
            animatedFluidLyricsArtwork = false,
            prefetchOnMobileData = "Wi-Fi only"
        )
        SettingsPreset.BALANCED -> s.copy(
            lightweightEffects = false,
            artworkResolution = "High (1080px)",
            motionArtwork = true,
            streamMotionArtwork = true,
            gradientBlurCanvas = true,
            spotifyCanvas = true,
            animatedFluidLyricsArtwork = true,
            prefetchOnMobileData = "Smaller lookahead"
        )
        SettingsPreset.MAX_QUALITY -> s.copy(
            lightweightEffects = false,
            artworkResolution = "Original (2048px)",
            motionArtwork = true,
            streamMotionArtwork = true,
            gradientBlurCanvas = true,
            spotifyCanvas = true,
            animatedFluidLyricsArtwork = true,
            autoUpgradeHiRes = true,
            prefetchOnMobileData = "Smaller lookahead"
        )
    }

    /** The preset whose settings the person currently has, or null once they have changed any of them by hand. */
    fun current(s: UserSettings): SettingsPreset? =
        SettingsPreset.values().firstOrNull { apply(s, it) == s }
}
