package com.example.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitionPolicyTest {
    private val atmos = "mixtape_atmos"

    private fun eligible(
        crossfadeMs: Long = 5_000L,
        direct: Boolean = false,
        usb: Boolean = false,
        repeatOne: Boolean = false,
        active: String? = "youtube",
        preloaded: String? = "youtube"
    ) = TransitionPolicy.isCrossfadeEligible(crossfadeMs, direct, usb, repeatOne, active, preloaded, atmos)

    @Test
    fun plainTransitionsCrossfadeWhenEnabled() {
        assertTrue(eligible())
    }

    @Test
    fun crossfadeOffOrDirectOrUsbOrRepeatOneIsNotEligible() {
        assertFalse(eligible(crossfadeMs = 0L))
        assertFalse(eligible(direct = true))
        assertFalse(eligible(usb = true))
        assertFalse(eligible(repeatOne = true))
    }

    /** BUG-02: an Atmos track on either side must fall through to gapless preloading, never to a skipped transition. */
    @Test
    fun atmosOnEitherSideIsNotCrossfadeEligibleSoGaplessPreloadHappens() {
        assertFalse(eligible(active = atmos))
        assertFalse(eligible(preloaded = atmos))
        assertFalse(eligible(active = atmos, preloaded = atmos))
    }

    @Test
    fun eligibilityAndOverlapGuardAgreeForEveryModuleCombination() {
        val modules = listOf(null, "youtube", atmos)
        for (a in modules) for (p in modules) {
            val overlapBlocked = TransitionPolicy.involvesAtmos(a, p, atmos)
            // With crossfade on and nothing else blocking, eligible must be exactly "overlap is not blocked".
            assertTrue("active=$a preloaded=$p", eligible(active = a, preloaded = p) == !overlapBlocked)
        }
    }

    /** BUG-01: a retry that wakes up after the user paused must not start audio. */
    @Test
    fun retryDoesNotResumeWhenPausedDuringBackoff() {
        assertFalse(TransitionPolicy.shouldResumeAfterRetry(sameTrackAndGeneration = true, playWhenReady = false))
    }

    @Test
    fun retryStillResumesWhenStillWantingPlaybackOnTheSameTrack() {
        assertTrue(TransitionPolicy.shouldResumeAfterRetry(sameTrackAndGeneration = true, playWhenReady = true))
    }

    @Test
    fun retryNeverResumesForAStaleTrackOrGeneration() {
        assertFalse(TransitionPolicy.shouldResumeAfterRetry(sameTrackAndGeneration = false, playWhenReady = true))
    }
}
