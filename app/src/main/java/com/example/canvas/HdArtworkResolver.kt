package com.example.canvas

import com.example.data.model.TrackItem
import com.example.security.SafeLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Resolves crisp, ultra-high-definition static album cover artwork.
 * Distinct from [CanvasArtworkResolver] which resolves silent looping motion video.
 *
 * Prioritized fallback order:
 *   1. Apple Music (3000x3000bb.jpg studio master)
 *   2. Deezer      (1000x1000 cover_xl)
 *   3. Tidal       (1280x1280.jpg)
 *   4. YouTube     (1200x1200 upscaled thumbnail / maxresdefault)
 */
class HdArtworkResolver(
    private val providers: List<HdArtworkProvider>,
    private val cache: HdArtworkCache,
    private val perProviderTimeoutMs: Long = 8_000
) {
    private val inflightLock = Mutex()
    private val inflight = HashMap<String, CompletableDeferred<Result<String?>>>()

    suspend fun resolve(track: TrackItem): Result<String?> =
        resolve(track.toCanvasQuery(), fallbackUrl = track.thumbnailUrl)

    suspend fun resolve(query: CanvasQuery, fallbackUrl: String = ""): Result<String?> {
        val key = MetadataNormalizer.key(query)
        when (val cached = cache.get(key)) {
            is CachedHdArtwork.Hit -> return Result.success(cached.url)
            CachedHdArtwork.Miss -> return Result.success(null)
            null -> Unit
        }

        while (true) {
            val mine = CompletableDeferred<Result<String?>>()
            val existing = inflightLock.withLock { inflight[key] ?: run { inflight[key] = mine; null } }
            if (existing != null) {
                val waited = runCatching { existing.await() }.getOrNull()
                if (waited != null) return waited
                // Owner coroutine was cancelled before producing a result: retry ownership cleanly.
                continue
            }

            var cancelled = false
            val result = try {
                Result.success(lookup(query, fallbackUrl, key))
            } catch (c: CancellationException) {
                cancelled = true
                throw c
            } catch (t: Throwable) {
                runCatching { SafeLog.w(TAG, "HD artwork resolution error for $key", t) }
                Result.failure(t)
            } finally {
                withContext(NonCancellable) {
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

    private suspend fun lookup(query: CanvasQuery, fallbackUrl: String, key: String): String? {
        for (provider in providers) {
            val url = try {
                withTimeout(perProviderTimeoutMs) {
                    provider.fetch(query, fallbackUrl).getOrNull()
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                runCatching { SafeLog.d(TAG, "Provider ${provider.name} failed for $key: ${t.message}") }
                null
            }

            if (!url.isNullOrBlank()) {
                SafeLog.d(TAG, "Resolved HD artwork from ${provider.name}: $url")
                cache.put(key, url)
                return url
            }
        }

        // None of the providers succeeded
        cache.put(key, null)
        return null
    }

    companion object {
        private const val TAG = "HdArtworkResolver"
    }
}
