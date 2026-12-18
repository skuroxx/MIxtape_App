package com.example.canvas

import android.content.Context
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

sealed interface CachedHdArtwork {
    data class Hit(val url: String) : CachedHdArtwork
    object Miss : CachedHdArtwork
}

interface HdArtworkCache {
    suspend fun get(key: String): CachedHdArtwork?
    suspend fun put(key: String, url: String?)

    companion object {
        operator fun invoke(context: Context): HdArtworkCache = DefaultHdArtworkCache(context)
    }
}

class DefaultHdArtworkCache(context: Context) : HdArtworkCache {
    private val diskDir: File = File(context.cacheDir, "hd_artwork").apply { mkdirs() }
    private val mem = object : LruCache<String, CachedHdArtwork>(250) {}
    private val lock = Any()

    override suspend fun get(key: String): CachedHdArtwork? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            mem.get(key)?.let { return@withContext it }
        }

        val file = File(diskDir, sanitizeFilename(key) + ".json")
        if (!file.exists()) return@withContext null

        val (content, expired) = try {
            val txt = file.readText()
            val json = JSONObject(txt)
            // an entry written for a different key (name collision) must never be served for this one
            if (json.optString("k", key) != key) {
                file.delete()
                return@withContext null
            }
            val writtenAt = json.optLong("t", 0L)
            val isExpired = System.currentTimeMillis() - writtenAt > THIRTY_DAYS_MS
            val url = json.optString("url", "")
            val cached = if (url.isNotBlank()) CachedHdArtwork.Hit(url) else CachedHdArtwork.Miss
            cached to isExpired
        } catch (_: Exception) {
            file.delete()
            return@withContext null
        }

        if (expired) {
            file.delete()
            return@withContext null
        }

        synchronized(lock) {
            mem.put(key, content)
        }
        content
    }

    override suspend fun put(key: String, url: String?) = withContext(Dispatchers.IO) {
        val entry = if (url.isNullOrBlank()) CachedHdArtwork.Miss else CachedHdArtwork.Hit(url)
        synchronized(lock) {
            mem.put(key, entry)
        }

        try {
            val file = File(diskDir, sanitizeFilename(key) + ".json")
            val json = JSONObject().apply {
                put("k", key)
                put("url", url ?: "")
                put("t", System.currentTimeMillis())
            }
            // write to a temp file and rename, so a crash never leaves a half-written entry
            val tmp = File(diskDir, file.name + ".tmp")
            tmp.writeText(json.toString())
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            pruneIfNeeded()
        } catch (_: Exception) {
            // Best effort disk cache
        }
    }

    /** Readable prefix + hash of the FULL key: truncation/char replacement alone could map two tracks to one file. */
    private fun sanitizeFilename(k: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(k.toByteArray(Charsets.UTF_8))
        val hash = digest.take(12).joinToString("") { "%02x".format(it) }
        return k.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(60) + "_" + hash
    }

    private var lastPruneMs = 0L

    /** Bounded disk use: drop expired entries and keep at most [MAX_FILES], oldest first. Best effort. */
    private fun pruneIfNeeded() {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            if (now - lastPruneMs < PRUNE_INTERVAL_MS) return
            lastPruneMs = now
        }
        runCatching {
            val files = diskDir.listFiles()?.filter { it.isFile } ?: return
            files.filter { it.name.endsWith(".tmp") || now - it.lastModified() > THIRTY_DAYS_MS }.forEach { it.delete() }
            val live = diskDir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return
            if (live.size > MAX_FILES) live.take(live.size - MAX_FILES).forEach { it.delete() }
        }
    }

    companion object {
        private const val THIRTY_DAYS_MS = 30L * 24 * 60 * 60 * 1000
        private const val MAX_FILES = 2_000
        private const val PRUNE_INTERVAL_MS = 10L * 60 * 1000
    }
}
