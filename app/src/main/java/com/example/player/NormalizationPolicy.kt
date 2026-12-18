package com.example.player

import com.example.audio.AudioFormatSelector

/**
 * Who applies ReplayGain-style normalization. The native FRONT DSP stage owns it while it is active; otherwise the
 * fallback chain does (see [FallbackGainPlan]). Exactly one of the two may apply it, never both and never neither.
 */
internal object NormalizationPolicy {
    /**
     * Player (Kotlin) volume carrying the fallback gain: unity while native FRONT DSP owns the gain.
     *
     * Negative ReplayGain and a negative preamp are combined with any positive gain BEFORE the split between player
     * volume and platform LoudnessEnhancer, see [FallbackGainPlan]. [preampDb] is the ACTIVE output profile's preamp
     * (default 0 keeps this a pure normalization query).
     */
    fun baseVolume(
        enabled: Boolean, frontPcmActive: Boolean, loudnessDb: Double?, targetLufs: Int, preampDb: Float = 0f
    ): Float {
        if (frontPcmActive) return 1f
        return FallbackGainPlan.plan(preampDb, nativeGainDb(enabled, loudnessDb, targetLufs)).playerLinear
    }

    /** Gain (dB) handed to the native stage; it only takes effect while FRONT is active. */
    fun nativeGainDb(enabled: Boolean, loudnessDb: Double?, targetLufs: Int): Float =
        if (enabled) AudioFormatSelector.computeNormalizationGainDb(loudnessDb, targetLufs) else 0f
}
