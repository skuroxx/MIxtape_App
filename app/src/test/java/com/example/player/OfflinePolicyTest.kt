package com.example.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflinePolicyTest {
    @Test
    fun everythingPlaysWhenOfflineModeIsOff() {
        assertTrue(OfflinePolicy.canPlay(offlineMode = false, isOnDeviceOrDownloaded = false, fullyCached = false))
    }

    @Test
    fun onDeviceAndDownloadedSongsPlayOffline() {
        assertTrue(OfflinePolicy.canPlay(offlineMode = true, isOnDeviceOrDownloaded = true, fullyCached = false))
    }

    @Test
    fun fullyCachedStreamsPlayOffline() {
        assertTrue(OfflinePolicy.canPlay(offlineMode = true, isOnDeviceOrDownloaded = false, fullyCached = true))
    }

    @Test
    fun partlyOrNotCachedStreamsDoNotPlayOffline() {
        assertFalse(OfflinePolicy.canPlay(offlineMode = true, isOnDeviceOrDownloaded = false, fullyCached = false))
    }

    @Test
    fun lookaheadStopsOnlyInOfflineMode() {
        assertTrue(OfflinePolicy.allowsNetworkLookahead(false))
        assertFalse(OfflinePolicy.allowsNetworkLookahead(true))
    }
}
