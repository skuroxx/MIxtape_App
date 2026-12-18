package com.example.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10
import kotlin.math.pow

class FallbackGainPlanTest {
    private fun heardDb(p: FallbackGainPlan.Plan) =
        20.0 * log10(p.playerLinear.toDouble()) + p.loudnessEnhancerDb

    @Test fun plusSixPreampMinusSixReplayGainIsUnity() {
        val p = FallbackGainPlan.plan(6f, -6f)
        assertEquals(0f, p.netDb, 1e-6f)
        assertEquals(1f, p.playerLinear, 0f)
        assertEquals(0f, p.loudnessEnhancerDb, 0f)
    }

    @Test fun plusTwelvePreampMinusTenReplayGainIsPlusTwoOnTheEnhancerOnly() {
        val p = FallbackGainPlan.plan(12f, -10f)
        assertEquals(2f, p.netDb, 1e-6f)
        assertEquals(2f, p.loudnessEnhancerDb, 1e-6f)
        assertEquals("player must not attenuate again", 1f, p.playerLinear, 0f)
        assertFalse(p.capped)
    }

    @Test fun zeroReplayGainPassesPreampThrough() {
        assertEquals(3f, FallbackGainPlan.plan(3f, 0f).loudnessEnhancerDb, 1e-6f)
        assertEquals(10.0.pow(-6 / 20.0).toFloat(), FallbackGainPlan.plan(-6f, 0f).playerLinear, 1e-5f)
        val z = FallbackGainPlan.plan(0f, 0f)
        assertEquals(1f, z.playerLinear, 0f); assertEquals(0f, z.loudnessEnhancerDb, 0f)
    }

    @Test fun positiveReplayGainIsKept() {
        val p = FallbackGainPlan.plan(0f, 4f)
        assertEquals(4f, p.loudnessEnhancerDb, 1e-6f)
        assertEquals(1f, p.playerLinear, 0f)
    }

    @Test fun missingMetadataIsZeroNotNaN() {
        val p = FallbackGainPlan.plan(2f, Float.NaN)
        assertEquals(2f, p.netDb, 0f)
    }

    @Test fun negativePreampWithPositiveReplayGainNetsOnce() {
        val p = FallbackGainPlan.plan(-6f, 8f)
        assertEquals(2f, p.netDb, 1e-6f)
        assertEquals(1f, p.playerLinear, 0f)
    }

    @Test fun positiveGainIsCappedBecauseThereIsNoLimiter() {
        val p = FallbackGainPlan.plan(12f, 4f)
        assertEquals(6f, p.netDb, 0f)
        assertTrue(p.capped)
    }

    @Test fun playerVolumeFloorPreventsMute() {
        assertEquals(FallbackGainPlan.MIN_PLAYER_LINEAR, FallbackGainPlan.plan(-40f, -10f).playerLinear, 0f)
    }

    @Test fun usbDirectHoldsPositiveGainAndNeverBoosts() {
        val p = FallbackGainPlan.plan(12f, -10f, positiveGainAvailable = false)
        assertEquals(0f, p.netDb, 0f)
        assertEquals(0f, p.loudnessEnhancerDb, 0f)
        assertTrue(p.positiveHeld)
        val neg = FallbackGainPlan.plan(-6f, 0f, positiveGainAvailable = false)
        assertTrue(neg.playerLinear < 1f); assertFalse(neg.positiveHeld)
    }

    @Test fun exactlyOneCarrierAndHeardGainEqualsCappedNetAcrossManyCombinations() {
        var p = -12f
        while (p <= 12f) {
            var n = -10f
            while (n <= 10f) {
                val plan = FallbackGainPlan.plan(p, n)
                assertTrue("p=$p n=$n", plan.playerLinear == 1f || plan.loudnessEnhancerDb == 0f)
                val expected = minOf(p + n, 6f)
                if (expected >= 20.0 * log10(FallbackGainPlan.MIN_PLAYER_LINEAR.toDouble())) {
                    assertEquals("p=$p n=$n", expected.toDouble(), heardDb(plan).let { if (plan.loudnessEnhancerDb == 0f && expected in 0f..0.05f) 0.0 else it }, 0.06)
                }
                n += 1.5f
            }
            p += 1.5f
        }
    }
}
