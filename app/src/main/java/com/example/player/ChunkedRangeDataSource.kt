package com.example.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException

/**
 * URLs that must be read in small bounded pieces. Only the RETRY after a stall / player error is marked, so normal
 * playback keeps its single streaming request and is not affected at all.
 */
object ChunkedReads {
    // Bounded LRU: the oldest marks fall out one at a time. A wholesale clear would also drop the mark of the stream
    // that is being retried right now, silently turning chunked mode off in the middle of playback.
    private val chunkSizeByUrl: MutableMap<String, Long> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Long>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean = size > MAX_MARKED_URLS
        }
    )

    fun mark(vararg url: String, chunkSizeBytes: Long = 0L) {
        val safeChunk = if (chunkSizeBytes > 0L) chunkSizeBytes.coerceIn(MIN_CHUNK_BYTES, MAX_CHUNK_BYTES) else 0L
        url.filter { it.isNotBlank() }.forEach { chunkSizeByUrl[it] = safeChunk }
    }

    fun isChunked(url: String): Boolean = chunkSizeByUrl.containsKey(url) || isThrottledMedia(url)

    /**
     * googlevideo media is throttled or cut when read as one open-ended request, so it is always read in bounded
     * pieces, first playback included. URLs that already carry a `range=` slice and live streams are left alone.
     */
    internal fun isThrottledMedia(url: String): Boolean {
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        val host = u.host ?: return false
        val query = u.rawQuery.orEmpty()
        return (host == "googlevideo.com" || host.endsWith(".googlevideo.com")) && u.path == "/videoplayback" &&
            query.split('&').none { it.startsWith("range=") || it == "live=1" }
    }

    fun chunkSizeFor(url: String, fallback: Long): Long =
        chunkSizeByUrl[url]?.takeIf { it > 0L } ?: fallback

    private const val MAX_MARKED_URLS = 128
    private const val MIN_CHUNK_BYTES = 128L * 1024L
    private const val MAX_CHUNK_BYTES = 1024L * 1024L
}

/**
 * Turns one long-lived request into consecutive bounded `Range` requests of [chunkBytes] (ported from LastWave).
 *
 * Why: a stream that stalls mid-song (and then loops through re-resolves) is often a single open-ended request that the
 * server throttles or cuts after a while. Every chunk is a fresh request, so a throttled connection is never carried
 * for the whole song.
 *
 * End of input is reported only at the real end of the file (requested length, total from `Content-Range`, or a 416 on
 * an open-ended read). A failed chunk is thrown, never reported as the end: that made ExoPlayer think the song was
 * over and skip to the next one halfway through.
 *
 * When [refresher] is set, a chunk refused with 403/410 is retried in place on a fresh URL for the SAME file (same
 * itag and byte length, so offsets stay valid): the loader runs ahead of the playhead, so playback sees no error.
 * Streams not marked in [ChunkedReads] pass straight through to [upstream].
 */
