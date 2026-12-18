package com.example.canvas

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.example.ui.theme.DevicePerformanceTier
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Dedicated disk cache for Canvas / motion-artwork MP4 loops (`cacheDir/canvas_video_cache`, capped at
 * 64 MB on standard devices and 32 MB on low-RAM devices).
 * Kept completely separate from [com.example.player.AudioCache] (`audio_cache`) so looping motion videos can
 * never push cached music streams or liked songs out of the audio LRU budget.
 */
@OptIn(UnstableApi::class)
object CanvasMediaCache {
    const val DIR_NAME = "canvas_video_cache"
    const val RECOVERY_DIR_NAME = "canvas_video_cache_recovery"
    const val MAX_BYTES: Long = 64L * 1024 * 1024 // 64 MB dedicated LRU for looping motion artwork
    private const val LOW_RAM_MAX_BYTES: Long = 32L * 1024 * 1024

    @Volatile
    private var cache: SimpleCache? = null

    private val httpClient by lazy {
        com.example.net.NetworkResilience.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    internal fun resolveCacheDir(cacheRoot: File, recovery: Boolean = false): File =
        File(cacheRoot, if (recovery) RECOVERY_DIR_NAME else DIR_NAME)

    @Synchronized
    private fun cache(context: Context): SimpleCache {
        cache?.let { return it }
        val app = context.applicationContext
        val budgetBytes = if (DevicePerformanceTier.isLowRamDevice(app)) LOW_RAM_MAX_BYTES else MAX_BYTES
        fun open(dir: File): SimpleCache = SimpleCache(
            dir,
            LeastRecentlyUsedCacheEvictor(budgetBytes),
            StandaloneDatabaseProvider(app)
        )
        val primaryDir = resolveCacheDir(app.cacheDir, recovery = false)
        val created = try {
            open(primaryDir)
        } catch (first: Throwable) {
            com.example.security.SafeLog.w("CanvasMediaCache", "Canvas cache could not be opened, recreating it", first)
            runCatching { primaryDir.deleteRecursively() }
            try {
                open(primaryDir)
            } catch (second: Throwable) {
                com.example.security.SafeLog.w("CanvasMediaCache", "Recreated Canvas cache failed, using recovery dir", second)
                val recoveryDir = resolveCacheDir(app.cacheDir, recovery = true)
                runCatching { recoveryDir.deleteRecursively() }
                open(recoveryDir)
            }
        }
        cache = created
        return created
    }

    fun lazyCachedFactory(context: Context): DataSource.Factory {
        val app = context.applicationContext
        val upstreamFactory = OkHttpDataSource.Factory(httpClient)
        return DataSource.Factory {
            CacheDataSource.Factory()
                .setCache(cache(app))
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
        }
    }

    @Synchronized
    fun sizeBytes(context: Context): Long =
        runCatching { cache(context).cacheSpace }.getOrDefault(0L)

    @Synchronized
    fun clear(context: Context) {
        val app = context.applicationContext
        runCatching {
            val active = cache(app)
            active.keys.toList().forEach { key -> runCatching { active.removeResource(key) } }
        }.onFailure { err ->
            com.example.security.SafeLog.w("CanvasMediaCache", "Clearing Canvas video cache failed", err)
        }
    }
}
