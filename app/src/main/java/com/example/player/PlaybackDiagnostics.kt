package com.example.player

import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Lightweight, in-memory playback counters. No URLs, tokens, titles or user data are ever stored, only numbers.
 * Updates are atomic adds, safe from any thread (including Media3's playback and loader threads). Log output is
 * off unless [verbose] is set; the counters themselves stay available for diagnostics UI or tests via [snapshot].
 */
object PlaybackDiagnostics {

    /** Verbose per-event logging. Default off; flip from a debug setting. Counters are collected regardless. */
    @Volatile var verbose: Boolean = false

    private val resolveCount = AtomicInteger()
    private val resolveTotalMs = AtomicLong()
    private val resolveMaxMs = AtomicLong()
    private val prefetchStarted = AtomicInteger()
    private val prefetchReady = AtomicInteger()
    private val prefetchManifestOnly = AtomicInteger()
    private val prefetchCancelled = AtomicInteger()
    private val prefetchFailed = AtomicInteger()
    private val warmOk = AtomicInteger()
    private val warmFail = AtomicInteger()
    private val warmTotalMs = AtomicLong()
    private val cacheLookupCount = AtomicInteger()
    private val cacheLookupTotalUs = AtomicLong()
    private val httpConnectCount = AtomicInteger()
    private val httpConnectTotalMs = AtomicLong()
    private val standbyPrepCount = AtomicInteger()
    private val standbyPrepTotalMs = AtomicLong()
    // Cache read outcomes. One "read session" is one open()..close() of the playback data source; each session is
    // counted exactly once, in exactly one of the three buckets below, so the buckets add up to the lookups.
    private val cacheFullHits = AtomicInteger()      // every byte came from disk cache, upstream never opened
    private val cacheMixedReads = AtomicInteger()    // some bytes from disk cache, the rest from upstream
    private val cacheMisses = AtomicInteger()        // every byte came from upstream
    private val cacheIgnored = AtomicInteger()       // cache bypassed / disabled by an error (not a lookup outcome)
    private val cacheBytesRead = AtomicLong()        // bytes actually served by the disk cache
    private val networkBytesDownloaded = AtomicLong() // bytes actually served by upstream (HTTP)
    private val cacheErrors = AtomicInteger()        // playback hit a cache read/write ERROR and carried on from upstream
    private val streamReused = AtomicInteger()       // a start / retry reused a saved stream or an already-loaded item
    private val streamPrepared = AtomicInteger()     // a start had to resolve a fresh stream and prepare it
    private val bufferingStarts = AtomicInteger()
    private val networkRecoveries = AtomicInteger()
    private val rebuffers = AtomicInteger()
    private val bufferingTotalMs = AtomicLong()
    private val underruns = AtomicInteger()
    private val audioErrors = AtomicInteger()

    /** The AudioTrack that is really playing: encoding is a Media3 C.ENCODING_* value, 0 = none yet. */
    /** Which service each song's stream came from, as resolved this run. */
    val streamSources = java.util.concurrent.ConcurrentHashMap<String, String>()

    @Volatile var audioTrackEncoding: Int = 0
        private set
    @Volatile var audioTrackSampleRate: Int = 0
        private set
    @Volatile var audioTrackChannels: Int = 0
        private set

    fun recordAudioTrack(encoding: Int, sampleRate: Int, channels: Int) {
        audioTrackEncoding = encoding
        audioTrackSampleRate = sampleRate
        audioTrackChannels = channels
        // Only the active deck reports here; the Atmos engine reads the same AudioTrack to tell passthrough from decoded.
        com.example.player.atmos.AtmosPlaybackEngine.onAudioTrack(encoding, sampleRate, channels)
    }

    fun clearAudioTrack() = recordAudioTrack(0, 0, 0)
    private val readyCount = AtomicInteger()
    private val readyTotalMs = AtomicLong()
    private val firstAudioCount = AtomicInteger()
    private val firstAudioTotalMs = AtomicLong()
    private val resumeCount = AtomicInteger()
    private val resumeTotalMs = AtomicLong()
    private val resumeMaxMs = AtomicLong()
    private val transitionCount = AtomicInteger()
    private val transitionTotalMs = AtomicLong()
    private val transitionMaxMs = AtomicLong()
    private val playerInitCount = AtomicInteger()
    private val playerInitTotalMs = AtomicLong()

    data class Snapshot(
        val resolveCount: Int,
        val resolveAvgMs: Long,
        val resolveMaxMs: Long,
        val prefetchStarted: Int,
        val prefetchReady: Int,
        val prefetchManifestOnly: Int,
        val prefetchCancelled: Int,
        val prefetchFailed: Int,
        val warmOk: Int,
        val warmFail: Int,
        val warmAvgMs: Long,
        val cacheLookupAvgUs: Long,
        val httpConnectAvgMs: Long,
        val standbyPrepAvgMs: Long,
        val cacheFullHits: Int,
        val cacheMixedReads: Int,
        val cacheMisses: Int,
        val cacheIgnored: Int,
        val cacheBytesRead: Long,
        val networkBytesDownloaded: Long,
        val rebuffers: Int,
        val bufferingTotalMs: Long,
        val underruns: Int,
        /** Audio sink + audio codec errors reported by ExoPlayer. */
        val audioErrors: Int,
        val readyAvgMs: Long,
        val firstAudioAvgMs: Long,
        val resumeCount: Int,
        val resumeAvgMs: Long,
        val resumeMaxMs: Long,
        val transitionCount: Int,
        val transitionAvgMs: Long,
        val transitionMaxMs: Long,
        val playerInitAvgMs: Long,
        /** Playback-time cache read/write errors (the cache was bypassed, audio continued). Strict write failures: [warmFail]. */
        val cacheErrors: Int = 0,
        val streamReused: Int = 0,
        val streamPrepared: Int = 0,
        val bufferingStarts: Int = 0,
        val networkRecoveries: Int = 0
    ) {
        /**
         * Share of started prefetches that ended with real audio prepared for the next track, 0..1 (NaN-free).
         * Manifest-only prefetches are NOT counted here: no audio segment was prepared for them
         * (see [prefetchManifestOnly]).
         */
        val prefetchSuccessRate: Float get() = if (prefetchStarted == 0) 0f else prefetchReady.toFloat() / prefetchStarted

        /** Read sessions that touched the cache or upstream at all: full hits + mixed reads + misses. */
        val cacheLookups: Int get() = cacheFullHits + cacheMixedReads + cacheMisses

        /** Read sessions that got at least some bytes from the disk cache (full hits + mixed reads). */
        val cacheHits: Int get() = cacheFullHits + cacheMixedReads

        /** Share of read sessions served entirely from the disk cache, 0..1 (NaN-free). */
        val cacheFullHitRate: Float get() = if (cacheLookups == 0) 0f else cacheFullHits.toFloat() / cacheLookups

        /** Share of read sessions that got at least some bytes from the disk cache, 0..1 (NaN-free). */
        val cacheHitRate: Float get() = if (cacheLookups == 0) 0f else cacheHits.toFloat() / cacheLookups

        /** Share of all delivered bytes that came from the disk cache rather than the network, 0..1 (NaN-free). */
        val cacheByteHitRate: Float get() {
            val total = cacheBytesRead + networkBytesDownloaded
            return if (total <= 0L) 0f else cacheBytesRead.toFloat() / total
        }
    }

    fun recordResolve(ms: Long) {
        val safeMs = ms.coerceAtLeast(0L)
        resolveCount.incrementAndGet()
        resolveTotalMs.addAndGet(safeMs)
        resolveMaxMs.accumulateAndGet(safeMs) { a, b -> if (a > b) a else b }
        log("resolve", safeMs)
    }

    fun recordPrefetchStarted() { prefetchStarted.incrementAndGet() }
    /** A next-track prefetch finished with real audio prepared (disk cache warmed, or a local file). */
    fun recordPrefetchReady() { prefetchReady.incrementAndGet() }
    /** A prefetch only fetched an MPD/HLS manifest: no audio segment is prepared, so it is NOT a ready prefetch. */
    fun recordPrefetchManifestOnly() { prefetchManifestOnly.incrementAndGet() }
    fun recordPrefetchCancelled() { prefetchCancelled.incrementAndGet() }
    fun recordPrefetchFailed() { prefetchFailed.incrementAndGet() }

    fun recordWarm(success: Boolean, durationMs: Long = 0L) {
        (if (success) warmOk else warmFail).incrementAndGet()
        if (durationMs > 0L) warmTotalMs.addAndGet(durationMs)
        log(if (success) "warmOk" else "warmFail", durationMs)
    }

    /**
     * Records how one cache read session (one open()..close() of the playback data source) was served.
     * [cachedBytes] came from the disk cache, [upstreamBytes] from the network. A session that moved no bytes at all
     * (opened and closed without reading) is not a lookup outcome and is ignored.
     */
    fun recordCacheRead(cachedBytes: Long, upstreamBytes: Long) {
        val cached = cachedBytes.coerceAtLeast(0L)
        val upstream = upstreamBytes.coerceAtLeast(0L)
        if (cached > 0L) cacheBytesRead.addAndGet(cached)
        if (upstream > 0L) networkBytesDownloaded.addAndGet(upstream)
        when {
            cached > 0L && upstream == 0L -> cacheFullHits.incrementAndGet()
            cached > 0L -> cacheMixedReads.incrementAndGet()
            upstream > 0L -> cacheMisses.incrementAndGet()
        }
    }

    /** The cache was bypassed because of an error; playback continued from upstream. Not a hit or a miss. */
    fun recordCacheIgnored() { cacheIgnored.incrementAndGet() }

    /** A real cache read/write error (not just "unknown length"): bypassed, playback went on from upstream. */
    fun recordCacheError() { cacheErrors.incrementAndGet(); recordLifecycle("cache_error") }

    /** Started from a saved stream or an already-loaded item: no resolve, no new media source. */
    fun recordStreamReused(detail: String) { streamReused.incrementAndGet(); recordLifecycle("stream_reused $detail") }

    /** Had to resolve a fresh stream and prepare it. */
    fun recordStreamPrepared(detail: String) { streamPrepared.incrementAndGet(); recordLifecycle("stream_prepared $detail") }

    /** The active deck went READY -> BUFFERING (rebuffer) or started loading a new item. */
    fun recordBufferingStart() { bufferingStarts.incrementAndGet(); recordLifecycle("buffering_start") }
    fun recordBufferingEnd(ms: Long) { recordLifecycle("buffering_end ${ms.coerceAtLeast(0L)}ms") }

    /** [what]: network_changed, stalled_resolve, retry_after_error ... Counts one recovery action, not a network event. */
    fun recordNetworkRecovery(what: String) { networkRecoveries.incrementAndGet(); recordLifecycle("network_recovery $what") }

    /** Deck / buffer state read live from the service. Bytes are the disk-cache bytes of the active stream, when known. */
    data class Live(
        val bufferedDurationMs: Long = 0L,
        val activeDeck: String = "none",
        val standbyDeck: String = "none",
        val outgoingDeck: String = "none",
        val cachedBytes: Long? = null
    )

    @Volatile var liveProvider: (() -> Live)? = null
    @Volatile var cachedBytesProbe: (() -> Long)? = null

    fun live(): Live {
        val base = runCatching { liveProvider?.invoke() }.getOrNull() ?: Live()
        val bytes = runCatching { cachedBytesProbe?.invoke() }.getOrNull()?.takeIf { it > 0L }
        return base.copy(cachedBytes = bytes)
    }

    /**
     * Time spent in the real cache lookup: the part of the data source's open() spent finding spans / opening the
     * cached file, with the upstream connect time already subtracted. NOT the cache-key computation.
     */
    fun recordCacheLookupUs(us: Long) {
        if (us >= 0L) {
            cacheLookupCount.incrementAndGet()
            cacheLookupTotalUs.addAndGet(us)
        }
    }

    fun recordHttpConnect(ms: Long) {
        if (ms >= 0L) {
            httpConnectCount.incrementAndGet()
            httpConnectTotalMs.addAndGet(ms)
        }
    }

    fun recordStandbyPrep(ms: Long) {
        val safeMs = ms.coerceAtLeast(0L)
        standbyPrepCount.incrementAndGet()
        standbyPrepTotalMs.addAndGet(safeMs)
        log("standbyPrep", safeMs)
    }

    fun recordRebuffer() { rebuffers.incrementAndGet(); log("rebuffer", 0) }
    fun recordBuffering(ms: Long) { if (ms > 0L) bufferingTotalMs.addAndGet(ms) }
    fun recordUnderrun() { underruns.incrementAndGet(); log("underrun", 0) }
    fun recordAudioError() { audioErrors.incrementAndGet(); log("audio_error", 0) }
    fun recordReady(ms: Long) {
        val safeMs = ms.coerceAtLeast(0L)
        readyCount.incrementAndGet()
        readyTotalMs.addAndGet(safeMs)
        log("ready", safeMs)
    }
    fun recordFirstAudio(ms: Long) {
        val safeMs = ms.coerceAtLeast(0L)
        firstAudioCount.incrementAndGet()
        firstAudioTotalMs.addAndGet(safeMs)
        log("firstAudio", safeMs)
    }
    fun recordResume(ms: Long) {
        val safeMs = ms.coerceAtLeast(0L)
        resumeCount.incrementAndGet()
        resumeTotalMs.addAndGet(safeMs)
        resumeMaxMs.accumulateAndGet(safeMs) { a, b -> if (a > b) a else b }
        log("resume", safeMs)
    }
    fun recordTransition(ms: Long) {
        val safeMs = ms.coerceAtLeast(0L)
        transitionCount.incrementAndGet()
        transitionTotalMs.addAndGet(safeMs)
        transitionMaxMs.accumulateAndGet(safeMs) { a, b -> if (a > b) a else b }
        log("transition", safeMs)
    }
    fun recordPlayerInit(ms: Long) {
        val safeMs = ms.coerceAtLeast(0L)
        playerInitCount.incrementAndGet()
        playerInitTotalMs.addAndGet(safeMs)
        log("playerInit", safeMs)
    }

    fun snapshot(): Snapshot {
        val warmCount = warmOk.get() + warmFail.get()
        val warmAvg = if (warmCount == 0) 0L else warmTotalMs.get() / warmCount
        return Snapshot(
            resolveCount = resolveCount.get(),
            resolveAvgMs = avg(resolveTotalMs, resolveCount),
            resolveMaxMs = resolveMaxMs.get(),
            prefetchStarted = prefetchStarted.get(),
            prefetchReady = prefetchReady.get(),
            prefetchManifestOnly = prefetchManifestOnly.get(),
            prefetchCancelled = prefetchCancelled.get(),
            prefetchFailed = prefetchFailed.get(),
            warmOk = warmOk.get(),
            warmFail = warmFail.get(),
            warmAvgMs = warmAvg,
            cacheLookupAvgUs = avg(cacheLookupTotalUs, cacheLookupCount),
            httpConnectAvgMs = avg(httpConnectTotalMs, httpConnectCount),
            standbyPrepAvgMs = avg(standbyPrepTotalMs, standbyPrepCount),
            cacheFullHits = cacheFullHits.get(),
            cacheMixedReads = cacheMixedReads.get(),
            cacheMisses = cacheMisses.get(),
            cacheIgnored = cacheIgnored.get(),
            cacheBytesRead = cacheBytesRead.get(),
            networkBytesDownloaded = networkBytesDownloaded.get(),
            rebuffers = rebuffers.get(),
            bufferingTotalMs = bufferingTotalMs.get(),
            underruns = underruns.get(),
            audioErrors = audioErrors.get(),
            readyAvgMs = avg(readyTotalMs, readyCount),
            firstAudioAvgMs = avg(firstAudioTotalMs, firstAudioCount),
            resumeCount = resumeCount.get(),
            resumeAvgMs = avg(resumeTotalMs, resumeCount),
            resumeMaxMs = resumeMaxMs.get(),
            transitionCount = transitionCount.get(),
            transitionAvgMs = avg(transitionTotalMs, transitionCount),
            transitionMaxMs = transitionMaxMs.get(),
            playerInitAvgMs = avg(playerInitTotalMs, playerInitCount),
            cacheErrors = cacheErrors.get(),
            streamReused = streamReused.get(),
            streamPrepared = streamPrepared.get(),
            bufferingStarts = bufferingStarts.get(),
            networkRecoveries = networkRecoveries.get()
        )
    }

    fun reset() {
        listOf(
            resolveCount, prefetchStarted, prefetchReady, prefetchManifestOnly, prefetchCancelled, prefetchFailed,
            warmOk, warmFail, cacheLookupCount, httpConnectCount, standbyPrepCount,
            cacheFullHits, cacheMixedReads, cacheMisses, cacheIgnored, cacheErrors, streamReused, streamPrepared,
            bufferingStarts, networkRecoveries, rebuffers, underruns, audioErrors, readyCount,
            firstAudioCount, resumeCount, transitionCount, playerInitCount
        ).forEach { it.set(0) }
        listOf(
            resolveTotalMs, resolveMaxMs, warmTotalMs, cacheLookupTotalUs, httpConnectTotalMs,
            standbyPrepTotalMs, cacheBytesRead, networkBytesDownloaded,
            bufferingTotalMs, readyTotalMs, firstAudioTotalMs, resumeTotalMs, resumeMaxMs,
            transitionTotalMs, transitionMaxMs, playerInitTotalMs
        ).forEach { it.set(0L) }
    }

    private fun avg(total: AtomicLong, count: AtomicInteger): Long {
        val c = count.get()
        return if (c == 0) 0L else total.get() / c
    }

    /** Service / memory / restore events. Kept in memory (last 100) and mirrored to [eventSink] (a file) so they survive process death. */
    private val lifecycle = java.util.concurrent.ConcurrentLinkedDeque<String>()
    @Volatile var eventSink: ((String) -> Unit)? = null

    fun recordLifecycle(event: String) {
        val line = "${java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())} $event"
        lifecycle.addLast(line)
        while (lifecycle.size > 100) lifecycle.pollFirst()
        com.example.security.SafeLog.i("PlaybackLifecycle", event)
        runCatching { eventSink?.invoke(line) }
    }

    fun lifecycleEvents(): List<String> = lifecycle.toList()

    private fun log(event: String, ms: Long) {
        if (verbose) com.example.security.SafeLog.d("PlaybackDiag", "$event ${ms}ms")
    }
}

/**
 * Per-deck Media3 analytics: time to READY, time to first audible audio, buffering time, rebuffers and AudioTrack
 * underruns. Add one instance per ExoPlayer with `player.addAnalyticsListener(...)`.
 *
 * Uses [isDeckActive] so standby deck preparation is measured independently ([PlaybackDiagnostics.recordStandbyPrep])
 * and never pollutes active-playback readiness, first-audio, or rebuffer counters. Seek-induced BUFFERING is also
 * excluded from [PlaybackDiagnostics.recordRebuffer].
 */
@UnstableApi
class PlaybackDiagnosticsListener(
    private val isDeckActive: () -> Boolean = { true }
) : AnalyticsListener {
    private var lastState = Player.STATE_IDLE
    private var loadStartMs = 0L        // first BUFFERING after IDLE / ENDED / transition: start of "time to ready / first audio"
    private var bufferingStartMs = 0L   // current BUFFERING episode
    private var standbyPrepStartMs = 0L
    private var awaitingFirstAudio = false
    private var recentSeekAtMs = 0L

    override fun onMediaItemTransition(
        eventTime: AnalyticsListener.EventTime,
        mediaItem: androidx.media3.common.MediaItem?,
        reason: Int
    ) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (isDeckActive()) {
            loadStartMs = now
            bufferingStartMs = 0L
            awaitingFirstAudio = true
        } else {
            standbyPrepStartMs = now
        }
    }

    override fun onPositionDiscontinuity(
        eventTime: AnalyticsListener.EventTime,
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int
    ) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
            recentSeekAtMs = android.os.SystemClock.elapsedRealtime()
            // Do not treat an interactive seek as initial load / rebuffer
            awaitingFirstAudio = false
            loadStartMs = 0L
        }
    }

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        val now = android.os.SystemClock.elapsedRealtime()
        val active = isDeckActive()
        when (state) {
            Player.STATE_BUFFERING -> {
                if (active) {
                    if (lastState == Player.STATE_IDLE || lastState == Player.STATE_ENDED) {
                        if (loadStartMs == 0L) loadStartMs = now
                        awaitingFirstAudio = true
                    } else if (lastState == Player.STATE_READY && now - recentSeekAtMs > SEEK_REBUFFER_GRACE_MS) {
                        PlaybackDiagnostics.recordRebuffer()
                    }
                    bufferingStartMs = now
                    PlaybackDiagnostics.recordBufferingStart()
                } else if (standbyPrepStartMs == 0L) {
                    standbyPrepStartMs = now
                }
            }
            Player.STATE_READY -> {
                if (active) {
                    if (bufferingStartMs > 0L) {
                        PlaybackDiagnostics.recordBuffering(now - bufferingStartMs)
                        PlaybackDiagnostics.recordBufferingEnd(now - bufferingStartMs)
                        bufferingStartMs = 0L
                    }
                    if (loadStartMs > 0L && lastState == Player.STATE_BUFFERING) {
                        PlaybackDiagnostics.recordReady(now - loadStartMs)
                        if (!awaitingFirstAudio) {
                            loadStartMs = 0L
                        }
                    }
                } else if (standbyPrepStartMs > 0L) {
                    PlaybackDiagnostics.recordStandbyPrep(now - standbyPrepStartMs)
                    standbyPrepStartMs = 0L
                }
            }
            Player.STATE_IDLE, Player.STATE_ENDED -> {
                bufferingStartMs = 0L
                loadStartMs = 0L
                standbyPrepStartMs = 0L
                awaitingFirstAudio = false
            }
        }
        lastState = state
    }

    override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
        if (isDeckActive() && awaitingFirstAudio && loadStartMs > 0L) {
            PlaybackDiagnostics.recordFirstAudio(android.os.SystemClock.elapsedRealtime() - loadStartMs)
            awaitingFirstAudio = false
            loadStartMs = 0L
        }
    }

    override fun onAudioUnderrun(
        eventTime: AnalyticsListener.EventTime,
        bufferSize: Int,
        bufferSizeMs: Long,
        elapsedSinceLastFeedMs: Long
    ) {
        if (isDeckActive()) {
            PlaybackDiagnostics.recordUnderrun()
        }
    }

    override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) {
        if (isDeckActive()) {
            PlaybackDiagnostics.recordAudioTrack(
                audioTrackConfig.encoding, audioTrackConfig.sampleRate, Integer.bitCount(audioTrackConfig.channelConfig)
            )
        }
    }

    override fun onAudioTrackReleased(eventTime: AnalyticsListener.EventTime, audioTrackConfig: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) {
        if (isDeckActive()) PlaybackDiagnostics.clearAudioTrack()
    }

    override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) {
        PlaybackDiagnostics.recordAudioError()
    }

    override fun onAudioCodecError(eventTime: AnalyticsListener.EventTime, audioCodecError: Exception) {
        PlaybackDiagnostics.recordAudioError()
    }

    private companion object {
        const val SEEK_REBUFFER_GRACE_MS = 1_500L
    }
}
