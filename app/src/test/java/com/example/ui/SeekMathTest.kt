package com.example.ui

import com.example.ui.components.computeSeekFraction
import com.example.ui.components.computeSeekTargetMs
import org.junit.Assert.assertEquals
import org.junit.Test

class SeekMathTest {
    private val dur = 215_000L

    @Test fun keyFractionsAreExact() {
        assertEquals(0L, computeSeekTargetMs(0f, dur))
        assertEquals(53_750L, computeSeekTargetMs(0.25f, dur))
        assertEquals(107_500L, computeSeekTargetMs(0.5f, dur))
        assertEquals(161_250L, computeSeekTargetMs(0.75f, dur))
        assertEquals(dur, computeSeekTargetMs(1f, dur))
    }

    @Test fun millisecondPrecisionIsKept() {
        // 2.50 s of a 200 s track
        assertEquals(2_500L, computeSeekTargetMs(0.0125f, 200_000L))
    }

    @Test fun outOfRangeAndUnknownDuration() {
        assertEquals(0L, computeSeekTargetMs(-1f, dur))
        assertEquals(dur, computeSeekTargetMs(7f, dur))
        assertEquals(0L, computeSeekTargetMs(0.5f, 0L))
        assertEquals(0f, computeSeekFraction(1_000L, 0L), 0f)
    }

    @Test fun fractionRoundTrip() {
        for (ms in listOf(0L, 1L, 2_500L, 107_500L, dur)) {
            assertEquals(ms.toDouble(), computeSeekTargetMs(computeSeekFraction(ms, dur), dur).toDouble(), 1.0)
        }
    }
}
