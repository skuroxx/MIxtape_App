package com.example.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChunkedRangeDataSourceTest {

    private class CappedChunkFakeDataSource(
        private val payload: ByteArray,
        private val serverCapBytes: Int,
        private val includeContentRangeTotal: Boolean
    ) : DataSource {
        private var pos = 0
        private var limit = 0
        private var currentUri: Uri? = null
        private var headers: Map<String, List<String>> = emptyMap()

        override fun addTransferListener(transferListener: TransferListener) = Unit

        override fun open(dataSpec: DataSpec): Long {
            currentUri = dataSpec.uri
            val start = dataSpec.position.toInt().coerceAtLeast(0)
            if (start >= payload.size) {
                pos = payload.size
                limit = payload.size
                return 0L
            }
            val reqLen = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length.toInt() else payload.size - start
            val actualLen = minOf(reqLen, serverCapBytes, payload.size - start)
            pos = start
            limit = start + actualLen
            headers = if (includeContentRangeTotal) {
                mapOf("Content-Range" to listOf("bytes $start-${limit - 1}/${payload.size}"))
            } else emptyMap()
            return actualLen.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val rem = limit - pos
            if (rem <= 0) return C.RESULT_END_OF_INPUT
            val n = minOf(length, rem)
            System.arraycopy(payload, pos, buffer, offset, n)
            pos += n
            return n
        }

        override fun getUri(): Uri? = currentUri
        override fun getResponseHeaders(): Map<String, List<String>> = headers
        override fun close() = Unit
    }

    private fun readAll(ds: DataSource, uri: String): ByteArray {
        ds.open(DataSpec.Builder().setUri(uri).build())
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (true) {
            val n = ds.read(buf, 0, buf.size)
            if (n == C.RESULT_END_OF_INPUT) break
            assertTrue(n > 0)
            out.write(buf, 0, n)
        }
        ds.close()
        return out.toByteArray()
    }

    @Test
    fun continuesReadingAllChunksWhenServerCapsRangeSmallerThanRequestedWithTotalSize() {
        val total = ByteArray(1_600_000) { i -> (i * 31 + 7).toByte() }
        val url = "https://rr1.googlevideo.com/videoplayback?id=chunkcap1&itag=140"
        ChunkedReads.mark(url, chunkSizeBytes = 512L * 1024L)

        // Server caps every response at 200 KB even when 512 KB chunk is requested.
        val upstream = CappedChunkFakeDataSource(total, serverCapBytes = 200_000, includeContentRangeTotal = true)
        val ds = ChunkedRangeDataSource(upstream, chunkBytes = 512L * 1024L)

        val actual = readAll(ds, url)
        assertEquals(total.size, actual.size)
        assertArrayEquals(total, actual)
    }

    @Test
    fun continuesReadingAllChunksEvenWithoutContentRangeHeaderUntilEmpty() {
        val total = ByteArray(900_000) { i -> (i * 17 + 3).toByte() }
        val url = "https://rr1.googlevideo.com/videoplayback?id=chunkcap2&itag=251"
        ChunkedReads.mark(url)

        val upstream = CappedChunkFakeDataSource(total, serverCapBytes = 150_000, includeContentRangeTotal = false)
        val ds = ChunkedRangeDataSource(upstream, chunkBytes = 512L * 1024L)

        val actual = readAll(ds, url)
        assertEquals(total.size, actual.size)
        assertArrayEquals(total, actual)
    }

    @Test
    fun chunkedMarksDropOldestOneAtATimeInsteadOfWipingEverything() {
        val keep = "https://example.com/keep-marked"
        ChunkedReads.mark(keep, chunkSizeBytes = 256L * 1024L)
        repeat(100) { i -> ChunkedReads.mark("https://example.com/other-$i") }
        // 101 marks is under the cap: the earliest one must still be there (the old code wiped all marks at 65).
        assertTrue(ChunkedReads.isChunked(keep))
        repeat(200) { i -> ChunkedReads.mark("https://example.com/flood-$i") }
        // Past the cap only the oldest fall out; the newest are always kept.
        assertTrue(ChunkedReads.isChunked("https://example.com/flood-199"))
    }

    /** Refuses (403) any URL containing "stale"; otherwise serves [payload] like a capped server. */
    private class RejectingDataSource(private val payload: ByteArray) : DataSource {
        private var inner = CappedChunkFakeDataSource(payload, 300_000, true)
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun open(dataSpec: DataSpec): Long {
            if (dataSpec.uri.toString().contains("stale")) {
                throw androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(
                    403, "Forbidden", null, emptyMap(), dataSpec, ByteArray(0)
                )
            }
            inner = CappedChunkFakeDataSource(payload, 300_000, true)
            return inner.open(dataSpec)
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int) = inner.read(buffer, offset, length)
        override fun getUri(): Uri? = inner.uri
        override fun getResponseHeaders() = inner.responseHeaders
        override fun close() = inner.close()
    }

    @Test
    fun refusedChunkIsRetriedInPlaceOnTheReplacementUrl() {
        val total = ByteArray(700_000) { i -> (i * 13 + 5).toByte() }
        val stale = "https://rr1.googlevideo.com/videoplayback?id=x&itag=140&stale=1"
        val fresh = "https://rr2.googlevideo.com/videoplayback?id=x&itag=140"
        ChunkedReads.mark(stale)
        var refreshes = 0
        val ds = ChunkedRangeDataSource(RejectingDataSource(total), 512L * 1024L) { _ ->
            refreshes++
            ChunkedRangeDataSource.Replacement(Uri.parse(fresh))
        }
        assertArrayEquals(total, readAll(ds, stale))
        assertEquals(1, refreshes)
    }

    @Test(expected = androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException::class)
    fun refusedChunkWithoutReplacementIsAnErrorNotAnEnd() {
        val stale = "https://rr1.googlevideo.com/videoplayback?id=y&itag=140&stale=1"
        ChunkedReads.mark(stale)
        readAll(ChunkedRangeDataSource(RejectingDataSource(ByteArray(10)), 512L * 1024L), stale)
    }

    /** A server that can fail on demand: [failOpen] per open, one dropped connection after [dropAfterBytes], a shifted Content-Range. */
    private class ScriptedDataSource(
        private val payload: ByteArray,
        private val cap: Int = Int.MAX_VALUE,
        private val sendTotal: Boolean = true,
        private val rangeShift: Long = 0L,
        private val dropAfterBytes: Int = -1,
        private val failOpen: (Int) -> java.io.IOException? = { null }
    ) : DataSource {
        var opens = 0
        private var served = 0
        private var dropped = false
        private var pos = 0
        private var limit = 0
        private var headers: Map<String, List<String>> = emptyMap()
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun open(dataSpec: DataSpec): Long {
            failOpen(++opens)?.let { throw it }
            val start = dataSpec.position.toInt()
            if (start >= payload.size) {
                throw androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(
                    416, "Range Not Satisfiable", null, mapOf("Content-Range" to listOf("bytes */${payload.size}")), dataSpec, ByteArray(0)
                )
            }
            val len = minOf(if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length.toInt() else Int.MAX_VALUE, cap, payload.size - start)
            pos = start; limit = start + len
            headers = mapOf("Content-Range" to listOf("bytes ${start + rangeShift}-${limit - 1}/${if (sendTotal) payload.size.toString() else "*"}"))
            return len.toLong()
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (dropAfterBytes >= 0 && !dropped && served >= dropAfterBytes) { dropped = true; throw java.net.SocketException("Connection reset") }
            val rem = limit - pos
            if (rem <= 0) return C.RESULT_END_OF_INPUT
            val n = minOf(length, rem, 4096)
            System.arraycopy(payload, pos, buffer, offset, n)
            pos += n; served += n
            return n
        }
        override fun getUri(): Uri? = null
        override fun getResponseHeaders() = headers
        override fun close() = Unit
    }

    private fun data(size: Int) = ByteArray(size) { i -> (i * 7 + 1).toByte() }

    @Test
    fun googlevideoStreamIsBoundedFromTheFirstPlaybackWithoutAnyMark() {
        val total = data(900_000)
        val url = "https://rr3---sn-x.googlevideo.com/videoplayback?id=first1&itag=251&expire=1"
        // An unbounded read would stop at the server cap (200 KB) and the song would be cut short.
        val ds = ChunkedRangeDataSource(CappedChunkFakeDataSource(total, 200_000, true), 512L * 1024L)
        assertArrayEquals(total, readAll(ds, url))
    }

    @Test
    fun onlyOpenEndedGooglevideoMediaIsAutoBounded() {
        assertTrue(ChunkedReads.isThrottledMedia("https://rr1.googlevideo.com/videoplayback?id=a&itag=140"))
        assertTrue(!ChunkedReads.isThrottledMedia("https://rr1.googlevideo.com/videoplayback?id=a&itag=140&range=0-999"))
        assertTrue(!ChunkedReads.isThrottledMedia("https://rr1.googlevideo.com/videoplayback?id=a&live=1"))
        assertTrue(!ChunkedReads.isThrottledMedia("https://manifest.googlevideo.com/api/manifest/dash/id/a"))
        assertTrue(!ChunkedReads.isThrottledMedia("https://example.com/videoplayback?id=a"))
    }

    @Test
    fun a416BeforeTheKnownEndIsAnErrorNotAnEarlyEnd() {
        val url = "https://rr1.googlevideo.com/videoplayback?id=e416&itag=140&range=0-1"
        ChunkedReads.mark(url)
        val server = ScriptedDataSource(data(700_000), cap = 300_000, failOpen = { n ->
            if (n == 2) androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(416, "x", null, emptyMap(), DataSpec(Uri.parse(url)), ByteArray(0)) else null
        })
        try {
            readAll(ChunkedRangeDataSource(server, 512L * 1024L), url)
            org.junit.Assert.fail("a truncated song must not look like a finished one")
        } catch (e: androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
            assertEquals(416, e.responseCode)
        }
    }

    @Test
    fun a416WithTheTotalAtTheEndOfAFileOfUnknownSizeIsTheEnd() {
        val url = "https://rr1.googlevideo.com/videoplayback?id=e416b&itag=140&range=0-1"
        ChunkedReads.mark(url)
        val total = data(1_024 * 512) // an exact multiple of the chunk size, no total in any Content-Range
        val ds = ChunkedRangeDataSource(ScriptedDataSource(total, sendTotal = false), 512L * 1024L)
        assertArrayEquals(total, readAll(ds, url))
    }

    @Test
    fun aConnectionDroppedMidChunkContinuesFromTheSameByte() {
        val url = "https://rr1.googlevideo.com/videoplayback?id=drop1&itag=140&range=0-1"
        ChunkedReads.mark(url)
        val total = data(600_000)
        val server = ScriptedDataSource(total, dropAfterBytes = 100_000)
        assertArrayEquals(total, readAll(ChunkedRangeDataSource(server, 512L * 1024L), url))
        assertTrue(server.opens >= 2)
    }

    @Test
    fun serverErrorOnAChunkIsRetriedAndStaleBytesAreRefused() {
        val url = "https://rr1.googlevideo.com/videoplayback?id=s5xx&itag=140&range=0-1"
        ChunkedReads.mark(url)
        val total = data(300_000)
        val flaky = ScriptedDataSource(total, failOpen = { n ->
            if (n == 1) androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(503, "x", null, emptyMap(), DataSpec(Uri.parse(url)), ByteArray(0)) else null
        })
        assertArrayEquals(total, readAll(ChunkedRangeDataSource(flaky, 512L * 1024L), url))

        val url2 = "https://rr1.googlevideo.com/videoplayback?id=shift&itag=140&range=0-1"
        ChunkedReads.mark(url2)
        try {
            readAll(ChunkedRangeDataSource(ScriptedDataSource(total, rangeShift = 10), 512L * 1024L), url2)
            org.junit.Assert.fail("misaligned bytes must be refused")
        } catch (e: java.io.IOException) {
            assertTrue(e.message!!.contains("expected"))
        }
    }

    /** BUG-03: a connection cut on the very first open (no byte read yet) gets one local retry instead of failing the load. */
    @Test
    fun droppedConnectionOnTheFirstOpenIsRetriedOnce() {
        val url = "https://rr1.googlevideo.com/videoplayback?id=first0&itag=140&range=0-1"
        ChunkedReads.mark(url)
        val total = data(300_000)
        val flaky = ScriptedDataSource(total, failOpen = { n -> if (n == 1) java.net.SocketException("Connection reset") else null })
        assertArrayEquals(total, readAll(ChunkedRangeDataSource(flaky, 512L * 1024L), url))
        assertTrue(flaky.opens >= 2)
    }

    @Test
    fun repeatedFirstOpenDropsStillFailAfterOneRetry() {
        val url = "https://rr1.googlevideo.com/videoplayback?id=first2&itag=140&range=0-1"
        ChunkedReads.mark(url)
        val dead = ScriptedDataSource(data(1000), failOpen = { java.net.SocketException("Connection reset") })
        try {
            readAll(ChunkedRangeDataSource(dead, 512L * 1024L), url)
            org.junit.Assert.fail("a persistent failure must surface")
        } catch (e: java.io.IOException) {
            assertEquals(2, dead.opens)
        }
    }

    /** Offline (DNS) failures must not be retried locally: the player's retry waits for the network instead. */
    @Test
    fun offlineFailureOnTheFirstOpenFailsAtOnce() {
        val url = "https://rr1.googlevideo.com/videoplayback?id=firstdns&itag=140&range=0-1"
        ChunkedReads.mark(url)
        val offline = ScriptedDataSource(data(1000), failOpen = { java.net.UnknownHostException("no dns") })
        try {
            readAll(ChunkedRangeDataSource(offline, 512L * 1024L), url)
            org.junit.Assert.fail("offline must fail fast")
        } catch (e: java.io.IOException) {
            assertEquals(1, offline.opens)
        }
    }
}
