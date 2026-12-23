package com.example.data.atmos

import com.example.audio.StreamFormatCandidate
import com.example.data.innertube.ResolvedAudioStream
import com.example.security.SafeLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Mixtape Atmos Provider: finds a genuine Dolby Atmos version of a track and hands back playable stream information.
 *
 *   track id --> GET {addon}/stream/{id}?quality=atmos&atmos=auto --> [AtmosResponseParser] (genuine?)
 *            --> GET manifest --> [AtmosManifestCheck] (really E-AC-3?) --> [ResolvedAudioStream] (DASH manifest)
 *
 * It sits NEXT TO the module pipeline, not inside it: the module chain (InnerTubeX, PipePipe) resolves one best stream
 * per song and races/hedges across modules, which is the wrong shape for an optional upgrade that most tracks do not
 * have. The repository asks this provider first (only when the user turned Atmos on and the device can play it) and
 * falls straight through to the normal pipeline on null, so a missing, slow or broken addon can never stop a song.
 *
 * Every failure mode answers null: no config, bad id, HTTP error, not genuine Atmos, manifest check failed, timeout,
 * or a stream that already failed to play on this device.
 */
class AtmosProvider(
    private val client: OkHttpClient = defaultClient(),
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {

    private sealed class Entry {
        abstract val atMs: Long
        abstract val ttlMs: Long
        class Hit(val info: AtmosStreamInfo, override val atMs: Long) : Entry() { override val ttlMs = HIT_TTL_MS }
        class Miss(val reason: String, override val atMs: Long, override val ttlMs: Long) : Entry()
    }

    private val lock = Any()
    private val cache = object : LinkedHashMap<String, Entry>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean = size > MAX_ENTRIES
    }
    /** videoId -> when it was blocked: Atmos failed to play for this track on this device. */
    private val blocked = HashMap<String, Long>()
    /** videoId -> (strikes, last strike at): soft failures (expired URL, stall) get one retry before blocking. */
    private val strikes = HashMap<String, Pair<Int, Long>>()

    /**
     * One shared fetch per key. It runs on [fetchScope], not on the first caller's coroutine, so that caller being
     * cancelled (a skip, a new resolve) does not abort the fetch for everyone waiting on it. The fetch is cancelled
     * only when its last waiter leaves. Guarded by [lock].
     */
    private class Flight(val deferred: Deferred<Entry>) { var waiters = 0 }
    private val inFlight = HashMap<String, Flight>()
    private val fetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * @return the Atmos stream for [videoId], or null when there is none (or it must not be used). Never throws except
     * for cancellation.
     */
    suspend fun resolve(videoId: String, config: AtmosConfig, forceRefresh: Boolean = false): ResolvedAudioStream? {
        if (!VIDEO_ID.matches(videoId)) return null
        val key = cacheKey(config, videoId)
        if (isBlocked(videoId)) return null

        if (forceRefresh) synchronized(lock) { cache.remove(key) }
        val cached = synchronized(lock) { cache[key]?.takeIf { nowMs() - it.atMs < it.ttlMs } }
        if (cached != null) return (cached as? Entry.Hit)?.let { toStream(videoId, it.info) }
        val entry = joinFetch(key, videoId, config)
        return (entry as? Entry.Hit)?.let { toStream(videoId, it.info) }
    }

    /** Joins the in-flight fetch for [key], starting it when there is none. Cancelling the caller only leaves the flight. */
    private suspend fun joinFetch(key: String, videoId: String, config: AtmosConfig): Entry {
        val flight = synchronized(lock) {
            val f = inFlight.getOrPut(key) {
                val created = Flight(fetchScope.async(start = CoroutineStart.LAZY) {
                    val entry = try {
                        fetch(videoId, config)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        // Unexpected: treat like an unreachable addon for a short while so a broken service is not hammered.
                        Entry.Miss("unexpected: ${t.javaClass.simpleName}", nowMs(), UNREACHABLE_TTL_MS)
                    }
                    synchronized(lock) { cache[key] = entry }
                    entry
                })
                // A finished flight must not linger: a later forceRefresh would otherwise join its stale answer.
                created.deferred.invokeOnCompletion { synchronized(lock) { if (inFlight[key] === created) inFlight.remove(key) } }
                created
            }
            f.waiters++
            f
        }
        flight.deferred.start()
        try {
            return flight.deferred.await()
        } finally {
            synchronized(lock) {
                flight.waiters--
                if (flight.waiters == 0) {
                    if (inFlight[key] === flight) inFlight.remove(key)
                    flight.deferred.cancel()   // nobody wants it any more; no-op when it already finished
                }
            }
        }
    }

    /**
     * An Atmos stream failed to play. [hard] = the device cannot decode / render it (decoder or audio-track failure,
     * unsupported format): stop offering Atmos for this track. Otherwise (expired URL, stall) the cached answer is
     * dropped so the next resolve asks the addon again, and a second soft failure blocks it too.
     */
    fun reportFailure(videoId: String, hard: Boolean) {
        val now = nowMs()
        synchronized(lock) {
            cache.keys.removeAll { it.endsWith("|$videoId") }
            if (hard) {
                blocked[videoId] = now
            } else {
                val prev = strikes[videoId]?.takeIf { now - it.second < STRIKE_WINDOW_MS }?.first ?: 0
                if (prev + 1 >= 2) blocked[videoId] = now else strikes[videoId] = (prev + 1) to now
            }
            if (blocked.size > MAX_ENTRIES) blocked.entries.minByOrNull { it.value }?.let { blocked.remove(it.key) }
            if (strikes.size > MAX_ENTRIES) strikes.clear()
        }
        SafeLog.w(TAG, "Atmos stream failed (hard=$hard); ${if (isBlocked(videoId)) "blocked for this track" else "will ask the addon again"}")
    }

    /** The device switched network: cached answers may point at URLs bound to the old one. Blocks are kept. */
    fun invalidateAll() = synchronized(lock) { cache.clear() }

    /** Settings changed (addon URL / switch): old answers belong to the old setup. Blocks are kept, they are about the device. */
    fun reset() = synchronized(lock) { cache.clear(); strikes.clear() }

    fun isBlocked(videoId: String): Boolean = synchronized(lock) {
        val at = blocked[videoId] ?: return false
        if (nowMs() - at >= BLOCK_TTL_MS) { blocked.remove(videoId); false } else true
    }

    // ---- network ----

    private suspend fun fetch(videoId: String, config: AtmosConfig): Entry {
        val url = config.baseUrl.newBuilder()
            .addPathSegment("stream")
            .addPathSegment(videoId)
            .addQueryParameter("quality", "atmos")
            .addQueryParameter("atmos", "auto")
            .build()
        val request = Request.Builder().url(url).get().header("Accept", "application/json").build()
        val body: String = try {
            client.newCall(request).await().use { resp ->
                when {
                    resp.code == 404 || resp.code == 204 -> return Entry.Miss("addon has no stream", nowMs(), MISS_TTL_MS)
                    !resp.isSuccessful -> return Entry.Miss("addon HTTP ${resp.code}", nowMs(), UNREACHABLE_TTL_MS)
                    else -> resp.peekBody(MAX_JSON_BYTES).string()
                }
            }
        } catch (e: IOException) {
            return Entry.Miss("addon unreachable", nowMs(), UNREACHABLE_TTL_MS)
        }

        val info = when (val parsed = AtmosResponseParser.parse(body)) {
            is AtmosParseResult.Genuine -> parsed.info
            is AtmosParseResult.NotAtmos -> return Entry.Miss(parsed.reason, nowMs(), MISS_TTL_MS)
            is AtmosParseResult.Invalid -> return Entry.Miss(parsed.reason, nowMs(), UNREACHABLE_TTL_MS)
        }

        // The JSON says Atmos; make sure the manifest really is E-AC-3 before ExoPlayer is pointed at it.
        val manifestRequest = Request.Builder().url(info.manifestUrl).get().build()
        val mpd: String = try {
            client.newCall(manifestRequest).await().use { resp ->
                if (!resp.isSuccessful) return Entry.Miss("manifest HTTP ${resp.code}", nowMs(), UNREACHABLE_TTL_MS)
                resp.peekBody(MAX_MPD_BYTES).string()
            }
        } catch (e: IOException) {
            return Entry.Miss("manifest unreachable", nowMs(), UNREACHABLE_TTL_MS)
        }
        val verdict = AtmosManifestCheck.check(mpd)
        if (!verdict.ok) return Entry.Miss(verdict.reason ?: "manifest is not E-AC-3", nowMs(), MISS_TTL_MS)
        return Entry.Hit(info, nowMs())
    }

    private fun toStream(videoId: String, info: AtmosStreamInfo): ResolvedAudioStream {
        val candidate = StreamFormatCandidate(
            info.manifestUrl,
            /* itag = */ 0,
            MIME_EAC3_JOC,
            info.bitrateBps,
            info.sampleRateHz,
            /* loudnessDb = */ null,
            /* contentLengthBytes = */ 0L,
            /* approxDurationMs = */ 0L
        )
        return ResolvedAudioStream(
            url = info.manifestUrl,
            mediaStreamUrl = info.manifestUrl,
            candidate = candidate,
            headers = emptyMap(),
            clientName = CLIENT_NAME,
            mimeTypeOverride = MIME_DASH,
            transportLabel = "MPD",
            profileId = null,
            moduleId = MODULE_ID
        )
    }

    private fun cacheKey(config: AtmosConfig, videoId: String) = "${config.baseUrl}|$videoId"

    companion object {
        /** [ResolvedAudioStream.moduleId] of every stream this provider produced. */
        const val MODULE_ID = "mixtape_atmos"
        const val CLIENT_NAME = "Mixtape Atmos"
        const val MIME_DASH = "application/dash+xml"
        /** MIME of the audio inside the stream (what the badge and the pipeline sheet read). */
        const val MIME_EAC3_JOC = "audio/eac3-joc"

        private const val TAG = "AtmosProvider"
        private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{1,64}$")
        private const val MAX_ENTRIES = 64
        private const val MAX_JSON_BYTES = 64L * 1024
        private const val MAX_MPD_BYTES = 512L * 1024
        private const val HIT_TTL_MS = 15 * 60_000L
        /** "No Atmos for this track": asked again after this long (the catalogue changes slowly). */
        private const val MISS_TTL_MS = 10 * 60_000L
        /** Addon down / slow: do not ask again for every track for a short while. */
        private const val UNREACHABLE_TTL_MS = 45_000L
        private const val BLOCK_TTL_MS = 6 * 60 * 60_000L
        private const val STRIKE_WINDOW_MS = 10 * 60_000L

        /** Short timeouts: the addon is an optional upgrade and must never hold a song back. */
        fun defaultClient(): OkHttpClient = com.example.net.NetworkResilience.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }
}

/** Suspends until the response arrives; cancelling the coroutine cancels the call. */
private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isCancelled) { response.close(); return }
            cont.resume(response)
        }
    })
}
