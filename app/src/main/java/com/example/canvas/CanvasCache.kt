package com.example.canvas

import android.content.Context
import android.util.LruCache
import com.example.data.local.CanvasCacheDao
import com.example.data.local.CanvasCacheEntity
import com.example.data.local.PulseDatabase
import java.io.File

/** Cached outcome of a lookup. */
sealed interface CachedCanvas {
    /** Fresh video: use it, no network needed. */
    data class Hit(val artwork: CanvasArtwork) : CachedCanvas
    /** Older than the freshness window (or flagged for re-check): re-check online, but keep using it if the network fails. */
    data class Stale(val artwork: CanvasArtwork) : CachedCanvas
    /** A remembered "there is none" (short lived, so a newly connected source gets a chance). */
    data object Miss : CachedCanvas
}

/**
 * Two-level cache: in-memory LRU in front of the Room table `canvas_cache` (so matched videos survive restarts, cache
 * clearing by the OS and offline playback). Videos are never expired away, only marked stale; misses do expire.
 */
class CanvasCache(
    context: Context,
    private val dao: CanvasCacheDao = PulseDatabase.getInstance(context).canvasDao(),
    memoryEntries: Int = 256,
    private val maxEntries: Int = 2000,
    private val hitFreshMs: Long = 7L * 24 * 3600 * 1000,
    private val missTtlMs: Long = 12L * 3600 * 1000,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val memory = LruCache<String, CanvasCacheEntity>(memoryEntries)

    private companion object {
        /** 2026-12-05 00:00 UTC (a day of margin before the fix, for clock differences) */
        const val MISSES_VALID_FROM_MS = 1_796_428_800_000L
    }

    init {
        // the previous file based cache (cacheDir/canvas_artwork) is no longer used
        runCatching { File(context.applicationContext.cacheDir, "canvas_artwork").deleteRecursively() }
    }

    suspend fun get(key: String): CachedCanvas? {
        val e = memory.get(key) ?: dao.get(key)?.also { memory.put(key, it) } ?: return null
        val artwork = e.videoUrl?.let { CanvasArtwork(it, e.aspect, e.source ?: "cache") }
        val age = clock() - e.fetchedAt
        return if (artwork != null) {
            if (e.fetchedAt > 0 && age <= hitFreshMs) CachedCanvas.Hit(artwork) else CachedCanvas.Stale(artwork)
        } else {
            // "none" answers written before MISSES_VALID_FROM_MS came from providers that were broken (expired Apple token,
            // wrong Spotify code) and are ignored. Bump the constant whenever a provider bug is fixed.
            if (age > missTtlMs || e.fetchedAt < MISSES_VALID_FROM_MS) { memory.remove(key); dao.delete(key); null } else CachedCanvas.Miss
        }
    }

    /** Drops one remembered answer (hit or miss). */
    suspend fun remove(key: String) { memory.remove(key); runCatching { dao.delete(key) } }

    suspend fun put(key: String, artwork: CanvasArtwork?) {
        val e = CanvasCacheEntity(key, artwork?.videoUrl, artwork?.aspectRatio ?: 0f, artwork?.source, clock())
        memory.put(key, e)
        runCatching { dao.put(e); dao.trim(maxEntries) }
    }

    /** Stores a fallback video flagged for re-check (fetchedAt = 0 reads back as [CachedCanvas.Stale]). */
    suspend fun putProvisional(key: String, artwork: CanvasArtwork) {
        val e = CanvasCacheEntity(key, artwork.videoUrl, artwork.aspectRatio, artwork.source, 0L)
        memory.put(key, e)
        runCatching { dao.put(e); dao.trim(maxEntries) }
    }

    /** Forgets everything (hits and misses). */
    suspend fun clear() { memory.evictAll(); runCatching { dao.clear() } }

    /** A source was added/removed/switched: drop old "none" answers, keep videos but re-check non-Spotify ones online. */
    suspend fun onSourcesChanged(preferredSource: String) {
        memory.evictAll()
        runCatching { dao.dropMisses(); dao.markStaleExcept(preferredSource) }
    }

    /** Signed out of Spotify: remove everything that came from the account, drop misses. */
    suspend fun onSourceRemoved(source: String) {
        memory.evictAll()
        runCatching { dao.dropSource(source); dao.dropMisses() }
    }
}
