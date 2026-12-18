package com.example.player

import kotlin.math.abs
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NormalizationPolicyTest {
    private val target = -14
    private val loudDb = 4.0 // track is 4 dB above the target: both paths must attenuate

    /** Mirrors the controller: metadata and DSP state arrive in any order, the volume is recomputed on each. */
    private class Model(val enabled: Boolean = true) {
        var loudnessDb: Double? = null
        var frontActive = false
        var volume = 1f
        fun refresh() { volume = NormalizationPolicy.baseVolume(enabled, frontActive, loudnessDb, -14) }
        fun metadata(db: Double?) { loudnessDb = db; refresh() }
        fun front(active: Boolean) { frontActive = active; refresh() }
    }

    /** Total linear gain the listener hears from normalization: player volume times the native gain if FRONT runs. */
    private fun heard(m: Model): Double {
        val native = if (m.frontActive) 10.0.pow(NormalizationPolicy.nativeGainDb(m.enabled, m.loudnessDb, target) / 20.0) else 1.0
        return m.volume * native
    }

    @Test fun metadataBeforeDspActivation() {
        val m = Model()
        m.metadata(loudDb)
        val fallback = m.volume
        assertTrue("fallback must attenuate a loud track", fallback < 1f)
        m.front(true)
        assertEquals("native DSP owns ReplayGain: player volume is unity", 1f, m.volume, 0f)
    }

    @Test fun dspActivationBeforeMetadata() {
        val m = Model()
        m.front(true)
        m.metadata(loudDb)
        assertEquals(1f, m.volume, 0f)
    }

    @Test fun normalizationAppliedExactlyOnceInEveryState() {
        val expected = 10.0.pow(NormalizationPolicy.nativeGainDb(true, loudDb, target) / 20.0)
        for (front in listOf(false, true)) {
            val m = Model(); m.metadata(loudDb); m.front(front)
            // fallback uses the perceptual volume curve, native uses plain dB: both must land on the same side of unity once
            assertTrue("front=$front applied twice or not at all (heard=${heard(m)})", heard(m) < 1.0)
            if (front) assertEquals(expected, heard(m), 1e-6)
        }
    }

    @Test fun switchingBetweenNativeAndFallbackNeverDoublesOrDropsTheGain() {
        val m = Model(); m.metadata(loudDb)
        val heardFallback = heard(m)
        m.front(true); val heardNative = heard(m)
        m.front(false); val heardBack = heard(m)
        assertEquals(heardFallback, heardBack, 1e-9)
        assertTrue("jump between paths too large: $heardFallback vs $heardNative", abs(heardFallback - heardNative) < 0.35)
    }

    @Test fun disabledNormalizationIsUnityEverywhere() {
        val m = Model(enabled = false); m.metadata(loudDb)
        assertEquals(1f, m.volume, 0f); m.front(true); assertEquals(1f, m.volume, 0f)
        assertEquals(0f, NormalizationPolicy.nativeGainDb(false, loudDb, target), 0f)
    }

    @Test fun limiterOnlyChainDoesNotCountAsFrontStage() {
        val saved = SoundEngine.config.value
        try {
            SoundEngine.update(saved.copy(preampDb = -6f, pureDirect = false, bitPerfect = false, originalQuality = false))
            SoundEngine.resetNativeStagesForTest()
            SoundEngine.setNativeStageActive(front = false, active = true)   // FINAL (limiter) alone
            assertTrue(SoundEngine.finalPcmActive.value && SoundEngine.anyNativePcmActive.value)
            assertTrue("FINAL must never claim ReplayGain", !SoundEngine.frontPcmActive.value)
            assertTrue("FINAL-only must keep the fallback preamp", SoundEngine.preampLinear() < 1f)
            SoundEngine.setNativeStageActive(front = true, active = true)    // FRONT owns the preamp now
            assertEquals(1f, SoundEngine.preampLinear(), 0f)
        } finally {
            SoundEngine.resetNativeStagesForTest()
            SoundEngine.update(saved)
        }
    }

    @Test fun twoDecksKeepFrontActiveUntilBothAreGone() {
        try {
            SoundEngine.resetNativeStagesForTest()
            SoundEngine.setNativeStageActive(front = true, active = true)    // deck A
            SoundEngine.setNativeStageActive(front = true, active = true)    // deck B
            SoundEngine.setNativeStageActive(front = true, active = false)   // deck A released
            assertTrue("deck B still runs FRONT", SoundEngine.frontPcmActive.value)
            SoundEngine.setNativeStageActive(front = true, active = false)
            assertTrue(!SoundEngine.frontPcmActive.value && !SoundEngine.anyNativePcmActive.value)
            SoundEngine.setNativeStageActive(front = true, active = false)   // extra release never goes negative
            SoundEngine.setNativeStageActive(front = true, active = true)
            assertTrue(SoundEngine.frontPcmActive.value)
        } finally {
            SoundEngine.resetNativeStagesForTest()
        }
    }

    @Test fun frontAloneWithFinalUnavailable() {
        try {
            SoundEngine.resetNativeStagesForTest()
            SoundEngine.setNativeStageActive(front = true, active = true)
            assertTrue(SoundEngine.frontPcmActive.value && !SoundEngine.finalPcmActive.value)
            assertEquals(1f, NormalizationPolicy.baseVolume(true, SoundEngine.frontPcmActive.value, 4.0, -14), 0f)
        } finally {
            SoundEngine.resetNativeStagesForTest()
        }
    }
}
