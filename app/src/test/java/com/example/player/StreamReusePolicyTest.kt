package com.example.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamReusePolicyTest {

    private fun decide(
        hasEntry: Boolean = true,
        transport: String = "DIRECT",
        uri: String = "https://example.com/a",
        fullyCached: Boolean = false,
        blocked: Boolean = false,
        valid: Boolean = true,
        resolvedAt: Long = 1_000L,
        changedAt: Long = 0L,
        online: Boolean = true
    ) = decideStreamReuse(hasEntry, transport, uri, fullyCached, blocked, valid, resolvedAt, changedAt, online)

    @Test
    fun firstNetworkIsBaselineNotAChange() {
        assertFalse(isRealNetworkChange(null, "A"))
        assertFalse(isRealNetworkChange("A", "A"))
        assertFalse(isRealNetworkChange("A", null))
        assertTrue(isRealNetworkChange("A", "B"))
    }

    @Test
    fun savedUrlFromEarlierRunIsReusableAfterBaseline() {
        // lastNetworkChangeAtMs stays 0 after a baseline callback, so an older entry passes the network check
        val d = decide(resolvedAt = 5L, changedAt = 0L)
        assertTrue(d.reuse)
        assertEquals(ReuseReason.UNEXPIRED_URL, d.reason)
    }

    @Test
    fun realSwitchRejectsOlderEntries() {
        val d = decide(resolvedAt = 1_000L, changedAt = 2_000L)
        assertFalse(d.reuse)
        assertEquals(ReuseReason.NETWORK_CHANGED, d.reason)
        assertTrue(decide(resolvedAt = 2_000L, changedAt = 2_000L).reuse)
    }

    @Test
    fun fullyCachedPlaysOfflineAndIgnoresUrlState() {
        val d = decide(fullyCached = true, valid = false, online = false, blocked = true, transport = "DASH", uri = "pulse-dash://x")
        assertTrue(d.reuse)
        assertEquals(ReuseReason.FULLY_CACHED, d.reason)
    }

    @Test
    fun partialCacheNeedsValidUrlAndNetwork() {
        assertEquals(ReuseReason.EXPIRED_OR_SHORT, decide(valid = false).reason)
        assertEquals(ReuseReason.OFFLINE, decide(online = false).reason)
        assertEquals(ReuseReason.NO_ENTRY, decide(hasEntry = false).reason)
    }

    @Test
    fun syntheticDashAndNonHttpAreNeverReusedFromNetwork() {
        assertEquals(ReuseReason.UNSUPPORTED_TRANSPORT, decide(transport = "DASH").reason)
        assertEquals(ReuseReason.UNSUPPORTED_TRANSPORT, decide(uri = "pulse-dash://abc").reason)
        assertTrue(decide(transport = "PROGRESSIVE").reuse)
    }

    @Test
    fun failedReuseIsNotRepeated() {
        val d = decide(blocked = true)
        assertFalse(d.reuse)
        assertEquals(ReuseReason.BLOCKED_AFTER_FAILURE, d.reason)
    }

    @Test
    fun validityNeedIsRestOfSongPlusMargin() {
        assertEquals(180L + 100L, neededUrlValiditySec(durationMs = 200_000L, startPosMs = 100_000L))
        assertEquals(180L, neededUrlValiditySec(durationMs = 0L, startPosMs = 0L))
        assertEquals(180L, neededUrlValiditySec(durationMs = 60_000L, startPosMs = 90_000L))
    }
}
