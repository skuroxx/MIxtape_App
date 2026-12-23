package com.example.data.music

import android.content.Context
import com.example.player.runCatchingCancellable
import com.example.data.innertube.InnerTubeJsonParser
import com.example.data.music.potoken.BotGuardTokenGenerator
import com.example.data.music.potoken.PoTokenBundle
import com.example.data.music.potoken.PotUrl
import com.example.player.PoTokenUrlRefresher
import com.example.player.StreamHeaderRegistry
import com.example.security.SafeLog
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.PoTokenResult
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.innertubex.models.response.PlayerResponse
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import com.example.net.NetworkResilience
import io.ktor.client.plugins.DefaultRequest
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Dedicated YouTube Music InnerTube API client powered by MetrolistGroup InnerTubeX.
 *
 * Responsibilities:
 * - Executes YouTube Music InnerTube endpoints (`browse`, `search`, `getSearchSuggestions`,
 *   `next`, `player`) with synchronized `visitorData` and localized headers.
 * - Resolves tokenless audio streams (HTTP / HLS / progressive, never SABR) and deciphers
 *   signatures / `n` parameters with QuackJS and the Faraday player-config registry.
 * - Constructs and injects exact per-client playback HTTP headers into [StreamHeaderRegistry]
 *   so Media3 ExoPlayer streams audio cleanly without HTTP 403 rejections.
 */
class InnerTubeMusicApi(context: Context) {

    val httpClient: HttpClient = HttpClient(OkHttp) {
        expectSuccess = false
        followRedirects = true
        engine {
            // Shared client: DNS-over-HTTPS fallback, connection retries, 25 s call timeout.
            preconfigured = NetworkResilience.apiClient(callTimeoutSec = 25)
        }
        install(DefaultRequest) {
            header("Accept-Language", "en-US,en;q=0.9")
        }
        install(ContentNegotiation) {
            json(InnerTubeJsonParser.json)
        }
        install(ContentEncoding) {
            gzip()
            deflate()
        }
    }

    val innerTube: InnerTube = InnerTube(httpClient = httpClient)

    init {
        // Media3 / OkHttp 403 self-heal: swap in a fresh session token and let the request be retried once.
        // bounded: this runs on the loader thread, so a stuck extraction must not freeze playback / seeking
        PoTokenUrlRefresher.refresh = { url -> urlRefreshes.await(url, URL_REFRESH_TIMEOUT_MS) { refreshRejectedStreamUrl(url) } }
    }

    /**
     * Persistent, ENABLED player-config store (what LastWave and Metrolist ship). InnerTubeX uses
     * it to learn the signature / `n` transform layout for the current YouTube player build.
     * The source URL must live under MetrolistGroup/faraday or InnerTubeX silently ignores it.
     */
    private val playerConfigStore = RemotePlayerConfigStore(
        httpClient = httpClient,
        repository = SharedPrefsPlayerConfigRepository(context.applicationContext)
    )
    val cipherService: YouTubeCipherService = YouTubeCipherService(
        httpClient = httpClient,
        remotePlayerConfigStore = playerConfigStore
    )
    val ytConfigParser: YtConfigParserImpl = YtConfigParserImpl(
        httpClient = httpClient,
        innerTube = innerTube,
        remotePlayerConfigStore = playerConfigStore,
        cipherService = cipherService
    )

    /**
     * [BotGuardTokenGenerator] now runs the real BotGuard VM in an off-screen WebView
     * ([BotGuardTokenGenerator.getPoTokenBundle]). Its legacy cold-start tokens are NOT attestations,
     * so only `attested` bundles are ever used: the session token is appended to stream URLs as `&pot=`
     * and the content token goes into the player request. The generator is still deliberately NOT handed
     * to the extractor below (that would make InnerTubeX prefer web / SABR clients); tokens are applied
     * to the extractor's result instead (see [applySessionPot]).
     */
    val botGuardTokenGenerator: BotGuardTokenGenerator = BotGuardTokenGenerator(
        context = context.applicationContext,
        httpClient = httpClient
    )

    /** Tokenless extractor: see [STREAM_HINTS] for the transports it is allowed to return. */
    val streamExtractor: InnerTubeExtractor = InnerTubeExtractor(
        configParser = ytConfigParser,
        cipherService = cipherService,
        innerTube = innerTube
    )

    /**
     * Client profiles whose URL passed the HTTP probe recently and have not failed in playback since. Their next
     * URLs are handed to the player without a second round trip (the probe cost ~0.5 s per song); if one is dead
     * anyway, the player's own 403/stall path reports it and the trust is dropped (see [reportPlaybackFailure]).
     */
    private val verifiedProfiles = ConcurrentHashMap<String, Long>()

    fun markProfileVerified(profileId: String?) {
        if (!profileId.isNullOrBlank()) verifiedProfiles[profileId] = System.currentTimeMillis()
    }

    fun isProfileRecentlyVerified(profileId: String?): Boolean {
        if (profileId.isNullOrBlank()) return false
        val at = verifiedProfiles[profileId] ?: return false
        return System.currentTimeMillis() - at < PROFILE_TRUST_MS
    }

    fun clearProfileTrust() = verifiedProfiles.clear()

    /**
     * Client profiles to steer away from for EVERY video (profileId -> until). Filled when a profile's stream failed or
     * stalled in playback (not only for that one video: the same client dies the same way on the next song), and when
     * a muxed-video profile was found to have an audio-only alternative. Dropped as soon as steering away yields nothing.
     */
    private val profileExclusions = ConcurrentHashMap<String, Long>()

    @Volatile
    private var audioFirstSkipUntilMs = 0L

