package com.example.player

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.test.core.app.ApplicationProvider
import com.example.audio.AudioQualityProfile
import com.example.audio.StreamFormatCandidate
import com.example.data.innertube.InnerTubeRepository
import com.example.data.innertube.ResolvedAudioStream
import com.example.data.local.PreferencesRepository
import com.example.data.local.PulseDatabase
import com.example.data.model.TrackItem
import com.example.data.plugin.ModuleManager
import com.example.data.plugin.ModulePlaybackResolver
import com.example.data.plugin.PlaybackResolverModule
import com.example.data.plugin.ResolvedPlaybackSource
import com.example.data.plugin.StreamTransportKind
import com.example.queue.QueueItem
import com.example.queue.toQueueItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.NavigableSet
import java.util.TreeSet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@UnstableApi
class PlaybackAndCacheAcceptanceTest {

    private lateinit var context: Context
    private val tempDirs = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PlaybackDiagnostics.reset()
        StreamHeaderRegistry.clear()
        AudioCache.releaseForTest()
        AudioCache.clear(context)
        PlaybackBridge.deckHost = null
        PlaybackBridge.onDeckHostAttached = null
    }

    @After
    fun tearDown() {
        PlaybackBridge.deckHost = null
        PlaybackBridge.onDeckHostAttached = null
        AudioCache.upstreamOverrideForTest = null
        AudioCache.releaseForTest()
        StreamHeaderRegistry.clear()
        tempDirs.forEach { runCatching { it.deleteRecursively() } }
        tempDirs.clear()
    }

    private fun newCacheDir(name: String): File =
        File(context.cacheDir, "${name}_${System.nanoTime()}").also {
            it.mkdirs()
            tempDirs += it
        }

    private fun makeResolvedStream(
        url: String,
        transport: String = "DIRECT",
        itag: Int = 251,
        contentLength: Long = 128L * 1024L,
        headers: Map<String, String> = mapOf("User-Agent" to "MixtapeTestAgent", "Origin" to "https://music.youtube.com")
    ): ResolvedAudioStream {
        return ResolvedAudioStream(
            url = url,
            mediaStreamUrl = url,
            candidate = StreamFormatCandidate(url, itag, "audio/webm", 160_000, 48_000, -4.0, contentLength, 180_000L),
            headers = headers,
            clientName = "TestClient",
            mimeTypeOverride = when (transport) {
                "HLS" -> "application/x-mpegURL"
                "MPD" -> "application/dash+xml"
                else -> null
            },
            transportLabel = transport,
            profileId = "test_profile",
            moduleId = "test_mod"
        )
    }

    private class CountingMemoryDataSourceFactory(
        private val payloadByUrl: Map<String, ByteArray>
    ) : DataSource.Factory {
        val openCount = AtomicInteger(0)
        val totalBytesServedFromUpstream = AtomicInteger(0)

        override fun createDataSource(): DataSource = object : BaseDataSource(/* isNetwork = */ true) {
            private var stream: ByteArrayInputStream? = null
            private var uri: Uri? = null

            override fun open(dataSpec: DataSpec): Long {
                transferInitializing(dataSpec)
                openCount.incrementAndGet()
                uri = dataSpec.uri
                val bytes = payloadByUrl[dataSpec.uri.toString()] ?: ByteArray(0)
                val pos = dataSpec.position.toInt().coerceIn(0, bytes.size)
                val len = if (dataSpec.length > 0 && pos + dataSpec.length <= bytes.size) {
                    dataSpec.length.toInt()
                } else {
                    bytes.size - pos
                }
                stream = ByteArrayInputStream(bytes, pos, len)
                transferStarted(dataSpec)
                return len.toLong()
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val n = stream?.read(buffer, offset, length) ?: -1
                if (n > 0) {
                    totalBytesServedFromUpstream.addAndGet(n)
                    bytesTransferred(n)
                }
                return n
            }

            override fun getUri(): Uri? = uri
            override fun close() {
                stream?.close()
                stream = null
                if (uri != null) {
                    transferEnded()
                    uri = null
                }
            }
        }
    }

    @Test
    fun audioCache_warmThenPlaybackFactory_servesFromCacheWithZeroDuplicateUpstreamRequest() = runBlocking {
        val payload = ByteArray(128 * 1024) { (it % 251).toByte() }
        val warmUrl = "https://rr1---sn-a.googlevideo.com/videoplayback?id=o-abc1&itag=251&lmt=777&sig=s1&expire=9999999999"
        val rotatedPlayUrl = "https://rr7---sn-b.googlevideo.com/videoplayback?id=o-xyz9&itag=251&lmt=777&sig=s2&expire=9999999999"
        val upstream = CountingMemoryDataSourceFactory(mapOf(warmUrl to payload, rotatedPlayUrl to payload))
        val cache = SimpleCache(newCacheDir("warm_hit"), LeastRecentlyUsedCacheEvictor(10L * 1024 * 1024), StandaloneDatabaseProvider(context))
        try {
            val resolvedWarm = makeResolvedStream(warmUrl, contentLength = payload.size.toLong())
            val warmRes = AudioCache.warmWithDependencies(
                cacheInstance = cache,
                upstreamOverride = upstream,
                stream = resolvedWarm,
                videoId = "track_cache_1",
                registerHeaders = true
            )
            assertTrue("Warm should succeed when SimpleCache writes cleanly", warmRes.success)
            assertEquals(payload.size.toLong(), warmRes.cachedBytes)
            assertEquals(1, upstream.openCount.get())

            // Rotate URL host, sig, and ephemeral o-id for the exact same (videoId, itag, lmt)
            val canonicalRotated = AudioCache.registerStreamIdentity("track_cache_1", rotatedPlayUrl, 251, lmt = "777", contentLengthBytes = payload.size.toLong())
            assertEquals(warmRes.cacheKey, canonicalRotated)

            // Playback opens rotated URL through playbackCachedFactory: must serve 100% from cache with 0 upstream opens!
            val playDs = AudioCache.playbackCachedFactory(cache, upstream).createDataSource()
            val out = ByteArrayOutputStream()
            try {
                playDs.open(DataSpec.Builder().setUri(rotatedPlayUrl).setPosition(0L).setLength(payload.size.toLong()).build())
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = playDs.read(buf, 0, buf.size)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            } finally {
                playDs.close()
            }

            assertEquals(payload.size, out.size())
            assertEquals(1, upstream.openCount.get())
            val snap = PlaybackDiagnostics.snapshot()
            assertTrue("Expected cacheHits > 0, got ${snap.cacheHits}", snap.cacheHits > 0)
            assertEquals(payload.size.toLong(), snap.cacheBytesRead)
            assertEquals(0L, snap.networkBytesDownloaded)
            // Exactly one read session, served 100% from disk: one full hit, no mixed read, no miss.
            assertEquals(1, snap.cacheFullHits)
            assertEquals(0, snap.cacheMixedReads)
            assertEquals(0, snap.cacheMisses)
        } finally {
            cache.release()
        }
    }

    @Test
    fun audioCache_partiallyCachedReadIsReportedAsMixedWithSeparateByteCounts() = runBlocking {
        val payload = ByteArray(128 * 1024) { (it % 251).toByte() }
        val url = "https://rr1---sn-a.googlevideo.com/videoplayback?id=mix1&itag=251&lmt=321&expire=9999999999"
        val upstream = CountingMemoryDataSourceFactory(mapOf(url to payload))
        val cache = SimpleCache(newCacheDir("mixed_read"), LeastRecentlyUsedCacheEvictor(10L * 1024 * 1024), StandaloneDatabaseProvider(context))
        try {
            // Warm only the first half (the stream is declared 64 KB long, so that is all the warm target covers).
            val half = payload.size / 2
            val warm = AudioCache.warmWithDependencies(
                cacheInstance = cache,
                upstreamOverride = upstream,
                stream = makeResolvedStream(url, contentLength = half.toLong()),
                videoId = "track_mixed"
            )
            assertTrue(warm.success)
            PlaybackDiagnostics.reset()

            val ds = AudioCache.playbackCachedFactory(cache, upstream).createDataSource()
            val out = ByteArrayOutputStream()
            try {
                ds.open(DataSpec.Builder().setUri(url).setKey(warm.cacheKey).setPosition(0L).setLength(payload.size.toLong()).build())
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = ds.read(buf, 0, buf.size)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            } finally {
                ds.close()
            }

            assertEquals(payload.size, out.size())
            val snap = PlaybackDiagnostics.snapshot()
            assertEquals("one session that used both sources is a mixed read", 1, snap.cacheMixedReads)
            assertEquals(0, snap.cacheFullHits)
            assertEquals(0, snap.cacheMisses)
            assertTrue("cache-served bytes must be counted", snap.cacheBytesRead > 0L)
            assertTrue("upstream-served bytes must be counted", snap.networkBytesDownloaded > 0L)
            assertEquals(payload.size.toLong(), snap.cacheBytesRead + snap.networkBytesDownloaded)
        } finally {
            cache.release()
        }
    }

    @Test
    fun audioCache_uncachedReadIsAMissAndLookupTimingIsRecorded() = runBlocking {
        val payload = ByteArray(32 * 1024) { 9 }
        val url = "https://rr1---sn-a.googlevideo.com/videoplayback?id=miss1&itag=251&lmt=654&expire=9999999999"
        val upstream = CountingMemoryDataSourceFactory(mapOf(url to payload))
        val cache = SimpleCache(newCacheDir("miss_read"), LeastRecentlyUsedCacheEvictor(10L * 1024 * 1024), StandaloneDatabaseProvider(context))
        try {
            val ds = AudioCache.playbackCachedFactory(cache, upstream).createDataSource()
            try {
                ds.open(DataSpec.Builder().setUri(url).setPosition(0L).setLength(payload.size.toLong()).build())
                val buf = ByteArray(8 * 1024)
                while (ds.read(buf, 0, buf.size) > 0) { /* drain */ }
            } finally {
                ds.close()
            }
            val snap = PlaybackDiagnostics.snapshot()
            assertEquals(1, snap.cacheMisses)
            assertEquals(0, snap.cacheFullHits)
            assertEquals(0, snap.cacheMixedReads)
            assertEquals(0L, snap.cacheBytesRead)
            assertEquals(payload.size.toLong(), snap.networkBytesDownloaded)
        } finally {
            cache.release()
        }
    }

    @Test
    fun audioCache_evictCancelsAndAwaitsActiveWriterBeforeRemovingItsResource() = runBlocking {
        val payload = ByteArray(256 * 1024) { 5 }
        val url = "https://rr1---sn-a.googlevideo.com/videoplayback?id=evict1&itag=251&lmt=555&expire=9999999999"
        val slow = SlowMemoryDataSourceFactory(mapOf(url to payload))
        val cache = AudioCache.cache(context)
        val stream = makeResolvedStream(url, contentLength = payload.size.toLong())
        val key = AudioCache.canonicalKeyForStream("evict_track", stream)

        val warmJob = async(Dispatchers.IO) {
            AudioCache.warmWithDependencies(cache, slow, stream, videoId = "evict_track")
        }
        withTimeout(5_000L) { while (slow.openCount.get() == 0) delay(10L) }

        AudioCache.evict(context, url, key)

        // By the time evict() returns, the writer must be completely finished, not still unwinding against a resource
        // that has just been removed.
        assertTrue("writer must have finished before evict returns", warmJob.isCompleted)
        assertEquals(0L, AudioCache.cachedBytesAt(context, key, 0L, payload.size.toLong()))
        assertFalse(cache.keys.contains(key))
    }

    @Test
    fun audioCache_evictedKeyCanBeWarmedAgainAfterwards() = runBlocking {
        val payload = ByteArray(64 * 1024) { 6 }
        val url = "https://rr1---sn-a.googlevideo.com/videoplayback?id=evict2&itag=251&lmt=556&expire=9999999999"
        val upstream = CountingMemoryDataSourceFactory(mapOf(url to payload))
        val cache = AudioCache.cache(context)
        val stream = makeResolvedStream(url, contentLength = payload.size.toLong())
        val first = AudioCache.warmWithDependencies(cache, upstream, stream, videoId = "evict_again")
        assertTrue(first.success)
        AudioCache.evict(context, url, first.cacheKey)
        // The eviction must release its claim on the key: a later warm works.
        val second = AudioCache.warmWithDependencies(cache, upstream, stream, videoId = "evict_again")
        assertTrue(second.success)
        assertEquals(payload.size.toLong(), second.cachedBytes)
    }

    @Test
    fun audioCache_clearLeavesTheStreamThePlayerHasOpenAndRemovesTheRest() = runBlocking {
        val playing = ByteArray(64 * 1024) { 1 }
        val idle = ByteArray(64 * 1024) { 2 }
        val playingUrl = "https://rr1---sn-a.googlevideo.com/videoplayback?id=clrA&itag=251&lmt=11&expire=9999999999"
        val idleUrl = "https://rr1---sn-a.googlevideo.com/videoplayback?id=clrB&itag=251&lmt=22&expire=9999999999"
        val upstream = CountingMemoryDataSourceFactory(mapOf(playingUrl to playing, idleUrl to idle))
        val cache = AudioCache.cache(context)
        val a = AudioCache.warmWithDependencies(cache, upstream, makeResolvedStream(playingUrl, contentLength = playing.size.toLong()), "clear_playing")
        val b = AudioCache.warmWithDependencies(cache, upstream, makeResolvedStream(idleUrl, contentLength = idle.size.toLong()), "clear_idle")
        assertTrue(a.success && b.success)

        // The player has the first stream open (as ExoPlayer does while playing it).
        val ds = AudioCache.playbackCachedFactory(cache, upstream).createDataSource()
        ds.open(DataSpec.Builder().setUri(playingUrl).setPosition(0L).setLength(playing.size.toLong()).build())
        try {
            AudioCache.clear(context)
            assertEquals("stream in use must survive Clear Cache", playing.size.toLong(), AudioCache.cachedBytesAt(context, a.cacheKey, 0L, playing.size.toLong()))
            assertEquals("idle stream must be removed", 0L, AudioCache.cachedBytesAt(context, b.cacheKey, 0L, idle.size.toLong()))
        } finally {
            ds.close()
        }
        AudioCache.clear(context)
        assertEquals(0L, AudioCache.cachedBytesAt(context, a.cacheKey, 0L, playing.size.toLong()))
    }

    @Test
    fun audioCache_clearKeepsPlayerProtectedKeysEvenWithNoOpenReader() = runBlocking {
        val playing = ByteArray(64 * 1024) { 1 }
        val idle = ByteArray(64 * 1024) { 2 }
        val playingUrl = "https://rr1---sn-a.googlevideo.com/videoplayback?id=prtA&itag=251&lmt=31&expire=9999999999"
        val idleUrl = "https://rr1---sn-a.googlevideo.com/videoplayback?id=prtB&itag=251&lmt=32&expire=9999999999"
        val upstream = CountingMemoryDataSourceFactory(mapOf(playingUrl to playing, idleUrl to idle))
        val cache = AudioCache.cache(context)
        val a = AudioCache.warmWithDependencies(cache, upstream, makeResolvedStream(playingUrl, contentLength = playing.size.toLong()), "prot_playing")
        val b = AudioCache.warmWithDependencies(cache, upstream, makeResolvedStream(idleUrl, contentLength = idle.size.toLong()), "prot_idle")
        assertTrue(a.success && b.success)
        // No data source is open (a seek / rebuffer gap), but the controller reports the playing stream as protected.
        AudioCache.protectedKeysProvider = { setOf(a.cacheKey) }
        try {
            AudioCache.clear(context)
        } finally {
            AudioCache.protectedKeysProvider = null
        }
        assertEquals(playing.size.toLong(), AudioCache.cachedBytesAt(context, a.cacheKey, 0L, playing.size.toLong()))
        assertEquals(0L, AudioCache.cachedBytesAt(context, b.cacheKey, 0L, idle.size.toLong()))
    }

    @Test
    fun audioCache_hasActiveWriterIsTrueOnlyWhileAWriterRuns() = runBlocking {
        val payload = ByteArray(256 * 1024) { 7 }
        val url = "https://rr1---sn-a.googlevideo.com/videoplayback?id=wrt1&itag=251&lmt=41&expire=9999999999"
        val slow = SlowMemoryDataSourceFactory(mapOf(url to payload))
        val cache = AudioCache.cache(context)
        val stream = makeResolvedStream(url, contentLength = payload.size.toLong())
        assertFalse(AudioCache.hasActiveWriter(url))
        val warmJob = async(Dispatchers.IO) { AudioCache.warmWithDependencies(cache, slow, stream, videoId = "writer_track") }
        withTimeout(5_000L) { while (slow.openCount.get() == 0) delay(10L) }
        assertTrue(AudioCache.hasActiveWriter(url))
        assertTrue("cancelWarmAndAwait must not return before the writer finished", AudioCache.cancelWarmAndAwait(url))
        assertTrue(warmJob.isCompleted)
        assertFalse(AudioCache.hasActiveWriter(url))
    }

    @Test
    fun audioCache_evictFindsLengthBasedCanonicalKeyForARotatedUrlWithoutLmt() = runBlocking {
        val payload = ByteArray(64 * 1024) { 8 }
        val warmUrl = "https://rr1---sn-a.googlevideo.com/videoplayback?id=nolmt1&itag=251&sig=s1&expire=9999999999"
        val rotatedUrl = "https://rr9---sn-z.googlevideo.com/videoplayback?id=nolmt2&itag=251&sig=s2&expire=9999999999"
        val upstream = CountingMemoryDataSourceFactory(mapOf(warmUrl to payload))
        val cache = AudioCache.cache(context)
        val warm = AudioCache.warmWithDependencies(cache, upstream, makeResolvedStream(warmUrl, contentLength = payload.size.toLong()), "evict_nolmt")
        assertTrue(warm.success)
        assertTrue("without an lmt the identity is length-based", warm.cacheKey.endsWith(":cl${payload.size}"))
        AudioCache.evict(context, rotatedUrl, extraCacheKey = null, videoId = "evict_nolmt", contentLengthBytes = payload.size.toLong())
        assertEquals(0L, AudioCache.cachedBytesAt(context, warm.cacheKey, 0L, payload.size.toLong()))
    }

    @Test
    fun audioCache_evictByVideoIdFindsTheCanonicalKeyEvenForARotatedUrl() = runBlocking {
        val payload = ByteArray(64 * 1024) { 4 }
        val warmUrl = "https://rr1---sn-a.googlevideo.com/videoplayback?id=rot1&itag=251&lmt=777&sig=s1&expire=9999999999"
        val rotatedUrl = "https://rr9---sn-z.googlevideo.com/videoplayback?id=rot2&itag=251&lmt=777&sig=s2&expire=9999999999"
        val upstream = CountingMemoryDataSourceFactory(mapOf(warmUrl to payload))
        val cache = AudioCache.cache(context)
        val warm = AudioCache.warmWithDependencies(cache, upstream, makeResolvedStream(warmUrl, contentLength = payload.size.toLong()), "evict_rot")
        assertTrue(warm.success)
        // Only the rotated URL and the videoId are known (no registered mapping, no explicit key).
        AudioCache.evict(context, rotatedUrl, extraCacheKey = null, videoId = "evict_rot")
        assertEquals(0L, AudioCache.cachedBytesAt(context, warm.cacheKey, 0L, payload.size.toLong()))
    }

    @Test
    fun audioCache_isFullyCachedRequiresEveryByteOfTheExactLength() = runBlocking {
        val payload = ByteArray(96 * 1024) { 3 }
        val url = "https://rr1---sn-a.googlevideo.com/videoplayback?id=full1&itag=251&lmt=900&expire=9999999999"
        val upstream = CountingMemoryDataSourceFactory(mapOf(url to payload))
        val cache = AudioCache.cache(context)
        val warm = AudioCache.warmWithDependencies(
            cache, upstream, makeResolvedStream(url, contentLength = payload.size.toLong()), videoId = "full_track"
        )
        assertTrue(warm.success)
        assertTrue(AudioCache.isFullyCached(context, warm.cacheKey, payload.size.toLong()))
        // A longer expected length than what is on disk is NOT fully cached, and neither is an unknown key.
        assertFalse(AudioCache.isFullyCached(context, warm.cacheKey, payload.size.toLong() + 1L))
        assertFalse(AudioCache.isFullyCached(context, "ytv:nothing:251:0", payload.size.toLong()))
    }

    @Test
    fun audioCache_writerFailureNeverReportsFalseSuccess() = runBlocking {
        val payload = ByteArray(64 * 1024) { 42 }
        val url = "https://rr1---sn-a.googlevideo.com/videoplayback?id=fail1&itag=251&lmt=888"
        val upstream = CountingMemoryDataSourceFactory(mapOf(url to payload))

        // Cache mock that always fails on startFile/commitFile so writer must detect write failure
        val failingCache = object : Cache {
            override fun getUid(): Long = 1L
            override fun release() {}
            override fun addListener(key: String, listener: Cache.Listener): NavigableSet<CacheSpan> = TreeSet()
            override fun removeListener(key: String, listener: Cache.Listener) {}
            override fun getCachedSpans(key: String): NavigableSet<CacheSpan> = TreeSet()
            override fun getKeys(): MutableSet<String> = mutableSetOf()
            override fun getCacheSpace(): Long = 0L
            override fun startReadWrite(key: String, position: Long, length: Long): CacheSpan =
                throw Cache.CacheException("Simulated disk lock/write failure")
            override fun startReadWriteNonBlocking(key: String, position: Long, length: Long): CacheSpan? = null
            override fun startFile(key: String, position: Long, length: Long): File =
                throw Cache.CacheException("Simulated disk write failure")
            override fun commitFile(file: File, length: Long) {
                throw Cache.CacheException("Simulated commit failure")
            }
            override fun releaseHoleSpan(holeSpan: CacheSpan) {}
            override fun removeResource(key: String) {}
            override fun removeSpan(span: CacheSpan) {}
            override fun isCached(key: String, position: Long, length: Long): Boolean = false
            override fun getCachedLength(key: String, position: Long, length: Long): Long = 0L
            override fun getCachedBytes(key: String, position: Long, length: Long): Long = 0L
            override fun applyContentMetadataMutations(key: String, mutations: ContentMetadataMutations) {}
            override fun getContentMetadata(key: String): ContentMetadata =
                androidx.media3.datasource.cache.DefaultContentMetadata.EMPTY
        }

        val warmRes = AudioCache.warmWithDependencies(
            cacheInstance = failingCache,
            upstreamOverride = upstream,
            stream = makeResolvedStream(url, contentLength = payload.size.toLong()),
            videoId = "fail_vid",
            registerHeaders = false
        )
        assertFalse("Strict CacheWriter must fail instead of returning false success", warmRes.success)
        assertEquals(0L, warmRes.cachedBytes)
        assertTrue(PlaybackDiagnostics.snapshot().warmFail > 0)
    }

    @Test
    fun audioCache_cacheIdentitiesIsolateRangesAndFormatsAndIdentifyManifests() {
        val id1 = AudioCache.registerStreamIdentity(
            "vid1",
            "https://rr1.googlevideo.com/videoplayback?id=o-111&itag=251&lmt=100&sig=a",
            itag = 251,
            contentLengthBytes = 1000L
        )
        val id2 = AudioCache.registerStreamIdentity(
            "vid1",
            "https://rr9.googlevideo.com/videoplayback?id=o-222&itag=251&lmt=100&sig=b",
            itag = 251,
            contentLengthBytes = 1000L
        )
        val idDifferentItag = AudioCache.registerStreamIdentity(
            "vid1",
            "https://rr9.googlevideo.com/videoplayback?id=o-222&itag=140&lmt=100&sig=b",
            itag = 140,
            contentLengthBytes = 1000L
        )
        val idRanged = AudioCache.registerStreamIdentity(
            "vid1",
            "https://rr1.googlevideo.com/videoplayback?id=o-111&itag=251&lmt=100&range=0-4095",
            itag = 251,
            contentLengthBytes = 1000L
        )
        assertEquals(id1, id2)
        assertNotEquals(id1, idDifferentItag)
        assertNotEquals(id1, idRanged)

        // Manifest transports must report isManifestOnly rather than pretending audio bytes warmed
        val dir = newCacheDir("manifest_only")
        val cache = SimpleCache(dir, LeastRecentlyUsedCacheEvictor(1024 * 1024), StandaloneDatabaseProvider(context))
        try {
            val hlsUrl = "https://manifest.googlevideo.com/api/manifest/hls_playlist/playlist.m3u8"
            val upstream = CountingMemoryDataSourceFactory(mapOf(hlsUrl to "#EXTM3U\n#EXTINF:5.0\nseg.ts\n".toByteArray()))
            val res = runBlocking {
                AudioCache.warmWithDependencies(
                    cacheInstance = cache,
                    upstreamOverride = upstream,
                    stream = makeResolvedStream(hlsUrl, transport = "HLS"),
                    videoId = "hls_vid"
                )
            }
            assertTrue(res.success)
            assertTrue(res.isManifestOnly)
        } finally {
            cache.release()
        }
    }

    @Test
    fun streamHeaderRegistry_boundedWith500TracksSharingIdenticalHeadersAndProtectsActiveAndStandby() {
        StreamHeaderRegistry.clear()
        val sharedHeaders = mapOf("User-Agent" to "SameAgent/1.0", "Origin" to "https://music.youtube.com")
        val activeUrl = "https://rr1.googlevideo.com/videoplayback?id=active_1&itag=251"
        val standbyUrl = "https://rr2.googlevideo.com/videoplayback?id=standby_2&itag=251"

        StreamHeaderRegistry.register(activeUrl, sharedHeaders, setAsActive = true)
        StreamHeaderRegistry.register(standbyUrl, sharedHeaders, setAsActive = false, isStandby = true)

        repeat(500) { i ->
            StreamHeaderRegistry.register(
                url = "https://rr3.googlevideo.com/videoplayback?id=track_$i&itag=251",
                headers = sharedHeaders,
                setAsActive = false
            )
        }

        assertTrue("Registry must stay bounded <= 96 (was ${StreamHeaderRegistry.size()})", StreamHeaderRegistry.size() <= 96)
        assertTrue("Key map must stay bounded <= 96 (was ${StreamHeaderRegistry.keySize()})", StreamHeaderRegistry.keySize() <= 96)
        assertEquals("SameAgent/1.0", StreamHeaderRegistry.getHeaders(activeUrl)["User-Agent"])
        assertEquals("SameAgent/1.0", StreamHeaderRegistry.getHeaders(standbyUrl)["User-Agent"])
        // Range-bearing redirected URL sharing id=standby_2 must still resolve headers
        assertEquals(
            "SameAgent/1.0",
            StreamHeaderRegistry.getHeaders("https://rr9.googlevideo.com/videoplayback?id=standby_2&range=0-1000")["User-Agent"]
        )
    }

    @Test
    fun modulePlaybackResolver_forceRefreshConcurrencyAndStaleGenerationGuard() = runBlocking {
        val activeFirst = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val activeSecond = CompletableDeferred<Unit>()
        val releaseSecond = CompletableDeferred<Unit>()
        val calls = AtomicInteger(0)

        val module = object : PlaybackResolverModule {
            override val id = "conc_mod"
            override val displayName = "Conc"
            override val priority = 1
            override suspend fun resolve(videoId: String, profile: AudioQualityProfile): ResolvedPlaybackSource {
                val seq = calls.incrementAndGet()
                when (seq) {
                    1 -> {
                        activeFirst.complete(Unit)
                        releaseFirst.await()
                    }
                    2 -> {
                        activeSecond.complete(Unit)
                        releaseSecond.await()
                    }
                }
                val url = "https://rr1.googlevideo.com/videoplayback?id=$videoId&seq=$seq&expire=9999999999"
                return ResolvedPlaybackSource(
                    playbackUri = url,
                    mediaStreamUrl = url,
                    candidate = StreamFormatCandidate(url, 251, "audio/webm", 160_000, 48_000, null, 1_000L, 180_000L),
                    headers = mapOf("User-Agent" to "T"),
                    clientName = "Test",
                    moduleId = id,
                    transport = StreamTransportKind.DIRECT_AUDIO
                )
            }
        }
        val resolver = ModulePlaybackResolver(ModuleManager(api = null, initialModules = listOf(module)))

        // 1. Start slow normal resolution (#1)
        val oldNormal = async(Dispatchers.Default) {
            resolver.resolvePlaybackStream("vid_race", AudioQualityProfile.HIGH, forceRefresh = false)
        }
        activeFirst.await()

        // 2. Forced refresh (#2) arrives while #1 is in flight -> must NOT join #1, starts fresh #2
        val forced = async(Dispatchers.Default) {
            resolver.resolvePlaybackStream("vid_race", AudioQualityProfile.HIGH, forceRefresh = true)
        }
        activeSecond.await()

        // 3. Normal prefetch overlapping the active forced retry (#2) joins #2 instead of starting #3!
        val overlappingPrefetch = async(Dispatchers.Default) {
            resolver.resolvePlaybackStream("vid_race", AudioQualityProfile.HIGH, forceRefresh = false)
        }
        delay(40L)

        // Complete #2 first, then let stale #1 finish AFTER #2
        releaseSecond.complete(Unit)
        val forcedRes = forced.await()
        val overlapRes = overlappingPrefetch.await()
        assertTrue(forcedRes.isSuccess)
        assertTrue(overlapRes.isSuccess)
        assertTrue(forcedRes.getOrThrow().url.contains("seq=2"))
        assertTrue(overlapRes.getOrThrow().url.contains("seq=2"))

        // Now stale #1 completes -> cache MUST retain seq=2, NEVER overwritten by seq=1!
        releaseFirst.complete(Unit)
        oldNormal.await()
        val after = resolver.resolvePlaybackStream("vid_race", AudioQualityProfile.HIGH, forceRefresh = false)
        assertEquals(2, calls.get())
        assertTrue("Stale generation must not overwrite newer cache entry", after.getOrThrow().url.contains("seq=2"))

        // 4. Cancelled request followed by fresh request
        val slowCancelStarted = CompletableDeferred<Unit>()
        val cancelModule = object : PlaybackResolverModule {
            override val id = "cancel_mod"
            override val displayName = "Cancel"
            override val priority = 1
            val c = AtomicInteger(0)
            override suspend fun resolve(videoId: String, profile: AudioQualityProfile): ResolvedPlaybackSource {
                val n = c.incrementAndGet()
                if (n == 1) {
                    slowCancelStarted.complete(Unit)
                    delay(5_000L)
                }
                if (n == 2) throw IllegalStateException("Transient upstream fail")
                val u = "https://cdn.example.com/$videoId/$n"
                return ResolvedPlaybackSource(
                    playbackUri = u, mediaStreamUrl = u,
                    candidate = StreamFormatCandidate(u, 251, "audio/webm", 160_000, 48_000, null, 1_000L, 180_000L),
                    headers = emptyMap(), clientName = "Test", moduleId = id, transport = StreamTransportKind.DIRECT_AUDIO
                )
            }
        }
        val r2 = ModulePlaybackResolver(ModuleManager(api = null, initialModules = listOf(cancelModule)))
        val jCancel = async(Dispatchers.Default) { r2.resolvePlaybackStream("v_c", AudioQualityProfile.HIGH) }
        slowCancelStarted.await()
        jCancel.cancelAndJoin()
        val failed = r2.resolvePlaybackStream("v_c", AudioQualityProfile.HIGH)
        assertTrue(failed.isFailure)
        val recovered = r2.resolvePlaybackStream("v_c", AudioQualityProfile.HIGH)
        assertTrue(recovered.isSuccess)
        assertTrue(recovered.getOrThrow().url.endsWith("/3"))
    }

    @Test
    fun streamFailureClassifier_preservesValidCacheOnTransientErrorsAndEvictsOnlyOnCorruption() {
        val netErr = PlaybackException("timeout", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
        assertEquals(StreamFailureCategory.NETWORK_INTERRUPTION, StreamFailureClassifier.classify(netErr))
        assertFalse(StreamFailureClassifier.shouldEvictCachedAudio(StreamFailureClassifier.classify(netErr)))

        val throttleCause = HttpDataSource.InvalidResponseCodeException(429, "Too Many Requests", null, emptyMap(), DataSpec(Uri.parse("https://a")), ByteArray(0))
        val throttleErr = PlaybackException("429", throttleCause, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        assertEquals(StreamFailureCategory.SERVER_THROTTLING, StreamFailureClassifier.classify(throttleErr))
        assertFalse(StreamFailureClassifier.shouldEvictCachedAudio(StreamFailureClassifier.classify(throttleErr)))

        val authCause = HttpDataSource.InvalidResponseCodeException(403, "Forbidden", null, emptyMap(), DataSpec(Uri.parse("https://a")), ByteArray(0))
        val authErr = PlaybackException("403", authCause, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        assertEquals(StreamFailureCategory.HTTP_AUTH_OR_EXPIRED_URL, StreamFailureClassifier.classify(authErr))
        assertFalse(StreamFailureClassifier.shouldEvictCachedAudio(StreamFailureClassifier.classify(authErr)))

        val decoderErr = PlaybackException("dec", null, PlaybackException.ERROR_CODE_DECODING_FAILED)
        assertFalse(StreamFailureClassifier.shouldEvictCachedAudio(StreamFailureClassifier.classify(decoderErr)))

        val audioTrackErr = PlaybackException("aud", null, PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED)
        assertFalse(StreamFailureClassifier.shouldEvictCachedAudio(StreamFailureClassifier.classify(audioTrackErr)))

        val corruptErr = PlaybackException("parse", null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)
        assertTrue(StreamFailureClassifier.shouldEvictCachedAudio(StreamFailureClassifier.classify(corruptErr)))

        val cacheExc = PlaybackException("cache", Cache.CacheException("corrupt"), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        assertTrue(StreamFailureClassifier.shouldEvictCachedAudio(StreamFailureClassifier.classify(cacheExc)))
    }

    @Test
    fun streamFailureClassifier_urlResolutionFailuresNeverEvictValidCachedAudio() {
        fun httpError(code: Int) = PlaybackException(
            "http $code",
            HttpDataSource.InvalidResponseCodeException(code, "err", null, emptyMap(), DataSpec(Uri.parse("https://a")), ByteArray(0)),
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        )
        for (code in listOf(404, 410, 416)) {
            val category = StreamFailureClassifier.classify(httpError(code))
            assertEquals(StreamFailureCategory.INVALID_OR_GONE_URL, category)
            assertFalse("HTTP $code says nothing about the cached bytes", StreamFailureClassifier.shouldEvictCachedAudio(category))
        }
        val outOfRange = PlaybackException("range", null, PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        assertFalse(StreamFailureClassifier.shouldEvictCachedAudio(StreamFailureClassifier.classify(outOfRange)))

        val unsupported = PlaybackException("unsupported", null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)
        assertEquals(StreamFailureCategory.UNSUPPORTED_MEDIA_FORMAT, StreamFailureClassifier.classify(unsupported))
        assertFalse(StreamFailureClassifier.shouldEvictCachedAudio(StreamFailureClassifier.classify(unsupported)))

        // Only real evidence of damaged bytes evicts.
        val onlyEvicting = StreamFailureCategory.values().filter { StreamFailureClassifier.shouldEvictCachedAudio(it) }
        assertEquals(listOf(StreamFailureCategory.CORRUPT_CACHED_DATA), onlyEvicting)
    }

    @Test
    fun audioCache_streamUrlValidityCanBeRequiredToCoverTheWholePlayback() {
        val now = 1_000_000L
        val url = "https://rr1---sn-a.googlevideo.com/videoplayback?id=exp1&itag=251&expire=${now + 400L}"
        // 400 s left: fine for the default 3 minute margin, not for a 10 minute remaining song plus margin.
        assertTrue(AudioCache.isStreamUrlUnexpired(url, nowSec = now))
        assertFalse(AudioCache.isStreamUrlUnexpired(url, nowSec = now, minRemainingSec = 600L + 180L))
        assertTrue(AudioCache.isStreamUrlUnexpired(url, nowSec = now, minRemainingSec = 200L + 180L))
    }

    @Test
    fun audioCache_manyRegisteredStreamsNeverWipeTheEarlierMappings() {
        val firstUrl = "https://rr1---sn-a.googlevideo.com/videoplayback?id=first&itag=251&lmt=1&expire=9999999999"
        val firstKey = AudioCache.registerStreamIdentity("first_track", firstUrl, 251, lmt = "1")
        repeat(700) { i ->
            AudioCache.registerStreamIdentity(
                "t$i", "https://rr1---sn-a.googlevideo.com/videoplayback?id=o$i&itag=251&lmt=$i&expire=9999999999", 251, lmt = "$i"
            )
        }
        // Rotated URL for the same (videoId, itag, lmt) must still resolve to the same canonical key.
        val spec = DataSpec.Builder().setUri(firstUrl).build()
        assertEquals(firstKey, AudioCache.cacheKey(spec))
    }

    @Test
    fun streamFailureClassifier_parseErrorWithoutCachedBytesIsNotCacheCorruption() {
        val parse = PlaybackException("parse", null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)
        val withCache = StreamFailureClassifier.classify(parse, cacheHadBytes = true)
        val withoutCache = StreamFailureClassifier.classify(parse, cacheHadBytes = false)
        assertEquals(StreamFailureCategory.CORRUPT_CACHED_DATA, withCache)
        assertTrue(StreamFailureClassifier.shouldEvictCachedAudio(withCache))
        assertEquals(StreamFailureCategory.MALFORMED_MEDIA, withoutCache)
        assertFalse(StreamFailureClassifier.shouldEvictCachedAudio(withoutCache))
    }

    @Test
    fun streamFailureClassifier_httpStatusOutranksACacheExceptionInTheSameChain() {
        val http = HttpDataSource.InvalidResponseCodeException(403, "Forbidden", Cache.CacheException("unwinding"), emptyMap(), DataSpec(Uri.parse("https://a")), ByteArray(0))
        val err = PlaybackException("403", http, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        val category = StreamFailureClassifier.classify(err)
        assertEquals(StreamFailureCategory.HTTP_AUTH_OR_EXPIRED_URL, category)
        assertFalse(StreamFailureClassifier.shouldEvictCachedAudio(category))
    }

    @Test
    fun playbackDiagnosticsListener_isolatesStandbyDeckAndIgnoresSeekBuffering() {
        PlaybackDiagnostics.reset()
        val isStandbyActive = AtomicBoolean(false)
        val standbyListener = PlaybackDiagnosticsListener { isStandbyActive.get() }
        val activeListener = PlaybackDiagnosticsListener { true }

        val evt = AnalyticsListener.EventTime(0L, androidx.media3.common.Timeline.EMPTY, 0, null, 0L, androidx.media3.common.Timeline.EMPTY, 0, null, 0L, 0L)

        // Standby prepares in background -> must record standbyPrep, never active ready/rebuffers!
        standbyListener.onPlaybackStateChanged(evt, Player.STATE_BUFFERING)
        standbyListener.onPlaybackStateChanged(evt, Player.STATE_READY)

        assertEquals(0, PlaybackDiagnostics.snapshot().rebuffers)
        assertEquals(0L, PlaybackDiagnostics.snapshot().readyAvgMs)

        // Active plays, user seeks -> seek buffering must not count as network rebuffer
        activeListener.onPlaybackStateChanged(evt, Player.STATE_BUFFERING)
        activeListener.onPlaybackStateChanged(evt, Player.STATE_READY)
        val pos = Player.PositionInfo(null, 0, null, null, 0, 10_000L, 10_000L, 0, 0)
        activeListener.onPositionDiscontinuity(evt, pos, pos, Player.DISCONTINUITY_REASON_SEEK)
        activeListener.onPlaybackStateChanged(evt, Player.STATE_BUFFERING)
        activeListener.onPlaybackStateChanged(evt, Player.STATE_READY)

        assertEquals(0, PlaybackDiagnostics.snapshot().rebuffers)
    }

    @Test
    fun pulsePlayerController_endToEndPlayPauseResumeContinueListeningPreloadAndRapidSkip() = runBlocking {
        val fakeHost = FakeControllerDeckHost()
        PlaybackBridge.deckHost = fakeHost
        val repo = PulseServices.repository(context as android.app.Application)
        val controller = PulsePlayerController.createForTest(context, repo)
        val resolvedIds = mutableListOf<String>()
        controller.streamResolverOverrideForTest = { videoId, _, _ ->
            synchronized(resolvedIds) { resolvedIds += videoId }
            Result.success(
                makeResolvedStream(
                    url = "https://rr1.googlevideo.com/videoplayback?id=$videoId&itag=251&lmt=1&expire=9999999999",
                    transport = "DIRECT"
                )
            )
        }

        val tracks = (1..6).map { i ->
            TrackItem(videoId = "v$i", title = "Song $i", artist = "Artist $i", durationSeconds = 180)
        }
        val payloads = tracks.associate { t ->
            "https://rr1.googlevideo.com/videoplayback?id=${t.videoId}&itag=251&lmt=1&expire=9999999999" to
                ByteArray(128 * 1024) { 7 }
        }
        AudioCache.upstreamOverrideForTest = CountingMemoryDataSourceFactory(payloads)

        try {
            // Scenario 1: Play new song -> loads deck
            controller.playTrack(tracks[0], tracks)
            pumpUntil("Play v1 loads active deck", 3_000L) { fakeHost.activeMediaId == "v1" && fakeHost.loadCount == 1 }
            assertEquals(1, synchronized(resolvedIds) { resolvedIds.count { it == "v1" } })
            assertEquals(1, fakeHost.loadCount)
            fakeHost.setPosition(42_000L)

            // Scenario 2 & 3: Pause & resume (immediate and after pause window) -> zero re-resolves, zero prepare/load!
            controller.togglePlayPause()
            assertFalse(controller.playbackState.value.isPlaying)
            assertEquals(42_000L, fakeHost.activePositionMs)
            controller.togglePlayPause()
            assertTrue(fakeHost.activeIsPlaying)
            assertTrue(controller.playbackState.value.isPlaying)
            assertEquals(42_000L, fakeHost.activePositionMs)
            assertEquals(1, synchronized(resolvedIds) { resolvedIds.count { it == "v1" } })
            assertEquals(1, fakeHost.loadCount)

            // Scenario 4: Tap Continue Listening hero while already playing -> no restart, no re-resolve, queue preserved!
            controller.continueListeningOrPlay(tracks[0], listOf(tracks[0]))
            assertEquals(42_000L, fakeHost.activePositionMs)
            assertEquals(6, controller.playbackState.value.queue.size)
            assertEquals(1, synchronized(resolvedIds) { resolvedIds.count { it == "v1" } })
            assertEquals(1, fakeHost.loadCount)

            // Scenario 5: Tap Continue Listening while paused -> resumes without restarting or wiping queue
            controller.togglePlayPause()
            assertFalse(controller.playbackState.value.isPlaying)
            controller.continueListeningOrPlay(tracks[0], tracks)
            assertTrue(fakeHost.activeIsPlaying)
            assertEquals(42_000L, fakeHost.activePositionMs)
            assertEquals(1, synchronized(resolvedIds) { resolvedIds.count { it == "v1" } })

            // Scenario 8 & 9: Queue reorder & rapid 5-song skip -> no crash, no stale index, lands on final track cleanly
            controller.moveInQueue(2, 4)
            repeat(4) { controller.skipNext() }
            val expectedTrack = controller.playbackState.value.currentTrack
            assertNotNull(expectedTrack)
            pumpUntil("Rapid skip settles on expectedTrack ${expectedTrack?.videoId}", 3_000L) { fakeHost.activeMediaId == expectedTrack?.videoId }
            assertEquals(expectedTrack?.videoId, fakeHost.activeMediaId)

            // Persist session & test per-track resume store + restored Continue Listening
            fakeHost.setPosition(65_000L)
            controller.persistSessionNow()
            delay(150L)

            val store = PlaybackSessionStore(context)
            store.saveTrackPosition("recent_resumable", positionMs = 55_000L, durationMs = 180_000L)
            store.saveTrackPosition("recent_unresumable", positionMs = 1_000L, durationMs = 180_000L)
            assertTrue(store.hasResumablePosition("recent_resumable"))
            assertEquals(55_000L, store.getTrackPosition("recent_resumable"))
            assertFalse(store.hasResumablePosition("recent_unresumable"))
            assertEquals(0L, store.getTrackPosition("recent_unresumable"))

            // End first process cleanly, ensure real disk cache bytes exist for expectedTrack (simulating streamed playback bytes)
            controller.release()
            val cacheUrl = "https://rr1.googlevideo.com/videoplayback?id=${expectedTrack!!.videoId}&itag=251&lmt=1&expire=9999999999"
            AudioCache.cancelWarm(cacheUrl)
            delay(50L)
            val diskPayload = payloads.getValue(cacheUrl)
            val upstreamSeed = CountingMemoryDataSourceFactory(mapOf(cacheUrl to diskPayload))
            val seedCache = AudioCache.cache(context)
            val warmSeed = AudioCache.warmWithDependencies(
                cacheInstance = seedCache,
                upstreamOverride = upstreamSeed,
                stream = makeResolvedStream(cacheUrl, contentLength = diskPayload.size.toLong()),
                videoId = expectedTrack.videoId
            )
            val directGetBytes = runCatching { seedCache.getCachedBytes(warmSeed.cacheKey, 0L, 98304L) }
                .fold({ it.toString() }, { "ERR:${it.javaClass.simpleName}:${it.message}" })
            assertTrue(
                "Seed warm failed: $warmSeed | opens=${upstreamSeed.openCount.get()} | upBytes=${upstreamSeed.totalBytesServedFromUpstream.get()} | cacheSpace=${seedCache.cacheSpace} | keys=${seedCache.keys} | maxBytes=${PlaybackTuning.cacheLimitBytes} | direct=$directGetBytes",
                warmSeed.success && warmSeed.cachedBytes == diskPayload.size.toLong()
            )
            assertTrue(
                "Cache must report bytes at offset 47KB (key=${warmSeed.cacheKey}, at0=${AudioCache.cachedBytesAt(context, warmSeed.cacheKey, 0L, 98304L)})",
                AudioCache.isAudioCachedAt(context, warmSeed.cacheKey, 47_331L, 32_768L)
            )

            // Simulate process kill: new controller restores saved session and resumes at saved position from disk cache
            val fakeHost2 = FakeControllerDeckHost()
            PlaybackBridge.deckHost = fakeHost2
            val controller2 = PulsePlayerController.createForTest(context, repo)
            val secondResolves = mutableListOf<String>()
            controller2.streamResolverOverrideForTest = { id, _, _ ->
                synchronized(secondResolves) { secondResolves += id }
                Result.success(makeResolvedStream("https://rr1.googlevideo.com/videoplayback?id=$id&itag=251&lmt=1&expire=9999999999"))
            }
            controller2.restoreLastSession()
            pumpUntil("Restored session populates currentTrack", 2_000L) { controller2.playbackState.value.currentTrack?.videoId == expectedTrack.videoId }
            assertEquals(65_000L, controller2.playbackState.value.positionMs)
            controller2.continueListeningOrPlay(expectedTrack, tracks)
            pumpUntil("Continue Listening starts restored session on fakeHost2", 2_000L) { fakeHost2.activeMediaId == expectedTrack.videoId }
            assertEquals(expectedTrack.videoId, fakeHost2.activeMediaId)
            assertEquals(65_000L, fakeHost2.activePositionMs)
            assertFalse("Restored track ${expectedTrack.videoId} should reuse disk cache without resolving again (resolved=$secondResolves)", expectedTrack.videoId in secondResolves)
            controller2.release()
        } finally {
            runCatching { controller.release() }
        }
    }

    private fun saveRestorableSession(tracks: List<TrackItem>, positionMs: Long) {
        PlaybackSessionStore(context).save(
            SavedPlaybackSession(
                items = tracks.map { it.toQueueItem() },
                index = 0,
                positionMs = positionMs,
                durationMs = 240_000L
            )
        )
    }

    @Test
    fun restoredSession_isPreloadedPausedSoPlayIsInstant() = runBlocking {
        val tracks = listOf(
            TrackItem(videoId = "r1", title = "R1", artist = "A", durationSeconds = 240),
            TrackItem(videoId = "r2", title = "R2", artist = "A", durationSeconds = 240)
        )
        saveRestorableSession(tracks, positionMs = 90_000L)
        val fakeHost = FakeControllerDeckHost()
        PlaybackBridge.deckHost = fakeHost
        val repo = PulseServices.repository(context as android.app.Application)
        val controller = PulsePlayerController.createForTest(context, repo)
        val resolves = AtomicInteger(0)
        controller.streamResolverOverrideForTest = { id, _, _ ->
            resolves.incrementAndGet()
            Result.success(makeResolvedStream("https://rr1.googlevideo.com/videoplayback?id=$id&itag=251&lmt=1&expire=9999999999"))
        }
        try {
            controller.restoreLastSession()
            // Nobody tapped Play: the song is already loaded and buffered, paused, at the saved spot.
            pumpUntil("restored song is pre-loaded paused", 3_000L) { fakeHost.activeMediaId == "r1" }
            assertFalse("the pre-load must stay silent", fakeHost.activeIsPlaying)
            assertEquals(90_000L, fakeHost.activePositionMs)
            assertEquals(1, fakeHost.pausedLoadCount)
            assertEquals(0, fakeHost.loadCount)
            val resolvesBeforePlay = resolves.get()

            // Play is now just play(): no second resolve and no second load.
            controller.togglePlayPause()
            pumpUntil("Play after restore starts at once", 1_000L) { fakeHost.activeIsPlaying }
            assertEquals(resolvesBeforePlay, resolves.get())
            assertEquals(1, fakeHost.pausedLoadCount)
            assertEquals(0, fakeHost.loadCount)
            assertEquals(90_000L, fakeHost.activePositionMs)
        } finally {
            runCatching { controller.release() }
        }
    }

    private fun specFor(url: String): DataSpec = DataSpec.Builder().setUri(url).build()

    @Test
    fun differingPlaybackAndMediaUrls_shareOneCanonicalCacheKey_andSurviveAnIndexReload() {
        // The player opens `url`, the warmer opens `mediaStreamUrl`: here they are two different URLs for one stream.
        val media = "https://rr2.googlevideo.com/videoplayback?id=o-al1&itag=251&lmt=77&sig=a"
        val playback = "https://playback.example.com/streams/al1.webm"
        val stream = makeResolvedStream(media).copy(url = playback, useRangeChunks = true, rangeChunkSizeBytes = 262_144L)

        val key = AudioCache.canonicalKeyForStream("al1", stream)
        assertEquals("ytv:al1:251:77", key)
        assertEquals("the warmer's URL must map to the canonical key", key, AudioCache.cacheKey(specFor(media)))
        assertEquals("the player's URL must map to the SAME key", key, AudioCache.cacheKey(specFor(playback)))

        // Process death: every in-memory mapping is gone, only the saved index is left.
        AudioCache.recordResolvedStream(context, "al1", stream)
        AudioCache.persistIndexNow(context)
        AudioCache.releaseForTest()
        assertNotEquals("sanity: nothing is registered after the reset", key, AudioCache.cacheKey(specFor(playback)))

        val entry = AudioCache.getPersistedStream(context, "al1")
        assertNotNull(entry)
        assertEquals(playback, entry!!.playbackUri)
        assertEquals(media, entry.mediaStreamUrl)
        assertEquals(key, AudioCache.cacheKey(specFor(media)))
        assertEquals("the reloaded index must register the playback URL too", key, AudioCache.cacheKey(specFor(playback)))
        // the chunk settings go through the same saved index
        assertTrue(entry.useRangeChunks)
        assertEquals(262_144L, entry.rangeChunkSizeBytes)
    }

    @Test
    fun playbackAlias_isNotRegisteredForManifestsRangeSlicesOrIdenticalUrls() {
        val media = "https://rr3.googlevideo.com/videoplayback?id=o-neg&itag=251&lmt=9&sig=a"
        val key = AudioCache.registerStreamIdentity("neg", media, 251)
        assertEquals("ytv:neg:251:9", key)

        val synthetic = "pulse-dash://neg"
        val manifest = "https://manifest.googlevideo.com/api/manifest/hls_playlist/playlist.m3u8"
        val slice = "https://rr3.googlevideo.com/videoplayback?id=o-neg&itag=251&lmt=9&range=0-4095"
        assertFalse(AudioCache.registerPlaybackAlias(key, media, synthetic, "DASH"))
        assertFalse(AudioCache.registerPlaybackAlias(key, media, manifest, "HLS"))
        assertFalse(AudioCache.registerPlaybackAlias(key, media, slice, "DIRECT"))
        assertFalse(AudioCache.registerPlaybackAlias(key, media, media, "DIRECT"))
        assertFalse(AudioCache.registerPlaybackAlias("", media, "https://playback.example.com/x.webm", "DIRECT"))
        // a manifest or a byte slice must never be served the whole-stream audio entry
        listOf(synthetic, manifest, slice).forEach { assertNotEquals(key, AudioCache.cacheKey(specFor(it))) }
    }

    @Test
    fun savedSession_roundTripsRangeChunkSettings_andOldSessionsDefaultToUnchunked() {
        val store = PlaybackSessionStore(context)
        store.save(
            SavedPlaybackSession(
                items = listOf(TrackItem(videoId = "rt1", title = "RT", artist = "A", durationSeconds = 200).toQueueItem()),
                activeStreamUrl = "https://rr1.googlevideo.com/videoplayback?id=o-rt1&itag=251&lmt=1",
                activeUseRangeChunks = true,
                activeRangeChunkSizeBytes = 524_288L
            )
        )
        val loaded = store.load()
        assertNotNull(loaded)
        assertTrue(loaded!!.activeUseRangeChunks)
        assertEquals(524_288L, loaded.activeRangeChunkSizeBytes)

        // A session written before these fields existed has no such keys: it must still load, as "not chunked".
        val old = Json { ignoreUnknownKeys = true }.decodeFromString<SavedPlaybackSession>(
            """{"index":0,"positionMs":1000,"activeStreamUrl":"https://example.com/a","activeTransportLabel":"DIRECT"}"""
        )
        assertFalse(old.activeUseRangeChunks)
        assertEquals(0L, old.activeRangeChunkSizeBytes)
    }

    @Test
    fun restoredSession_keepsRangeChunkSettings_andBothUrlsShareTheSavedCacheKey() = runBlocking {
        val media = "https://rr1.googlevideo.com/videoplayback?id=o-rc1&itag=251&lmt=42&expire=9999999999"
        val playback = "https://playback.example.com/streams/rc1.webm"   // differs from the media URL
        val tracks = listOf(TrackItem(videoId = "rc1", title = "RC1", artist = "A", durationSeconds = 240))
        PlaybackSessionStore(context).save(
            SavedPlaybackSession(
                items = tracks.map { it.toQueueItem() },
                index = 0,
                positionMs = 30_000L,
                durationMs = 240_000L,
                activeStreamUrl = media,
                activePlaybackUri = playback,
                activeCacheKey = "ytv:rc1:251:42",
                activeTransportLabel = "DIRECT",
                activeContentLengthBytes = 4_000_000L,
                activeStreamResolvedAtMs = 5L,
                activeUseRangeChunks = true,
                activeRangeChunkSizeBytes = 262_144L
            )
        )
        val fakeHost = FakeControllerDeckHost()
        PlaybackBridge.deckHost = fakeHost
        val repo = PulseServices.repository(context as android.app.Application)
        val controller = PulsePlayerController.createForTest(context, repo)
        controller.streamResolverOverrideForTest = { id, _, _ ->
            Result.success(makeResolvedStream("https://rr1.googlevideo.com/videoplayback?id=$id&itag=251&lmt=1&expire=9999999999"))
        }
        try {
            controller.restoreLastSession()
            pumpUntil("restored song shown", 2_000L) { controller.playbackState.value.currentTrack?.videoId == "rc1" }
            // Both URLs are read in chunks, with the SAVED chunk size (not false / 0).
            assertTrue(ChunkedReads.isChunked(media))
            assertTrue(ChunkedReads.isChunked(playback))
            assertEquals(262_144L, ChunkedReads.chunkSizeFor(media, -1L))
            assertEquals(262_144L, ChunkedReads.chunkSizeFor(playback, -1L))
            // ...and both land on the one cache entry.
            assertEquals("ytv:rc1:251:42", AudioCache.cacheKey(specFor(media)))
            assertEquals("ytv:rc1:251:42", AudioCache.cacheKey(specFor(playback)))
        } finally {
            runCatching { controller.release() }
        }
    }

    @Test
    fun restoredSession_playTappedWhilePreloading_playsWhenReadyWithoutASecondResolve() = runBlocking {
        val tracks = listOf(TrackItem(videoId = "s1", title = "S1", artist = "A", durationSeconds = 240))
        saveRestorableSession(tracks, positionMs = 60_000L)
        val fakeHost = FakeControllerDeckHost()
        PlaybackBridge.deckHost = fakeHost
        val repo = PulseServices.repository(context as android.app.Application)
        val controller = PulsePlayerController.createForTest(context, repo)
        val resolves = AtomicInteger(0)
        // The controller runs on the (paused) Robolectric main looper, whose clock never advances while polling, so a
        // delay() here would never finish. A gate the test opens by hand keeps the lookup "in flight" without any clock.
        val gate = CompletableDeferred<Unit>()
        controller.streamResolverOverrideForTest = { id, _, _ ->
            resolves.incrementAndGet()
            gate.await()
            Result.success(makeResolvedStream("https://rr1.googlevideo.com/videoplayback?id=$id&itag=251&lmt=1&expire=9999999999"))
        }
        try {
            controller.restoreLastSession()
            pumpUntil("restored song shown", 2_000L) { controller.playbackState.value.currentTrack?.videoId == "s1" }
            pumpUntil("pre-load lookup is in flight", 2_000L) { resolves.get() == 1 }
            controller.togglePlayPause()                    // tapped before the pre-load finished
            assertFalse("nothing may play while the pre-load is still loading", fakeHost.activeIsPlaying)
            gate.complete(Unit)                             // the lookup now finishes
            pumpUntil("starts as soon as the pre-load is ready", 4_000L) { fakeHost.activeIsPlaying }
            assertEquals("Play must reuse the running pre-load, not resolve again", 1, resolves.get())
            assertEquals(1, fakeHost.pausedLoadCount)
            assertEquals(0, fakeHost.loadCount)
            assertEquals("s1", fakeHost.activeMediaId)
            assertEquals(60_000L, fakeHost.activePositionMs)
        } finally {
            runCatching { controller.release() }
        }
    }

    @Test
    fun moduleManager_initializeAllIsSingleFlightAcrossConcurrentCallers() = runBlocking {
        val initCalls = AtomicInteger(0)
        val initStarted = CompletableDeferred<Unit>()
        val allowFinish = CompletableDeferred<Unit>()
        val mod = object : PlaybackResolverModule {
            override val id = "init_mod"
            override val displayName = "Init"
            override val priority = 1
            override suspend fun initialize() {
                initCalls.incrementAndGet()
                initStarted.complete(Unit)
                allowFinish.await()
            }
            override suspend fun resolve(videoId: String, profile: AudioQualityProfile): ResolvedPlaybackSource? = null
        }
        val manager = ModuleManager(api = null, initialModules = listOf(mod))
        val callers = (1..5).map {
            async(Dispatchers.Default) {
                manager.initializeAll()
                assertTrue("Caller must wait until single-flight initialization finishes", manager.moduleHealth.value.first().initialized)
            }
        }
        initStarted.await()
        delay(40L)
        assertEquals(1, initCalls.get())
        allowFinish.complete(Unit)
        callers.awaitAll()
        assertEquals(1, initCalls.get())
    }

    @Test
    fun pulsePlayerController_prefetchReadinessProgressionAndQualityChangeInvalidation() = runBlocking {
        val fakeHost = FakeControllerDeckHost()
        PlaybackBridge.deckHost = fakeHost
        val repo = PulseServices.repository(context as android.app.Application)
        val controller = PulsePlayerController.createForTest(context, repo)
        val q2Resolves = AtomicInteger(0)
        val urls = mapOf(
            "https://rr1.googlevideo.com/videoplayback?id=q2&itag=251&lmt=1&expire=9999999999" to ByteArray(96 * 1024) { 3 },
            "https://rr1.googlevideo.com/videoplayback?id=q1&itag=251&lmt=1&expire=9999999999" to ByteArray(96 * 1024) { 4 }
        )
        AudioCache.upstreamOverrideForTest = CountingMemoryDataSourceFactory(urls)
        controller.streamResolverOverrideForTest = { videoId, _, _ ->
            if (videoId == "q2") q2Resolves.incrementAndGet()
            Result.success(
                makeResolvedStream(
                    url = "https://rr1.googlevideo.com/videoplayback?id=$videoId&itag=251&lmt=1&expire=9999999999",
                    contentLength = 96L * 1024L
                )
            )
        }
        val qTracks = listOf(
            TrackItem(videoId = "q1", title = "Q1", artist = "A", durationSeconds = 180),
            TrackItem(videoId = "q2", title = "Q2", artist = "A", durationSeconds = 180)
        )
        try {
            repo.setAudioQuality(AudioQualityProfile.HIGH)
            controller.playTrack(qTracks[0], qTracks)
            pumpUntil("q1 ready", 3_000L) { fakeHost.activeMediaId == "q1" }
            pumpUntil("q2 audio cache ready / player ready", 4_000L) {
                val st = controller.prefetchStatus.value
                st.videoId == "q2" && (st.readiness == PrefetchReadiness.PLAYER_READY || st.readiness == PrefetchReadiness.AUDIO_CACHE_READY)
            }
            val resolvesBeforeQualityChange = q2Resolves.get()
            assertTrue(controller.prefetchStatus.value.warmedBytes >= 96L * 1024L)

            // Changing quality mid-session must invalidate stale-quality preload and re-prefetch with new quality
            repo.setAudioQuality(AudioQualityProfile.DATA_SAVER)
            pumpUntil("quality change invalidates and re-prefetches q2", 4_000L) {
                val st = controller.prefetchStatus.value
                q2Resolves.get() > resolvesBeforeQualityChange &&
                    st.videoId == "q2" &&
                    st.readiness == PrefetchReadiness.PLAYER_READY
            }
        } finally {
            runCatching { repo.setAudioQuality(AudioQualityProfile.HIGH) }
            runCatching { controller.release() }
        }
    }

    @Test
    fun pulsePlayerController_failedPrefetchLeavesNoStalePreloadAndRetriesAreBackedOff() = runBlocking {
        val fakeHost = FakeControllerDeckHost()
        PlaybackBridge.deckHost = fakeHost
        val repo = PulseServices.repository(context as android.app.Application)
        val controller = PulsePlayerController.createForTest(context, repo)
        val f2Resolves = AtomicInteger(0)
        // f2 resolves fine, but the upstream has no bytes for it, so warming its audio fails.
        AudioCache.upstreamOverrideForTest = CountingMemoryDataSourceFactory(emptyMap())
        controller.streamResolverOverrideForTest = { videoId, _, _ ->
            if (videoId == "f2") f2Resolves.incrementAndGet()
            Result.success(
                makeResolvedStream(
                    url = "https://rr1.googlevideo.com/videoplayback?id=$videoId&itag=251&lmt=1&expire=9999999999",
                    contentLength = 96L * 1024L
                )
            )
        }
        val fTracks = listOf(
            TrackItem(videoId = "f1", title = "F1", artist = "A", durationSeconds = 180),
            TrackItem(videoId = "f2", title = "F2", artist = "A", durationSeconds = 180)
        )
        try {
            controller.playTrack(fTracks[0], fTracks)
            pumpUntil("f1 active", 3_000L) { fakeHost.activeMediaId == "f1" }
            pumpUntil("f2 prefetch reported as failed", 4_000L) {
                val st = controller.prefetchStatus.value
                st.videoId == "f2" && st.readiness == PrefetchReadiness.FAILED
            }

            // The failed preload must not have been handed to the player as the gapless next item.
            assertEquals(1, fakeHost.queuedItemCount)

            // And the failure must not be retried in a tight loop: the back-off holds the next attempt off.
            val resolvesAfterFailure = f2Resolves.get()
            repeat(10) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(50L)
            }
            assertEquals(resolvesAfterFailure, f2Resolves.get())
            assertEquals(1, fakeHost.queuedItemCount)
        } finally {
            runCatching { controller.release() }
        }
    }

    private suspend fun pumpUntil(label: String, timeoutMs: Long, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            delay(25L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Timed out waiting for: $label", predicate())
    }

    /** Serves its payload slowly (8 KB per ~40 ms) so a writer is observably "in progress" while a test acts. */
    private class SlowMemoryDataSourceFactory(
        private val payloadByUrl: Map<String, ByteArray>
    ) : DataSource.Factory {
        val openCount = AtomicInteger(0)

        override fun createDataSource(): DataSource = object : BaseDataSource(/* isNetwork = */ true) {
            private var stream: ByteArrayInputStream? = null
            private var uri: Uri? = null

            override fun open(dataSpec: DataSpec): Long {
                transferInitializing(dataSpec)
                openCount.incrementAndGet()
                uri = dataSpec.uri
                val bytes = payloadByUrl[dataSpec.uri.toString()] ?: ByteArray(0)
                val pos = dataSpec.position.toInt().coerceIn(0, bytes.size)
                val len = if (dataSpec.length > 0 && pos + dataSpec.length <= bytes.size) dataSpec.length.toInt() else bytes.size - pos
                stream = ByteArrayInputStream(bytes, pos, len)
                transferStarted(dataSpec)
                return len.toLong()
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                Thread.sleep(40L)
                val n = stream?.read(buffer, offset, minOf(length, 8 * 1024)) ?: -1
                if (n > 0) bytesTransferred(n)
                return n
            }

            override fun getUri(): Uri? = uri
            override fun close() {
                stream?.close()
                stream = null
                if (uri != null) {
                    transferEnded()
                    uri = null
                }
            }
        }
    }

    private class FakeControllerDeckHost : CrossfadeDeckHost {
        private var listener: CrossfadeDeckHost.Listener? = null
        private val items = mutableListOf<MediaItem>()
        private var posMs = 0L
        var loadCount = 0
        /** How many times a song was loaded PAUSED (the instant-resume pre-load), as opposed to [loadCount]. */
        var pausedLoadCount = 0
        /** Media items currently queued in the fake player (the active one plus any gapless-next item). */
        val queuedItemCount: Int get() = items.size

        override var activeMediaId: String? = null
        override val activePositionMs: Long get() = posMs
        override var activeDurationMs: Long = 180_000L
        override var activeIsPlaying: Boolean = false
        override var activePlayWhenReady: Boolean = false
        override var activePlaybackState: Int = Player.STATE_IDLE

        fun setPosition(p: Long) { posMs = p }

        override fun setActiveVolume(volume: Float) {}
        override fun setOutgoingVolume(volume: Float) {}
        override fun setPlaybackParameters(params: PlaybackParameters) {}
        override fun setRepeatMode(repeatMode: Int) {}

        override fun playActive() {
            activePlayWhenReady = true
            activeIsPlaying = true
            listener?.onActiveIsPlayingChanged(true)
        }

        override fun pauseActive() {
            activePlayWhenReady = false
            activeIsPlaying = false
            listener?.onActiveIsPlayingChanged(false)
        }

        override fun seekActive(positionMs: Long) { posMs = positionMs }

        override fun loadAndPlayOnActive(item: MediaItem, startPositionMs: Long) {
            loadCount++
            items.clear()
            items += item
            activeMediaId = item.mediaId
            posMs = startPositionMs
            activePlaybackState = Player.STATE_READY
            activePlayWhenReady = true
            activeIsPlaying = true
            listener?.onActivePlaybackStateChanged(Player.STATE_READY)
            listener?.onActiveIsPlayingChanged(true)
        }

        override fun loadPausedOnActive(item: MediaItem, startPositionMs: Long) {
            pausedLoadCount++
            items.clear()
            items += item
            activeMediaId = item.mediaId
            posMs = startPositionMs
            activePlaybackState = Player.STATE_READY
            activePlayWhenReady = false
            activeIsPlaying = false
            listener?.onActivePlaybackStateChanged(Player.STATE_READY)
        }

        override fun stopAndClearActive() {
            items.clear()
            activeMediaId = null
            activeIsPlaying = false
            activePlayWhenReady = false
            activePlaybackState = Player.STATE_IDLE
        }

        override fun addGaplessNextItem(item: MediaItem) { items += item }
        override fun clearGaplessNextItems() { if (items.size > 1) items.subList(1, items.size).clear() }
        override suspend fun prepareStandby(item: MediaItem, playbackParameters: PlaybackParameters, timeoutMs: Long): Boolean = true
        override fun isStandbyReady(mediaId: String): Boolean = true
        override fun commitStandbyToActive(expectedMediaId: String): CrossfadeCommitResult? = null
        override fun pauseBothDecks() { pauseActive() }
        override fun resumeBothDecks() { playActive() }
        override fun stopAndClearOutgoing() {}
        override fun clearStandby() {}
        override fun setEventListener(listener: CrossfadeDeckHost.Listener?) { this.listener = listener }
    }
}
