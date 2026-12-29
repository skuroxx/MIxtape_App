package com.example.player.dsp

import com.example.audio.autoeq.EffectiveEq
import com.example.data.model.ExperimentalSettings
import com.example.player.ExperimentalAudioProcessor
import kotlin.math.log10

/**
 * Shared headroom management: one place that looks at everything in the chain that can raise the level (the gain
 * stage = ReplayGain + user preamp + profile preamps, the loudest EQ boost, the enabled effects) and keeps the total
 * inside what the ONE final limiter handles gracefully.
 *
 * The prediction is a worst case for a full-scale tone at the most boosted frequency, summed in dB.
 *
 * EQ boost is a tone control, not a loudness control: beyond [EQ_ALLOWANCE_DB] it is taken off the gain stage, so a
 * boosted band does not keep the limiter working (pumping, lost punch). A negative gain (AutoEq preamp, ReplayGain cut)
 * already provides that room and is not counted twice. The user's positive preamp is the loudness control: up to
 * [BUDGET_DB] of predicted boost it plays as set and the limiter does the rest. Above the budget the excess is taken off the gain stage (never added, at most [MAX_TRIM_DB]), instead of
 * stacking boosts until the limiter is crushing the whole track. The trim is published together with the gain, so the
 * native engine only ever sees one number.
 */
internal object HeadroomPlanner {
    /** Predicted boost (dB over full scale) the limiter is expected to absorb without being asked to do more. */
    const val BUDGET_DB = 12f
    const val MAX_TRIM_DB = 24f
    /** EQ boost left for the limiter. Music rarely sits at full scale in one band, so a little costs nothing audible. */
    const val EQ_ALLOWANCE_DB = 3f

    data class Plan(
        /** Added to the gain stage: 0 or negative. */
        val trimDb: Float,
        /** Gain stage + loudest EQ boost + effects boost, before the trim. */
        val predictedBoostDb: Float,
        val eqPeakBoostDb: Float,
        val effectsBoostDb: Float
    )

    val NONE = Plan(0f, 0f, 0f, 0f)

    /**
     * @param budgetDb how much predicted boost may be left to the final limiter. Normally [BUDGET_DB]; it is 0 while a
     * playing stream has no final limiter (its native stage failed), so nothing can be boosted into clipping.
     */
    fun plan(gainDb: Float, eqPeakBoostDb: Float, effectsBoostDb: Float, budgetDb: Float = BUDGET_DB): Plan {
        val eq = if (eqPeakBoostDb.isFinite()) eqPeakBoostDb.coerceAtLeast(0f) else 0f
        val fx = if (effectsBoostDb.isFinite()) effectsBoostDb.coerceAtLeast(0f) else 0f
        val gain = if (gainDb.isFinite()) gainDb else 0f
        val predicted = gain + eq + fx
        val eqTrim = (eq + gain.coerceAtMost(0f) - EQ_ALLOWANCE_DB).coerceAtLeast(0f)
        val over = (predicted - eqTrim - budgetDb.coerceAtLeast(0f)).coerceAtLeast(0f)
        val trim = (eqTrim + over).coerceAtMost(MAX_TRIM_DB)
        return Plan(if (trim > 0f) -trim else 0f, predicted, eq, fx)
    }

    /** Loudest point (dB, >= 0) of the applied EQ response; the gain stage is a flat offset and is not included. */
    fun eqPeakBoostDb(eff: EffectiveEq, sampleRate: Int): Float {
        if (eff.bypass || eff.filters.isEmpty()) return 0f
        val response = eff.responseDb(EffectiveEq.logGrid(96, 20.0, 20000.0), sampleRate)
        var peak = 0.0
        for (v in response) if (v > peak) peak = v
        return peak.toFloat()
    }

    /** Upper bound of what the enabled effects add at their most boosted point (effects with no boost count 0). */
    fun effectsBoostDb(fx: ExperimentalSettings): Float {
        var db = 0.0
        if (fx.isSkullCrusherActive) {
            val level = fx.skullCrusherBassLevel.coerceIn(0f, 1f).toDouble()
            // the 55 Hz shelf, after the effect's own level compensation
            db += ExperimentalAudioProcessor.skullSubBoostDb(level) - ExperimentalAudioProcessor.skullTrimDb(level)
        }
        if (fx.isSpatialAudioActive) {
            // side (L-R) content is widened by spatialSideGain; mid content never rises
            db += 20.0 * log10(ExperimentalAudioProcessor.spatialSideGainFor(fx.spatialWidth.coerceIn(0f, 1f).toDouble()))
        }
        return db.coerceAtLeast(0.0).toFloat()
    }
}
