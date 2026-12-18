package com.example.data.sync

import org.junit.Assert.assertEquals
import org.junit.Test

class YtPlaylistSyncMergeTest {
    private fun m(b: List<String>?, l: List<String>, r: List<String>) = YtPlaylistSync.merge(b, l, r)

    @Test fun newLinkIsLocalAuthoritative() = assertEquals(listOf("a", "b"), m(null, listOf("a", "b"), listOf("x")))
    @Test fun additionsFlowBothWays() = assertEquals(listOf("a", "n", "r"), m(listOf("a"), listOf("a", "n"), listOf("a", "r")))
    @Test fun localRemovalIsNotResurrected() = assertEquals(listOf("a"), m(listOf("a", "b"), listOf("a"), listOf("a", "b")))
    @Test fun remoteRemovalIsNotResurrected() = assertEquals(listOf("a"), m(listOf("a", "b"), listOf("a", "b"), listOf("a")))
    @Test fun duplicatesCollapse() = assertEquals(listOf("a"), m(listOf("a"), listOf("a", "a"), listOf("a")))
}
