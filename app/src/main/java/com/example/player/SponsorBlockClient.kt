package com.example.player

import android.util.LruCache
import com.example.net.NetworkResilience
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

data class SkipSegment(
    val category: String,
    val startMs: Long,
    val endMs: Long
)

/**
 * Lightweight SponsorBlock client for trimming non-musical intros, outros, and music_offtopic
 * sections in YouTube music-video uploads when enabled by the user.
 */
object SponsorBlockClient {
    private val cache = LruCache<String, List<SkipSegment>>(128)
    private val http by lazy {
        NetworkResilience.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    /** Prefetch-friendly wrapper: a failed request simply yields no segments (and is NOT cached). */
    suspend fun fetchSegments(videoId: String): List<SkipSegment> = fetchSegmentsOrNull(videoId).orEmpty()

    /**
     * Returns the skip segments, an empty list when SponsorBlock has none for this video (HTTP 404, cached), or
     * null when the request itself failed (offline, timeout, 5xx / 429). A null must never be treated as "this
     * video has no segments": the caller retries later.
     */
    suspend fun fetchSegmentsOrNull(videoId: String): List<SkipSegment>? {
        if (videoId.isBlank() || videoId.startsWith("local:")) return emptyList()
        cache.get(videoId)?.let { return it }
        return withContext(Dispatchers.IO) {
            cache.get(videoId)?.let { return@withContext it }
            val url = "https://sponsor.ajay.app/api/skipSegments?videoID=$videoId" +
                "&categories=%5B%22music_offtopic%22%2C%22intro%22%2C%22outro%22%5D" +
                "&actionTypes=%5B%22skip%22%5D"
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            val outcome: Outcome = runCatchingCancellable<Outcome> {
                http.newCall(req).execute().use { resp ->
                    when {
                        resp.isSuccessful -> resp.body?.string()?.let { Outcome.Body(it) } ?: Outcome.Failed
                        resp.code == 404 -> Outcome.NoSegments   // the documented "nothing submitted" answer
                        else -> Outcome.Failed
                    }
                }
            }.getOrDefault(Outcome.Failed)
            when (outcome) {
                is Outcome.Body -> parseSegmentsJson(outcome.json).also { cache.put(videoId, it) }
                Outcome.NoSegments -> emptyList<SkipSegment>().also { cache.put(videoId, it) }
                Outcome.Failed -> null
            }
        }
    }

    private sealed interface Outcome {
        data class Body(val json: String) : Outcome
        data object NoSegments : Outcome
        data object Failed : Outcome
    }

    /**
     * The segment to jump over at [positionMs], or null. A segment counts while the playhead is inside it and at
     * least [TAIL_GUARD_MS] before its end (a seek to the very end would only trigger the next song's start).
     */
    internal fun findSkip(segments: List<SkipSegment>, positionMs: Long): SkipSegment? =
        segments.firstOrNull { positionMs >= it.startMs && positionMs < it.endMs - TAIL_GUARD_MS }

    internal const val TAIL_GUARD_MS = 900L

    internal fun parseSegmentsJson(json: String): List<SkipSegment> = runCatching {
        val arr = JSONArray(json)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val seg = obj.optJSONArray("segment") ?: continue
                if (seg.length() < 2) continue
                val startMs = (seg.optDouble(0, 0.0) * 1000.0).toLong().coerceAtLeast(0L)
                val endMs = (seg.optDouble(1, 0.0) * 1000.0).toLong().coerceAtLeast(0L)
                val category = obj.optString("category", "music_offtopic")
                if (endMs - startMs >= 1_500L) {
                    add(SkipSegment(category = category, startMs = startMs, endMs = endMs))
                }
            }
        }.sortedBy { it.startMs }
    }.getOrDefault(emptyList())
}
