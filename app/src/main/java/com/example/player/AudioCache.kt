package com.example.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.example.data.innertube.ResolvedAudioStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Persistent audio cache shared by ExoPlayer playback, next-track prefetch, and Continue Listening.
 *
 * - Every byte ExoPlayer streams is kept on disk in a single bounded [SimpleCache] (LRU).
 * - Prefetch ([warm]) and ExoPlayer playback ([lazyCachedFactory]) resolve cache entries through
 *   one canonical identity ([cacheKeyForStream] / [keyForUri]) keyed by `(videoId, itag, lmt)` when
 *   known (or Googlevideo `id:itag:lmt`), stripping ephemeral `expire=`, `sig=`, `ip=`, `ei=`, and
 *   CDN host variations so prefetched audio is reused seamlessly without re-downloading.
 * - Explicit `range=` URLs stay isolated so partial range requests never alias full streams.
 * - Active [CacheWriter] warm jobs are tracked by cache key and cancelled immediately if ExoPlayer
 *   starts playing that stream, preventing `SimpleCache` span write-lock contention.
 */
@UnstableApi
object AudioCache {
    private val maxBytes: Long get() = PlaybackTuning.cacheLimitBytes
    internal const val DEFAULT_WARM_BYTES = 1024L * 1024L
    internal const val PROGRESSIVE_WARM_BYTES = 2048L * 1024L
    private const val STREAM_INDEX_PREFS = "mixtape_audio_stream_index"
    private const val STREAM_INDEX_KEY = "entries_v1"
    private const val MAX_STREAM_INDEX = 200
    private const val MAX_REGISTERED_KEYS = 2048
    private const val RECOVERY_CACHE_DIR = "audio_cache_recovery"
    /** How long [evict] / [clear] wait for a cancelled writer to finish unwinding before giving up on that key. */
    private const val WRITER_UNWIND_TIMEOUT_MS = 3_000L

    @Volatile
    private var cache: SimpleCache? = null

