package com.example.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferProfileTest {

    @Test fun bothProfilesHaveByteCaps() {
        // v73: normal devices had no byte cap (-1), so a hi-res stream could fill tens of MB per deck
        assertTrue(NORMAL_BUFFER_PROFILE.targetBytes in 1..(48 * 1024 * 1024))
        assertTrue(LOW_RAM_BUFFER_PROFILE.targetBytes in 1..NORMAL_BUFFER_PROFILE.targetBytes)
    }

    @Test fun lowRamIsSmallerButNeverBelowAUsableCushion() {
        assertTrue(LOW_RAM_BUFFER_PROFILE.maxBufferMs < NORMAL_BUFFER_PROFILE.maxBufferMs)
        assertTrue(LOW_RAM_BUFFER_PROFILE.minBufferMs >= 10_000)   // not aggressively reduced
        assertTrue(LOW_RAM_BUFFER_PROFILE.minBufferMs <= LOW_RAM_BUFFER_PROFILE.maxBufferMs)
        assertTrue(NORMAL_BUFFER_PROFILE.minBufferMs <= NORMAL_BUFFER_PROFILE.maxBufferMs)
    }

    @Test fun highestBitrateStillFitsMinBufferInsideByteCap() {
        // 24-bit / 192 kHz stereo FLAC is about 1.2 MB/s: the minimum cushion must fit in the byte cap
        val worstBytesPerSec = 1_200_000L
        for (p in listOf(NORMAL_BUFFER_PROFILE, LOW_RAM_BUFFER_PROFILE)) {
            assertTrue(p.minBufferMs / 1000L * worstBytesPerSec <= p.targetBytes)
        }
    }

    @Test fun profileSelection() {
        assertEquals(LOW_RAM_BUFFER_PROFILE, bufferProfileFor(true))
        assertEquals(NORMAL_BUFFER_PROFILE, bufferProfileFor(false))
    }

    @Test fun standbyIsCappedActiveNever() {
        val p = NORMAL_BUFFER_PROFILE
        val capUs = p.standbyCapMs * 1000L
        assertFalse(standbyShouldHoldLoading(standby = true, bufferedDurationUs = capUs - 1, profile = p))
        assertTrue(standbyShouldHoldLoading(standby = true, bufferedDurationUs = capUs, profile = p))
        assertFalse(standbyShouldHoldLoading(standby = false, bufferedDurationUs = Long.MAX_VALUE, profile = p))
        assertTrue(p.standbyCapMs <= p.maxBufferMs)
    }

    @Test fun reuseNeverTreatsCachedItemAsValidUrl() {
        // partial cache + expired URL must re-resolve; fully cached needs no URL at all
        val expired = decideStreamReuse(true, "DIRECT", "https://x/y", fullyCached = false, blockedAfterFailure = false,
            urlValidLongEnough = false, resolvedAtMs = 10, lastNetworkChangeAtMs = 0, online = true)
        assertFalse(expired.reuse); assertEquals(ReuseReason.EXPIRED_OR_SHORT, expired.reason)
        val full = decideStreamReuse(true, "DIRECT", "https://x/y", fullyCached = true, blockedAfterFailure = false,
            urlValidLongEnough = false, resolvedAtMs = 10, lastNetworkChangeAtMs = 99, online = false)
        assertTrue(full.reuse)
        val switched = decideStreamReuse(true, "DIRECT", "https://x/y", fullyCached = false, blockedAfterFailure = false,
            urlValidLongEnough = true, resolvedAtMs = 10, lastNetworkChangeAtMs = 20, online = true)
        assertEquals(ReuseReason.NETWORK_CHANGED, switched.reason)
    }
}
