package com.example.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientBackdropSpecTest {
    private fun onScreenBlur(shorterSideDp: Float) = AmbientBackdropSpec.blurRadiusDp(shorterSideDp) * AmbientBackdropSpec.SCALE

    @Test
    fun aPhoneGetsTheWantedShareOfItsShorterSide() {
        assertEquals(392f * 0.16f, onScreenBlur(392f), 0.01f)
    }

    @Test
    fun theOnScreenBlurStaysBetween60And120Dp() {
        for (side in listOf(320f, 360f, 411f, 600f, 840f, 1200f)) {
            val blur = onScreenBlur(side)
            assertTrue("side $side gave $blur", blur in 59.99f..120.01f)
        }
    }

    @Test
    fun theScaleKeepsTheEdgesOutOfViewAndTheScrimKeepsTextReadable() {
        assertTrue(AmbientBackdropSpec.SCALE in 1.35f..1.8f)
        assertTrue(AmbientBackdropSpec.SCRIM_ALPHA in 0.25f..0.45f)
        assertTrue(AmbientBackdropSpec.SATURATION in 1.15f..1.35f)
    }
}