    private fun globalExclusions(): Set<String> {
        val now = System.currentTimeMillis()
        profileExclusions.entries.removeIf { it.value <= now }
        return profileExclusions.keys.toSet()
    }

    /** Profiles (`videoId|profileId`) that served a refused URL, with the time they're allowed back. */
    private val failedProfilesUntil = ConcurrentHashMap<String, Long>()
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val urlRefreshes = com.example.player.BoundedSingleFlight<String>(backgroundScope)

    /** Human-readable reason of the most recent failed extraction, surfaced in the player UI. */
    @Volatile
    var lastExtractionError: String? = null
        private set

    /**
     * Why the last extraction of a given video failed. Kept per video id (not global like [lastExtractionError])
     * so a prefetch of the next song can't overwrite the reason of the song that is playing. Used to decide
     * whether a regular-YouTube fallback search is worth trying (see [StreamFailureKind.allowsFallback]).
     */
    private val failureKinds = ConcurrentHashMap<String, StreamFailureKind>()

    fun failureKindFor(videoId: String): StreamFailureKind? = failureKinds[videoId]

    private fun recordFailure(videoId: String, kind: StreamFailureKind) {
        if (failureKinds.size > 500) failureKinds.clear()
        failureKinds[videoId] = kind
        // Unlike failureKinds this is NOT cleared by a later successful retry: the log shows the retry
        // succeeding with the same profile, then dying again ~12 s later ("unavailable" every cycle).
        if (kind.allowsFallback) noteUnavailableSignal(videoId)
    }

    /** One more sign that [videoId] is not really playable from the Music catalogue (extract failure or dead stream). */
    fun noteUnavailableSignal(videoId: String) {
        if (unavailableHits.size > 500) unavailableHits.clear()
        val now = System.currentTimeMillis()
        unavailableHits.compute(videoId) { _, old -> (old.orEmpty().filter { now - it < 10 * 60_000L }) + now }
    }

    private val unavailableHits = ConcurrentHashMap<String, List<Long>>()

    /** How many times extraction of [videoId] reported "unavailable / no stream" within the last [windowMs]. */
    fun recentUnavailableHits(videoId: String, windowMs: Long): Int {
        val now = System.currentTimeMillis()
        return unavailableHits[videoId].orEmpty().count { now - it <= windowMs }
    }

    private fun classifyFailure(error: Throwable): StreamFailureKind {
        val reason = (error as? com.metrolist.innertubex.extraction.StreamResolveException)?.reason
        return when (reason) {
            com.metrolist.innertubex.extraction.StreamResolveException.Reason.UNAVAILABLE -> StreamFailureKind.UNAVAILABLE
            com.metrolist.innertubex.extraction.StreamResolveException.Reason.AGE_RESTRICTED -> StreamFailureKind.AGE_RESTRICTED
            com.metrolist.innertubex.extraction.StreamResolveException.Reason.EXPLICIT_UNSUPPORTED -> StreamFailureKind.EXPLICIT_UNSUPPORTED
            com.metrolist.innertubex.extraction.StreamResolveException.Reason.NETWORK -> StreamFailureKind.NETWORK
            else -> if (error is java.io.IOException) StreamFailureKind.NETWORK else StreamFailureKind.OTHER
        }
    }

    @Volatile
    private var cachedVisitorData: String? = null
    private val visitorDataMutex = kotlinx.coroutines.sync.Mutex()
    private val prewarmMutex = kotlinx.coroutines.sync.Mutex()

    suspend fun prewarm() = withContext(Dispatchers.IO) {
        prewarmMutex.withLock {
            runCatchingCancellable { streamExtractor.prewarm() }
            runCatchingCancellable { ensureVisitorData() }
        }
    }

    suspend fun ensureVisitorData(): String {
        cachedVisitorData?.takeIf { it.isNotBlank() }?.let { return it }
        return visitorDataMutex.withLock {
            cachedVisitorData?.takeIf { it.isNotBlank() }?.let { return@withLock it }
            val fetched = runCatchingCancellable {
                val response = innerTube.browse(
                    client = YouTubeClient.WEB_REMIX,
                    browseId = "FEmusic_explore",
                    params = null,
                    continuation = null,
                    setLogin = false
                )
                extractVisitorDataFromJson(response.bodyAsText())
            }.getOrNull()

            if (!fetched.isNullOrBlank()) {
                cachedVisitorData = fetched
                innerTube.visitorData = fetched
                return@withLock fetched
            }
            innerTube.visitorData.orEmpty()
        }
    }

    suspend fun browse(browseId: String, params: String? = null): String = withContext(Dispatchers.IO) {
        val response = innerTube.browse(
            client = YouTubeClient.WEB_REMIX,
            browseId = browseId,
            params = params,
            continuation = null,
            setLogin = false
        )
        val raw = response.bodyAsText()
        captureVisitorDataIfPresent(raw)
        raw
    }

    suspend fun search(query: String, params: String? = null): String = withContext(Dispatchers.IO) {
        val response = innerTube.search(
            client = YouTubeClient.WEB_REMIX,
            query = query,
            params = params,
            continuation = null,
            setLogin = false
        )
        val raw = response.bodyAsText()
        captureVisitorDataIfPresent(raw)
        raw
    }

    /**
     * Regular youtube.com search (plain WEB client), NOT the strict YouTube Music catalogue. Returns videos that
     * YouTube Music hides or has removed, e.g. Topic / official-audio uploads and MVs. Parse with
     * [com.example.data.fallback.YouTubeSearchParser].
     */
    suspend fun searchYouTube(query: String): String = withContext(Dispatchers.IO) {
        val response = innerTube.search(
            client = YouTubeClient.WEB,
            query = query,
            params = null,
            continuation = null,
            setLogin = false
        )
        val raw = response.bodyAsText()
        captureVisitorDataIfPresent(raw)
        raw
    }

