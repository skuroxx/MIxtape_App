package com.example.canvas

import com.example.data.model.TrackItem
import com.example.security.SafeLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.text.Normalizer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Finds a looping video for a track, trying sources in priority order (see CanvasServices.buildCanvasResolver):
 *   1. Spotify Canvas (MP4, only with a saved Spotify session)
 *   2. Apple Music    (HLS)
 *   3. Tidal          (MP4)
 * A source is accepted only if the song it found matches title + artist + album. If a source fails, is not
 * configured, or has nothing, the next one is tried silently, so the person never sees which source won.
 * Results (including "none") are cached in memory and on disk.
 */
class CanvasArtworkResolver(
    private val providers: List<CanvasProvider>,
    private val cache: CanvasCache,
    private val perProviderTimeoutMs: Long = 6_000,
    /** Keeps answers found with Spotify apart from those found without it, so signing in looks the song up again. */
    private val modeSuffix: () -> String = { "" }
) {
    /**
     * Songs whose lookup failed (HTTP 400 for a song without a canvas, timeouts, ...) are not asked again for a while.
     * In memory only and short: a failure is not an answer, so it must not be written to the 12 h disk cache, but replaying
     * or skipping back to the same song should not hit every provider again each time.
     */
    private val recentFailureUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val inflightLock = Mutex()
    private val inflight = HashMap<String, CompletableDeferred<Result<CanvasArtwork?>>>()

    private fun keyFor(query: CanvasQuery) = MetadataNormalizer.key(query) + modeSuffix()

    suspend fun resolve(track: TrackItem): Result<CanvasArtwork?> = resolve(track.toCanvasQuery())

    /** The remembered video for [query] could not be played: forget it so the next visit looks it up again. */
    suspend fun forget(query: CanvasQuery) {
        val key = keyFor(query)
        recentFailureUntil.remove(key)
        cache.remove(key)
    }

    /** Success(null) means "no motion artwork for this song". Failure only for unexpected errors; callers may ignore it. */
    suspend fun resolve(query: CanvasQuery): Result<CanvasArtwork?> {
        val key = keyFor(query)
        // A stale video (old, or flagged for re-check after a source change) is the fallback if the network lookup fails,
        // which is what keeps motion artwork working offline.
        var stale: CanvasArtwork? = null
        when (val cached = cache.get(key)) {
            is CachedCanvas.Hit -> return Result.success(cached.artwork)
            CachedCanvas.Miss -> return Result.success(null)
            is CachedCanvas.Stale -> stale = cached.artwork
            null -> Unit
        }
        if ((recentFailureUntil[key] ?: 0L) > System.currentTimeMillis()) return Result.success(stale)

        // Share one lookup between concurrent callers (e.g. quick skips back to the same song).
        while (true) {
            val mine = CompletableDeferred<Result<CanvasArtwork?>>()
            val existing = inflightLock.withLock { inflight[key] ?: run { inflight[key] = mine; null } }
            if (existing != null) {
                val waited = runCatching { existing.await() }.getOrNull()
                if (waited != null) return waited
                continue
            }

            var cancelled = false
            val result = try {
                Result.success(lookup(query, key, stale))
            } catch (c: CancellationException) {
                cancelled = true
                throw c
            } catch (t: Throwable) {
                Result.failure(t)
            } finally {
                kotlinx.coroutines.withContext(NonCancellable) {
                    inflightLock.withLock { inflight.remove(key, mine) }
                }
                if (cancelled && !mine.isCompleted) {
                    mine.cancel()
                }
            }
            mine.complete(result)
            return result
        }
        error("Unreachable")
    }

    private suspend fun lookup(query: CanvasQuery, key: String, stale: CanvasArtwork?): CanvasArtwork? = coroutineScope {
        // Ask every source at once (SimpMusic does the same) and then walk them in PRIORITY order. The wait is the
        // slowest single source instead of the sum of all of them (it used to be up to 6 x 10 s one after another).
        val calls = providers.map { provider ->
            provider to async {
                try {
                    withTimeout(provider.timeoutMs ?: perProviderTimeoutMs) { provider.fetch(query) }
                } catch (t: TimeoutCancellationException) {
                    Result.failure<CanvasCandidate?>(t)
                }
            }
        }
        var allProvidersAnswered = true
        var higherPriorityFailed = false
        for ((provider, call) in calls) {
            val outcome = call.await()
            outcome.onFailure {
                allProvidersAnswered = false
                higherPriorityFailed = true
                SafeLog.d(TAG, "${provider.name} failed: ${it.message}")
            }
            val candidate = outcome.getOrNull() ?: continue
            if (CanvasValidator.accepts(query, candidate)) {
                // A better source that merely timed out must not be locked out for a week: the same song would then
                // show a different loop depending on which request happened to answer in time. Store the fallback
                // as "stale" so the next visit asks the preferred source again; a clean answer is stored as fresh.
                if (higherPriorityFailed || keyFor(query) != key) cache.putProvisional(key, candidate.artwork) else cache.put(key, candidate.artwork)
                calls.forEach { it.second.cancel() }   // lower-priority lookups are no longer needed
                return@coroutineScope candidate.artwork
            }
            SafeLog.d(TAG, "${provider.name} result rejected: metadata mismatch")
        }
        // Only remember "none" when every provider actually answered; network errors must not poison the cache.
        if (allProvidersAnswered && keyFor(query) == key) {
            cache.put(key, null)
        } else {
            if (recentFailureUntil.size > 500) recentFailureUntil.clear()
            recentFailureUntil[key] = System.currentTimeMillis() + FAILURE_SUPPRESS_MS
            return@coroutineScope stale      // network trouble: keep showing the stored video
        }
        null
    }

    private companion object {
        const val TAG = "CanvasResolver"
        const val FAILURE_SUPPRESS_MS = 10 * 60_000L
    }
}

