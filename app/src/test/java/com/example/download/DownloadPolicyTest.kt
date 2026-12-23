package com.example.download

import com.example.download.DownloadPolicy.BlockReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadPolicyTest {
    @Test fun allowedByDefault() = assertNull(DownloadPolicy.blockReason(false, false, true))
    @Test fun wifiOnlyBlocksOnMeteredOnly() {
        assertEquals(BlockReason.WIFI_ONLY, DownloadPolicy.blockReason(false, true, true))
        assertNull(DownloadPolicy.blockReason(false, true, false))
    }
    @Test fun offlineModeBlocksEverything() {
        assertEquals(BlockReason.OFFLINE_MODE, DownloadPolicy.blockReason(true, false, false))
        assertEquals(BlockReason.OFFLINE_MODE, DownloadPolicy.blockReason(true, true, true))
    }
}