    suspend fun getSearchSuggestions(input: String): String = withContext(Dispatchers.IO) {
        val response = innerTube.getSearchSuggestions(
            client = YouTubeClient.WEB_REMIX,
            input = input,
            setLogin = false
        )
        response.bodyAsText()
    }

    suspend fun nextRadio(videoId: String): String = withContext(Dispatchers.IO) {
        val response = innerTube.next(
            client = YouTubeClient.WEB_REMIX,
            videoId = videoId,
            playlistId = "RDAMVM$videoId",
            playlistSetVideoId = null,
            index = null,
            params = null,
            continuation = null
        )
        response.bodyAsText()
    }

    /**
     * Resolves one audio stream through InnerTubeX.
     *
     * Capabilities are what ExoPlayer can actually consume ([STREAM_HINTS]): HTTP, HLS and
     * muxed progressive files, never SABR (`sabr://` is not a URL Media3 can open).
     * Clients that served a refused URL for this video are cooled down for a few minutes so a
     * retry lands on a different profile; if that leaves nothing, the cooldown is dropped once.
     */
    suspend fun extractStreamWithInnerTubeX(
        videoId: String,
        audioQuality: AudioQuality
    ): ExtractedStream? = withContext(Dispatchers.IO) {
        try {
            lastExtractionError = null
            failureKinds.remove(videoId) // a kind read after a failure now always comes from THIS attempt, never an older one
            ensureVisitorData()
            val global = globalExclusions()
            val excluded = activeExclusions(videoId) + global
            var extracted = extractMusicFirst(videoId, audioQuality, excluded)
            if (extracted == null && excluded.isNotEmpty()) {
                failedProfilesUntil.keys.removeAll { it.startsWith("$videoId|") }
                if (global.isNotEmpty()) {
                    // Steering away left nothing: stop doing it, so the next song doesn't pay this wasted pass again.
                    profileExclusions.clear()
                    SafeLog.i(TAG, "profile steering left no stream for ${videoId.take(16)}; dropped $global")
                }
                extracted = extractOnce(videoId, audioQuality, emptySet())
            }

            // Muxed video (itag 18) makes the player download video bytes it then discards: slower start, more stalls.
            // Try once for an audio-only stream from another profile; remember the outcome so it costs ~nothing later.
            val first = extracted
            val muxedProfile = first?.profileId?.takeIf { it.isNotBlank() }
            if (first != null && muxedProfile != null &&
                first.mimeType?.startsWith("video/", ignoreCase = true) == true &&
                System.currentTimeMillis() >= audioFirstSkipUntilMs
            ) {
                // bounded: this pass runs before the song can start, so it may not hold the first sound back for long
                val audioOnly = withTimeoutOrNull(AUDIO_ONLY_PASS_TIMEOUT_MS) {
                    extractOnce(videoId, audioQuality, excluded + muxedProfile, quiet = true)
                }
                if (audioOnly != null && audioOnly.mimeType?.startsWith("audio/", ignoreCase = true) == true) {
                    SafeLog.i(TAG, "audio-only ${audioOnly.profileId} instead of muxed $muxedProfile for ${videoId.take(16)}")
                    profileExclusions[muxedProfile] = System.currentTimeMillis() + MUXED_AVOID_MS
                    extracted = audioOnly
                } else {
                    audioFirstSkipUntilMs = System.currentTimeMillis() + AUDIO_FIRST_RETRY_AFTER_MS
                }
            }
            extracted?.let { raw ->
                val stream = applySessionPot(raw, videoId)
                val enrichedHeaders = mergePlaybackHeaders(stream.headers, stream.clientName)
                // Not "active": this also runs for the prefetch of the NEXT song; the controller activates the headers
                // when that song really starts, so the song playing now keeps the headers of its own client.
                StreamHeaderRegistry.register(stream.audioUrl, enrichedHeaders, setAsActive = false)
                urlOwners[stream.audioUrl] = Triple(videoId, stream.profileId, audioQuality)
                lastExtractionError = null
                failureKinds.remove(videoId)
                stream
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastExtractionError = describeFailure(e)
            recordFailure(videoId, classifyFailure(e))
            SafeLog.w(TAG, "InnerTubeX extraction failed for ${videoId.take(16)}: ${lastExtractionError}")
            null
        }
    }


    // ---- smart source switch: YouTube Music clients first, regular YouTube clients only as a fast fallback --------

    /** profileId -> true when it is a YouTube Music client (WEB_REMIX / *_MUSIC), false for a regular YouTube client. */
    private val profileIsMusic = ConcurrentHashMap<String, Boolean>()
    @Volatile private var musicFirstPausedUntilMs = 0L
    /** The client profile that served the last stream that actually played well (tried first next time). */
    @Volatile private var lastGoodProfile: String? = null

    /** Called when a song played fine: its client becomes the first choice for the next songs. */
    fun noteStreamWorked(profileId: String?) {
        if (!profileId.isNullOrBlank()) lastGoodProfile = profileId
    }

    private fun classifyProfile(stream: ExtractedStream) {
        val id = stream.profileId?.takeIf { it.isNotBlank() } ?: return
        val tag = (id + " " + stream.clientName).uppercase()
        profileIsMusic[id] = tag.contains("REMIX") || tag.contains("MUSIC")
    }

    /** Client profiles to steer away from in the Music-first pass: known YouTube-only ones + every one seen so far. */
    private fun plainYoutubeProfiles(): Set<String> {
        val learned = profileIsMusic.filterValues { !it }.keys
        return DEFAULT_PLAIN_YOUTUBE_PROFILES + learned
    }

    /**
     * Music-first extraction.
     *
     * Pass 1 only lets YouTube Music clients answer. If it has not produced a stream within [MUSIC_HEDGE_MS] the
     * regular YouTube clients are started in parallel (so a slow Music answer never delays the song), and the first
     * stream wins; a Music stream that arrives within a short grace window still beats the YouTube one.
     * When Music finds nothing, Music-first is paused for a few minutes so the following songs go straight to the
     * normal path at full speed. Profiles are learned as they are seen, so this gets sharper with use.
     */
    private suspend fun extractMusicFirst(
        videoId: String,
        audioQuality: AudioQuality,
        excluded: Set<String>
    ): ExtractedStream? {
        val plain = plainYoutubeProfiles()
        val now = System.currentTimeMillis()

        // Fast path: the client that served the last good song goes first (only it may answer, with a short leash).
        // Only when it is a Music client, or Music-first is paused anyway, so a fallback client never gets cemented.
        val good = lastGoodProfile
        val known = profileIsMusic.keys
        if (good != null && good in known && known.size > 1 && isProfileRecentlyVerified(good) &&
            (profileIsMusic[good] == true || now < musicFirstPausedUntilMs)
        ) {
            val sticky = withTimeoutOrNull(STICKY_TIMEOUT_MS) {
                extractOnce(videoId, audioQuality, excluded + (known - good), quiet = true)
            }
            if (sticky != null) return sticky
        }

        if (now < musicFirstPausedUntilMs || plain.isEmpty()) {
            return extractOnce(videoId, audioQuality, excluded)
        }
        val result: ExtractedStream? = coroutineScope {
            val music = async { extractOnce(videoId, audioQuality, excluded + plain, quiet = true) }
            val hedge = async {
                delay(MUSIC_HEDGE_MS)
                extractOnce(videoId, audioQuality, excluded, quiet = true)
            }
            val first = select<Pair<ExtractedStream?, Boolean>> {
                music.onAwait { it to true }
                hedge.onAwait { it to false }
            }
            val picked: ExtractedStream? = when {
                first.second && first.first != null -> {
                    hedge.cancel()
                    first.first
                }
                first.second -> {
                    // Music had nothing: use the regular path from now on for a while
                    musicFirstPausedUntilMs = System.currentTimeMillis() + MUSIC_PAUSE_MS
                    hedge.await()
                }
                first.first != null -> {
                    // YouTube answered first (Music is slow): give Music a short grace window, then take what we have
                    withTimeoutOrNull(MUSIC_GRACE_MS) { music.await() } ?: first.first
                }
                else -> music.await()
            }
            if (!music.isCompleted) music.cancel()
            if (!hedge.isCompleted) hedge.cancel()
            picked
        }
        if (result == null) {
            // Both failed quietly: one normal pass so the failure is classified and the error message is real
            return extractOnce(videoId, audioQuality, excluded)
        }
        SafeLog.i(TAG, "source ${if (result.profileId?.let { profileIsMusic[it] } == true) "YT Music" else "YouTube fallback"} " +
            "(${result.profileId}) for ${videoId.take(16)}")
        return result
    }

    private suspend fun extractOnce(
        videoId: String,
        audioQuality: AudioQuality,
        excludedClients: Set<String>,
        /** Speculative attempt: must not touch failure bookkeeping (it would feed the "unavailable" loop detector). */
        quiet: Boolean = false
    ): ExtractedStream? {
        val extracted = try {
            streamExtractor.extract(
                videoId = videoId,
                hints = STREAM_HINTS,
                excludedClients = excludedClients,
                audioQuality = audioQuality
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (quiet) return null
            lastExtractionError = describeFailure(e)
            recordFailure(videoId, classifyFailure(e))
            SafeLog.w(TAG, "extract(${videoId.take(16)}) -> ${lastExtractionError}")
            return null
        }
        if (extracted == null) {
            // Empty stream list without an exception: the catalogue has the id but serves nothing for it.
            if (!quiet) recordFailure(videoId, StreamFailureKind.NO_STREAM)
            return null
        }
        val url = extracted.audioUrl
        if (url.isBlank() || !url.startsWith("https://", ignoreCase = true)) {
            // e.g. `sabr://<id>`: cannot be played by Media3, treat as "no stream".
            SafeLog.w(TAG, "Ignoring non-HTTP stream from ${extracted.clientName}")
            if (!quiet) recordFailure(videoId, StreamFailureKind.NO_STREAM)
            return null
        }
        classifyProfile(extracted)
        SafeLog.i(
            TAG,
            "resolved ${videoId.take(16)} via ${extracted.profileId} itag=${extracted.itag} " +
                "mime=${extracted.mimeType} chunked=${extracted.useRangeChunks}"
        )
        return extracted
    }

    private fun activeExclusions(videoId: String): Set<String> {
        val now = System.currentTimeMillis()
        failedProfilesUntil.entries.removeIf { it.value <= now }
        return failedProfilesUntil.keys
            .filter { it.startsWith("$videoId|") }
            .mapTo(mutableSetOf()) { it.substringAfter('|') }
    }

    /**
     * Call when a resolved URL was refused (HTTP 403/410, or playback died mid-song). The client
     * that minted it is cooled down for this video, and InnerTubeX is asked to re-fetch its player
     * config in case the signature / `n` tables went stale (it rate-limits this itself).
     */
    fun reportPlaybackFailure(videoId: String, profileId: String?, httpStatus: Int? = null) {
        if (httpStatus == 403) {
            // Stale / rejected attestation: drop it and warm a fresh one for the retry.
            botGuardTokenGenerator.invalidateSession()
            backgroundScope.launch { runCatchingCancellable { mintPoTokenBundle(videoId) } }
        }
        if (!profileId.isNullOrBlank()) {
            failedProfilesUntil["$videoId|$profileId"] = System.currentTimeMillis() + CLIENT_FAILURE_COOLDOWN_MS
            verifiedProfiles.remove(profileId)
        }
        backgroundScope.launch {
            runCatchingCancellable {
                if (cipherService.refreshAfterStreamRejection()) {
                    failedProfilesUntil.clear()
                    verifiedProfiles.clear()
                }
            }
        }
    }

    private fun describeFailure(error: Throwable): String {
        val reason = (error as? com.metrolist.innertubex.extraction.StreamResolveException)?.reason
        return when (reason) {
            com.metrolist.innertubex.extraction.StreamResolveException.Reason.UNAVAILABLE ->
                "This track is unavailable on YouTube Music."
            com.metrolist.innertubex.extraction.StreamResolveException.Reason.AGE_RESTRICTED ->
                "This track is age-restricted and needs a signed-in account."
            com.metrolist.innertubex.extraction.StreamResolveException.Reason.EXPLICIT_UNSUPPORTED ->
                "No playable stream for this explicit track without sign-in."
            com.metrolist.innertubex.extraction.StreamResolveException.Reason.NETWORK ->
                "Network error while resolving the stream."
            else -> error.message ?: error::class.java.simpleName
        }
    }

    suspend fun mintPoTokens(videoId: String): PoTokenResult? = withContext(Dispatchers.IO) {
        val visitor = ensureVisitorData()
        botGuardTokenGenerator.tryMintTokens(videoId = videoId, visitorData = visitor)
    }

    suspend fun mintPoTokenBundle(videoId: String): PoTokenBundle? = withContext(Dispatchers.IO) {
        val visitor = ensureVisitorData()
        botGuardTokenGenerator.getPoTokenBundle(videoId = videoId, visitorData = visitor)
    }

    /** Invalidates the session, mints a fresh bundle, returns it (used by the 403 self-heal paths). */
    suspend fun refreshPoTokenBundle(videoId: String): PoTokenBundle? {
        botGuardTokenGenerator.invalidateSession()
        return mintPoTokenBundle(videoId)
    }

    /** url -> (videoId, profileId, quality) of recently extracted streams, so a refused URL can be re-resolved. */
    private val urlOwners: MutableMap<String, Triple<String, String?, AudioQuality>> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Triple<String, String?, AudioQuality>>(32, 0.75f, true) {
            override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Triple<String, String?, AudioQuality>>?) = size > 64
        }
    )

