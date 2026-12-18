package com.example.player

/**
 * Which native DSP stages are running on which deck. Pure bookkeeping (no Android types), so it is unit-testable.
 *
 * Crossfade runs two decks, each with its own FRONT and FINAL processor, and only the stream a deck actually plays can say
 * whether FRONT is applying ReplayGain + preamp to it. Counting "any deck" (the old behaviour) let a healthy deck hide a
 * failed one: the stream whose native stage never configured then lost its ReplayGain with nobody applying it. Each stage is
 * reference counted PER DECK (a processor can be configured more than once), and the headline flags describe the ACTIVE
 * (audible) deck, which is what the global gain owner must follow.
 */
internal class NativeStageTracker {
    data class State(val frontActive: Boolean, val finalActive: Boolean, val anyActive: Boolean)

    private val front = HashMap<Int, Int>()
    private val final = HashMap<Int, Int>()
    private var activeDeck = DEFAULT_DECK

    @Synchronized
    fun set(isFront: Boolean, active: Boolean, deck: Int = DEFAULT_DECK): State {
        val m = if (isFront) front else final
        val next = (m[deck] ?: 0) + if (active) 1 else -1
        if (next <= 0) m.remove(deck) else m[deck] = next
        return state()
    }

    @Synchronized
    fun setActiveDeck(deck: Int): State {
        activeDeck = deck
        return state()
    }

    @Synchronized fun frontActiveFor(deck: Int): Boolean = (front[deck] ?: 0) > 0

    @Synchronized fun finalActiveFor(deck: Int): Boolean = (final[deck] ?: 0) > 0

    @Synchronized
    fun state(): State = State(
        frontActive = (front[activeDeck] ?: 0) > 0,
        finalActive = (final[activeDeck] ?: 0) > 0,
        anyActive = front.isNotEmpty() || final.isNotEmpty()
    )

    @Synchronized
    fun reset() {
        front.clear(); final.clear(); activeDeck = DEFAULT_DECK
    }

    companion object {
        const val DEFAULT_DECK = 0
    }
}