/* ------------------------------------------------------------------------------------------ metadata */

object MetadataNormalizer {
    private val bracketNoise = Regex(
        """\s*[(\[{][^)\]}]*?\b(feat\.?|ft\.?|featuring|with|official(\s+(music|lyric|hd|4k))?\s*(video|audio|visuali[sz]er)?|lyrics?(\s+video)?|visuali[sz]er|audio|hd|hq|4k|remaster(ed)?(\s+\d{4})?|\d{4}\s+remaster(ed)?|explicit|clean|deluxe(\s+edition)?|bonus\s+track|single\s+version|radio\s+edit)\b[^)\]}]*[)\]}]""",
        RegexOption.IGNORE_CASE
    )
    private val trailingFeat = Regex("""\s+(feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
    private val trailingJunk = Regex(
        """\s*[-–—|]\s*(topic|official(\s+(music|lyric))?\s*(video|audio)?|lyrics?(\s+video)?|visuali[sz]er|single|ep|remaster(ed)?(\s+\d{4})?|\d{4}\s+remaster(ed)?)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val diacritics = Regex("\\p{M}+")
    private val nonWord = Regex("[^\\p{L}\\p{N}\\s]")

    private fun base(s: String): String {
        var x = s
        repeat(2) { x = bracketNoise.replace(x, "") }
        x = trailingFeat.replace(x, "")
        x = trailingJunk.replace(x, "")
        x = Normalizer.normalize(x, Normalizer.Form.NFD).replace(diacritics, "")
        x = x.lowercase().replace("&", " and ").replace(nonWord, " ")
        return x.trim().replace(Regex("\\s+"), " ")
    }

    fun title(s: String) = base(s)
    fun album(s: String) = base(s)
    fun artist(s: String) = base(s)

    /** "A, B & C" / "A x B" -> normalized individual names. */
    fun artists(s: String): List<String> =
        s.split(Regex("""\s*(,|&|/|;|\sx\s|\sand\s|\sfeat\.?\s|\sft\.?\s)\s*""", RegexOption.IGNORE_CASE))
            .map(::artist).filter { it.isNotBlank() }

    fun key(q: CanvasQuery) = "v2|${artist(q.artist)}|${album(q.album)}|${title(q.title)}"

    fun tokens(s: String): Set<String> = s.split(' ').filter { it.isNotEmpty() }.toSet()

    fun similarity(a: String, b: String): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        if (a == b) return 1f
        val ta = tokens(a); val tb = tokens(b)
        val inter = ta.intersect(tb).size.toFloat()
        return inter / ta.union(tb).size
    }
}

object CanvasValidator {
    const val TITLE_MIN = 0.8f
    const val ALBUM_MIN = 0.6f

    fun titleMatches(q: String, c: String) =
        MetadataNormalizer.similarity(MetadataNormalizer.title(q), MetadataNormalizer.title(c)) >= TITLE_MIN

    fun artistMatches(q: String, c: String): Boolean {
        val qa = MetadataNormalizer.artists(q); val ca = MetadataNormalizer.artists(c)
        return qa.any { a -> ca.any { b -> MetadataNormalizer.similarity(a, b) >= TITLE_MIN } }
    }

    fun albumMatches(q: String, c: String) =
        MetadataNormalizer.similarity(MetadataNormalizer.album(q), MetadataNormalizer.album(c)) >= ALBUM_MIN

    /** Title, artist and album must all agree. Unknown (null) candidate fields and an unknown query album are skipped. */
    fun accepts(q: CanvasQuery, c: CanvasCandidate): Boolean {
        if (c.title != null && !titleMatches(q.title, c.title)) return false
        if (c.artist != null && !artistMatches(q.artist, c.artist)) return false
        if (c.album != null && q.album.isNotBlank() && !albumMatches(q.album, c.album)) return false
        return c.artwork.videoUrl.startsWith("https://")
    }
}

/* ---------------------------------------------------------------------------------------------- http */

internal class HttpReply(val code: Int, val body: ByteArray, val retryAfterSec: Long?) {
    val ok get() = code in 200..299
    /**
     * Auth problems, rate limits and server errors say nothing about the song, so a provider must report them as a
     * FAILURE. Answering "no video" instead made the resolver cache "none" for 12 hours (an expired token silently
     * switched motion artwork off for every song).
     */
    val transientFailure get() = code == 401 || code == 403 || code == 408 || code == 429 || code >= 500
    val text get() = body.toString(Charsets.UTF_8)
}

internal suspend fun OkHttpClient.exec(request: Request): HttpReply {
    val response = newCall(request).await()
    return withContext(Dispatchers.IO) {
        response.use { HttpReply(it.code, it.body?.bytes() ?: ByteArray(0), it.header("Retry-After")?.toLongOrNull()) }
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { if (!cont.isCancelled) cont.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) { cont.resume(response) }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}

/** At most one call per [minIntervalMs]; callers queue up and wait. */
class RequestThrottle(
    private val minIntervalMs: Long = 2_000,
    private val clock: () -> Long = android.os.SystemClock::elapsedRealtime
) {
    private val mutex = Mutex()
    private var last = Long.MIN_VALUE / 2

    suspend fun acquire() = mutex.withLock {
        val wait = last + minIntervalMs - clock()
        if (wait > 0) delay(wait)
        last = clock()
    }
}

/** runCatching that never swallows coroutine cancellation (so withTimeout and scope cancellation still work). */
internal inline fun <T> suspendRunCatching(block: () -> T): Result<T> =
    try { Result.success(block()) } catch (c: CancellationException) { throw c } catch (t: Throwable) { Result.failure(t) }
