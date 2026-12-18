package com.example.player

import kotlin.math.PI
import kotlin.math.sin

/**
 * The path 3D Fluid sends the sound along. Two slow sine waves at unrelated rates are blended, so the sound
 * wanders around the listener organically instead of circling on rails. Everything is continuous (no jumps),
 * which is what keeps the motion smooth. Shared by the audio processor and the Settings visualiser so the
 * preview matches what you hear.
 */
class FluidOrbit {
    private var phaseA = 0.0
    private var phaseB = 1.7

    fun reset() {
        phaseA = 0.0
        phaseB = 1.7
    }

    fun advance(dtSeconds: Double, speed: Float) {
        val f = rateHz(speed)
        phaseA = (phaseA + TWO_PI * f * dtSeconds) % TWO_PI
        phaseB = (phaseB + TWO_PI * f * SECOND_WAVE_RATIO * dtSeconds) % TWO_PI
    }

    /** Azimuth offset in radians. [amount] 0..1 scales the sweep: 1.0 can reach all the way behind the head. */
    fun azimuth(amount: Float): Double =
        amount.coerceIn(0f, 1f) * PI * (0.70 * sin(phaseA) + 0.30 * sin(phaseB))

    companion object {
        private const val TWO_PI = 2.0 * PI
        private const val SECOND_WAVE_RATIO = 0.37

        /** speed 0..1 -> 0.04 Hz (25 s per sweep) .. 0.30 Hz (3.3 s per sweep). Default 0.5 is about 6 s. */
        fun rateHz(speed: Float): Double = 0.04 + 0.26 * speed.coerceIn(0f, 1f)
    }
}
