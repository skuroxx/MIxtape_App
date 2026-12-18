package com.example.data.plugin

import com.example.audio.AudioQualityProfile
import com.example.data.innertube.ResolvedAudioStream
import com.example.player.PlaybackDiagnostics
import com.example.player.StreamHeaderRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Resolves and caches verified playback addresses (direct audio, synthesized DASH MPD,
 * native DASH manifest, or HLS manifest) from registered playback modules via [ModuleManager].
 */
class ModulePlaybackResolver(
    private val moduleManager: ModuleManager
) {
    private data class CacheKey(val videoId: String, val profile: AudioQualityProfile)
    private data class CacheEntry(val generation: Long, val source: ResolvedPlaybackSource)
    private data class InFlightEntry(
        val generation: Long,
        val forceRefresh: Boolean,
        val deferred: CompletableDeferred<Result<ResolvedPlaybackSource>>
    )

    private val streamCache = ConcurrentHashMap<CacheKey, CacheEntry>()
    /**
     * Per-key generation counters. Bounded: idle keys (no cached URL, nothing in flight) are pruned once the registry
     * passes [MAX_GENERATION_KEYS]. Pruning raises [generationFloor] above every counter it drops, and a key without a
     * counter reads as the floor, so a resolve that captured a pruned counter's value always sees a different
     * generation afterwards (it counts as stale) and generations of a key never go backwards.
     */
    private val generationByKey = ConcurrentHashMap<CacheKey, AtomicLong>()
    private val generationFloor = AtomicLong(0L)
    private val generationLock = Any()

    /** Resolves in progress, keyed cleanly with generation stamps so forceRefresh never joins stale flights. */
    private val inFlight = ConcurrentHashMap<CacheKey, InFlightEntry>()

    suspend fun prewarm() {
        moduleManager.initializeAll()
    }

    suspend fun resolvePlaybackStream(
        videoId: String,
        profile: AudioQualityProfile,
        forceRefresh: Boolean = false
    ): Result<ResolvedAudioStream> = withContext(Dispatchers.IO) {
        val startedMs = android.os.SystemClock.elapsedRealtime()
        val key = CacheKey(videoId, profile)
        ensureGenerationState(key)

        // Oldest generation this call is willing to share a resolution with. Every call, forced or not, only joins an
        // in-flight resolve that belongs to the CURRENT generation: invalidate() / invalidateAll() advance the
        // generation, so a resolve started before a network switch can never be joined by a call made after it.
        var minGeneration: Long
        if (forceRefresh) {
            // Forced refresh advances the key generation, drops any cached URL, and refuses to reuse
            // an older in-flight resolution started before this refresh was requested.
            val newGen = bumpGeneration(key)
            streamCache.remove(key)
            inFlight[key]?.let { existing ->
                if (existing.generation < newGen) {
                    inFlight.remove(key, existing)
                }
            }
            minGeneration = newGen
        } else {
            minGeneration = generationOf(key)
        }

        var staleRetries = 0
        while (true) {
            currentCoroutineContext().ensureActive()

            // Cached URL, only if it belongs to the current generation (and is at least as new as this call requires).
            // Checked on every pass so a call that had to retry after a stale resolve picks up the fresh entry a newer
            // resolve has written in the meantime instead of resolving yet again.
            val cached = streamCache[key]
            if (cached != null &&
                cached.generation >= minGeneration &&
                cached.generation == generationOf(key) &&
                isCacheEntryValid(cached.source)
            ) {
                registerHeadersForSource(key.videoId, cached.source)
                PlaybackDiagnostics.recordResolve(android.os.SystemClock.elapsedRealtime() - startedMs)
                return@withContext Result.success(cached.source.toResolvedAudioStream())
            }

            val running = inFlight[key]
            if (running != null && running.generation >= minGeneration && running.generation == generationOf(key)) {
                val shared = running.deferred.await()
                val sharedError = shared.exceptionOrNull()
                if (generationOf(key) != running.generation) {
                    // Invalidated while we waited (network switch, failure report, newer forced refresh). Whatever the
                    // shared resolve produced, success OR failure, was obtained before that and is not handed out: a
                    // stale URL may be bound to the old network, and a stale failure may only be the old network's.
                    if (sharedError !is CancellationException && ++staleRetries > MAX_STALE_RETRIES) {
                        return@withContext staleFailure(videoId)
                    }
                    minGeneration = generationOf(key)
                    continue
                }
                if (shared.isSuccess) {
                    val source = shared.getOrThrow()
                    registerHeadersForSource(key.videoId, source)
                    PlaybackDiagnostics.recordResolve(android.os.SystemClock.elapsedRealtime() - startedMs)
                    return@withContext Result.success(source.toResolvedAudioStream())
                }
                // Waiters share a current-generation failure unless this is a forced refresh or the flight was cancelled.
                if (sharedError !is CancellationException && !forceRefresh) {
                    PlaybackDiagnostics.recordResolve(android.os.SystemClock.elapsedRealtime() - startedMs)
                    return@withContext Result.failure(sharedError ?: IllegalStateException("Resolution failed"))
                }
                // The finished flight may still be registered for an instant (its owner removes it in `finally`): let it
                // go instead of re-joining the same completed deferred in a tight loop.
                inFlight.remove(key, running)
                kotlinx.coroutines.yield()
                continue
            }

            // Always stamp our flight with the generation that is current right now (>= minGeneration).
            val myGen = generationOf(key)
            val mine = InFlightEntry(
                generation = myGen,
                forceRefresh = forceRefresh,
                deferred = CompletableDeferred()
            )
            val placed = inFlight.compute(key) { _, cur ->
                if (cur != null && cur.generation >= myGen) cur else mine
            }
            if (placed !== mine) {
                continue
            }

            var completedResult: Result<ResolvedPlaybackSource>? = null
            try {
                val res = moduleManager.resolveAcrossModules(videoId, profile)
                completedResult = res
                mine.deferred.complete(res)
                // Stale completion: the generation moved on while this resolve ran, so its outcome belongs to the old
                // network. A URL from it is never cached or handed out, and a failure from it is not reported as the
                // answer either: resolve again for the current generation.
                if (generationOf(key) != myGen) {
                    if (++staleRetries > MAX_STALE_RETRIES) return@withContext staleFailure(videoId)
                    minGeneration = generationOf(key)
                    continue
                }
                return@withContext res.map { source ->
                    pruneExpiredCache()
                    val entry = CacheEntry(myGen, source)
                    streamCache[key] = entry
                    // An invalidation can land between the check and the put: take the entry back out again.
                    if (generationOf(key) != myGen) streamCache.remove(key, entry)
                    registerHeadersForSource(key.videoId, source)
                    PlaybackDiagnostics.recordResolve(android.os.SystemClock.elapsedRealtime() - startedMs)
                    source.toResolvedAudioStream()
                }
            } catch (c: CancellationException) {
                mine.deferred.complete(Result.failure(c))
                throw c
            } catch (t: Throwable) {
                val errRes = Result.failure<ResolvedPlaybackSource>(t)
                completedResult = errRes
                mine.deferred.complete(errRes)
                if (generationOf(key) != myGen) {
                    if (++staleRetries > MAX_STALE_RETRIES) return@withContext staleFailure(videoId)
                    minGeneration = generationOf(key)
                    continue
                }
                return@withContext Result.failure(t)
            } finally {
                if (!mine.deferred.isCompleted) {
                    val fallback = completedResult ?: Result.failure(CancellationException("resolve aborted"))
                    mine.deferred.complete(fallback)
                }
                inFlight.remove(key, mine)
            }
        }
        error("Unreachable")
    }

    /** The network kept changing under this call: it gives up instead of handing out an outcome from an old network. */
    private fun staleFailure(videoId: String): Result<ResolvedAudioStream> =
        Result.failure(java.io.IOException("Network changed while resolving $videoId; try again"))

    private fun isCacheEntryValid(source: ResolvedPlaybackSource): Boolean {
        val ageMs = System.currentTimeMillis() - source.resolvedAtMs
        if (ageMs >= MAX_STREAM_CACHE_TTL_MS) return false
        return if (source.mediaStreamUrl.contains("expire=", ignoreCase = true)) {
            com.example.player.AudioCache.isStreamUrlUnexpired(source.mediaStreamUrl)
        } else {
            ageMs < STREAM_CACHE_TTL_MS
        }
    }

    private fun pruneExpiredCache() {
        streamCache.entries.removeIf { !isCacheEntryValid(it.value.source) }
        if (streamCache.size >= MAX_STREAM_CACHE) {
            val oldest = streamCache.entries.sortedBy { it.value.source.resolvedAtMs }.take(streamCache.size - MAX_STREAM_CACHE + 1)
            oldest.forEach { streamCache.remove(it.key, it.value) }
        }
    }

    /** Every key that has a cached URL, a generation counter or a resolve in flight (an in-flight-only key counts too). */
    private fun allKnownKeys(): Set<CacheKey> {
        val keys = HashSet<CacheKey>()
        keys.addAll(streamCache.keys)
        keys.addAll(generationByKey.keys)
        keys.addAll(inFlight.keys)
        return keys
    }

    /** Current generation of [key]; a key without a counter reads as [generationFloor]. */
    private fun generationOf(key: CacheKey): Long = generationByKey[key]?.get() ?: generationFloor.get()

    /** Makes sure [key] has its own counter (pruning idle ones first if the registry is full). */
    private fun ensureGenerationState(key: CacheKey) {
        if (generationByKey.containsKey(key)) return
        synchronized(generationLock) {
            pruneGenerationsLocked()
            generationByKey.computeIfAbsent(key) { AtomicLong(generationFloor.get()) }
        }
    }

    /** Advances [key]'s generation and returns the new value. */
    private fun bumpGeneration(key: CacheKey): Long = synchronized(generationLock) {
        if (!generationByKey.containsKey(key)) pruneGenerationsLocked()
        generationByKey.computeIfAbsent(key) { AtomicLong(generationFloor.get()) }.incrementAndGet()
    }

    private fun pruneGenerationsLocked() {
        if (generationByKey.size <= MAX_GENERATION_KEYS) return
        val it = generationByKey.entries.iterator()
        while (it.hasNext() && generationByKey.size > MAX_GENERATION_KEYS / 2) {
            val e = it.next()
            // Never drop a key somebody is using: a cached URL or a resolve in flight depends on its counter.
            if (streamCache.containsKey(e.key) || inFlight.containsKey(e.key)) continue
            val dropped = e.value.get() + 1
            generationFloor.accumulateAndGet(dropped) { a, b -> if (a > b) a else b }
            it.remove()
        }
    }

    internal fun generationRegistrySizeForTest(): Int = generationByKey.size

    /**
     * Invalidates one key completely: advances its generation (so no resolve started before this call can be joined
     * or cached any more), drops the cached URL, and detaches the resolve currently in flight, if any.
     */
    private fun invalidateKey(key: CacheKey) {
        val newGen = bumpGeneration(key)
        streamCache.remove(key)
        inFlight[key]?.let { existing ->
            if (existing.generation < newGen) inFlight.remove(key, existing)
        }
    }

    fun invalidate(videoId: String) {
        allKnownKeys().filter { it.videoId == videoId }.forEach { invalidateKey(it) }
    }

    /**
     * googlevideo URLs are bound to the IP that resolved them (`ip=`). After a Wi-Fi / mobile / VPN switch every cached
     * URL is dead (403 or throttled), so the whole cache goes, and so does every resolve still running: those were
     * started on the old network, so they are neither joined by later calls nor allowed to write the cache.
     */
    fun invalidateAll() {
        allKnownKeys().forEach { invalidateKey(it) }
        streamCache.clear()
    }

    fun reportModuleFailure(videoId: String, moduleId: String) {
        moduleManager.markModuleFailed(videoId, moduleId)
    }

    private fun registerHeadersForSource(videoId: String, source: ResolvedPlaybackSource) {
        // Register canonical cache identity & per-stream headers without overriding the currently playing active headers.
        val canonicalKey = com.example.player.AudioCache.registerStreamIdentity(
            videoId = videoId,
            url = source.mediaStreamUrl,
            itag = source.candidate.itag,
            contentLengthBytes = source.candidate.contentLengthBytes
        )
        // The player opens playbackUri, the warmer opens mediaStreamUrl: one stream, one cache entry.
        com.example.player.AudioCache.registerPlaybackAlias(
            canonicalKey, source.mediaStreamUrl, source.playbackUri, source.transport.label()
        )
        StreamHeaderRegistry.register(source.mediaStreamUrl, source.headers, setAsActive = false)
        if (source.playbackUri != source.mediaStreamUrl) {
            StreamHeaderRegistry.register(source.playbackUri, source.headers, setAsActive = false)
        }
        if (source.useRangeChunks) {
            com.example.player.ChunkedReads.mark(
                source.mediaStreamUrl,
                source.playbackUri,
                chunkSizeBytes = source.rangeChunkSizeBytes
            )
        }
    }

    private fun StreamTransportKind.label(): String = when (this) {
        StreamTransportKind.DASH_SYNTHETIC -> "DASH"
        StreamTransportKind.DASH_MANIFEST -> "MPD"
        StreamTransportKind.HLS_MANIFEST -> "HLS"
        StreamTransportKind.DIRECT_AUDIO -> "DIRECT"
        StreamTransportKind.PROGRESSIVE_MUXED -> "PROGRESSIVE"
    }

    private fun ResolvedPlaybackSource.toResolvedAudioStream(): ResolvedAudioStream {
        return ResolvedAudioStream(
            url = playbackUri,
            mediaStreamUrl = mediaStreamUrl,
            candidate = candidate,
            headers = headers,
            clientName = clientName,
            mimeTypeOverride = mimeTypeOverride,
            transportLabel = transport.label(),
            profileId = profileId,
            moduleId = moduleId,
            useRangeChunks = useRangeChunks,
            rangeChunkSizeBytes = rangeChunkSizeBytes
        )
    }

    companion object {
        // Keep cached stream URLs well below YouTube's ~6-hour signature expiry
        private const val STREAM_CACHE_TTL_MS = 20 * 60 * 1000L
        private const val MAX_STREAM_CACHE_TTL_MS = 2 * 60 * 60 * 1000L
        private const val MAX_STREAM_CACHE = 48
        /** How many times a resolve that finished stale (invalidated mid-flight) is redone before giving up on freshness. */
        private const val MAX_STALE_RETRIES = 3
        /** Idle generation counters are pruned (down to half) once the registry grows past this. */
        private const val MAX_GENERATION_KEYS = 512
    }
}
