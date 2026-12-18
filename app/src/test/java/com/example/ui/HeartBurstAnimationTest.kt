package com.example.ui

import com.example.ui.components.HeartBurstDefaults
import com.example.ui.components.computeFlyingHeartParticleState
import com.example.ui.components.computeHeroCenterHeartState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartBurstAnimationTest {

    @Test
    fun heroCenterHeart_popsOvershootThenFadesOutCleanly() {
        val (scaleStart, alphaStart) = computeHeroCenterHeartState(0f)
        assertEquals(0f, alphaStart, 0.001f)

        val (scalePop, alphaPop) = computeHeroCenterHeartState(0.17f)
        assertTrue("Center heart should overshoot > 1.05x on pop ($scalePop)", scalePop > 1.05f)
        assertTrue("Center heart should be visible during pop ($alphaPop)", alphaPop > 0.8f)

        val (scaleEnd, alphaEnd) = computeHeroCenterHeartState(0.85f)
        assertEquals(0f, scaleEnd, 0.001f)
        assertEquals(0f, alphaEnd, 0.001f)
    }

    @Test
    fun flyingHeartParticles_moveUpwardWithinValidBoundsWithoutNaNs() {
        HeartBurstDefaults.HeroSeeds.forEach { seed ->
            assertNull(computeFlyingHeartParticleState(0f, seed, 1080f, 2400f, 3f))
            val mid = computeFlyingHeartParticleState(0.55f, seed, 1080f, 2400f, 3f)
            assertNotNull("Expected active particle at mid progress for seed $seed", mid)
            mid!!
            assertTrue("Particle Y (${mid.yPx}) should rise above start Y", mid.yPx < seed.startYFraction * 2400f)
            assertTrue("Alpha must stay in 0..1", mid.alpha in 0f..1f)
            assertTrue("Scale must be positive", mid.scale > 0f && !mid.scale.isNaN())
            assertTrue("Coordinates must be finite", mid.xPx.isFinite() && mid.yPx.isFinite())
        }
    }
}
