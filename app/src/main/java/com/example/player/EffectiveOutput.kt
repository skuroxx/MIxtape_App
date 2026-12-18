package com.example.player

import com.example.audio.eq.EqRouting
import com.example.audio.eq.OutputKind
import com.example.audio.eq.ResolvedEq

/**
 * The ACTIVE output profile, resolved exactly once per (settings, detected route) pair and used by both the native
 * DSP publisher and the Kotlin gain code. Before this existed the native side read the per-device profile while the
 * controller read the shared preamp, so the two halves of the chain could disagree after a route change.
 *
 * Pure logic (no Android types) so it is unit-testable.
 */
internal object EffectiveOutput {
    data class Resolved(val kind: OutputKind, val profile: ResolvedEq) {
        val preampDb: Float get() = sanitizePreamp(profile.preampDb)
    }

    /**
     * [routing] null means the settings carry no per-device table: [shared] (the mirror of the shared profile kept in
     * SoundEngine.Config) is then the only profile. A device profile always wins over the shared one for its own
     * output; the shared profile never overwrites it.
     */
    fun resolve(routing: EqRouting?, shared: ResolvedEq, detected: OutputKind): Resolved {
        val r = routing ?: EqRouting(default = shared)
        return Resolved(r.activeKind(detected), r.resolve(detected))
    }

    internal fun sanitizePreamp(db: Float): Float = FallbackGainPlan.sanitizeDb(db)
}
