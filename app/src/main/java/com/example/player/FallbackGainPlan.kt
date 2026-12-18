package com.example.player

import com.example.audio.eq.FallbackGain
import kotlin.math.pow

/**
 * The fallback gain chain (native FRONT inactive): ONE plan for preamp + ReplayGain together. Pure logic.
 *
 * Why combined: the platform LoudnessEnhancer cannot attenuate and the player volume cannot amplify. Splitting each gain
 * by sign independently (negative preamp / negative ReplayGain on the player, positives on the enhancer) and then also
 * feeding the signed sum to the enhancer counted every negative term twice (+12 dB preamp with -10 dB ReplayGain played
 * at -8 dB instead of +2 dB). Here the SIGNED NET is computed first (capped, because this path has no limiter) and is
 * then delivered by exactly one carrier: player volume when net < 0, LoudnessEnhancer when net > 0, nothing when 0.
 */
internal object FallbackGainPlan {
    /** Lowest player volume the fallback will use (-26 dB): a runaway negative value must not mute the app. */
    const val MIN_PLAYER_LINEAR = 0.05f
    /** Below this the enhancer is not worth creating (it also has a 1 mB granularity). */
    const val ENHANCER_THRESHOLD_DB = 0.05f

    data class Plan(
        val requestedDb: Float,
        /** Net gain actually delivered (after the unprotected-path cap). */
        val netDb: Float,
        /** Linear factor the PLAYER volume carries: 1 unless net < 0. */
        val playerLinear: Float,
        /** Gain the platform LoudnessEnhancer carries: 0 (= no effect) unless net > threshold. */
        val loudnessEnhancerDb: Float,
        val capped: Boolean,
        /** True when a positive net was requested but this output has no way to apply it (Direct USB), so it was held at 0 dB. */
        val positiveHeld: Boolean = false
    )

    fun sanitizeDb(db: Float): Float = if (db.isNaN() || db.isInfinite()) 0f else db

    /** [normalizationDb] is signed and already 0 when normalization is off or the loudness metadata is missing. */
    fun plan(preampDb: Float, normalizationDb: Float, positiveGainAvailable: Boolean = true): Plan {
        val preamp = sanitizeDb(preampDb)
        val norm = sanitizeDb(normalizationDb)
        val requested = preamp + norm
        val net = if (positiveGainAvailable) FallbackGain.capDb(requested) else Math.min(requested, 0f)
        val player = if (net < 0f) 10.0.pow(net / 20.0).toFloat().coerceIn(MIN_PLAYER_LINEAR, 1f) else 1f
        val enhancer = if (net > ENHANCER_THRESHOLD_DB) net else 0f
        return Plan(
            requested, net, player, enhancer,
            capped = positiveGainAvailable && FallbackGain.wasCapped(requested),
            positiveHeld = !positiveGainAvailable && requested > 0f
        )
    }
}