    /**
     * Seamless mid-song URL swap (LastWave): re-resolves the refused stream on another client and accepts the result
     * only if it is the same file (same itag and `clen`), so the read continues at the same offset. Falls back to
     * just swapping the poToken; null when neither works.
     */
    suspend fun refreshRejectedStreamUrl(failedUrl: String): String? {
        val owner = urlOwners[failedUrl] ?: return refreshPotInUrl(failedUrl)
        val (videoId, profileId, quality) = owner
        reportPlaybackFailure(videoId, profileId, 403)
        val fresh = runCatchingCancellable { extractStreamWithInnerTubeX(videoId, quality) }.getOrNull()?.audioUrl
        if (fresh != null && fresh != failedUrl && sameFile(failedUrl, fresh)) return fresh
        return refreshPotInUrl(failedUrl)
    }

    private fun sameFile(a: String, b: String): Boolean {
        fun q(url: String, k: String) = Regex("[?&]$k=([^&]+)").find(url)?.groupValues?.get(1)
        val itag = q(a, "itag")
        val clen = q(a, "clen")
        return itag != null && clen != null && itag == q(b, "itag") && clen == q(b, "clen")
    }

    /** Replaces `pot=` in a stream URL with a freshly minted session token; null when none is available. */
    suspend fun refreshPotInUrl(url: String): String? {
        val bundle = refreshPoTokenBundle("")?.takeIf { it.attested } ?: return null
        val refreshed = PotUrl.withPot(url, bundle.sessionPoToken)
        return refreshed.takeIf { it != url }
    }