    /** Maps resolved stream URLs -> canonical `ytv:<videoId>:<itag>:<lmt>` keys so URL re-resolves hit disk cache. */
    private val registeredCacheKeys: MutableMap<String, String> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(256, 0.75f, true) {
            // Least-recently-used mappings fall out one at a time; never a wholesale wipe that would also drop the
            // mapping of the stream that is playing right now.
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > MAX_REGISTERED_KEYS
        }
    )

    /** Streams currently warming or downloading via [CacheWriter]; cancelled if playback needs the span. */
    private val warming = ConcurrentHashMap.newKeySet<String>()
    private val activeWriters = ConcurrentHashMap<String, CacheWriter>()
    private val activeWarmJobs = ConcurrentHashMap<String, Job>()
    private val activeWarmCalls = ConcurrentHashMap<String, okhttp3.Call>()
    /**
     * Completed by the writer itself (after its data source is closed) so [evict] / [clear] can wait until the writer has
     * really finished unwinding before they delete the cache resource underneath it.
     */
    private val activeWriterDone = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val currentWarmKey = ThreadLocal<String?>()
    /** Cache keys that a playback data source has open right now (count per key). Clear Cache leaves these alone. */
    private val openReaders = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
    @Volatile internal var upstreamOverrideForTest: DataSource.Factory? = null
    private val evictMutex = kotlinx.coroutines.sync.Mutex()

    /** Separated result from [warmDetailed] so prefetch never treats URL resolution or unverified writes as ready. */
    data class WarmResult(
        val success: Boolean,
        val cachedBytes: Long = 0L,
        val cacheKey: String = "",
        val isManifestOnly: Boolean = false,
        val failureReason: String? = null
    )

    private val indexJson = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val indexLock = Any()
    private val memoryStreamIndex = LinkedHashMap<String, PersistedStreamEntry>(MAX_STREAM_INDEX, 0.75f, true)
    @Volatile private var indexLoaded = false

    @Serializable
    data class PersistedStreamEntry(
        val videoId: String,
        val playbackUri: String,
        val mediaStreamUrl: String,
        val cacheKey: String,
        val mimeTypeOverride: String? = null,
        val transportLabel: String = "DIRECT",
        val headers: Map<String, String> = emptyMap(),
        val profileId: String? = null,
        val moduleId: String? = null,
        val bitrateBps: Int = 0,
        val sampleRateHz: Int = 0,
        val loudnessDb: Double? = null,
        val contentLengthBytes: Long = 0L,
        val technicalBadge: String = "",
        val resolvedAtMs: Long = 0L,
        val dashMpdXml: String? = null,
        /** Bounded Range chunks are needed to read this URL (restored on reuse so a cold start reads it the same way). */
        val useRangeChunks: Boolean = false,
        val rangeChunkSizeBytes: Long = 0L
    )

    private val httpClient: OkHttpClient by lazy {
        com.example.net.NetworkResilience.newBuilder()
            .addInterceptor(PoTokenRetryInterceptor())
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    @Volatile private var evictor: AdaptiveCacheEvictor? = null

    // Limit changes arrive in bursts (a slider drag). They are coalesced: any number of calls while a trim runs set one
    // "dirty" flag, and the single worker re-reads the CURRENT limit until nothing changed, so trims never overlap or queue up.
    private val trimDirty = java.util.concurrent.atomic.AtomicBoolean(false)
    private val trimRunning = java.util.concurrent.atomic.AtomicBoolean(false)
    private val trimExecutor: java.util.concurrent.ExecutorService by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "audio-cache-trim").apply { isDaemon = true } }
    }

    /** Applies a new cache size limit to the open cache (trims oldest spans), off the main thread when called from it. */
    fun onCacheLimitChanged() {
        if (evictor == null) return
        trimDirty.set(true)
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            runTrims()
        } else {
            startTrimWorker()
        }
    }

    private fun startTrimWorker() {
        if (!trimRunning.compareAndSet(false, true)) return  // the running worker will see the dirty flag
        trimExecutor.execute {
            try {
                drainTrims()
            } finally {
                trimRunning.set(false)
                // a change that landed after the last check but before the flag was cleared must not be lost
                if (trimDirty.get()) startTrimWorker()
            }
        }
    }

    /** Non-main callers trim on their own thread, but still through the same flag so concurrent calls do not overlap. */
    private fun runTrims() {
        if (!trimRunning.compareAndSet(false, true)) return
        try {
            drainTrims()
        } finally {
            trimRunning.set(false)
            if (trimDirty.get()) startTrimWorker()
        }
    }

    private fun drainTrims() {
        while (trimDirty.getAndSet(false)) {
            val activeEvictor = evictor ?: return
            runCatching { activeEvictor.setMaxBytes(maxBytes) }
        }
    }

    @Synchronized
    internal fun cache(context: Context): SimpleCache {
        cache?.let { return it }
        val app = context.applicationContext
        fun open(dirName: String) = SimpleCache(
            File(app.cacheDir, dirName),
            AdaptiveCacheEvictor(maxBytes).also { evictor = it },
            StandaloneDatabaseProvider(app)
        ).also { c -> evictor?.attach(c) }
        val created = try {
            open("audio_cache").also {
                // The normal cache opened fine, so an old fallback folder from an earlier failure is just dead weight.
                runCatching {
                    File(app.cacheDir, RECOVERY_CACHE_DIR).takeIf { d -> d.exists() }?.deleteRecursively()
                }
            }
        } catch (first: Throwable) {
            com.example.security.SafeLog.w("AudioCache", "Audio cache could not be opened, recreating it", first)
            runCatching { File(app.cacheDir, "audio_cache").deleteRecursively() }
            try {
                open("audio_cache")
            } catch (second: Throwable) {
                com.example.security.SafeLog.w("AudioCache", "Recreated cache failed, using a fresh directory", second)
                runCatching { File(app.cacheDir, RECOVERY_CACHE_DIR).deleteRecursively() }
                open(RECOVERY_CACHE_DIR)
            }
        }
        cache = created
        return created
    }

    /**
     * Opens the cache on a background thread so SQLite index init never blocks the main thread.
     */
    fun preInit(context: Context) {
        val app = context.applicationContext
        if (cache != null && indexLoaded) return
        Thread({
            runCatching { cache(app) }
            runCatching { ensureIndexLoaded(app) }
        }, "audio-cache-init").apply { isDaemon = true }.start()
    }

    /**
     * Playback data source factory used by ExoPlayer. Opens the cache lazily on ExoPlayer's loader
     * thread and reports genuine cache hits, misses, cache bytes read, and network bytes downloaded.
     */
    fun lazyCachedFactory(context: Context): DataSource.Factory {
        val app = context.applicationContext
        return DataSource.Factory { playbackCachedFactory(app).createDataSource() }
    }

    /** Registers canonical cache identity for [url] so prefetch and playback always match on disk. */
    fun registerStreamIdentity(
        videoId: String,
        url: String,
        itag: Int,
        lmt: String = "",
        contentLengthBytes: Long = 0L
    ): String {
        if (url.isBlank()) return ""
        val uri = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return url
        val range = extractParam(uri, "range")
        if (!range.isNullOrBlank()) {
            return keyForUri(uri)
        }
        val isGoogleMedia = uri.host?.contains("googlevideo.com") == true
        if (!isGoogleMedia || videoId.isBlank()) {
            return keyForUri(uri)
        }
        val resolvedItag = itag.takeIf { it > 0 }?.toString() ?: extractParam(uri, "itag").orEmpty()
        val resolvedLmt = lmt.ifBlank { extractParam(uri, "lmt").orEmpty() }
        val suffix = resolvedLmt.ifBlank {
            if (contentLengthBytes > 0L) "cl$contentLengthBytes" else extractParam(uri, "id").orEmpty()
        }
        if (resolvedItag.isBlank() || suffix.isBlank()) {
            return keyForUri(uri)
        }
        val canonicalKey = "ytv:$videoId:$resolvedItag:$suffix"
        registeredCacheKeys[url] = canonicalKey
        // Also remember under the googlevideo id:itag:lmt fallback if present so slight URL normalization matches
        val gKey = keyForUri(uri)
        if (gKey != url) registeredCacheKeys[gKey] = canonicalKey
        return canonicalKey
    }

    fun canonicalKeyForStream(videoId: String, stream: ResolvedAudioStream): String {
        val uri = runCatching { android.net.Uri.parse(stream.mediaStreamUrl) }.getOrNull()
        val lmt = uri?.let { extractParam(it, "lmt") }.orEmpty()
        val key = registerStreamIdentity(
            videoId = videoId,
            url = stream.mediaStreamUrl,
            itag = stream.candidate.itag,
            lmt = lmt,
            contentLengthBytes = stream.candidate.contentLengthBytes
        )
        // The player opens [ResolvedAudioStream.url], the downloader / warmer opens [mediaStreamUrl]: when those differ
        // but are the same audio they must land on the same disk-cache entry.
        registerPlaybackAlias(key, stream.mediaStreamUrl, stream.url, stream.transportLabel)
        return key
    }

    /**
     * Makes [playbackUri] resolve to the same [canonicalKey] as [mediaStreamUrl] (and the alias key of [playbackUri]
     * too), so the player, the warmer and a restored session all read and write ONE cache entry for one stream.
     *
     * Only done when the two really are the same audio bytes: a reusable plain transport (DIRECT / PROGRESSIVE over
     * http). A manifest or the synthetic `pulse-dash://` URI is a different resource, so mapping it onto the audio key
     * would make the cache serve audio bytes for a manifest request. A URL carrying an explicit `range=` is only a
     * slice of the stream and is never aliased either (same rule as [registerStreamIdentity]).
     *
     * @return true if [playbackUri] was registered.
     */
    internal fun registerPlaybackAlias(
        canonicalKey: String,
        mediaStreamUrl: String,
        playbackUri: String,
        transportLabel: String
    ): Boolean {
        if (canonicalKey.isBlank() || playbackUri.isBlank() || playbackUri == mediaStreamUrl) return false
        if (!isReusableTransport(transportLabel, playbackUri)) return false
        val uri = runCatching { android.net.Uri.parse(playbackUri) }.getOrNull() ?: return false
        if (!extractParam(uri, "range").isNullOrBlank()) return false
        registeredCacheKeys[playbackUri] = canonicalKey
        val aliasKey = keyForUri(uri)
        if (aliasKey != playbackUri) registeredCacheKeys[aliasKey] = canonicalKey
        return true
    }

    /** Releases cached [SimpleCache] instance cleanly (used by tests between isolated temp directories). */
    @Synchronized
    internal fun releaseForTest() {
        activeWriters.values.forEach { runCatching { it.cancel() } }
        activeWriters.clear()
        activeWarmCalls.values.forEach { runCatching { it.cancel() } }
        activeWarmCalls.clear()
        activeWarmJobs.values.forEach { runCatching { it.cancel() } }
        activeWarmJobs.clear()
        activeWriterDone.clear()
        warming.clear()
        registeredCacheKeys.clear()
        runCatching { cache?.release() }
        cache = null
        evictor = null
        synchronized(indexLock) {
            memoryStreamIndex.clear()
            indexLoaded = false
        }
    }

    internal fun noteReaderOpened(key: String) {
        openReaders.computeIfAbsent(key) { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet()
    }

    internal fun noteReaderClosed(key: String) {
        openReaders[key]?.let { count ->
            if (count.decrementAndGet() <= 0) openReaders.remove(key, count)
        }
    }

    private fun isKeyInUse(key: String): Boolean = (openReaders[key]?.get() ?: 0) > 0

    /**
     * Cache keys the player depends on even when no data source has them open at this instant: the stream that is playing
     * (ExoPlayer closes and re-opens its data source on seeks, rebuffers and chunk hand-overs, so an open-reader count alone
     * can read zero for a moment) and the prepared next stream. Set by the player controller; Clear Cache never removes them.
     */
    @Volatile internal var protectedKeysProvider: (() -> Set<String>)? = null

    private fun protectedKeys(): Set<String> =
        runCatching { protectedKeysProvider?.invoke() }.getOrNull().orEmpty().filterTo(HashSet()) { it.isNotBlank() }

    /** True while a [CacheWriter] (warm / download) is running on any cache key of [url]. */
    fun hasActiveWriter(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return warmKeysFor(url).any { activeWriters.containsKey(it) || activeWarmJobs[it]?.isActive == true }
    }

    /**
     * Deletes cached audio (Settings > Clear cache). Call from a background thread.
     *
     * Safe while something is playing: streams a playback data source has open right now are kept (deleting them under
     * the player would break its cache writes and force it to re-download), their identity mappings and resume entries
     * are kept with them, and writers are cancelled and awaited before anything is removed.
     */
    fun clear(context: Context) {
        runBlocking { clearSafely(context) }
    }

    suspend fun clearSafely(context: Context) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        evictMutex.withLock {
            val c = cache(app)
            val protectedByPlayer = protectedKeys()
            val inUse = HashSet<String>()
            // Writers are cancelled per key inside claimKeyForEviction, so a warm of the player's own (protected) next
            // stream is not torn down just because the user cleared the cache.
            for (key in c.keys.toList()) {
                if (isKeyInUse(key) || key in protectedByPlayer) {
                    inUse += key
                    continue
                }
                // Wait for any writer on this key to finish and hold the key so none can start while it is removed.
                if (!claimKeyForEviction(key)) {
                    com.example.security.SafeLog.w("AudioCache", "Writer still active, leaving its cache resource")
                    continue
                }
                try {
                    runCatching { c.removeResource(key) }
                } finally {
                    warming.remove(key)
                }
            }
            inUse += protectedByPlayer
            synchronized(registeredCacheKeys) {
                registeredCacheKeys.entries.removeIf { it.value !in inUse }
            }
            ensureIndexLoaded(app)
            synchronized(indexLock) {
                memoryStreamIndex.entries.removeIf { it.value.cacheKey !in inUse }
                indexLoaded = true
            }
            persistIndexNow(app)
        }
    }

    /** Bytes currently stored on disk. */
    @Synchronized
    fun sizeBytes(context: Context): Long = runCatching { cache(context).cacheSpace }.getOrDefault(0L)

    /**
     * Network layer: OkHttp + per-stream headers ([StreamHeaderRegistry]). Warm requests also register active OkHttp
     * [okhttp3.Call]s by cache key so [cancelWarm] aborts blocked sockets immediately. Playback wraps this per read
     * session with [SessionTrackingDataSource] for byte / connect diagnostics.
     */
    private fun upstreamFactory(): DataSource.Factory {
        val callFactory = okhttp3.Call.Factory { request ->
            val call = httpClient.newCall(request)
            currentWarmKey.get()?.let { key ->
                activeWarmCalls[key] = call
            }
            call
        }
        val http = OkHttpDataSource.Factory(callFactory)
        val resolving = ResolvingDataSource.Factory(http) { dataSpec ->
            val headers = StreamHeaderRegistry.getHeaders(dataSpec.uri.toString())
            if (headers.isEmpty()) {
                dataSpec
            } else {
                val merged = LinkedHashMap<String, String>(dataSpec.httpRequestHeaders)
                headers.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) merged[k] = v }
                dataSpec.buildUpon().setHttpRequestHeaders(merged).build()
            }
        }
        return DataSource.Factory {
            ChunkedRangeDataSource(resolving.createDataSource(), refresher = { failed ->
                PoTokenUrlRefresher.refresh?.invoke(failed.toString())?.let { ChunkedRangeDataSource.Replacement(android.net.Uri.parse(it)) }
            })
        }
    }

    /**
     * Accounting for ONE cache read session (one open()..close() of a playback data source). Everything in it is
     * written from the single loader thread that drives that data source, so plain fields are enough.
     */
    private class ReadSession {
        @Volatile var cachedBytes = 0L       // served by SimpleCache (reported by CacheDataSource's event listener)
        @Volatile var upstreamBytes = 0L     // served by the network (counted at the upstream data source)
        @Volatile var upstreamOpenNs = 0L    // time spent opening upstream connections, excluded from lookup timing

        fun reset() {
            cachedBytes = 0L
            upstreamBytes = 0L
            upstreamOpenNs = 0L
        }
    }

    /** Wraps the upstream of one read session: counts bytes actually pulled over the network and HTTP connect time. */
    private class SessionTrackingDataSource(
        private val upstream: DataSource,
        private val session: ReadSession
    ) : DataSource {
        override fun addTransferListener(transferListener: TransferListener) {
            upstream.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val startNs = System.nanoTime()
            return try {
                upstream.open(dataSpec)
            } finally {
                val elapsedNs = System.nanoTime() - startNs
                session.upstreamOpenNs += elapsedNs
                PlaybackDiagnostics.recordHttpConnect(elapsedNs / 1_000_000L)
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val n = upstream.read(buffer, offset, length)
            if (n > 0) session.upstreamBytes += n.toLong()
            return n
        }

        override fun getUri() = upstream.uri
        override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders
        override fun close() = upstream.close()
    }

    /**
     * Outermost playback data source. It
     *  - times the real cache lookup: the time [CacheDataSource.open] spends finding spans / opening cached files, with
     *    the upstream connect time (measured separately) subtracted, and
     *  - when the session closes, records ONE outcome from the bytes that were actually served: full cache hit,
     *    mixed (cache + upstream) read, or upstream-only miss, together with the byte totals of each side.
     */
    private class DiagnosticCacheDataSource(
        private val delegate: DataSource,
        private val session: ReadSession
    ) : DataSource {
        override fun addTransferListener(transferListener: TransferListener) {
            delegate.addTransferListener(transferListener)
        }

        private var readerKey: String? = null

        override fun open(dataSpec: DataSpec): Long {
            val upstreamBeforeNs = session.upstreamOpenNs
            val startNs = System.nanoTime()
            try {
                val length = delegate.open(dataSpec)
                // Registered only once the open succeeded, released in close(): while it is registered, Clear Cache
                // must not delete this stream's cache resource out from under the player.
                val key = AudioCache.cacheKey(dataSpec)
                readerKey = key
                AudioCache.noteReaderOpened(key)
                return length
            } finally {
                val totalNs = System.nanoTime() - startNs
                val upstreamNs = session.upstreamOpenNs - upstreamBeforeNs
                PlaybackDiagnostics.recordCacheLookupUs((totalNs - upstreamNs).coerceAtLeast(0L) / 1_000L)
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = delegate.read(buffer, offset, length)

        override fun getUri() = delegate.uri
        override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders

        override fun close() {
            try {
                // CacheDataSource reports its cached-byte total to the event listener from inside close().
                delegate.close()
            } finally {
                readerKey?.let { AudioCache.noteReaderClosed(it) }
                readerKey = null
                PlaybackDiagnostics.recordCacheRead(session.cachedBytes, session.upstreamBytes)
                session.reset()
            }
        }
    }

    /**
     * Policy A, Normal Playback: prefer cache, recover gracefully via [CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR], and
     * continue playback from network on cache failures. Every data source it creates has its own [ReadSession], so
     * cache-served bytes, upstream-served bytes and the lookup outcome are tracked separately and exactly once per read.
     */
    internal fun playbackCachedFactory(
        cacheInstance: androidx.media3.datasource.cache.Cache,
        upstreamOverride: DataSource.Factory? = null
    ): DataSource.Factory {
        val upstream = upstreamOverride ?: upstreamFactory()
        return DataSource.Factory {
            val session = ReadSession()
            val trackedUpstream = DataSource.Factory { SessionTrackingDataSource(upstream.createDataSource(), session) }
            val cacheSource = CacheDataSource.Factory()
                .setCache(cacheInstance)
                .setUpstreamDataSourceFactory(trackedUpstream)
                .setCacheKeyFactory { spec -> cacheKey(spec) }
                .setEventListener(object : CacheDataSource.EventListener {
                    override fun onCachedBytesRead(cacheSizeBytes: Long, cachedBytesRead: Long) {
                        if (cachedBytesRead > 0L) session.cachedBytes += cachedBytesRead
                    }
                    override fun onCacheIgnored(reason: Int) {
                        PlaybackDiagnostics.recordCacheIgnored()
                        if (reason == CacheDataSource.CACHE_IGNORED_REASON_ERROR) PlaybackDiagnostics.recordCacheError()
                        com.example.security.SafeLog.w("AudioCache", "Cache ignored during playback (reason=$reason)")
                    }
                })
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
            DiagnosticCacheDataSource(cacheSource, session)
        }
    }

    private fun playbackCachedFactory(context: Context): DataSource.Factory =
        playbackCachedFactory(cache(context), upstreamFactory())

    /**
     * Policy B — Strict CacheWriter: NEVER sets [CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR] so any
     * cache write failure throws instead of silently succeeding over the network without persisting bytes.
     */
    internal fun writerCachedFactory(
        cacheInstance: androidx.media3.datasource.cache.Cache,
        upstreamOverride: DataSource.Factory
    ): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(cacheInstance)
            .setUpstreamDataSourceFactory(upstreamOverride)
            .setCacheKeyFactory { spec -> cacheKey(spec) }
            .setCacheWriteDataSinkFactory(
                androidx.media3.datasource.cache.CacheDataSink.Factory().setCache(cacheInstance)
            )

    /** Backward-compatible accessor for strict cache writes (never ignores cache errors). */
    fun cachedFactory(context: Context): CacheDataSource.Factory =
        writerCachedFactory(cache(context), upstreamFactory())

    /**
     * Resolves the cache key for [spec]: explicit `spec.key` first, then registered `(videoId, itag, lmt)`
     * identity, then [keyForUri].
     */
    internal fun cacheKey(spec: DataSpec): String {
        spec.key?.let { return it }
        val url = spec.uri.toString()
        registeredCacheKeys[url]?.let { return it }
        val uriKey = keyForUri(spec.uri)
        registeredCacheKeys[uriKey]?.let { return it }
        return uriKey
    }

    internal fun keyForUri(uri: android.net.Uri): String {
        val isMedia = uri.host?.contains("googlevideo.com") == true
        if (!isMedia) return uri.toString()
        val id = extractParam(uri, "id")
        val itag = extractParam(uri, "itag")
        if (id.isNullOrBlank() || itag.isNullOrBlank()) {
            return uri.toString()
        }
        val lmt = extractParam(uri, "lmt").orEmpty()
        val range = extractParam(uri, "range")
        // Explicit range= URLs only carry bytes for that slice, so never alias them with offset-0 streams.
        return if (!range.isNullOrBlank()) {
            "yt:$id:$itag:$lmt:r=$range"
        } else {
            "yt:$id:$itag:$lmt"
        }
    }

    /** Extracts a parameter from either query string (`?k=v`) or YouTube path segments (`/k/v`). */
    private fun extractParam(uri: android.net.Uri, name: String): String? {
        uri.getQueryParameter(name)?.takeIf { it.isNotBlank() }?.let { return it }
        val segments = uri.pathSegments
        for (i in 0 until segments.size - 1) {
            if (segments[i] == name) {
                return segments[i + 1].takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    /**
     * Cancels any active [CacheWriter] warming [url] so ExoPlayer never contends for a `SimpleCache`
     * span write-lock when starting playback of that stream.
     */
    fun cancelWarm(url: String?) {
        if (url.isNullOrBlank()) return
        warmKeysFor(url).forEach { cancelWarmKey(it) }
    }

    private fun warmKeysFor(url: String): List<String> {
        val uri = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return emptyList()
        return listOfNotNull(registeredCacheKeys[url], keyForUri(uri)).distinct()
    }

    /**
     * Like [cancelWarm], but suspends until every writer on [url] has actually finished (bounded by [timeoutMs]). Call
     * this before handing the stream to the player, so a still-unwinding writer cannot hold the cache span the player
     * is about to read and write. Returns false if a writer did not stop in time.
     */
    suspend fun cancelWarmAndAwait(url: String?, timeoutMs: Long = WRITER_UNWIND_TIMEOUT_MS): Boolean {
        if (url.isNullOrBlank()) return true
        val keys = warmKeysFor(url)
        keys.forEach { cancelWarmKey(it) }
        return withTimeoutOrNull(timeoutMs) {
            for (k in keys) {
                activeWarmJobs[k]?.join()
                activeWriterDone[k]?.await()
            }
            true
        } ?: false
    }

    /**
     * Signals the writer / socket / job of one cache key to stop. It deliberately does NOT release the key from
     * [warming] and does not forget the job: the warm coroutine does both itself in its `finally` once it has really
     * unwound. Releasing the claim here would let a new writer (or an eviction) start while the old writer is still
     * writing into the same cache resource.
     */
    private fun cancelWarmKey(key: String) {
        activeWriters[key]?.let { runCatching { it.cancel() } }
        activeWarmCalls.remove(key)?.let { call -> runCatching { call.cancel() } }
        activeWarmJobs[key]?.let { job -> runCatching { job.cancel() } }
    }

    /**
     * Every cache key under which the audio of this stream can be stored: the explicit keys, the URL itself, its
     * registered canonical key, its alias key, the canonical `ytv:<videoId>:<itag>:<lmt>` key rebuilt from the URL when
     * [videoId] is known (the registered mapping may have been dropped or the URL rotated), and the canonical key of any
     * saved stream entry for that same URL or key. Deliberately NOT everything saved for [videoId]: another quality of
     * the same song is valid audio and must survive.
     */
    private fun evictionKeysFor(
        app: Context,
        urlOrKey: String?,
        extraCacheKey: String?,
        videoId: String?,
        contentLengthBytes: Long = 0L
    ): LinkedHashSet<String> {
        val keys = LinkedHashSet<String>()
        if (!extraCacheKey.isNullOrBlank()) keys += extraCacheKey
        if (!urlOrKey.isNullOrBlank()) {
            keys += urlOrKey
            registeredCacheKeys[urlOrKey]?.let { keys += it }
            val uri = runCatching { android.net.Uri.parse(urlOrKey) }.getOrNull()
            if (uri != null) {
                keys += keyForUri(uri)
                if (!videoId.isNullOrBlank()) keys += canonicalKeysFromUrl(videoId, uri, contentLengthBytes)
            }
        }
        ensureIndexLoaded(app)
        val saved = synchronized(indexLock) { memoryStreamIndex.values.toList() }
        saved.filter { e ->
            e.cacheKey in keys || (!urlOrKey.isNullOrBlank() && (e.mediaStreamUrl == urlOrKey || e.playbackUri == urlOrKey))
        }.forEach { e ->
            if (e.cacheKey.isNotBlank()) keys += e.cacheKey
            runCatching { android.net.Uri.parse(e.mediaStreamUrl) }.getOrNull()?.let { keys += keyForUri(it) }
        }
        return keys
    }

    /**
     * Every `ytv:<videoId>:<itag>:<suffix>` key [registerStreamIdentity] could have built for this URL. The suffix there is
     * the `lmt`, else `cl<contentLength>` when the length was known, else the `id`; so with no `lmt` the length matters and
     * both the length-based and the id-based form are returned (a key that was never written is a harmless no-op to remove).
     */
    private fun canonicalKeysFromUrl(videoId: String, uri: android.net.Uri, contentLengthBytes: Long): Set<String> {
        if (uri.host?.contains("googlevideo.com") != true) return emptySet()
        if (!extractParam(uri, "range").isNullOrBlank()) return emptySet()
        val itag = extractParam(uri, "itag").orEmpty()
        if (itag.isBlank()) return emptySet()
        val lmt = extractParam(uri, "lmt").orEmpty()
        val out = LinkedHashSet<String>()
        if (lmt.isNotBlank()) {
            out += "ytv:$videoId:$itag:$lmt"
        } else {
            if (contentLengthBytes > 0L) out += "ytv:$videoId:$itag:cl$contentLengthBytes"
            extractParam(uri, "id")?.let { out += "ytv:$videoId:$itag:$it" }
        }
        return out
    }

    /** Drops identity mappings and resume entries that pointed at cache keys that were just evicted. */
    private fun forgetEvictedKeys(app: Context, removed: Set<String>) {
        synchronized(registeredCacheKeys) { registeredCacheKeys.entries.removeIf { it.value in removed } }
        val changed = synchronized(indexLock) { memoryStreamIndex.entries.removeIf { it.value.cacheKey in removed } }
        if (changed) schedulePersist(app)
    }

    /**
     * Claims [key] exclusively for eviction. Cancels any writer on it and waits (bounded) until that writer has
     * finished unwinding, then holds the key in [warming] so no new writer can start until the caller releases it.
     * Returns false if a writer would not stop in time; the caller must then leave that resource alone.
     */
    private suspend fun claimKeyForEviction(key: String): Boolean {
        val deadlineMs = android.os.SystemClock.elapsedRealtime() + WRITER_UNWIND_TIMEOUT_MS
        while (true) {
            if (warming.add(key)) return true
            cancelWarmKey(key)
            val remainingMs = deadlineMs - android.os.SystemClock.elapsedRealtime()
            if (remainingMs <= 0L) return false
            withTimeoutOrNull(remainingMs) {
                activeWarmJobs[key]?.join()
                activeWriterDone[key]?.await()
            }
            delay(10L)
        }
    }

    /** Returns how many contiguous bytes starting at [offset] are cached for [cacheKey]. */
    fun cachedBytesAt(context: Context, cacheKey: String, offset: Long = 0L, length: Long = Long.MAX_VALUE): Long {
        if (cacheKey.isBlank()) return 0L
        return runCatching { cache(context).getCachedBytes(cacheKey, offset.coerceAtLeast(0L), length) }.getOrDefault(0L)
    }

    /**
     * True only when the WHOLE stream is on disk: every byte from 0 to its exact length is present in [SimpleCache].
     * That is the one case where playback can resume at any position without the network, because it needs no
     * time-to-byte mapping at all. The length is the exact one the resolver reported ([expectedLengthBytes]) or, when
     * that is unknown, the one the cache itself recorded for the key; if both are known and disagree, the cached data
     * is for a different file and this returns false.
     */
    fun isFullyCached(context: Context, cacheKey: String, expectedLengthBytes: Long = 0L): Boolean {
        if (cacheKey.isBlank()) return false
        return runCatching {
            val c = cache(context)
            val recorded = c.getContentMetadata(cacheKey).get(ContentMetadata.KEY_CONTENT_LENGTH, C.LENGTH_UNSET.toLong())
            val recordedKnown = recorded > 0L
            val expectedKnown = expectedLengthBytes > 0L
            when {
                recordedKnown && expectedKnown && recorded != expectedLengthBytes -> false
                expectedKnown -> c.isCached(cacheKey, 0L, expectedLengthBytes)
                recordedKnown -> c.isCached(cacheKey, 0L, recorded)
                else -> false
            }
        }.getOrDefault(false)
    }

    /**
     * True if at least [minBytes] starting at [byteOffset] are cached in [SimpleCache] for [cacheKey].
     *
     * [byteOffset] must be an EXACT byte position (0, or one the player itself reported). Never pass an offset estimated
     * from playback time: bitrate is not constant (VBR) and segmented streams have headers and indexes, so
     * `position / duration * length` is not a real byte position and cannot prove that audio is cached.
     */
    fun isAudioCachedAt(
        context: Context,
        cacheKey: String,
        byteOffset: Long = 0L,
        minBytes: Long = 32L * 1024L
    ): Boolean {
        if (cacheKey.isBlank()) return false
        return runCatching {
            val c = cache(context)
            c.getCachedBytes(cacheKey, byteOffset.coerceAtLeast(0L), minBytes) >= minBytes
        }.getOrDefault(false)
    }

    /**
     * True if [url] carries a googlevideo `expire=` parameter that still has more than [minRemainingSec] left
     * (3 minutes by default). Pass the time the playback needs plus a margin so a URL cannot expire mid-song.
     */
    fun isStreamUrlUnexpired(
        url: String,
        nowSec: Long = System.currentTimeMillis() / 1000L,
        minRemainingSec: Long = 180L
    ): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return false
        val uri = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return false
        val exp = extractParam(uri, "expire")?.toLongOrNull() ?: return false
        return exp - nowSec > minRemainingSec.coerceAtLeast(0L)
    }

    /** Records a resolved stream into the persistent index so replay and Continue Listening can reuse it. */
    fun recordResolvedStream(
        context: Context,
        videoId: String,
        stream: ResolvedAudioStream,
        dashMpdXml: String? = null
    ) {
        PlaybackDiagnostics.streamSources[videoId] = if (stream.clientName == "JioSaavn") "JioSaavn" else "YouTube"
        if (videoId.isBlank() || !stream.mediaStreamUrl.startsWith("http", ignoreCase = true)) return
        val cacheKey = canonicalKeyForStream(videoId, stream)
        val entry = PersistedStreamEntry(
            videoId = videoId,
            playbackUri = stream.url,
            mediaStreamUrl = stream.mediaStreamUrl,
            cacheKey = cacheKey,
            mimeTypeOverride = stream.mimeTypeOverride,
            transportLabel = stream.transportLabel,
            headers = headersSafeToPersist(stream.headers),
            profileId = stream.profileId,
            moduleId = stream.moduleId,
            bitrateBps = stream.candidate.bitrateBps,
            sampleRateHz = stream.candidate.sampleRateHz,
            loudnessDb = stream.candidate.loudnessDb,
            contentLengthBytes = stream.candidate.contentLengthBytes,
            technicalBadge = stream.candidate.technicalBadge,
            resolvedAtMs = System.currentTimeMillis(),
            dashMpdXml = dashMpdXml,
            useRangeChunks = stream.useRangeChunks,
            rangeChunkSizeBytes = stream.rangeChunkSizeBytes
        )
        val app = context.applicationContext
        ensureIndexLoaded(app)
        synchronized(indexLock) {
            memoryStreamIndex[videoId] = entry
            while (memoryStreamIndex.size > MAX_STREAM_INDEX) {
                val eldest = memoryStreamIndex.keys.firstOrNull() ?: break
                memoryStreamIndex.remove(eldest)
            }
        }
        schedulePersist(app)
    }

    private val persistPending = java.util.concurrent.atomic.AtomicBoolean(false)
    private val persistExecutor by lazy {
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "audio-index-persist").apply { isDaemon = true }
        }
    }

    /**
     * Writes the stream index to disk off the caller's thread and coalesced: a burst of resolves produces one JSON
     * encode and one write instead of one per resolve, and none of it runs on the thread that is starting playback.
     */
    private fun schedulePersist(app: Context) {
        if (!persistPending.compareAndSet(false, true)) return
        runCatching {
            persistExecutor.schedule({
                persistPending.set(false)
                val snapshot = synchronized(indexLock) { memoryStreamIndex.values.toList() }
                runCatching {
                    val encoded = indexJson.encodeToString(snapshot)
                    app.getSharedPreferences(STREAM_INDEX_PREFS, Context.MODE_PRIVATE)
                        .edit().putString(STREAM_INDEX_KEY, encoded).apply()
                }
            }, 750L, TimeUnit.MILLISECONDS)
        }.onFailure { persistPending.set(false) }
    }

    internal fun persistIndexNow(app: Context) {
        val snapshot = synchronized(indexLock) { memoryStreamIndex.values.toList() }
        runCatching {
            val prefs = app.getSharedPreferences(STREAM_INDEX_PREFS, Context.MODE_PRIVATE)
            if (snapshot.isEmpty()) prefs.edit().remove(STREAM_INDEX_KEY).apply()
            else prefs.edit().putString(STREAM_INDEX_KEY, indexJson.encodeToString(snapshot)).apply()
        }
    }

    /** The persisted index lives in plain SharedPreferences, so credentials never go in: only playback headers. */
    internal fun headersSafeToPersist(headers: Map<String, String>): Map<String, String> =
        headers.filterKeys { name ->
            val k = name.lowercase()
            !(k == "cookie" || k == "set-cookie" || k == "authorization" || k == "proxy-authorization" ||
                k == "x-goog-authuser" || k.contains("token") || k.contains("sapisid") || k.contains("secret"))
        }

    fun getPersistedStream(context: Context, videoId: String): PersistedStreamEntry? {
        if (videoId.isBlank()) return null
        ensureIndexLoaded(context.applicationContext)
        // A broken stream saved earlier (e.g. 4 kbps) must never be replayed: treat it as not saved.
        return synchronized(indexLock) { memoryStreamIndex[videoId] }
            ?.takeUnless { com.example.audio.isImplausibleBitrate(it.bitrateBps) }
    }

    private fun ensureIndexLoaded(app: Context) {
        if (indexLoaded) return
        synchronized(indexLock) {
            if (indexLoaded) return
            runCatching {
                val raw = app.getSharedPreferences(STREAM_INDEX_PREFS, Context.MODE_PRIVATE)
                    .getString(STREAM_INDEX_KEY, null)
                if (!raw.isNullOrBlank()) {
                    val list = indexJson.decodeFromString<List<PersistedStreamEntry>>(raw)
                    list.forEach { e ->
                        memoryStreamIndex[e.videoId] = e
                        if (e.cacheKey.isNotBlank() && e.mediaStreamUrl.isNotBlank()) {
                            registeredCacheKeys[e.mediaStreamUrl] = e.cacheKey
                            registerPlaybackAlias(e.cacheKey, e.mediaStreamUrl, e.playbackUri, e.transportLabel)
                        }
                    }
                }
            }
            indexLoaded = true
        }
    }

    /**
     * Throws away cached bytes for one stream. Writers are coordinated with, not raced against: every writer on the
     * affected keys is cancelled, then awaited until it has finished unwinding, and the keys stay claimed (so no new
     * warm / download can start on them) until the resources are removed. A key whose writer will not stop in time is
     * left in the cache rather than deleted underneath it.
     */
    suspend fun evict(
        context: Context,
        urlOrKey: String?,
        extraCacheKey: String? = null,
        videoId: String? = null,
        contentLengthBytes: Long = 0L
    ) = withContext(Dispatchers.IO) {
        if (urlOrKey.isNullOrBlank() && extraCacheKey.isNullOrBlank()) return@withContext
        evictMutex.withLock {
            val claimed = ArrayList<String>()
            try {
                val c = cache(context)
                val keysToRemove = evictionKeysFor(context.applicationContext, urlOrKey, extraCacheKey, videoId, contentLengthBytes)
                // 1) Ask every writer on these keys to stop.
                cancelWarm(urlOrKey)
                keysToRemove.forEach { cancelWarmKey(it) }
                // 2) Wait for each writer to finish unwinding and claim the key so nothing new can start.
                for (key in keysToRemove) {
                    if (claimKeyForEviction(key)) {
                        claimed += key
                    } else {
                        com.example.security.SafeLog.w("AudioCache", "Writer still active, not evicting its cache resource")
                    }
                }
                // 3) Only now is it safe to delete. Everything that pointed at the removed audio goes with it, so
                //    nothing later believes the evicted bytes are still there.
                claimed.forEach { key -> runCatching { c.removeResource(key) } }
                if (claimed.isNotEmpty()) forgetEvictedKeys(context.applicationContext, claimed.toSet())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                com.example.security.SafeLog.w("AudioCache", "Evicting a cached stream failed", e)
            } finally {
                claimed.forEach { warming.remove(it) }
            }
        }
    }

    /**
     * Downloads the initial playable audio threshold (512 KB for DIRECT/DASH, 1 MB for PROGRESSIVE)
     * into [SimpleCache] under the exact same cache key ExoPlayer uses, and verifies persisted bytes.
     */
    suspend fun warm(context: Context, stream: ResolvedAudioStream, videoId: String = ""): Boolean =
        warmDetailed(context, stream, videoId).success

    suspend fun warmDetailed(
        context: Context,
        stream: ResolvedAudioStream,
        videoId: String = "",
        maxWarmBytes: Long = Long.MAX_VALUE
    ): WarmResult = withContext(Dispatchers.IO) {
        warmWithDependencies(
            cacheInstance = cache(context),
            upstreamOverride = upstreamOverrideForTest ?: upstreamFactory(),
            stream = stream,
            videoId = videoId,
            registerHeaders = true,
            maxWarmBytes = maxWarmBytes
        )
    }

    /** Testable core for cache warming with explicit byte verification against [androidx.media3.datasource.cache.Cache]. */
    internal suspend fun warmWithDependencies(
        cacheInstance: androidx.media3.datasource.cache.Cache,
        upstreamOverride: DataSource.Factory,
        stream: ResolvedAudioStream,
        videoId: String = "",
        registerHeaders: Boolean = true,
        maxWarmBytes: Long = Long.MAX_VALUE
    ): WarmResult {
        val startedMs = android.os.SystemClock.elapsedRealtime()
        val url = stream.mediaStreamUrl
        if (!url.startsWith("http", ignoreCase = true)) {
            return WarmResult(false, failureReason = "Unsupported scheme")
        }

        val isAudioWarmable = stream.transportLabel == "DIRECT" ||
            stream.transportLabel == "DASH" ||
            stream.transportLabel == "PROGRESSIVE"
        val isManifest = stream.transportLabel == "MPD" || stream.transportLabel == "HLS"

        if (!isAudioWarmable && !isManifest) {
            return WarmResult(false, failureReason = "Unsupported transport ${stream.transportLabel}")
        }

        val warmKey = if (videoId.isNotBlank()) {
            canonicalKeyForStream(videoId, stream)
        } else {
            cacheKey(DataSpec.Builder().setUri(url).build())
        }

        if (isManifest) {
            // Prefetch only the MPD / HLS manifest text into cache; explicitly report manifest-only readiness.
            if (!warming.add(warmKey)) return WarmResult(false, cacheKey = warmKey, isManifestOnly = true, failureReason = "Already warming")
            return try {
                if (registerHeaders) StreamHeaderRegistry.register(url, stream.headers, setAsActive = false)
                val spec = DataSpec.Builder().setUri(url).setKey(warmKey).setPosition(0L).setLength(256L * 1024L).build()
                val written = runCancellableWriteStrict(cacheInstance, upstreamOverride, warmKey, spec, "manifest")
                val verified = runCatching { cacheInstance.getCachedBytes(warmKey, 0L, 256L * 1024L) }.getOrDefault(0L)
                val ok = written && verified > 0L
                WarmResult(ok, cachedBytes = verified, cacheKey = warmKey, isManifestOnly = true, failureReason = if (ok) null else "Manifest not persisted")
            } finally {
                warming.remove(warmKey)
            }
        }

        val baseTarget = minOf(
            if (stream.transportLabel == "PROGRESSIVE") PROGRESSIVE_WARM_BYTES else DEFAULT_WARM_BYTES,
            maxWarmBytes.coerceAtLeast(1L)
        )
        val clen = stream.candidate.contentLengthBytes
        val targetBytes = if (clen > 0L) minOf(baseTarget, clen) else baseTarget

        val alreadyCached = runCatching { cacheInstance.getCachedBytes(warmKey, 0L, targetBytes) }.getOrDefault(0L)
        if (alreadyCached >= targetBytes && alreadyCached > 0L) {
            PlaybackDiagnostics.recordWarm(true, android.os.SystemClock.elapsedRealtime() - startedMs)
            return WarmResult(true, cachedBytes = alreadyCached, cacheKey = warmKey)
        }
        val myJob = currentCoroutineContext()[Job]
        if (!warming.add(warmKey)) {
            // Single-flight warm: wait for the in-progress warm of the same key if one is active, then verify disk.
            activeWarmJobs[warmKey]?.takeIf { it != myJob && it.isActive }?.let { runCatching { it.join() } }
            val afterWait = runCatching { cacheInstance.getCachedBytes(warmKey, 0L, targetBytes) }.getOrDefault(0L)
            if (afterWait > 0L && (afterWait >= targetBytes || clen <= 0L)) {
                return WarmResult(true, cachedBytes = afterWait, cacheKey = warmKey)
            }
            // The earlier warm may just have been cancelled (cancelWarm no longer frees the claim early, so it only
            // lets go once it has fully unwound). If the key is free now, take over instead of reporting a failure.
            if (!warming.add(warmKey)) {
                return WarmResult(false, cachedBytes = afterWait, cacheKey = warmKey, failureReason = "Already warming")
            }
        }
        if (myJob != null) activeWarmJobs[warmKey] = myJob
        return try {
            if (registerHeaders) StreamHeaderRegistry.register(url, stream.headers, setAsActive = false)
            val spec = DataSpec.Builder()
                .setUri(url)
                .setKey(warmKey)
                .setPosition(0L)
                .setLength(targetBytes)
                .build()
            val wroteCleanly = runCancellableWriteStrict(cacheInstance, upstreamOverride, warmKey, spec, "warm")
            // Verify bytes actually persisted on disk inside SimpleCache rather than trusting upstream reads.
            val verifiedBytes = runCatching { cacheInstance.getCachedBytes(warmKey, 0L, targetBytes) }.getOrDefault(0L)
            val ok = wroteCleanly && verifiedBytes > 0L && (verifiedBytes >= targetBytes || clen <= 0L && verifiedBytes > 0L)
            val elapsedMs = android.os.SystemClock.elapsedRealtime() - startedMs
            PlaybackDiagnostics.recordWarm(ok, elapsedMs)
            WarmResult(
                success = ok,
                cachedBytes = verifiedBytes,
                cacheKey = warmKey,
                failureReason = when {
                    ok -> null
                    !wroteCleanly -> "Cache write failed"
                    else -> "Cache verification failed ($verifiedBytes/$targetBytes bytes)"
                }
            )
        } finally {
            if (myJob != null) activeWarmJobs.remove(warmKey, myJob)
            warming.remove(warmKey)
        }
    }

    private suspend fun runCancellableWriteStrict(
        cacheInstance: androidx.media3.datasource.cache.Cache,
        upstreamOverride: DataSource.Factory,
        cacheKey: String,
        spec: DataSpec,
        what: String
    ): Boolean {
        val dataSource = writerCachedFactory(cacheInstance, upstreamOverride).createDataSource()
        var writerException: Throwable? = null
        val writer = CacheWriter(dataSource, spec, null, null)
        val writerDone = CompletableDeferred<Unit>()
        activeWriters[cacheKey] = writer
        activeWriterDone[cacheKey] = writerDone
        val job = currentCoroutineContext()[Job]
        val handle = job?.invokeOnCompletion { cause ->
            if (cause != null) {
                writer.cancel()
                activeWarmCalls.remove(cacheKey)?.let { runCatching { it.cancel() } }
            }
        }
        val prevKey = currentWarmKey.get()
        currentWarmKey.set(cacheKey)
        try {
            // A cancel can arrive after this coroutine claimed the key but before the writer was registered above: it then
            // found no writer to stop and only cancelled the job. writer.cache() blocks and ignores the job, so without
            // this check that download would run to the end although it was cancelled.
            currentCoroutineContext().ensureActive()
            writer.cache()
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            writerException = e
            currentCoroutineContext().ensureActive()
            com.example.security.SafeLog.w("AudioCache", "Strict cache $what failed (${e.javaClass.simpleName}): ${e.message}", e)
            return false
        } finally {
            currentWarmKey.set(prevKey)
            activeWarmCalls.remove(cacheKey)
            activeWriters.remove(cacheKey, writer)
            handle?.dispose()
            runCatching { dataSource.close() }
            // Last thing the writer does: from here on nothing of it touches the cache resource any more.
            activeWriterDone.remove(cacheKey, writerDone)
            writerDone.complete(Unit)
            if (writerException != null) {
                com.example.security.SafeLog.d("AudioCache", "Closed writer after ${writerException.javaClass.simpleName}")
            }
        }
    }

    /**
     * Downloads the WHOLE stream into the cache so the song keeps playing without a connection.
     */
    suspend fun cacheWhole(context: Context, stream: ResolvedAudioStream, videoId: String = ""): Boolean =
        withContext(Dispatchers.IO) {
            val url = stream.mediaStreamUrl
            val cacheable = stream.transportLabel == "DIRECT" ||
                stream.transportLabel == "DASH" ||
                stream.transportLabel == "PROGRESSIVE"
            if (!cacheable || !url.startsWith("http", ignoreCase = true)) return@withContext false

            val key = if (videoId.isNotBlank()) {
                canonicalKeyForStream(videoId, stream)
            } else {
                cacheKey(DataSpec.Builder().setUri(url).build())
            }
            val expectedLen = stream.candidate.contentLengthBytes
            val c = cache(context)
            if (expectedLen > 0L && runCatching { c.isCached(key, 0L, expectedLen) }.getOrDefault(false)) {
                return@withContext true
            }
            if (!warming.add(key)) return@withContext false
            try {
                StreamHeaderRegistry.register(url, stream.headers, setAsActive = false)
                val spec = DataSpec.Builder()
                    .setUri(url)
                    .setKey(key)
                    .setPosition(0L)
                    .build()
                val wrote = runCancellableWriteStrict(c, upstreamFactory(), key, spec, "download")
                wrote && runCatching { c.getCachedBytes(key, 0L, 1L) > 0L }.getOrDefault(false)
            } finally {
                warming.remove(key)
            }
        }
}
