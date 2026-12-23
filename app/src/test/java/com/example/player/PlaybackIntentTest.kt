package com.example.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackIntentTest {
    @Test
    fun noTrackIsStoppedWhateverThePlayerSays() {
        assertEquals(PlaybackIntent.STOPPED, PlaybackIntentPolicy.resolve(hasTrack = false, playWhenReady = true))
        assertEquals(PlaybackIntent.STOPPED, PlaybackIntentPolicy.resolve(hasTrack = false, playWhenReady = false))
    }

    @Test
    fun trackWithPlayWhenReadyIsPlayingEvenWhileBufferingOrRetrying() {
        assertEquals(PlaybackIntent.PLAYING, PlaybackIntentPolicy.resolve(hasTrack = true, playWhenReady = true))
    }

    @Test
    fun trackWithoutPlayWhenReadyIsPaused() {
        assertEquals(PlaybackIntent.PAUSED, PlaybackIntentPolicy.resolve(hasTrack = true, playWhenReady = false))
    }

    @Test
    fun retryStatusShowsAttemptOfMax() {
        assertEquals("Reconnecting, attempt 2 of 4", RetryStatus.message(2, 4, waitingForNetwork = false))
        assertEquals("Waiting for connection, attempt 1 of 4", RetryStatus.message(1, 4, waitingForNetwork = true))
    }

    @Test
    fun retryStatusClampsOutOfRangeInput() {
        assertEquals("Reconnecting, attempt 1 of 1", RetryStatus.message(0, 0, false))
        assertEquals("Reconnecting, attempt 4 of 4", RetryStatus.message(9, 4, false))
    }

    @Test
    fun unknownPolicyLabelFallsBackToSmallerLookahead() {
        assertEquals(PrefetchDataPolicy.SMALLER_LOOKAHEAD, PrefetchDataPolicy.fromLabel(null))
        assertEquals(PrefetchDataPolicy.SMALLER_LOOKAHEAD, PrefetchDataPolicy.fromLabel("nonsense"))
        PrefetchDataPolicy.values().forEach { assertEquals(it, PrefetchDataPolicy.fromLabel(it.label)) }
    }

    @Test
    fun wifiOnlyBlocksRemotePrefetchOnlyOnMeteredNetworks() {
        val p = PrefetchDataPolicy.WIFI_ONLY
        assertFalse(PrefetchPolicyRules.allowsNextPrefetch(p, metered = true, nextIsLocal = false))
        assertTrue(PrefetchPolicyRules.allowsNextPrefetch(p, metered = false, nextIsLocal = false))
        assertTrue("downloaded or on-device songs cost no data", PrefetchPolicyRules.allowsNextPrefetch(p, metered = true, nextIsLocal = true))
    }

    @Test
    fun otherPoliciesAlwaysAllowNextPrefetch() {
        for (p in listOf(PrefetchDataPolicy.ALWAYS, PrefetchDataPolicy.SMALLER_LOOKAHEAD)) {
            assertTrue(PrefetchPolicyRules.allowsNextPrefetch(p, metered = true, nextIsLocal = false))
        }
    }

    @Test
    fun lookaheadResolveOnlyOnMeteredWhenAlways() {
        assertTrue(PrefetchPolicyRules.allowsLookaheadResolve(PrefetchDataPolicy.SMALLER_LOOKAHEAD, metered = false))
        assertTrue(PrefetchPolicyRules.allowsLookaheadResolve(PrefetchDataPolicy.WIFI_ONLY, metered = false))
        assertTrue(PrefetchPolicyRules.allowsLookaheadResolve(PrefetchDataPolicy.ALWAYS, metered = true))
        assertFalse(PrefetchPolicyRules.allowsLookaheadResolve(PrefetchDataPolicy.SMALLER_LOOKAHEAD, metered = true))
        assertFalse(PrefetchPolicyRules.allowsLookaheadResolve(PrefetchDataPolicy.WIFI_ONLY, metered = true))
    }

    @Test
    fun warmByteCapShrinksOnlyForSmallerLookaheadOnMetered() {
        assertEquals(PrefetchPolicyRules.REDUCED_WARM_BYTES, PrefetchPolicyRules.warmByteCap(PrefetchDataPolicy.SMALLER_LOOKAHEAD, metered = true))
        assertEquals(Long.MAX_VALUE, PrefetchPolicyRules.warmByteCap(PrefetchDataPolicy.SMALLER_LOOKAHEAD, metered = false))
        assertEquals(Long.MAX_VALUE, PrefetchPolicyRules.warmByteCap(PrefetchDataPolicy.ALWAYS, metered = true))
        assertEquals(Long.MAX_VALUE, PrefetchPolicyRules.warmByteCap(PrefetchDataPolicy.WIFI_ONLY, metered = true))
    }
}
