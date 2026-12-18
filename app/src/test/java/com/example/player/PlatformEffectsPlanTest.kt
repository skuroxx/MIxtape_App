package com.example.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformEffectsPlanTest {
    private fun plan(direct: Boolean = false, front: Boolean = false, eq: Boolean = true, bass: Int = 450, pre: Float = 3f, norm: Float = 0f) =
        PlatformEffectsPlan.plan(direct, front, eq, bass, pre, norm)

    @Test fun directAndNativeFrontReleaseEveryPlatformEffect() {
        assertTrue(plan(direct = true).isEmpty)
        assertTrue(plan(front = true).isEmpty)
    }

    @Test fun fallbackKeepsEqualizerAndEnhancerRegardlessOfSkullCrusher() {
        val p = plan()
        assertTrue(p.equalizer); assertEquals(300, p.enhancerMb); assertEquals(450, p.presetBassStrength)
    }

    @Test fun enhancerCarriesOnlyTheNetNotReplayGainTwice() {
        assertEquals(200, plan(pre = 12f, norm = -10f).enhancerMb)
        assertEquals(0, plan(pre = 6f, norm = -6f).enhancerMb)
    }

    @Test fun bassArbiterPrefersSkullCrusherAndWithdrawsCleanly() {
        val both = mapOf(BassBoostArbiter.Owner.PRESET to 450, BassBoostArbiter.Owner.SKULL_CRUSHER to 700)
        assertEquals(700, BassBoostArbiter.resolve(both))
        assertEquals("skull off: preset takes over, no gap", 450, BassBoostArbiter.resolve(both - BassBoostArbiter.Owner.SKULL_CRUSHER))
        assertEquals(0, BassBoostArbiter.resolve(emptyMap()))
        repeat(20) { // repeated ON/OFF is stateless
            assertEquals(700, BassBoostArbiter.resolve(both)); assertEquals(450, BassBoostArbiter.resolve(both - BassBoostArbiter.Owner.SKULL_CRUSHER))
        }
    }

    @Test fun twoDeckSessionLifecycle() {
        val l = SessionLedger()
        val a = Any(); val b = Any()
        assertEquals(listOf(10), l.attach(a, 10).create)
        assertEquals("standby configured before it is audible", listOf(20), l.attach(b, 20).create)
        assertEquals(setOf(10, 20), l.sessions())
        assertTrue("re-attach is idempotent", l.attach(b, 20).create.isEmpty())
        // outgoing deck a is not detached at the swap: its session survives until the deck itself goes
        assertEquals(setOf(10, 20), l.sessions())
        assertEquals(listOf(10), l.detach(a).release)
        assertEquals(setOf(20), l.sessions())
    }

    @Test fun sessionIdChangeMovesEffectsAndSharedSessionIsKept() {
        val l = SessionLedger(); val a = Any(); val b = Any()
        l.attach(a, 10); l.attach(b, 10)
        assertTrue("another deck still uses 10", l.detach(a).release.isEmpty())
        val c = l.attach(b, 30)
        assertEquals(listOf(10), c.release); assertEquals(listOf(30), c.create)
        assertFalse(l.attach(Any(), 0).create.contains(0)) // invalid session never tracked
    }
}
