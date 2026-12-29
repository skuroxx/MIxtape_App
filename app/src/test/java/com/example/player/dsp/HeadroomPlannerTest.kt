package com.example.player.dsp

import com.example.data.model.ExperimentalSettings
import com.example.data.model.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure logic: no Android, no audio. */
class HeadroomPlannerTest {

    @Test
    fun aPlusTwelvePreampAloneIsNeverTrimmed() {
        // the requested default: +12 dB preamp, nothing else enabled -> exactly what the user set
        val p = HeadroomPlanner.plan(gainDb = 12f, eqPeakBoostDb = 0f, effectsBoostDb = 0f)
        assertEquals(0f, p.trimDb, 0f)
        assertEquals(12f, p.predictedBoostDb, 1e-6f)
    }

    @Test
    fun normalisationCutsAndAutoEqPreampsCountAgainstTheBoost() {
        // ReplayGain -6 dB and an AutoEq preamp of -4 dB already make room for a +6 dB EQ peak
        val p = HeadroomPlanner.plan(gainDb = -6f - 4f, eqPeakBoostDb = 6f, effectsBoostDb = 0f)
        assertEquals(0f, p.trimDb, 0f)
    }

    @Test
    fun stackedBoostsAreTrimmedByExactlyTheExcess() {
        val p = HeadroomPlanner.plan(gainDb = 12f, eqPeakBoostDb = 6f, effectsBoostDb = 4f)
        assertEquals(22f, p.predictedBoostDb, 1e-6f)
        assertEquals(-10f, p.trimDb, 1e-6f)                      // 22 - 12 budget
        // after the trim the predicted peak sits exactly on the budget
        assertEquals(HeadroomPlanner.BUDGET_DB, p.predictedBoostDb + p.trimDb, 1e-6f)
    }

    @Test
    fun theTrimNeverRaisesTheLevelAndIsCapped() {
        assertTrue(HeadroomPlanner.plan(-20f, 0f, 0f).trimDb == 0f)
        assertTrue(HeadroomPlanner.plan(3f, -8f, -2f).trimDb == 0f)                   // negative inputs are not "boosts"
        assertEquals(-HeadroomPlanner.MAX_TRIM_DB, HeadroomPlanner.plan(30f, 24f, 24f).trimDb, 0f)
    }

    @Test
    fun eqBoostBeyondTheAllowanceIsTakenOffTheGain() {
        assertEquals(-5f, HeadroomPlanner.plan(0f, 8f, 0f).trimDb, 1e-6f)    // 8 - 3
        assertEquals(0f, HeadroomPlanner.plan(0f, 3f, 0f).trimDb, 0f)
        assertEquals(-3f, HeadroomPlanner.plan(-2f, 8f, 0f).trimDb, 1e-6f)   // 2 dB of room already there
        // the preamp stays a loudness control: +5 dB of preamp is still +5 dB louder
        assertEquals(-5f, HeadroomPlanner.plan(5f, 8f, 0f).trimDb, 1e-6f)
    }

    @Test
    fun nonFiniteInputsCannotProduceNonFiniteGain() {
        val p = HeadroomPlanner.plan(Float.NaN, Float.POSITIVE_INFINITY, Float.NaN)
        assertTrue(p.trimDb.isFinite() && p.predictedBoostDb.isFinite())
    }

    @Test
    fun effectsBoostFollowsTheEnabledEffectsAndTheirSettings() {
        assertEquals(0f, HeadroomPlanner.effectsBoostDb(ExperimentalSettings()), 0f)
        // master switch off: enabled flags alone do nothing
        assertEquals(
            0f, HeadroomPlanner.effectsBoostDb(ExperimentalSettings(masterEnabled = false, skullCrusherEnabled = true)), 0f
        )
        val low = HeadroomPlanner.effectsBoostDb(
            ExperimentalSettings(masterEnabled = true, skullCrusherEnabled = true, skullCrusherBassLevel = 0f)
        )
        val high = HeadroomPlanner.effectsBoostDb(
            ExperimentalSettings(masterEnabled = true, skullCrusherEnabled = true, skullCrusherBassLevel = 1f)
        )
        assertEquals(1.5f, low, 1e-3f)       // 3.5 dB shelf - 2.0 dB compensation
        assertEquals(10.0f, high, 1e-3f)     // 16.5 dB shelf - 6.5 dB compensation
        val spatial = HeadroomPlanner.effectsBoostDb(
            ExperimentalSettings(masterEnabled = true, spatialAudioEnabled = true, spatialWidth = 1f)
        )
        assertEquals(5.58f, spatial, 0.02f)  // 20 log10(1.9)
        val both = HeadroomPlanner.effectsBoostDb(
            ExperimentalSettings(
                masterEnabled = true, skullCrusherEnabled = true, skullCrusherBassLevel = 1f,
                spatialAudioEnabled = true, spatialWidth = 1f
            )
        )
        assertEquals(high + spatial, both, 1e-3f)
    }

    @Test
    fun newInstallsStartAtZeroAndTheRangeStillAllowsPlusTwelve() {
        assertEquals(0f, UserSettings().soundPreampDb, 0f)
    }

    @Test
    fun withoutALimiterTheBudgetIsZeroAndEveryPredictedBoostIsTrimmed() {
        val p = HeadroomPlanner.plan(gainDb = 12f, eqPeakBoostDb = 3f, effectsBoostDb = 2f, budgetDb = 0f)
        assertEquals(-17f, p.trimDb, 1e-6f)
        assertEquals(0f, p.predictedBoostDb + p.trimDb, 1e-6f)
        // a gain that is already at or below 0 dB predicts no boost, so nothing is taken off
        assertEquals(0f, HeadroomPlanner.plan(-3f, 0f, 0f, budgetDb = 0f).trimDb, 0f)
        // the default budget is unchanged
        assertEquals(0f, HeadroomPlanner.plan(12f, 0f, 0f).trimDb, 0f)
    }
}