    /**
     * Bundle for the current visitor if the session token is already cached. Otherwise the VM mint is started in
     * the background (single flight) and null is returned, so a cold WebView never delays the song being resolved.
     */
    private suspend fun bundleIfReady(videoId: String): PoTokenBundle? {
        val visitor = cachedVisitorData ?: innerTube.visitorData ?: return null
        if (botGuardTokenGenerator.peekSessionPoToken(visitor) == null) {
            backgroundScope.launch { runCatchingCancellable { mintPoTokenBundle(videoId) } }
            return null
        }
        return runCatchingCancellable { mintPoTokenBundle(videoId) }.getOrNull()?.takeIf { it.attested }
    }

    /** Appends `&pot=<session token>` to the extracted stream URL when a real (attested) token exists. */
    private suspend fun applySessionPot(stream: ExtractedStream, videoId: String): ExtractedStream {
        val bundle = bundleIfReady(videoId) ?: return stream
        val url = PotUrl.withPot(stream.audioUrl, bundle.sessionPoToken)
        if (url == stream.audioUrl) return stream
        return runCatchingCancellable { stream.copy(audioUrl = url) }.getOrDefault(stream)
    }

    suspend fun fetchPlayerConfig(videoId: String) = withContext(Dispatchers.IO) {
        runCatchingCancellable { ytConfigParser.fetchConfig(videoId, false) }.getOrNull()
    }