@UnstableApi
internal class ChunkedRangeDataSource(
    private val upstream: DataSource,
    private val chunkBytes: Long = DEFAULT_CHUNK_BYTES,
    private val refresher: StreamRefresher? = null
) : DataSource {

    /** Replacement location for a refused URL, or null when there is none. */
    fun interface StreamRefresher {
        fun refresh(failedUri: Uri): Replacement?
    }

    class Replacement(val uri: Uri, val requestHeaders: Map<String, String> = emptyMap())

    private var template: DataSpec? = null
    private var chunking = false
    private var chunkOpen = false
    private var nextPosition = 0L
    private var endPosition = UNSET            // absolute, exclusive; UNSET while the total size is unknown
    private var chunkRemaining = 0L
    private var bytesReadTotal = 0L
    private var requestedLength = UNSET
    private var activeChunkBytes = chunkBytes
    private var refreshesThisOpen = 0
    private var readRetries = 0

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val uriStr = dataSpec.uri.toString()
        chunking = ChunkedReads.isChunked(uriStr)
        if (!chunking) return upstream.open(dataSpec)

        closeChunk()
        activeChunkBytes = ChunkedReads.chunkSizeFor(uriStr, chunkBytes)
        template = dataSpec
        nextPosition = dataSpec.position
        requestedLength = dataSpec.length
        bytesReadTotal = 0L
        refreshesThisOpen = 0
        readRetries = 0
        endPosition = if (dataSpec.length != UNSET) dataSpec.position + dataSpec.length else UNSET
        if (endPosition != UNSET && nextPosition >= endPosition) return 0L
        openNextChunk()                          // fails like a normal open() would
        return when {
            requestedLength != UNSET -> requestedLength
            endPosition != UNSET -> (endPosition - dataSpec.position).coerceAtLeast(0L)
            else -> UNSET
        }
    }

    private fun atEnd() = endPosition != UNSET && nextPosition >= endPosition

    private fun openNextChunk() {
        closeChunk()
        val spec = template ?: throw IllegalStateException("chunked read not opened")
        if (atEnd()) return
        val len = if (endPosition != UNSET) minOf(activeChunkBytes, endPosition - nextPosition) else activeChunkBytes
        val opened = openChunkRefreshingOnRejection(spec.buildUpon().setPosition(nextPosition).setLength(len).build())
        chunkRemaining = if (opened != UNSET) opened else len
        // Bytes that start somewhere else than asked would corrupt the song silently.
        parseRangeStart(upstream.responseHeaders)?.let {
            if (it != nextPosition) { closeChunk(); throw IOException("Server sent bytes from $it, expected $nextPosition") }
        }
        if (endPosition == UNSET) parseTotalSize(upstream.responseHeaders)?.let { endPosition = it }
    }

    /** Opens [chunkSpec]; on 403/410 swaps in a fresh URL for the same file (max [MAX_REFRESHES_PER_OPEN]) and re-requests. */
    private fun openChunkRefreshingOnRejection(chunkSpec: DataSpec): Long {
        var spec = chunkSpec
        var transientRetries = 0
        while (true) {
            try {
                chunkOpen = true
                return upstream.open(spec)
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                closeChunk()
                if ((e.responseCode == 429 || e.responseCode in 500..599) && transientRetries < MAX_TRANSIENT_RETRIES) {
                    backoff(++transientRetries, e); continue
                }
                val refreshable = e.responseCode == 403 || e.responseCode == 410
                val active = refresher
                if (!refreshable || active == null || refreshesThisOpen >= MAX_REFRESHES_PER_OPEN) throw e
                refreshesThisOpen++
                val replacement = runCatching { active.refresh(spec.uri) }.getOrNull() ?: throw e
                spec = spec.buildUpon().setUri(replacement.uri)
                    .setHttpRequestHeaders(spec.httpRequestHeaders + replacement.requestHeaders).build()
                // Later chunks of this open continue on the new URL.
                template = template?.buildUpon()?.setUri(replacement.uri)?.setHttpRequestHeaders(spec.httpRequestHeaders)?.build()
            } catch (e: IOException) {
                closeChunk()
                // One quick retry for a dropped connection. Before any byte flowed, only a connection that was cut
                // (reset / timeout) is retried here, which saves a full re-resolve for a blip on the very first open or
                // seek. A DNS / no-route failure means offline: fail at once and let the player's retry wait for the network.
                if (transientRetries >= 1) throw e
                if (bytesReadTotal <= 0L && !(droppedConnection(e) && !looksOffline(e))) throw e
                backoff(++transientRetries, e)
            }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!chunking) return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        // A chunk that opens but yields nothing twice in a row is the end (size unknown) or a broken response.
        var emptyChunks = 0
        while (true) {
            if (template == null || atEnd() || (requestedLength != UNSET && bytesReadTotal >= requestedLength)) {
                return C.RESULT_END_OF_INPUT
            }
            if (!chunkOpen || chunkRemaining <= 0L) {
                try {
                    openNextChunk()
                } catch (e: HttpDataSource.InvalidResponseCodeException) {
                    // 416 = asked past the end. That is a normal end only when the size says so (`Content-Range: bytes */N`
                    // on the 416, or the total we already learned) or, with no size at all, for an open-ended read.
                    // A 416 before a known end is a broken response and must not end the song early.
                    val knownEnd = if (endPosition != UNSET) endPosition else parseUnsatisfiedTotal(e.headerFields)
                    val atTheEnd = if (knownEnd != null) nextPosition >= knownEnd else requestedLength == UNSET
                    if (e.responseCode == 416 && atTheEnd) return C.RESULT_END_OF_INPUT
                    throw e
                }
                if (!chunkOpen || chunkRemaining <= 0L) return C.RESULT_END_OF_INPUT
            }
            val n = try {
                upstream.read(buffer, offset, minOf(length.toLong(), chunkRemaining).toInt())
            } catch (e: IOException) {
                // Network switched / connection dropped mid-chunk: carry on from the byte we have on a fresh connection.
                if (e is HttpDataSource.InvalidResponseCodeException || !droppedConnection(e) || readRetries >= MAX_TRANSIENT_RETRIES) throw e
                backoff(++readRetries, e)
                closeChunk()
                continue
            }
            if (n > 0) {
                readRetries = 0
                nextPosition += n
                bytesReadTotal += n
                chunkRemaining -= n
                return n
            }
            if (n != C.RESULT_END_OF_INPUT) return n
            // Chunk closed early (connection dropped / server cap) or exactly at its end: continue from the byte we have.
            chunkRemaining = 0L
            closeChunk()
            if (++emptyChunks >= 2) {
                if (endPosition == UNSET) return C.RESULT_END_OF_INPUT
                throw IOException("Stream ended at byte $nextPosition before its declared length")
            }
        }
    }

    private fun closeChunk() {
        if (!chunkOpen) return
        chunkOpen = false
        chunkRemaining = 0L
        runCatching { upstream.close() }
    }

    override fun getUri() = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        try {
            upstream.close()
        } finally {
            chunkOpen = false
            chunking = false
            template = null
        }
    }

    private fun droppedConnection(e: IOException): Boolean =
        generateSequence<Throwable>(e) { it.cause }.any { it is java.net.SocketException || (it is IOException && com.example.net.NetworkResilience.isRetryable(it)) }

    private fun looksOffline(e: IOException): Boolean =
        generateSequence<Throwable>(e) { it.cause }.any { it is java.net.UnknownHostException || it is java.net.NoRouteToHostException }

    /** Short pause before a retry; a cancelled load (interrupt) stops retrying at once. */
    private fun backoff(attempt: Int, cause: IOException) {
        try { Thread.sleep(300L * attempt) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); throw cause }
    }

    /** `Content-Range: bytes 0-1048575/2151417` -> 0, or null when absent. */
    private fun parseRangeStart(headers: Map<String, List<String>>): Long? =
        contentRange(headers)?.removePrefix("bytes")?.trim()?.substringBefore('-')?.toLongOrNull()

    /** The total from a 416's Content-Range, which reads "bytes", a star, a slash and the size (2151417 here). */
    private fun parseUnsatisfiedTotal(headers: Map<String, List<String>>): Long? =
        contentRange(headers)?.takeIf { it.trim().startsWith("bytes */") }?.substringAfterLast('/')?.trim()?.toLongOrNull()

    private fun contentRange(headers: Map<String, List<String>>): String? =
        headers.entries.firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }?.value?.firstOrNull()

    /** `Content-Range: bytes 0-1048575/2151417` -> 2151417, or null when absent / `*`. */
    private fun parseTotalSize(headers: Map<String, List<String>>): Long? {
        val value = headers.entries.firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
            ?.value?.firstOrNull() ?: return null
        return value.substringAfterLast('/', "").trim().toLongOrNull()
    }

    private companion object {
        const val UNSET = -1L                    // == C.LENGTH_UNSET
        const val DEFAULT_CHUNK_BYTES = 512L * 1024L
        const val MAX_REFRESHES_PER_OPEN = 2
        const val MAX_TRANSIENT_RETRIES = 2
    }
}
