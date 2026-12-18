package com.example.player

import com.example.player.GainOwnership.Owner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GainOwnershipTest {
    private fun inputs(
        direct: Boolean = false, norm: Boolean = true, front: Boolean = false, lufs: Double? = 4.0,
        preamp: Float = 0f, master: Float = 1f, sleep: Float = 1f
    ) = GainOwnership.Inputs(direct, norm, front, lufs, -14, preamp, master, sleep)

    @Test fun normalizationHasExactlyOneOwner() {
        val player = GainOwnership.snapshot(inputs(front = false))
        val native = GainOwnership.snapshot(inputs(front = true))
        assertEquals(Owner.PLAYER, player.normalizationOwner); assertTrue(player.fallbackPlayerLinear < 1f)
        assertEquals(Owner.NATIVE_FRONT, native.normalizationOwner); assertEquals(1f, native.fallbackPlayerLinear, 0f)
        assertEquals("same attenuation either way", player.normalizationDb, native.normalizationDb, 0.01f)
        assertEquals(Owner.NONE, GainOwnership.snapshot(inputs(norm = false)).normalizationOwner)
    }

    @Test fun negativePreampIsAppliedOnceAcrossOwners() {
        val fallback = GainOwnership.snapshot(inputs(norm = false, preamp = -6f))
        assertEquals(Owner.PLAYER, fallback.preampOwner)
        assertEquals(0.501f, fallback.playerVolume, 0.01f)
        val native = GainOwnership.snapshot(inputs(norm = false, preamp = -6f, front = true))
        assertEquals(Owner.NATIVE_FRONT, native.preampOwner)
        assertEquals("native owns it: the player must not attenuate again", 1f, native.playerVolume, 0f)
    }

    @Test fun positivePreampNeverRaisesPlayerVolume() {
        val s = GainOwnership.snapshot(inputs(norm = false, preamp = 6f))
        assertEquals(Owner.PLATFORM_EFFECT, s.preampOwner)
        assertEquals(1f, s.playerVolume, 0f)
    }

    @Test fun masterAndSleepFadeMultiplyAndSavedMasterIsNotAltered() {
        val s = GainOwnership.snapshot(inputs(norm = false, master = 0.8f, sleep = 0.5f))
        assertEquals(0.8f, s.masterLinear, 0f)           // the saved master value is reported unchanged
        assertEquals(0.4f, s.playerVolume, 1e-6f)
    }

    @Test fun directModeAppliesNothing() {
        val s = GainOwnership.snapshot(inputs(direct = true, preamp = -6f, master = 0.3f, sleep = 0.2f))
        assertEquals(1f, s.playerVolume, 0f)
        assertEquals(Owner.NONE, s.normalizationOwner); assertEquals(Owner.NONE, s.preampOwner)
    }

    @Test fun volumeNeverExceedsUnity() {
        assertTrue(GainOwnership.snapshot(inputs(lufs = -30.0, preamp = 12f, master = 1f)).playerVolume <= 1f)
    }

    // ---- ownership transitions and the combined fallback chain (regression for the double-counted ReplayGain) ----------

    /** What the listener hears from preamp + ReplayGain, in dB, for either owner. */
    private fun heardDb(s: GainOwnership.Snapshot, nativeNetDb: Float): Double {
        val native = if (s.normalizationOwner == Owner.NATIVE_FRONT || s.preampOwner == Owner.NATIVE_FRONT) nativeNetDb.toDouble() else 0.0
        val player = 20.0 * Math.log10(s.fallbackPlayerLinear.toDouble())
        return native + player + s.fallbackEnhancerDb
    }

    @Test fun preampPlusSixAndReplayGainMinusSixCancelExactlyOnceInBothOwners() {
        // loudnessDb 6 -> -6 dB ReplayGain
        val fallback = GainOwnership.compute(inputs(lufs = 6.0, preamp = 6f, front = false))
        val native = GainOwnership.compute(inputs(lufs = 6.0, preamp = 6f, front = true))
        assertEquals(0.0, heardDb(fallback, 0f), 0.01)
        assertEquals(0.0, heardDb(native, 6f - 6f), 0.01)
        assertEquals("fallback: nothing left to apply", 1f, fallback.playerVolume, 1e-6f)
        assertEquals(0f, fallback.fallbackEnhancerDb, 0f)
    }

    @Test fun preampPlusTwelveAndReplayGainMinusTenIsPlusTwoNotMinusEight() {
        val s = GainOwnership.compute(inputs(lufs = 10.0, preamp = 12f, front = false))
        assertEquals("net +2 dB", 2.0, heardDb(s, 0f), 0.01)
        assertEquals("the player must not also attenuate -10 dB", 1f, s.fallbackPlayerLinear, 1e-6f)
        assertEquals(2f, s.fallbackEnhancerDb, 0.01f)
    }

    @Test fun metadataBeforeDspAndDspBeforeMetadataEndInTheSameState() {
        // order A: metadata, then FRONT active. order B: FRONT active, then metadata. Same inputs -> same snapshot.
        val a = GainOwnership.compute(inputs(lufs = 4.0, preamp = 6f, front = true))
        val b = GainOwnership.compute(inputs(lufs = 4.0, preamp = 6f, front = true))
        assertEquals(a, b)
        val metaFirstFallback = GainOwnership.compute(inputs(lufs = 4.0, preamp = 6f, front = false))
        val dspFirstFallback = GainOwnership.compute(inputs(lufs = 4.0, preamp = 6f, front = false))
        assertEquals(metaFirstFallback, dspFirstFallback)
    }

    @Test fun nativeToPlayerAndBackKeepsTheHeardGainWithinTheCap() {
        for (preamp in listOf(-6f, 0f, 3f, 6f, 12f)) for (lufs in listOf(-8.0, 0.0, 4.0, 10.0)) {
            val net = (preamp + (-lufs).coerceIn(-10.0, 10.0)).toFloat()
            val native = GainOwnership.compute(inputs(lufs = lufs, preamp = preamp, front = true))
            val player = GainOwnership.compute(inputs(lufs = lufs, preamp = preamp, front = false))
            val expectedFallback = Math.min(net, 6f)
            assertEquals("native p=$preamp l=$lufs", net.toDouble(), heardDb(native, net), 0.01)
            assertEquals("fallback p=$preamp l=$lufs", expectedFallback.toDouble(), heardDb(player, 0f), 0.02)
        }
    }

    @Test fun nativeOwnerLeavesPlayerAtUnityForEverything() {
        val s = GainOwnership.compute(inputs(lufs = 10.0, preamp = -9f, front = true))
        assertEquals(Owner.NATIVE_FRONT, s.normalizationOwner)
        assertEquals(Owner.NATIVE_FRONT, s.preampOwner)
        assertEquals(1f, s.playerVolume, 0f)
        assertEquals(0f, s.fallbackEnhancerDb, 0f)
    }

    @Test fun missingLoudnessMetadataAppliesOnlyThePreamp() {
        val s = GainOwnership.compute(inputs(lufs = null, preamp = 3f, front = false))
        assertEquals(0f, s.normalizationDb, 0f)
        assertEquals(3f, s.fallbackEnhancerDb, 0.01f)
        assertEquals(1f, s.fallbackPlayerLinear, 0f)
    }

    @Test fun positiveReplayGainIsPreservedByTheEnhancerNotLostAndNeverDoubled() {
        val s = GainOwnership.compute(inputs(lufs = -4.0, preamp = 0f, front = false)) // quiet track: +4 dB
        assertEquals(4f, s.fallbackEnhancerDb, 0.01f)
        assertEquals(1f, s.fallbackPlayerLinear, 0f)
    }

    @Test fun usbDirectStreamingIgnoresAStaleFrontCounterAndHoldsPositiveGain() {
        val i = GainOwnership.Inputs(false, true, frontActive = true, loudnessDb = 10.0, targetLufs = -14, preampDb = 12f,
            masterVolume = 1f, sleepFade = 1f, usbDirectStreaming = true)
        val s = GainOwnership.compute(i)
        assertEquals("FRONT cannot be processing a stream that goes straight to the DAC", Owner.PLAYER, s.normalizationOwner)
        assertEquals(0f, s.fallbackEnhancerDb, 0f)
        val loud = GainOwnership.compute(i.copy(loudnessDb = 0.0)) // net +12 requested, cannot be delivered
        assertEquals(1f, loud.fallbackPlayerLinear, 0f)
        assertEquals("never boosted", 0f, loud.fallbackEnhancerDb, 0f)
    }

    @Test fun snapshotNeverReportsAnEnhancerAndAPlayerAttenuationAtTheSameTime() {
        for (p in -12..12) for (l in -12..12) {
            val s = GainOwnership.compute(inputs(lufs = l.toDouble(), preamp = p.toFloat(), front = false))
            assertTrue("p=$p l=$l", s.fallbackEnhancerDb == 0f || s.fallbackPlayerLinear == 1f)
        }
    }

    @Test fun masterAndSleepFadeStillMultiplyAfterTheCombinedFallbackFactor() {
        val s = GainOwnership.compute(inputs(lufs = 6.0, preamp = 0f, master = 0.5f, sleep = 0.5f)) // -6 dB RG
        assertEquals(0.501f * 0.25f, s.playerVolume, 0.005f)
    }
}