    suspend fun fetchPlayerResponseWithRawJson(
        client: YouTubeClient,
        videoId: String,
        signatureTimestamp: Int?,
        poToken: String?
    ): Pair<PlayerResponse, String> = withContext(Dispatchers.IO) {
        // WEB_REMIX / ANDROID_VR / IOS: attach the content poToken (serviceIntegrityDimensions) and the
        // matching visitorData (X-Goog-Visitor-Id) unless the caller supplied its own token.
        var bundle = if (poToken == null) bundleIfReady(videoId) else null
        var response = innerTube.player(
            client, videoId, null, signatureTimestamp,
            poToken ?: bundle?.contentPoToken, bundle?.visitorData, null
        )
        if (response.status.value == 403) {
            // Self-heal once: new VM session, fresh bundle, same request.
            bundle = runCatchingCancellable { refreshPoTokenBundle(videoId) }.getOrNull()?.takeIf { it.attested }
            if (bundle != null) {
                response = innerTube.player(
                    client, videoId, null, signatureTimestamp,
                    bundle.contentPoToken, bundle.visitorData, null
                )
            }
        }
        val bodyText = response.bodyAsText()
        captureVisitorDataIfPresent(bodyText)
        val parsed = InnerTubeJsonParser.json.decodeFromString(PlayerResponse.serializer(), bodyText)
        Pair(parsed, bodyText)
    }

    suspend fun decipherFormats(
        playerUrl: String?,
        formats: List<PlayerResponse.StreamingData.Format>
    ): List<PlayerResponse.StreamingData.Format> = withContext(Dispatchers.IO) {
        if (formats.isEmpty() || playerUrl.isNullOrBlank()) return@withContext formats
        runCatchingCancellable {
            cipherService.processFormats(playerUrl, formats)
        }.getOrDefault(formats)
    }

