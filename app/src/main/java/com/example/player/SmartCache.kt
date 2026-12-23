package com.example.player

import android.app.Application
import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheWriter
import androidx.work.*
import com.example.audio.AudioQualityProfile
import com.example.data.local.PulseDatabase
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

/** What the cache evictor should keep longest. Higher score = kept longer. */
object CachePriority {
    @Volatile var scores: Map<String, Int> = emptyMap()
    @Volatile var limitBytes: Long = 0L
    private val skipped: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun noteSkipped(videoId: String) { skipped.add(videoId) }

    fun score(cacheKey: String, lastTouchMs: Long, nowMs: Long = System.currentTimeMillis()): Int {
        // Audio touched in the last 10 minutes may be playing or preloading: always keep it longest.
        if (nowMs - lastTouchMs < 10 * 60_000L) return Int.MAX_VALUE
        val id = cacheKey.split(':').getOrNull(1) ?: return 0
        return scores[id] ?: if (id in skipped) -1 else 0
    }
}

@UnstableApi
object SmartCache {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start(app: Application) {
        scope.launch {
            delay(5_000L) // stay out of the way of app start
            runCatching { refreshScores(app) }
            runCatching {
                val constraints = Constraints.Builder()
                    .setRequiresCharging(true).setRequiredNetworkType(NetworkType.UNMETERED).build()
                WorkManager.getInstance(app).enqueueUniquePeriodicWork(
                    "smart-cache", ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<SmartCacheWorker>(24, TimeUnit.HOURS).setConstraints(constraints).build()
                )
            }
        }
    }

    /** Liked songs outrank everything; then play count. */
    suspend fun refreshScores(context: Context) {
        val dao = PulseDatabase.getInstance(context).musicDao()
        val map = HashMap<String, Int>()
        dao.getMostPlayedOnce(200).forEach { map[it.videoId] = it.playCount.coerceAtMost(999) }
        dao.getLikedOnce(500).forEach { map[it.videoId] = 1_000 + (map[it.videoId] ?: 0) }
        CachePriority.scores = map
    }

    /** Caches the whole of an already-resolved song (liked, repeated, or a favourite overnight). */
    fun finish(context: Context, videoId: String) {
        val app = context.applicationContext
        scope.launch {
            runCatching { refreshScores(app) }
            val network = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            if (network?.isActiveNetworkMetered != false || com.example.net.OfflineMode.enabled) return@launch
            runCatching { writeFully(app, videoId) }
        }
    }

    suspend fun writeFully(context: Context, videoId: String) {
        val e = AudioCache.getPersistedStream(context, videoId) ?: return
        // Only plain single-file streams; segmented and range-chunked ones are left to the player.
        if (e.dashMpdXml != null || e.useRangeChunks || e.contentLengthBytes <= 0L || e.mediaStreamUrl.contains(".m3u8")) return
        if (AudioCache.isFullyCached(context, e.cacheKey, e.contentLengthBytes)) return
        val spec = DataSpec.Builder().setUri(e.mediaStreamUrl).setKey(e.cacheKey)
            .setLength(e.contentLengthBytes).setHttpRequestHeaders(e.headers).build()
        val writer = CacheWriter(AudioCache.cachedFactory(context).createDataSource(), spec, null, null)
        coroutineScope {
            // invokeOnCompletion would only fire after cache() returned, so a waiting child does the cancelling
            val canceller = launch(start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally { writer.cancel() }
            }
            try {
                writer.cache()
            } finally {
                canceller.cancel()
            }
        }
    }
}

/** Charging + unmetered Wi-Fi: cache the 50 liked / most played songs, using at most 70 % of the cache limit. */
@UnstableApi
class SmartCacheWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (com.example.net.OfflineMode.enabled) return@withContext Result.success()
        val app = applicationContext as Application
        runCatching { SmartCache.refreshScores(app) }
        val dao = PulseDatabase.getInstance(app).musicDao()
        val top = (dao.getLikedOnce(50) + dao.getMostPlayedOnce(50)).distinctBy { it.videoId }.take(50)
        val repository = PulseServices.repository(app)
        for (t in top) {
            ensureActive()
            if (com.example.data.local.LocalMusic.isLocal(t.videoId) ||
                com.example.download.TrackDownloads.fileFor(t.videoId) != null
            ) continue
            val used = AudioCache.cache(app).cacheSpace
            if (CachePriority.limitBytes > 0L && used > CachePriority.limitBytes * 7 / 10) break
            try {
                val saved = AudioCache.getPersistedStream(app, t.videoId)
                if (saved != null && AudioCache.isFullyCached(app, saved.cacheKey, saved.contentLengthBytes)) continue
                repository.resolveAudioStream(
                    t.videoId, AudioQualityProfile.HIGH, forceRefresh = true,
                    trackTitle = t.title, trackArtist = t.artist, trackDurationSec = t.durationSeconds
                ).getOrNull()?.let {
                    AudioCache.recordResolvedStream(app, t.videoId, it)
                    SmartCache.writeFully(app, t.videoId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // one song failing must not stop the others
            }
        }
        Result.success()
    }
}
