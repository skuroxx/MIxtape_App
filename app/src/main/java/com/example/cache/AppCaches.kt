package com.example.cache

import android.content.Context
import coil.imageLoader
import com.example.canvas.CanvasMediaCache
import com.example.canvas.CanvasServices
import com.example.player.AudioCache
import com.example.security.SafeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * One place for every user-clearable cache, split the way SimpMusic's settings split them
 * (`clearPlayerCache` / `clearCanvasCache` / `clearThumbnailCache`, each one action of its own) so a single
 * oversized cache can be cleared without losing the others.
 *
 * SimpMusic's fourth action, "downloaded cache", has no counterpart here on purpose: Mixtape downloads are saved
 * tracks ([com.example.download.TrackDownloads]), not cache, and "Clear Cache" must never delete them.
 *
 * Every function is safe to call from the main thread (work moves to [Dispatchers.IO]).
 */
object AppCaches {
    private const val TAG = "AppCaches"

    /** Like runCatching, but a cancelled coroutine stays cancelled instead of carrying on to the next step. */
    private inline fun guard(what: String, block: () -> Unit) {
        try {
            block()
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (t: Throwable) {
            SafeLog.w(TAG, what, t)
        }
    }

    /** Small folders under cacheDir that hold only re-creatable files. */
    private val TEMP_SUBFOLDERS = listOf("canvas_artwork", "hd_artwork", "shared")

    enum class Category { PLAYER, CANVAS, THUMBNAILS, TEMP }

    /** Pre-buffered audio. Streams being played or prepared as the next track are kept (see [AudioCache.clearSafely]). */
    suspend fun clearPlayer(context: Context) = withContext(Dispatchers.IO) {
        guard("Clearing player cache failed") { AudioCache.clearSafely(context) }
    }

    /** Canvas videos on disk plus the remembered canvas answers (hits and misses), so every source is asked again. */
    suspend fun clearCanvas(context: Context) = withContext(Dispatchers.IO) {
        guard("Clearing canvas video cache failed") { CanvasMediaCache.clear(context) }
        guard("Clearing canvas answers failed") { CanvasServices.clearCanvasCache(context) }
    }

    /** Cover art (Coil memory + disk). */
    suspend fun clearThumbnails(context: Context) = withContext(Dispatchers.IO) {
        guard("Clearing thumbnail cache failed") {
            val loader = context.imageLoader
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }
    }

    /** Loose files left in cacheDir and the small artwork/share folders. Never touches managed cache folders. */
    suspend fun clearTemp(context: Context) = withContext(Dispatchers.IO) {
        val dir = context.cacheDir
        runCatching { dir.listFiles()?.filter { it.isFile }?.forEach { it.delete() } }
        TEMP_SUBFOLDERS.forEach { name ->
            runCatching { File(dir, name).listFiles()?.forEach { it.delete() } }
        }
    }

    suspend fun clearAll(context: Context) {
        clearPlayer(context)
        clearCanvas(context)
        clearThumbnails(context)
        clearTemp(context)
    }

    suspend fun clear(context: Context, category: Category) = when (category) {
        Category.PLAYER -> clearPlayer(context)
        Category.CANVAS -> clearCanvas(context)
        Category.THUMBNAILS -> clearThumbnails(context)
        Category.TEMP -> clearTemp(context)
    }

    suspend fun sizeBytes(context: Context, category: Category): Long = withContext(Dispatchers.IO) {
        runCatching {
            when (category) {
                Category.PLAYER -> AudioCache.sizeBytes(context)
                Category.CANVAS -> CanvasMediaCache.sizeBytes(context)
                Category.THUMBNAILS -> context.imageLoader.diskCache?.size ?: 0L
                Category.TEMP -> {
                    val dir = context.cacheDir
                    val loose = dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
                    loose + TEMP_SUBFOLDERS.sumOf { n -> File(dir, n).walkTopDown().filter { it.isFile }.sumOf { it.length() } }
                }
            }
        }.getOrDefault(0L)
    }

    fun formatMb(bytes: Long): String = "%.0f MB".format(bytes / 1048576.0)
}