    /**
     * Resolves a playable video stream URL (HLS or MP4, up to 720p) and registers its playback HTTP headers
     * in [StreamHeaderRegistry] without altering the audio-first extraction path.
     */
    suspend fun resolveVideoStreamUrl(videoId: String, maxHeight: Int = 720): Pair<String, Map<String, String>>? =
        withContext(Dispatchers.IO) {
            // A single progressive file has one fixed size, so the quality the person picked can only be honoured by
            // choosing a stream of that height. HLS is adaptive (the player caps / pins it), so it is taken as is.
            var progressiveFallback: Pair<String, Map<String, String>>? = null
            // 1. Try InnerTubeX extractor with wantVideo = true
            val extracted = try {
                ensureVisitorData()
                streamExtractor.extract(
                    videoId = videoId,
                    hints = VIDEO_STREAM_HINTS,
                    excludedClients = emptySet(),
                    audioQuality = AudioQuality.HIGH
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (extracted != null && extracted.audioUrl.startsWith("https://", ignoreCase = true) &&
                (extracted.mimeType?.startsWith("video/", ignoreCase = true) == true ||
                    extracted.audioUrl.contains(".m3u8", ignoreCase = true))
            ) {
                val headers = mergePlaybackHeaders(extracted.headers, extracted.clientName)
                StreamHeaderRegistry.register(extracted.audioUrl, headers, setAsActive = false)
                if (extracted.audioUrl.contains(".m3u8", ignoreCase = true)) return@withContext extracted.audioUrl to headers
                progressiveFallback = extracted.audioUrl to headers   // fixed size: only used if no stream of the chosen height exists
            }

            // 2. Fallback: query tokenless clients directly for HLS or MP4 video formats (360p-720p)
            val clients = listOf(
                YouTubeClient.IOS,
                YouTubeClient.ANDROID_VR_NO_AUTH,
                YouTubeClient.VISIONOS_0_1
            )
            for (client in clients) {
                val rawJson = try {
                    fetchPlayerResponseWithRawJson(client, videoId, null, null).second
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    continue
                }
                val root = runCatchingCancellable { JSONObject(rawJson) }.getOrNull() ?: continue
                if (root.optJSONObject("playabilityStatus")?.optString("status") != "OK") continue
                val streamingData = root.optJSONObject("streamingData") ?: continue
                val headers = buildPlaybackHeaders(client)
                val sessionPot = bundleIfReady(videoId)?.sessionPoToken

                val hlsUrl = streamingData.optString("hlsManifestUrl")
                if (hlsUrl.startsWith("https://", ignoreCase = true)) {
                    StreamHeaderRegistry.register(hlsUrl, headers, setAsActive = false)
                    return@withContext hlsUrl to headers
                }

                val bestUrl = pickBestVideoUrlFromJson(
                    streamingData.optJSONArray("formats"),
                    streamingData.optJSONArray("adaptiveFormats"),
                    maxHeight
                )?.let { if (sessionPot != null) PotUrl.withPot(it, sessionPot) else it }
                if (bestUrl != null) {
                    StreamHeaderRegistry.register(bestUrl, headers, setAsActive = false)
                    return@withContext bestUrl to headers
                }
            }
            progressiveFallback
        }

    /**
     * The stream whose height is the largest one not above [maxHeight] (so "480p" really gives 480p, not whatever the
     * first muxed file happens to be). H.264 beats other codecs at the same height because every phone decodes it in
     * hardware; muxed and video-only streams are both fine, the player never plays this file's audio. If nothing is
     * that small, the smallest stream above [maxHeight] is used.
     */
    private fun pickBestVideoUrlFromJson(
        formats: org.json.JSONArray?,
        adaptive: org.json.JSONArray?,
        maxHeight: Int
    ): String? {
        data class Candidate(val url: String, val height: Int, val isMp4: Boolean, val isAvc: Boolean)
        val candidates = ArrayList<Candidate>()
        for (array in listOf(formats, adaptive)) {
            if (array == null) continue
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val url = obj.optString("url")
                if (!url.startsWith("https://", ignoreCase = true)) continue
                val mime = obj.optString("mimeType").lowercase()
                if (!mime.startsWith("video/")) continue
                val height = obj.optInt("height", 0)
                if (height <= 0 || height > 2160) continue
                candidates += Candidate(url, height, mime.contains("mp4"), mime.contains("avc1"))
            }
        }
        if (candidates.isEmpty()) return null
        val within = candidates.filter { it.height <= maxHeight }
        val smallestHeight = candidates.minOf { it.height }
        val pool = if (within.isNotEmpty()) within else candidates.filter { it.height == smallestHeight }
        return pool
            .sortedWith(
                compareByDescending<Candidate> { it.height }
                    .thenByDescending { it.isAvc }
                    .thenByDescending { it.isMp4 }
            )
            .firstOrNull()
            ?.url
    }

    /** What the music video sync needs to measure how the video lines up with the song: a progressive audio stream. */
    data class AlignmentAudio(val url: String, val headers: Map<String, String>, val bitrateBps: Int)

    /**
     * An audio-only stream of [videoId] that can be downloaded in ranges and decoded (no HLS, no SABR). Null when only
     * unusable streams exist; the sync then simply stays at no offset.
     */
    suspend fun resolveAlignmentAudio(videoId: String): AlignmentAudio? = withContext(Dispatchers.IO) {
        val extracted = extractOnce(videoId, AudioQuality.HIGH, emptySet(), quiet = true) ?: return@withContext null
        val url = extracted.audioUrl
        if (!url.startsWith("https://", ignoreCase = true) || url.contains(".m3u8", ignoreCase = true)) return@withContext null
        if (extracted.mimeType?.startsWith("audio/", ignoreCase = true) == false) return@withContext null
        val headers = mergePlaybackHeaders(extracted.headers, extracted.clientName)
        StreamHeaderRegistry.register(url, headers, setAsActive = false)
        AlignmentAudio(url, headers, bitrateBps = 160_000)
    }

    /**
     * Builds the exact HTTP playback headers required for Media3 / OkHttp requests against
     * `googlevideo.com` for the given InnerTube [client].
     */
    fun buildPlaybackHeaders(
        client: YouTubeClient,
        extraHeaders: Map<String, String> = emptyMap()
    ): Map<String, String> = buildPlaybackHeadersForClient(
        client = client,
        visitorData = cachedVisitorData ?: innerTube.visitorData,
        extraHeaders = extraHeaders
    )

    /**
     * Enriches headers returned by InnerTubeX [ExtractedStream] with consistent language,
     * origin/referer (for web clients), and visitor metadata before registering for playback.
     */
    fun mergePlaybackHeaders(
        baseHeaders: Map<String, String>,
        clientName: String
    ): Map<String, String> {
        val merged = linkedMapOf<String, String>()
        merged["Accept"] = "*/*"
        merged["Accept-Language"] = "en-US,en;q=0.9"
        baseHeaders.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                merged[k] = v
            }
        }
        val visitor = cachedVisitorData ?: innerTube.visitorData
        if (!visitor.isNullOrBlank() && merged.keys.none { it.equals("X-Goog-Visitor-Id", ignoreCase = true) }) {
            merged["X-Goog-Visitor-Id"] = visitor
        }
        val normalizedClient = clientName.uppercase()
        if (normalizedClient.contains("WEB_REMIX")) {
            merged.putIfAbsent("Origin", YOUTUBE_MUSIC_ORIGIN)
            merged.putIfAbsent("Referer", "$YOUTUBE_MUSIC_ORIGIN/")
        } else if (normalizedClient.contains("WEB") || normalizedClient.contains("TVHTML5")) {
            merged.putIfAbsent("Origin", YOUTUBE_ORIGIN)
            merged.putIfAbsent("Referer", "$YOUTUBE_ORIGIN/")
        }
        return merged
    }

    private fun captureVisitorDataIfPresent(rawJson: String) {
        if (!cachedVisitorData.isNullOrBlank()) return
        val extracted = extractVisitorDataFromJson(rawJson)
        if (!extracted.isNullOrBlank()) {
            cachedVisitorData = extracted
            innerTube.visitorData = extracted
        }
    }

    private fun extractVisitorDataFromJson(rawJson: String): String? {
        return runCatchingCancellable {
            val root = JSONObject(rawJson)
            root.optJSONObject("responseContext")
                ?.optString("visitorData")
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private class SharedPrefsPlayerConfigRepository(context: Context) : PlayerConfigRepository {
        private val prefs = context.getSharedPreferences(PLAYER_CONFIG_PREFS, Context.MODE_PRIVATE)

        override val enabled: Boolean = true
        override val sourceUrl: String = PLAYER_CONFIG_URL
        override val defaultSourceUrl: String = PLAYER_CONFIG_URL
        override var cachedJson: String
            get() = prefs.getString("json", "").orEmpty()
            set(value) { prefs.edit().putString("json", value).apply() }
        override var cachedAtMs: Long
            get() = prefs.getLong("cached_at_ms", 0L)
            set(value) { prefs.edit().putLong("cached_at_ms", value).apply() }
        override var cachedSourceUrl: String
            get() = prefs.getString("source_url", "").orEmpty()
            set(value) { prefs.edit().putString("source_url", value).apply() }
        override var cachedEtag: String
            get() = prefs.getString("etag", "").orEmpty()
            set(value) { prefs.edit().putString("etag", value).apply() }
    }

    companion object {
        private const val TAG = "InnerTubeMusicApi"
        private const val PLAYER_CONFIG_PREFS = "innertubex_player_config"
        private const val PLAYER_CONFIG_URL =
            "https://raw.githubusercontent.com/MetrolistGroup/faraday/master/registry/player_configs.json"

        /** How long Music-only gets to answer alone before the regular YouTube clients start in parallel. */
        // shortcut: fixed bound for a refused-URL refresh on the loader thread; shorten or make adaptive if recoveries still feel slow
        private const val URL_REFRESH_TIMEOUT_MS = 8_000L
        private const val AUDIO_ONLY_PASS_TIMEOUT_MS = 2_000L
        private const val MUSIC_HEDGE_MS = 1_800L

        /** How long the last-good client may answer alone before the normal logic takes over. */
        private const val STICKY_TIMEOUT_MS = 1_500L

        /** If YouTube answered first, how long a still-running Music answer may still overtake it. */
        private const val MUSIC_GRACE_MS = 500L

        /** After Music-only found nothing: go straight to the normal path for this long. */
        private const val MUSIC_PAUSE_MS = 5 * 60_000L

        /** Regular (non-Music) YouTube client profiles known up front; more are learned while the app runs. */
        private val DEFAULT_PLAIN_YOUTUBE_PROFILES: Set<String> = setOf(
            "IOS", "IOS_PRODUCER", "TVHTML5_SIMPLY", "ANDROID_VR_NO_AUTH", "ANDROID_VR_1_65_10", "VISIONOS_0_1"
        )

        /** Long enough to outlast the song it failed on. */
        private const val CLIENT_FAILURE_COOLDOWN_MS = 5 * 60_000L

        /** How long a passed probe vouches for the profile's later URLs. */
        private const val PROFILE_TRUST_MS = 10 * 60_000L

        /** A muxed-video profile with a known audio-only alternative is avoided this long. */
        private const val MUXED_AVOID_MS = 30 * 60_000L

        /** After a failed audio-only attempt, don't spend another round trip on it for this long. */
        private const val AUDIO_FIRST_RETRY_AFTER_MS = 10 * 60_000L

        /**
         * What the Media3 player can consume. SABR is OFF (InnerTubeX would return `sabr://` and,
         * since v0.11.7, prefers it for audio). Progressive is ON: it is the only tokenless path in
         * v0.12.0 (muxed itag 18 via IOS_PRODUCER; the player disables the video track).
         */
        val STREAM_HINTS: ContentHints = ContentHints(wantVideo = false).withStreamCapabilities(
            allowHls = true,
            allowSabr = false,
            allowBoundedRange = true,
            allowProgressive = true
        )

        private val VIDEO_STREAM_HINTS: ContentHints = ContentHints(wantVideo = true).withStreamCapabilities(
            allowHls = true,
            allowSabr = false,
            allowBoundedRange = true,
            allowProgressive = true
        )

        const val YOUTUBE_MUSIC_ORIGIN = "https://music.youtube.com"
        const val YOUTUBE_ORIGIN = "https://www.youtube.com"

        /**
         * LEGACY, currently unused: only the disabled multi-client module reads this. In InnerTubeX
         * v0.12.0 the VR / VisionOS / iOS entries are probe-only (refused after the first ranges).
         */
        val PLAYBACK_CLIENT_CASCADE: List<YouTubeClient> = listOf(
            YouTubeClient.ANDROID_VR_NO_AUTH,
            YouTubeClient.ANDROID_VR_1_65_10,
            YouTubeClient.VISIONOS_0_1,
            YouTubeClient.IOS,
            YouTubeClient.TVHTML5_SIMPLY,
            YouTubeClient.WEB_REMIX
        )

        fun buildPlaybackHeadersForClient(
            client: YouTubeClient,
            visitorData: String? = null,
            extraHeaders: Map<String, String> = emptyMap()
        ): Map<String, String> {
            val map = linkedMapOf<String, String>()
            map["Accept"] = "*/*"
            map["Accept-Language"] = "en-US,en;q=0.9"
            if (client.userAgent.isNotBlank()) {
                map["User-Agent"] = client.userAgent
            }
            if (!visitorData.isNullOrBlank()) {
                map["X-Goog-Visitor-Id"] = visitorData
            }
            when (client) {
                YouTubeClient.WEB_REMIX -> {
                    map["Origin"] = YOUTUBE_MUSIC_ORIGIN
                    map["Referer"] = "$YOUTUBE_MUSIC_ORIGIN/"
                }
                YouTubeClient.TVHTML5_SIMPLY -> {
                    map["Origin"] = YOUTUBE_ORIGIN
                    map["Referer"] = "$YOUTUBE_ORIGIN/"
                }
                else -> Unit
            }
            extraHeaders.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) {
                    map[k] = v
                }
            }
            return map
        }
    }
}

/** Why [InnerTubeMusicApi.extractStreamWithInnerTubeX] could not produce a stream for a video. */
enum class StreamFailureKind(val allowsFallback: Boolean) {
    /** Removed / restricted in the YouTube Music catalogue. */
    UNAVAILABLE(true),
    AGE_RESTRICTED(true),
    EXPLICIT_UNSUPPORTED(true),
    /** Extractor returned an empty / unplayable stream list. */
    NO_STREAM(true),
    /** Offline / DNS / timeout: a different video would not help, the normal retry logic handles it. */
    NETWORK(false),
    OTHER(false)
}
