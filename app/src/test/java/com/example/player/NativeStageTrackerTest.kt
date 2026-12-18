package com.example.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeStageTrackerTest {
    private val A = 0
    private val B = 1

    @Test fun healthyStandbyDeckCannotMaskAFailedActiveDeck() {
        val t = NativeStageTracker()
        t.setActiveDeck(A)
        t.set(isFront = true, active = true, deck = B)       // only the standby deck configured FRONT
        assertFalse("active deck A has no FRONT: its gain must stay with the player", t.state().frontActive)
        assertTrue(t.frontActiveFor(B))
        assertFalse(t.frontActiveFor(A))
        assertTrue(t.state().anyActive)
    }

    @Test fun headlineFlagFollowsTheActiveDeckAcrossASwap() {
        val t = NativeStageTracker()
        t.set(true, true, A); t.set(true, true, B)
        t.setActiveDeck(A)
        assertTrue(t.state().frontActive)
        t.set(true, false, B)                                  // standby released: active deck unaffected
        assertTrue(t.state().frontActive)
        t.setActiveDeck(B)                                     // crossfade committed to a deck whose FRONT is gone
        assertFalse(t.state().frontActive)
        assertTrue("the outgoing deck keeps its own flag", t.frontActiveFor(A))
    }

    @Test fun eachDeckIsReferenceCounted() {
        val t = NativeStageTracker()
        t.set(true, true, A); t.set(true, true, A)
        t.set(true, false, A)
        assertTrue(t.frontActiveFor(A))
        t.set(true, false, A)
        assertFalse(t.frontActiveFor(A))
        t.set(true, false, A)                                  // extra decrement never goes negative
        t.set(true, true, A)
        assertTrue(t.frontActiveFor(A))
    }

    @Test fun finalStageNeverImpliesFront() {
        val t = NativeStageTracker()
        t.set(isFront = false, active = true, deck = A)
        assertFalse(t.state().frontActive)
        assertTrue(t.state().finalActive)
        assertTrue(t.finalActiveFor(A))
    }

    @Test fun defaultDeckKeepsTheOldSingleDeckBehaviour() {
        val t = NativeStageTracker()
        t.set(true, true); t.set(true, true); t.set(true, false)
        assertTrue(t.state().frontActive)
        t.set(true, false)
        assertFalse(t.state().frontActive)
        t.set(true, true); t.reset()
        assertFalse(t.state().anyActive)
    }

    @Test fun eachDeckGetsItsOwnGainOwnerInTheFallbackPlan() {
        // deck A: FRONT active -> player stays at unity; deck B: FRONT failed -> player carries the ReplayGain
        fun player(front: Boolean) = GainOwnership.compute(
            GainOwnership.Inputs(false, true, front, 6.0, -14, 0f, 1f, 1f)
        ).fallbackPlayerLinear
        assertEquals(1f, player(true), 0f)
        assertTrue(player(false) < 1f)
    }

    @Test fun outgoingDeckIsAttenuatedWhenTheSharedNativeGainIsHigherThanItsOwn() {
        // old track needs -6 dB, the shared block now carries the new track's +2 dB: 8 dB too loud -> take 8 dB off
        assertEquals(Math.pow(10.0, -8.0 / 20.0).toFloat(), GainOwnership.outgoingFrontCompensationLinear(-6f, 2f), 1e-5f)
    }

    @Test fun outgoingCompensationNeverBoostsAndIsBounded() {
        assertEquals(1f, GainOwnership.outgoingFrontCompensationLinear(3f, -4f), 0f)   // too quiet: cannot add gain back
        assertEquals(1f, GainOwnership.outgoingFrontCompensationLinear(2f, 2f), 0f)
        assertEquals(1f, GainOwnership.outgoingFrontCompensationLinear(Float.NaN, Float.NaN), 0f)
        for (a in -10..10) for (b in -10..10) {
            val f = GainOwnership.outgoingFrontCompensationLinear(a.toFloat(), b.toFloat())
            assertTrue("a=$a b=$b", f <= 1f && f >= FallbackGainPlan.MIN_PLAYER_LINEAR)
        }
    }
}
