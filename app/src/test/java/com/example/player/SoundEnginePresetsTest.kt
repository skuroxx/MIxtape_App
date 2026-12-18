package com.example.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundEnginePresetsTest {
    private val probeHz = listOf(60f, 150f, 400f, 1000f, 3000f, 6000f, 14000f)

    @Test fun neutralIsFlat() {
        probeHz.forEach { assertEquals(0f, SoundEngine.gainAt("Acoustic Neutral", it), 0f) }
    }

    @Test fun everyPresetIsFiniteAndWithinSafeRange() {
        for (name in SoundEngine.presetNames) for (hz in probeHz) {
            val g = SoundEngine.gainAt(name, hz)
            assertTrue("$name @ $hz Hz = $g", g.isFinite() && g in -12f..12f)
        }
    }

    @Test fun everyNonNeutralPresetActuallyShapesTheSound() {
        for (name in SoundEngine.presetNames.filter { it != "Acoustic Neutral" }) {
            assertTrue("$name is flat", probeHz.any { kotlin.math.abs(SoundEngine.gainAt(name, it)) >= 1f })
        }
    }

    @Test fun presetsHaveTheirIntendedCharacter() {
        assertTrue(SoundEngine.gainAt("Bass Boost", 60f) > SoundEngine.gainAt("Bass Boost", 4000f))
        assertTrue(SoundEngine.gainAt("Hip-Hop", 60f) > 3f)
        assertTrue(SoundEngine.gainAt("Treble Boost", 14000f) > SoundEngine.gainAt("Treble Boost", 100f))
        assertTrue(SoundEngine.gainAt("Vocal Clarity", 3000f) > SoundEngine.gainAt("Vocal Clarity", 80f))
        assertTrue(SoundEngine.gainAt("Loudness", 60f) > 0f && SoundEngine.gainAt("Loudness", 12000f) > 0f)
    }

    @Test fun curvesAreContinuousBetweenControlPoints() {
        for (name in SoundEngine.presetNames) {
            var prev = SoundEngine.gainAt(name, 40f)
            var hz = 41f
            while (hz < 16000f) {
                val g = SoundEngine.gainAt(name, hz)
                assertTrue("$name jumps at $hz Hz", kotlin.math.abs(g - prev) < 0.6f)
                prev = g; hz *= 1.02f
            }
        }
    }

    @Test fun unknownPresetFallsBackToNeutral() {
        assertEquals(0f, SoundEngine.gainAt("does not exist", 100f), 0f)
    }
}
