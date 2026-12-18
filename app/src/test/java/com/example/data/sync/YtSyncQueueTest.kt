package com.example.data.sync

import com.example.data.sync.YtSyncQueue.Op
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class YtSyncQueueTest {
    private val day = 24L * 3600 * 1000
    private fun like(id: String, liked: Boolean, acct: String = "a", at: Long = 1) = Op("like", id, liked, acct, at)

    @Test fun lastHeartWinsPerSongAndAccount() {
        val q = YtSyncQueue.coalesce(listOf(like("x", true), like("x", true, "b")), like("x", false, at = 2), now = 3)
        assertEquals(listOf(like("x", true, "b"), like("x", false, at = 2)), q)
    }

    @Test fun oldEntriesExpire() {
        val q = YtSyncQueue.coalesce(listOf(like("old", true, at = 0)), like("n", true, at = 40 * day), now = 40 * day)
        assertEquals(listOf("n"), q.map { it.videoId })
    }

    @Test fun listensKeepNewest() {
        val listens = (1..505).map { Op("listen", "v$it", at = it.toLong()) }
        val q = YtSyncQueue.coalesce(listens, Op("listen", "last", at = 506), now = 507)
        assertEquals(500, q.size)
        assertEquals("last", q.last().videoId)
        assertTrue(q.none { it.videoId == "v1" })
    }

    @Test fun networkErrorsRetryOthersCount() {
        assertEquals(YtSyncQueue.Failure.RETRY, YtSyncQueue.classify(IOException("offline")))
        assertEquals(YtSyncQueue.Failure.PERMANENT, YtSyncQueue.classify(IllegalStateException("No history tracking URL")))
        assertTrue(YtSyncQueue.isTransient(IOException()))
        assertFalse(YtSyncQueue.isTransient(IllegalStateException()))
    }

    @Test fun atomicWriteReplacesWholeFile() {
        val f = File.createTempFile("queue", ".json")
        f.writeAtomic("one"); f.writeAtomic("two")
        assertEquals("two", f.readText())
        assertFalse(File(f.parentFile, f.name + ".tmp").exists())
    }
}
