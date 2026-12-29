package com.example.data.plugin

import com.example.audio.AudioQualityProfile
import com.example.audio.StreamFormatCandidate
import com.example.data.music.InnerTubeMusicApi
import com.example.data.music.StreamFailureKind
import kotlinx.coroutines.withTimeoutOrNull
import com.example.player.DashManifestRegistry
import com.example.security.SafeLog
import com.metrolist.innertubex.extraction.AudioQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * Coordinates between [InnerTubeMusicApi] results and the [PlaybackResolverModule] implementations
 * (InnerTubeX by default) for media stream extraction, HTTP range verification, DASH descriptor
 * synthesis, and module lifecycle/health tracking.
 */
class ModuleManager(
    private val api: InnerTubeMusicApi?,
    initialModules: List<PlaybackResolverModule>? = null,
    private val streamProber: ((String, Map<String, String>) -> Boolean)? = null
) {
    private val probeClient: OkHttpClient = com.example.net.NetworkResilience.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    private val registeredList = CopyOnWriteArrayList<PlaybackResolverModule>()
    private val healthById = LinkedHashMap<String, ModuleHealthStatus>()
    private val healthLock = Any()

    private val _moduleHealth = MutableStateFlow<List<ModuleHealthStatus>>(emptyList())
    val moduleHealth: StateFlow<List<ModuleHealthStatus>> = _moduleHealth.asStateFlow()

    @Volatile
    private var initialized: Boolean = false

    init {
        val defaults = initialModules ?: buildDefaultModules()
        defaults.sortedBy { it.priority }.forEach { registerModule(it) }
    }

    private fun buildDefaultModules(): List<PlaybackResolverModule> {
        val musicApi = api ?: return emptyList()
        // InnerTubeX is the ONLY stream engine. The InnerTune player cascade used to sit behind
        // it as fallbacks; they hand ExoPlayer URLs minted with a different client / User-Agent, and per-song module hopping made a
        // stalled song bounce between three stacks that behave differently per network / phone. When a stream stalls, the
        // recovery is now InnerTubeX itself: the client profile that served it is cooled down and the next one is used
        // (see InnerTubeMusicApi.reportPlaybackFailure). InnerTunePlayerModule is kept in
        // ExtraResolverModules.kt but is no longer registered.
        // InnerTubeX stays the primary engine. PipePipe (SimpMusic's extractor) sits behind it at priority 5 and is only
        // reached when InnerTubeX produced nothing playable.
        return listOf(
            InnerTubeXExtractorModule(musicApi, ::probeStreamPlayable),
            PipePipeResolverModule(::probeStreamPlayable)
        )
    }

    fun registerModule(module: PlaybackResolverModule) {
        synchronized(healthLock) {
            registeredList.removeAll { it.id == module.id }
            registeredList.add(module)
            val sorted = registeredList.sortedBy { it.priority }
            registeredList.clear()
            registeredList.addAll(sorted)

            healthById.putIfAbsent(
                module.id,
                ModuleHealthStatus(
                    moduleId = module.id,
                    displayName = module.displayName,
                    priority = module.priority
                )
            )
            publishHealthLocked()
        }
    }

    fun unregisterModule(moduleId: String) {
        synchronized(healthLock) {
            registeredList.removeAll { it.id == moduleId }
            healthById.remove(moduleId)
            publishHealthLocked()
        }
    }

    fun setModuleEnabled(moduleId: String, enabled: Boolean) {
        synchronized(healthLock) {
            val existing = healthById[moduleId] ?: return
            healthById[moduleId] = existing.copy(enabled = enabled)
            publishHealthLocked()
        }
    }

    fun registeredModules(): List<PlaybackResolverModule> = registeredList.toList()

    private val initMutex = kotlinx.coroutines.sync.Mutex()

    suspend fun initializeAll() = withContext(Dispatchers.IO) {
        if (initialized) return@withContext
        initMutex.withLock {
            if (initialized) return@withContext
            api?.prewarm()
            registeredList.forEach { module ->
                val ok = runCatching { module.initialize() }.isSuccess
                updateHealth(module.id) { it.copy(initialized = ok) }
            }
            initialized = true
        }
    }

    /**
     * Coordinates stream resolution across all enabled modules ordered by priority and health.
     * Healthy modules are tried first; degraded modules remain available as a final fallback.
     */
    suspend fun resolveAcrossModules(
        videoId: String,
        profile: AudioQualityProfile
    ): Result<ResolvedPlaybackSource> = withContext(Dispatchers.IO) {
        val failedHere = failedModules[videoId].orEmpty()
        val ordered = synchronized(healthLock) {
            registeredList
                .filter { healthById[it.id]?.enabled != false }
                .sortedWith(
                    compareBy<PlaybackResolverModule>(
                        // modules whose stream for THIS song already stalled / died go last
                        { it.id in failedHere },
                        // InnerTubeX is never demoted by its failure streak: behind a module that keeps answering it would
                        // never be tried first again, so its counter could never reset and the last-resort module would
                        // become the de-facto primary. Failing fast, it costs little; a hung one is covered by the hedge.
                        { it.id != PRIMARY_MODULE_ID && (healthById[it.id]?.consecutiveFailures ?: 0) >= FAILURE_DEGRADE_THRESHOLD },
                        { it.priority }
                    )
                )
        }

        var lastError: Throwable? = null
        // Set when the first module was hedged: that backup already ran (and lost or failed), so the loop skips it.
        var hedgedBackupId: String? = null
        // On High / Auto: the best low-grade answer so far, played only if no other module can do better.
        var lowGrade: ResolvedPlaybackSource? = null
        for ((index, candidate) in ordered.withIndex()) {
            if (candidate.id == hedgedBackupId) continue
            var module = candidate
            val startedMs = System.currentTimeMillis()
            // Only the very first module is hedged, and only when a second one exists. With a single module this is
            // exactly the old plain call.
            val backup = if (index == 0) ordered.getOrNull(1) else null
            val attempt = try {
                // A module that hangs must not hold the whole chain (and the song) hostage.
                // boxed: a module may legitimately return null, which must not read as a timeout
                // with a playable stream already in hand, an upgrade may not hold the song back for long
                val boxed = withTimeoutOrNull(if (lowGrade == null) MODULE_TIMEOUT_MS else UPGRADE_TIMEOUT_MS) {
                    if (backup == null) {
                        listOf(module.resolve(videoId, profile))
                    } else {
                        hedgedBackupId = backup.id
                        val outcome = resolveHedged(module, backup, videoId, profile)
                        // The backup rescued a primary that FAILED: that failure still counts against the primary's
                        // health (and so is visible in moduleHealth), otherwise a broken primary would look healthy.
                        if (outcome.winner !== module) {
                            outcome.primaryFailure?.let { recordModuleFailure(module.id, videoId, it, startedMs) }
                        }
                        module = outcome.winner
                        listOf(outcome.result.getOrThrow())
                    }
                } ?: throw java.util.concurrent.TimeoutException("${module.displayName} took longer than ${MODULE_TIMEOUT_MS / 1000}s")
                Result.success(boxed[0])
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Result.failure(t)
            }
            val elapsedMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
            val resolved = attempt.getOrNull()

            if (resolved != null) {
                updateHealth(module.id) { status ->
                    status.copy(
                        successCount = status.successCount + 1,
                        consecutiveFailures = 0,
                        lastLatencyMs = elapsedMs,
                        lastError = null
                    )
                }
                if (!StreamGrade.wantsBest(profile) || !StreamGrade.isLow(resolved)) {
                    return@withContext Result.success(resolved)
                }
                if (resolved.candidate.bitrateBps > (lowGrade?.candidate?.bitrateBps ?: -1)) lowGrade = resolved
                // The primary answered first with a low-grade stream: the hedge was dropped, so the backup still gets a turn.
                if (module === candidate) hedgedBackupId = null
                SafeLog.i("ModuleManager", "${module.displayName} gave a low-grade stream for $videoId, trying the next module")
                continue
            }

            val err = attempt.exceptionOrNull()
            if (err != null) lastError = err
            recordModuleFailure(module.id, videoId, err, startedMs)
        }

        lowGrade?.let { return@withContext Result.success(it) }

        Result.failure(
            lastError ?: IllegalStateException("All playback modules returned no playable stream for $videoId")
        )
    }

    /**
     * Runs [primary]; if it is still silent after [HEDGE_AFTER_MS], starts [backup] alongside it. The first module to
     * return a stream wins and the other is cancelled. The backup also starts the moment the primary fails, so a quick
     * failure is no slower than before. A failure only counts once the other side has also finished, and the primary's
     * failure is the one reported. This turns a hung primary from a 25 s stall into roughly
     * [HEDGE_AFTER_MS] plus the backup's own time, without costing anything when the primary answers quickly.
     */
    private suspend fun resolveHedged(
        primary: PlaybackResolverModule,
        backup: PlaybackResolverModule,
        videoId: String,
        profile: AudioQualityProfile
    ): HedgeOutcome {
        // Not coroutineScope{}: that would wait for the losing module to finish, and a module stuck in blocking network
        // code only notices cancellation late. A detached supervisor job is cancelled and simply left behind; it is
        // still a child of the caller's job, so cancelling the caller cancels it too.
        val job = SupervisorJob(currentCoroutineContext()[Job])
        val scope = CoroutineScope(currentCoroutineContext() + job)
        try {
            val first = scope.async { runCatching { primary.resolve(videoId, profile) } }
            val hedge = scope.async {
                // Starts when the primary FAILS (join returns at once) or has been silent for HEDGE_AFTER_MS, never
                // when the primary already produced a stream.
                withTimeoutOrNull(HEDGE_AFTER_MS) { first.join() }
                if (first.isCompleted && first.await().getOrNull() != null) {
                    Result.success<ResolvedPlaybackSource?>(null)
                } else {
                    runCatching { backup.resolve(videoId, profile) }
                }
            }
            val running = mutableListOf(primary to first, backup to hedge)
            var firstFailure: Pair<PlaybackResolverModule, Result<ResolvedPlaybackSource?>>? = null
            var primaryFailure: Throwable? = null
            while (running.isNotEmpty()) {
                val done = kotlinx.coroutines.selects.select<Pair<PlaybackResolverModule, Result<ResolvedPlaybackSource?>>> {
                    running.forEach { (module, deferred) -> deferred.onAwait { module to it } }
                }
                running.removeAll { it.first === done.first }
                if (done.first === primary && done.second.isFailure) primaryFailure = done.second.exceptionOrNull()
                if (done.second.getOrNull() != null) return HedgeOutcome(done.first, done.second, primaryFailure)
                if (firstFailure == null || done.first === primary) firstFailure = done
            }
            return HedgeOutcome(firstFailure!!.first, firstFailure.second, primaryFailure)
        } finally {
            job.cancel()
        }
    }

    /** Songs whose stream from a given module played badly (stalled or errored), so the retry uses another module. */
    private val failedModules = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

    fun markModuleFailed(videoId: String, moduleId: String) {
        if (failedModules.size > 200) failedModules.clear()
        val updated = failedModules[videoId].orEmpty() + moduleId
        // every module has failed once: start over instead of locking the song out
        if (updated.size >= registeredList.size) failedModules.remove(videoId) else failedModules[videoId] = updated
    }

    suspend fun shutdownAll() {
        registeredList.forEach { module ->
            runCatching { module.shutdown() }
        }
        runCatching { api?.botGuardTokenGenerator?.close() }
        DashManifestRegistry.clear()
        initialized = false
    }

    /**
     * Lightweight HTTP 1KB byte-range probe to verify the resolved stream URL does not
     * immediately return HTTP 403/404/410 before handing it to Media3 ExoPlayer.
     */
    internal fun probeStreamPlayable(url: String, headers: Map<String, String>): Boolean {
        streamProber?.let { return it.invoke(url, headers) }
        val isManifest = url.contains(".m3u8", true) || url.contains(".mpd", true)
        return try {
            val reqBuilder = Request.Builder()
                .url(url)
                .get()
            if (!isManifest) {
                reqBuilder.header("Range", "bytes=0-1023")
            }
            headers.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank() && !k.equals("Range", ignoreCase = true)) {
                    reqBuilder.header(k, v)
                }
            }
            val ok = probeClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code !in 200..299 && resp.code != 206) return@use false
                val body = resp.body ?: return@use false
                val buf = ByteArray(128)
                body.byteStream().read(buf) > 0
            }
            ok
        } catch (e: java.net.SocketTimeoutException) {
            // A slow mobile network is not YouTube refusing the URL. Failing here cooled the client profile that
            // minted a perfectly good URL (and refetched the player script), pushing every retry onto worse clients.
            // Let ExoPlayer try it; if the URL really is dead its own error path (403/410) re-resolves.
            SafeLog.w("ModuleManager", "stream probe timed out, assuming playable: ${e.message}")
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Counts a failure against [moduleId]'s health, unless it was the song's or the network's fault, not the module's. */
    private fun recordModuleFailure(moduleId: String, videoId: String, error: Throwable?, startedMs: Long) {
        // This song being unavailable / age-gated, or our own network being down, says nothing about the module.
        if (api?.failureKindFor(videoId) in NOT_THE_MODULES_FAULT) return
        val elapsedMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
        updateHealth(moduleId) { status ->
            status.copy(
                failureCount = status.failureCount + 1,
                consecutiveFailures = status.consecutiveFailures + 1,
                lastLatencyMs = elapsedMs,
                lastError = error?.message ?: "No playable stream returned"
            )
        }
    }

    private fun updateHealth(moduleId: String, transform: (ModuleHealthStatus) -> ModuleHealthStatus) {
        synchronized(healthLock) {
            val current = healthById[moduleId] ?: return
            healthById[moduleId] = transform(current)
            publishHealthLocked()
        }
    }

    private fun publishHealthLocked() {
        _moduleHealth.value = registeredList.mapNotNull { healthById[it.id] }
    }

    /**
     * Module 1: Metrolist InnerTubeX StreamExtractor (tokenless: HTTP / HLS / progressive, never SABR) with QuackJS ciphering.
     */
    private class InnerTubeXExtractorModule(
        private val api: InnerTubeMusicApi,
        private val probe: (String, Map<String, String>) -> Boolean
    ) : PlaybackResolverModule {

        override val id: String = PRIMARY_MODULE_ID
        override val displayName: String = "InnerTubeX"
        override val priority: Int = 1

        override suspend fun resolve(
            videoId: String,
            profile: AudioQualityProfile
        ): ResolvedPlaybackSource? {
            val itxQuality = when (profile) {
                AudioQualityProfile.HIGH -> AudioQuality.HIGH
                AudioQualityProfile.AUTO,
                AudioQualityProfile.BALANCED -> AudioQuality.AUTO
                AudioQualityProfile.DATA_SAVER -> AudioQuality.LOW
            }
            var lastFailure: String? = null
            repeat(2) {
                val extracted = api.extractStreamWithInnerTubeX(videoId, itxQuality)
                    ?: throw IllegalStateException(
                        lastFailure ?: api.lastExtractionError ?: "No playable stream returned for $videoId"
                    )
                if (extracted.audioUrl.isBlank()) return null

                val isHls = extracted.audioUrl.contains(".m3u8", ignoreCase = true) ||
                    extracted.mimeType?.contains("mpegurl", ignoreCase = true) == true
                val isDash = extracted.audioUrl.contains(".mpd", ignoreCase = true) ||
                    extracted.mimeType?.contains("dash+xml", ignoreCase = true) == true
                val isProgressive = extracted.mimeType?.startsWith("video/", ignoreCase = true) == true

                val enrichedHeaders = api.mergePlaybackHeaders(extracted.headers, extracted.clientName)
                // Probe (~0.5 s) only for a profile that has not proven itself recently.
                val trusted = api.isProfileRecentlyVerified(extracted.profileId)
                if (!trusted && !probe(extracted.audioUrl, enrichedHeaders)) {
                    api.reportPlaybackFailure(videoId, extracted.profileId)
                    lastFailure = "YouTube refused the ${extracted.clientName} stream (HTTP probe failed)."
                    return@repeat
                }

                if (!trusted) api.markProfileVerified(extracted.profileId)

                val reportedBps = extracted.bitrate ?: 0
                if (!isHls && !isDash && com.example.audio.isImplausibleBitrate(reportedBps)) {
                    api.reportPlaybackFailure(videoId, extracted.profileId)
                    lastFailure = "YouTube ${extracted.clientName} returned a broken stream (${reportedBps / 1000} kbps)."
                    return@repeat
                }

                val rawMime = extracted.mimeType?.takeIf { it.isNotBlank() } ?: "audio/webm"
                val fullMime = buildString {
                    append(rawMime)
                    if (!extracted.codecs.isNullOrBlank() && !rawMime.contains("codecs")) {
                        append("; codecs=\"${extracted.codecs}\"")
                    }
                }
                val candidate = StreamFormatCandidate(
                    extracted.audioUrl,
                    extracted.itag,
                    fullMime,
                    extracted.bitrate ?: profile.targetBitrateBps,
                    extracted.sampleRate ?: 48_000,
                    extracted.loudnessDb,
                    extracted.contentLengthBytes ?: 0L,
                    0L
                )
                val transport = when {
                    isHls -> StreamTransportKind.HLS_MANIFEST
                    isDash -> StreamTransportKind.DASH_MANIFEST
                    isProgressive -> StreamTransportKind.PROGRESSIVE_MUXED
                    else -> StreamTransportKind.DIRECT_AUDIO
                }
                return ResolvedPlaybackSource(
                    playbackUri = extracted.audioUrl,
                    mediaStreamUrl = extracted.audioUrl,
                    candidate = candidate,
                    headers = enrichedHeaders,
                    clientName = extracted.clientName,
                    moduleId = id,
                    transport = transport,
                    mimeTypeOverride = when (transport) {
                        StreamTransportKind.HLS_MANIFEST -> "application/x-mpegURL"
                        StreamTransportKind.DASH_MANIFEST -> "application/dash+xml"
                        else -> null
                    },
                    profileId = extracted.profileId,
                    useRangeChunks = extracted.useRangeChunks || extracted.requireBoundedRange,
                    rangeChunkSizeBytes = extracted.rangeChunkSizeBytes
                )
            }
            throw IllegalStateException(lastFailure ?: "InnerTubeX stream probe failed.")
        }
    }

    /** Result of a hedged resolve: who answered, and whether the primary had already FAILED (not merely been outrun). */
    private class HedgeOutcome(
        val winner: PlaybackResolverModule,
        val result: Result<ResolvedPlaybackSource?>,
        val primaryFailure: Throwable?
    )

    companion object {
        private const val FAILURE_DEGRADE_THRESHOLD = 3
        /** Id of [InnerTubeXExtractorModule]: the primary engine, exempt from failure-streak demotion. */
        internal const val PRIMARY_MODULE_ID = "metrolist_innertubex"
        private const val MODULE_TIMEOUT_MS = 25_000L
        /** A primary module still silent after this long gets raced by the next one (see [resolveHedged]). */
        private const val HEDGE_AFTER_MS = 6_000L
        /** Longest wait for a better stream once a low-grade one is already playable. */
        private const val UPGRADE_TIMEOUT_MS = 8_000L
        private val NOT_THE_MODULES_FAULT = setOf(
            StreamFailureKind.UNAVAILABLE, StreamFailureKind.AGE_RESTRICTED,
            StreamFailureKind.EXPLICIT_UNSUPPORTED, StreamFailureKind.NETWORK
        )
    }
}
