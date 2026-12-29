package com.example.data.fallback

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * "Tiered search and ranked fallback" for tracks that the strict YouTube Music catalogue reports as
 * unavailable (or returns no streams for), although a copy exists on regular YouTube.
 *
 * Deliberately knows nothing about streams or the player: it is handed
 *  - [searchVideos]: a regular (non-Music) YouTube search, and
 *  - a `resolveById` lambda per call: the app's EXISTING stream pipeline (same InnerTubeX / IOS / VisionOS
 *    client logic, header registration, HTTP probe), so a fallback stream is played exactly like a normal one.
 *
 * Never throws (except cancellation): every failure is returned as `Result.failure(TrackUnavailableException)`
 * so the caller can skip to the next track.
 */
class FallbackStreamResolver(
    private val searchVideos: suspend (query: String) -> List<FallbackCandidate>,
    private val maxCandidatesToTry: Int = 3,
    private val timeoutMs: Long = 25_000L,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
    /**
     * Called when a resolve fails with HTTP 403 (stale poToken / attestation). Expected to invalidate the
     * session and mint a fresh PoTokenBundle; the failed resolve is then retried exactly once.
     */
    private val onForbidden: (suspend () -> Unit)? = null
) {
    private data class Substitute(val videoId: String, val expiresAtMs: Long)

    private val substitutes = object : LinkedHashMap<String, Substitute>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Substitute>?) = size > MAX_CACHE
    }
    private val noMatchUntil = ConcurrentHashMap<String, Long>()

    /** Replacements that resolved but then stalled / errored while playing: never picked again for that track. */
    private val badSubstitutes = ConcurrentHashMap<String, Set<String>>()

    /**
     * Call when the stream of the current substitute for [videoId] failed during playback.
     * @return the substitute that was dropped, or null if none was active.
     */
    fun markSubstituteFailed(videoId: String): String? {
        val alt = cachedSubstitute(videoId) ?: return null
        forget(videoId)
        if (badSubstitutes.size > MAX_CACHE) badSubstitutes.clear()
        badSubstitutes.merge(videoId, setOf(alt)) { a, b -> a + b }
        noMatchUntil.remove(videoId)
        return alt
    }
    private val locks = ConcurrentHashMap<String, Mutex>()

    /** A previously found replacement for [videoId], if still fresh (lets callers skip the doomed first attempt). */
    fun cachedSubstitute(videoId: String): String? = synchronized(substitutes) {
        val hit = substitutes[videoId] ?: return null
        if (hit.expiresAtMs <= clock()) { substitutes.remove(videoId); null } else hit.videoId
    }

    fun forget(videoId: String) {
        synchronized(substitutes) { substitutes.remove(videoId) }
    }

    /** Runs [block]; on a 403 failure calls [onForbidden] and retries once. Tokens/URLs are never logged. */
    suspend fun <T : Any> withForbiddenRetry(block: suspend () -> Result<T>): Result<T> {
        val first = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        val hook = onForbidden
        if (first.isSuccess || hook == null || !isForbidden(first.exceptionOrNull())) return first
        log("HTTP 403 while resolving; refreshing poToken session and retrying once")
        try {
            hook()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("poToken refresh failed: ${com.example.security.Redactor.throwable(e)}")
        }
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun <T : Any> resolve(
        request: FallbackRequest,
        resolveById: suspend (videoId: String) -> Result<T>
    ): Result<T> {
        val guarded: suspend (String) -> Result<T> = { id -> withForbiddenRetry { resolveById(id) } }
        val key = request.videoId
        if ((noMatchUntil[key] ?: 0L) > clock()) {
            return Result.failure(TrackUnavailableException("No alternative found for \"${request.title}\"."))
        }
        val lock = locks.computeIfAbsent(key) { Mutex() }
        try {
            return lock.withLock {
                // A parallel caller (usually the next-track prefetch) may have just finished the same work.
                cachedSubstitute(key)?.let { alt ->
                    guarded(alt).onSuccess { return@withLock Result.success(it) }
                    forget(key)
                }
                val outcome = withTimeoutOrNull(timeoutMs) { searchRankResolve(request, guarded) }
                outcome ?: Result.failure(TrackUnavailableException("Fallback search timed out for \"${request.title}\"."))
            }
        } finally {
            if (locks.size > MAX_CACHE) locks.clear()
        }
    }

    private suspend fun <T : Any> searchRankResolve(
        request: FallbackRequest,
        resolveById: suspend (String) -> Result<T>
    ): Result<T> {
        val queries = buildQueries(request)
        var searchedOk = false
        var lastError: Throwable? = null

        for (query in queries) {
            val found = try {
                searchVideos(query).also { searchedOk = true }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                log("fallback search failed for ${request.videoId}: ${e.message}")
                continue
            }

            val bad = badSubstitutes[request.videoId].orEmpty()
            val ranked = FallbackRanker.rank(
                wantedTitle = request.title,
                wantedArtist = request.artist,
                wantedDurationSec = request.durationSec,
                candidates = found.filter { it.videoId !in bad },
                excludeVideoId = request.videoId
            ).take(maxCandidatesToTry)
            log("fallback query for ${request.videoId}: ${found.size} results, ${ranked.size} acceptable")

            for (scored in ranked) {
                val c = scored.candidate
                val attempt = try {
                    resolveById(c.videoId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
                if (attempt.isSuccess) {
                    log("fallback ${request.videoId} -> ${c.videoId} (score ${scored.score})")
                    synchronized(substitutes) { substitutes[request.videoId] = Substitute(c.videoId, clock() + SUBSTITUTE_TTL_MS) }
                    return attempt
                }
                lastError = attempt.exceptionOrNull() ?: lastError
            }
        }

        // Only remember "nothing found" when the search itself worked; a network blip must not blacklist a song.
        if (searchedOk) noMatchUntil[request.videoId] = clock() + NO_MATCH_TTL_MS
        return Result.failure(
            TrackUnavailableException("\"${request.title}\" is unavailable and no alternative was found.", lastError)
        )
    }

    private fun buildQueries(r: FallbackRequest): List<String> {
        val title = FallbackRanker.stripDecorations(r.title)
        val artist = FallbackRanker.primaryArtist(r.artist)
        // Prefer studio audio uploads over music videos so fallback playback stays synced with lyrics.
        return listOf("$artist $title audio".trim(), "$artist $title".trim()).distinct().filter { it.isNotBlank() }
    }

    private companion object {
        private val HTTP_403 = Regex("""\b403\b""")

        /** True when [t] (or a cause) is an HTTP 403 / Forbidden failure. */
        fun isForbidden(t: Throwable?): Boolean {
            var cur = t
            var depth = 0
            while (cur != null && depth++ < 6) {
                if (cur is HttpForbiddenException) return true
                val msg = cur.message
                if (msg != null && (HTTP_403.containsMatchIn(msg) || msg.contains("Forbidden", ignoreCase = true))) return true
                cur = cur.cause
            }
            return false
        }

        const val MAX_CACHE = 300
        const val SUBSTITUTE_TTL_MS = 6 * 60 * 60_000L
        const val NO_MATCH_TTL_MS = 2 * 60_000L
    }
}

/** Explicit 403 marker for resolvers that can tell the status code apart. */
class HttpForbiddenException(message: String = "HTTP 403 Forbidden", cause: Throwable? = null) :
    RuntimeException(message, cause)
