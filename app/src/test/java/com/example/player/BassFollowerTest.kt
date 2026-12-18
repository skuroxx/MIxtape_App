package com.example.player

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertTrue
import org.junit.Test

class BassFollowerTest {

    private fun level(freqHz: Double, amp: Float = 0.5f): Float {
        val sr = 44_100
        val f = BassFollower().apply { configure(sr) }
        // warm the filter up, then measure one window
        repeat(sr / 10) { i -> f.push((amp * sin(2 * PI * freqHz * i / sr)).toFloat()) }
        f.levelAndReset()
        repeat(sr / 20) { i -> f.push((amp * sin(2 * PI * freqHz * i / sr)).toFloat()) }
        return f.levelAndReset()
    }

    @Test fun kickRegionPassesAndTrebleIsRejected() {
        val kick = level(60.0)
        val hat = level(6_000.0)
        assertTrue("60 Hz must read as bass ($kick)", kick > 0.3f)
        assertTrue("6 kHz must not read as bass ($hat)", hat < kick * 0.1f)
    }

    @Test fun silenceReadsZero() {
        val f = BassFollower().apply { configure(48_000) }
        repeat(1000) { f.push(0f) }
        assertTrue(f.levelAndReset() == 0f)
    }
}
