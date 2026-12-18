package com.example.data.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtLibrarySyncTest {
    @Test fun onlyYouTubeIdsLeaveTheDevice() {
        assertTrue(YtLibrarySync.isYouTubeId("dQw4w9WgXcQ"))
        assertFalse(YtLibrarySync.isYouTubeId("local:12345"))
        assertFalse(YtLibrarySync.isYouTubeId(""))
    }
}
