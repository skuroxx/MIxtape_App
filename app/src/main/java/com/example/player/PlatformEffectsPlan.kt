package com.example.player

/**
 * Which platform audio effects (android.media.audiofx) should exist on a session, and with which settings. Pure logic
 * (no Android types) so every ownership rule is unit-testable.
 *
 * Ownership rules:
 *  - Direct modes (Pure Direct / Bit-Perfect / Original Quality): nothing exists. The signal is untouched.
 *  - Native FRONT active: it already does EQ + preamp + ReplayGain on the samples, so nothing exists (it would double).
 *  - Otherwise (the fallback chain):
 *      Equalizer        SoundEngine, when the EQ is enabled.
 *      LoudnessEnhancer SoundEngine, carrying only the POSITIVE net of [FallbackGainPlan]; always kept when Skull
 *                       Crusher is on (Skull Crusher never owned or changed gain, so it must not remove it).
 *      BassBoost        ONE instance per session, arbitrated by [BassBoostArbiter]: Skull Crusher outranks the preset's
 *                       bass assist, so the two never fight over (or duplicate) the single platform BassBoost.
 */
internal object PlatformEffectsPlan {
    data class Plan(
        val equalizer: Boolean,
        /** BassBoost strength (0..1000) the EQ preset asks for; 0 = none. */
        val presetBassStrength: Int,
        /** LoudnessEnhancer target gain in millibels; 0 = no enhancer. */
        val enhancerMb: Int,
        val capped: Boolean
    ) {
        val isEmpty: Boolean get() = !equalizer && presetBassStrength == 0 && enhancerMb == 0
    }

    val NONE = Plan(false, 0, 0, false)

    fun plan(
        direct: Boolean,
        frontActive: Boolean,
        eqEnabled: Boolean,
        presetBassStrength: Int,
        preampDb: Float,
        normalizationDb: Float
    ): Plan {
        if (direct || frontActive) return NONE
        val gain = FallbackGainPlan.plan(preampDb, normalizationDb)
        return Plan(
            equalizer = eqEnabled,
            presetBassStrength = if (eqEnabled) presetBassStrength.coerceIn(0, 1000) else 0,
            enhancerMb = Math.round(gain.loudnessEnhancerDb * 100f),
            capped = gain.capped
        )
    }
}

/** Decides the one BassBoost strength a session gets when several features ask for it. Pure logic. */
internal object BassBoostArbiter {
    enum class Owner { PRESET, SKULL_CRUSHER }

    /** Highest-priority owner with a positive request wins; 0 means the BassBoost should not exist. */
    fun resolve(requests: Map<Owner, Int>): Int {
        for (owner in arrayOf(Owner.SKULL_CRUSHER, Owner.PRESET)) {
            val s = requests[owner] ?: 0
            if (s > 0) return s.coerceIn(0, 1000)
        }
        return 0
    }
}

/**
 * Which sessions need effects. Two decks (crossfade) each have their own audio session; an effect set must live exactly
 * as long as the deck that owns the session, never be created twice and never be released while its deck can still
 * be heard (the outgoing deck during its fade-out). Pure bookkeeping: callers do the Android work from the returned
 * lists.
 */
internal class SessionLedger {
    private val sessionOf = LinkedHashMap<Any, Int>()

    data class Change(val release: List<Int>, val create: List<Int>)

    private fun valid(id: Int) = id != 0 && id != -1

    /** Starts (or updates) tracking of [deck]. Returns what to create / release so the sets match the decks. */
    @Synchronized
    fun attach(deck: Any, sessionId: Int): Change {
        val old = sessionOf[deck]
        if (old == sessionId) return Change(emptyList(), emptyList())
        val before = liveSessions()
        sessionOf[deck] = sessionId
        return diff(before)
    }

    /** Stops tracking [deck] (it was released). A session another deck still uses is kept. */
    @Synchronized
    fun detach(deck: Any): Change {
        if (!sessionOf.containsKey(deck)) return Change(emptyList(), emptyList())
        val before = liveSessions()
        sessionOf.remove(deck)
        return diff(before)
    }

    @Synchronized fun sessions(): Set<Int> = liveSessions()

    private fun liveSessions(): Set<Int> = sessionOf.values.filter(::valid).toSet()

    private fun diff(before: Set<Int>): Change {
        val after = liveSessions()
        return Change(release = (before - after).toList(), create = (after - before).toList())
    }
}
