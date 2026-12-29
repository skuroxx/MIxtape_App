package com.example.data.innertube

import android.content.Context
import com.example.audio.AudioQualityProfile
import com.example.player.runCatchingCancellable
import com.example.audio.StreamFormatCandidate
import com.example.data.local.CachedTrackEntity
import com.example.data.local.ListenEntity
import com.example.data.local.RecommendationExclusionEntity
import com.example.data.innertune.InnerTuneApi
import com.example.data.local.MusicDao
import com.example.data.local.PreferencesRepository
import com.example.data.local.SearchHistoryEntity
import com.example.data.model.BrowseCard
import com.example.data.model.BrowseCollectionDetail
import com.example.data.model.BrowseItemType
import com.example.data.model.HomeShelf
import com.example.data.model.SearchResultsBundle
import com.example.data.model.TrackItem
import com.example.data.model.toTrackItem
import com.example.data.recommend.TasteProfile
import com.example.data.recommend.listenAmount
import com.example.data.recommend.firstArtistOf
import com.example.data.recommend.matchesArtistName
import com.example.data.recommend.trackContentKey
import com.example.data.music.InnerTubeMusicApi
import com.example.data.plugin.ModuleManager
import com.example.security.SafeLog
import com.example.data.fallback.FallbackRequest
import com.example.data.fallback.FallbackStreamResolver
import com.example.data.fallback.YouTubeSearchParser
import com.example.data.music.racePlaybackCandidates
import com.example.data.plugin.ModulePlaybackResolver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Calendar

private const val JIOSAAVN_MODULE_ID = "jiosaavn"

data class ResolvedAudioStream(
    val url: String,
    val mediaStreamUrl: String = url,
    val candidate: StreamFormatCandidate,
    val headers: Map<String, String> = emptyMap(),
    val clientName: String = "InnerTubeX",
    val mimeTypeOverride: String? = null,
    val transportLabel: String = "DIRECT",
    val profileId: String? = null,
    /** Resolver module that produced this stream (so a failing module can be skipped on the retry). */
    val moduleId: String? = null,
    val useRangeChunks: Boolean = false,
    val rangeChunkSizeBytes: Long = 0L
)

/**
 * Unified music repository connecting:
 * - [InnerTubeMusicApi] for YouTube Music InnerTube search/radio/lyrics
 * - [ModuleManager] & [ModulePlaybackResolver] for multi-module stream resolution & DASH descriptors
 * - Local Room database & DataStore preferences
 * - Strict Spotify-style song-only suggestion feed (filtering out podcasts, videos, and non-music items).
 */
class InnerTubeRepository(
    context: Context,
    private val musicDao: MusicDao,
    private val preferencesRepository: PreferencesRepository
) {
    private val musicApi = InnerTubeMusicApi(context.applicationContext)
    private val appCacheDir: java.io.File = context.applicationContext.cacheDir
    val categorySearchService = com.example.data.search.InnerTubeCategorySearchService(musicApi)
    // YouTube Music only: InnerTubeX is the single stream engine. No third-party / user-server sources.
    private val moduleManager = ModuleManager(musicApi)
    private val playbackResolver = ModulePlaybackResolver(moduleManager)
    // Optional Dolby Atmos upgrade. Sits next to the module pipeline, never inside it (see AtmosProvider).
    private val atmosProvider = com.example.data.atmos.AtmosProvider()

    /** Null = Atmos is off or not configured. Emits only when the effective config changes. */
    val atmosConfig: Flow<com.example.data.atmos.AtmosConfig?> = preferencesRepository.userSettings
        .map { com.example.data.atmos.AtmosConfig.from(it.atmosEnabled, it.atmosAddonUrl) }
        .distinctUntilChanged()
        .onEach { atmosProvider.reset() }
    val multiSourceLyricsProvider = com.example.lyrics.provider.MultiSourceLyricsProvider(
        musicApi.httpClient,
        spotifyLyrics = { title, artist, album, durationSeconds ->
            com.example.canvas.CanvasServices.spotifyLyricsLrc(
                context.applicationContext,
                com.example.canvas.CanvasQuery(title, artist, album, durationSeconds)
            )
        }
    )

    val audioQuality: Flow<AudioQualityProfile> = preferencesRepository.audioQuality

    suspend fun setAudioQuality(profile: AudioQualityProfile) {
        preferencesRepository.setAudioQuality(profile)
    }

    suspend fun prewarmEngine() {
        playbackResolver.prewarm()
    }

    /**
     * An Atmos stream failed to play. [hard] = the device could not decode / render it, so Atmos stops being offered
     * for this track; otherwise the addon is asked again once (expired URL, stall).
     */
    fun reportAtmosFailure(videoId: String, hard: Boolean) = atmosProvider.reportFailure(videoId, hard)

    fun reportPlaybackFailure(videoId: String, profileId: String?, moduleId: String? = null, httpStatus: Int? = null) {
        if (moduleId == JIOSAAVN_MODULE_ID) {
            jioSaavnFailed.add(videoId)
            return
        }
        // An Atmos stream is not a YouTube stream: nothing to cool down or invalidate on the YouTube side.
        if (moduleId == com.example.data.atmos.AtmosProvider.MODULE_ID) {
            reportAtmosFailure(videoId, hard = false)
            return
        }
        // If a regular-YouTube substitute is what is playing, the dead stream belongs to ITS id: cool the client
        // and drop caches for that id, and never pick that substitute again.
        val substitute = fallbackResolver.markSubstituteFailed(videoId)
        val streamId = substitute ?: videoId
        if (substitute == null) musicApi.noteUnavailableSignal(videoId)   // original dying counts towards the loop check
        musicApi.reportPlaybackFailure(streamId, profileId, httpStatus)
        playbackResolver.invalidate(streamId)
        playbackResolver.invalidate(videoId)
        // A stream that passed the HTTP probe but still stalled / died: try a different extractor next time.
        if (moduleId != null) playbackResolver.reportModuleFailure(streamId, moduleId)
    }

    fun noteStreamWorked(profileId: String?) = musicApi.noteStreamWorked(profileId)

    /** The device changed network: every resolved stream URL (bound to the old IP) is stale. */
    fun invalidateAllStreams() {
        playbackResolver.invalidateAll()
        atmosProvider.invalidateAll()
        musicApi.clearProfileTrust()
    }

    /**
     * Fallback for tracks the strict YouTube Music catalogue refuses: searches regular YouTube for the same
     * song and feeds the best match back through the normal stream pipeline (see [FallbackStreamResolver]).
     */
    private val fallbackResolver = FallbackStreamResolver(
        searchVideos = { query -> YouTubeSearchParser.parseVideos(musicApi.searchYouTube(query)) },
        log = { SafeLog.i("StreamFallback", it) },
        // HTTP 403 while resolving: new BotGuard session + fresh PoTokenBundle, then one automatic retry.
        onForbidden = { musicApi.refreshPoTokenBundle("") }
    )

    /**
     * Resolves a playable stream. If YouTube Music reports the track unavailable / returns no streams, a
     * ranked fallback search on regular YouTube is tried. When that fails too, the result is
     * `Result.failure(TrackUnavailableException)` so the player can skip to the next track.
     */
    private class SongMatch(val song: TrackItem?)
    private val songMatches = android.util.LruCache<String, SongMatch>(256)

    /**
     * The catalogue song behind a video id: YouTube Music's own counterpart link first, else a strict song search.
     * Null when [videoId] already is a song or nothing matches. Also hands the song's square cover to the registry.
     * A timeout or network error is not cached, so it is tried again next time.
     */
    suspend fun songFor(videoId: String, title: String, artist: String, durationSec: Int): TrackItem? {
        songMatches.get(videoId)?.let { return it.song }
        if (title.isBlank() || !com.example.data.model.ArtworkRegistry.isVideoId(videoId)) return null
        val match = withTimeoutOrNull(3_500L) {
            runCatchingCancellable {
                val next = musicApi.nextRadio(videoId)
                val linked = MusicVideoCounterpart.audioCounterpartId(next, videoId)
                val type = MusicVideoCounterpart.decide(next, videoId)?.ownType
                val song = when {
                    linked != null -> InnerTubeJsonParser.parseNextRadio(next).tracks.firstOrNull { it.videoId == linked }
                        ?: TrackItem(videoId = linked, title = title, artist = artist)
                    type != MusicVideoCounterpart.ATV -> {
                        val query = "${MusicVideoCounterpart.searchTitle(title)} $artist"
                        val hits = InnerTubeJsonParser.parseSearchResults(musicApi.search(query, FILTER_SONGS_PARAMS)).songs
                        MusicVideoCounterpart.bestSong(hits, title, artist, durationSec)
                    }
                    else -> null
                }
                if (song != null && song.videoId != videoId) {
                    SafeLog.i("LyricsSync", "upgraded $videoId (type=$type) -> ATV song ${song.videoId} '${song.title}'")
                }
                SongMatch(song)
            }.getOrNull()
        } ?: return null
        songMatches.put(videoId, match)
        match.song?.let { com.example.data.model.ArtworkRegistry.remember(videoId, it.thumbnailUrl) }
        return match.song
    }

    private fun isVideoFrame(url: String) = url.contains("ytimg.com/vi")

    /** Home suggestions are songs: video cards are dropped, and shelves that only held videos go with them. */
    private fun List<HomeShelf>.songsOnly(): List<HomeShelf> = mapNotNull { shelf ->
        val kept = shelf.items.filterNot { it.type == BrowseItemType.SONG && isVideoFrame(it.thumbnailUrl) }
        if (kept.isEmpty()) null else shelf.copy(items = kept)
    }

    private val jioSaavn by lazy { com.example.data.jiosaavn.JioSaavnService(okhttp3.OkHttpClient()) }

    /** Songs whose JioSaavn stream failed while playing: they stay on YouTube until the app restarts. */
    /** Songs JioSaavn answered "not found" for, with when: asking again on every play only delays the start. */
    private val jioSaavnMisses = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private val jioSaavnFailed: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * The stream for a song. With [allowJioSaavn] (playback only) JioSaavn is asked first when the listener prefers
     * the quality is High, and otherwise only when YouTube cannot provide the song. A JioSaavn result is used only on a strict
     * title, artist and duration match; everything else behaves as it did.
     */
    suspend fun resolveAudioStream(
        videoId: String,
        profile: AudioQualityProfile,
        forceRefresh: Boolean = false,
        trackTitle: String = "",
        trackArtist: String = "",
        trackDurationSec: Int = 0,
        atmos: com.example.data.atmos.AtmosConfig? = null,
        allowJioSaavn: Boolean = false,
        /** null = follow the stream menu ("High stream"); downloads say for themselves. */
        preferJioSaavn: Boolean? = null
    ): Result<ResolvedAudioStream> = withContext(Dispatchers.IO) {
        val saavn = allowJioSaavn && trackTitle.isNotBlank() && trackArtist.isNotBlank() &&
            !com.example.net.OfflineMode.enabled && videoId !in jioSaavnFailed
        // "High stream" asks JioSaavn 320 kbps first; the YouTube choices stay on YouTube
        if (saavn && profile == AudioQualityProfile.HIGH &&
            (preferJioSaavn ?: preferencesRepository.userSettings.first().soundPreferJioSaavn)
        ) {
            // Atmos still comes first
            atmos?.let { atmosProvider.resolve(videoId, it, forceRefresh) }?.let { return@withContext Result.success(it) }
            // bounded, so an unreachable JioSaavn cannot hold up the start of a song
            val missedAt = jioSaavnMisses[videoId]
            if (missedAt == null || System.currentTimeMillis() - missedAt > 10 * 60_000L) {
                var answered = false
                val found = kotlinx.coroutines.withTimeoutOrNull(5_000L) {
                    resolveFromJioSaavn(profile, trackTitle, trackArtist, trackDurationSec).also { answered = true }
                }
                if (found != null) return@withContext Result.success(found)
                // a timeout is a slow network, not a missing song: only a real answer is remembered
                if (answered) jioSaavnMisses[videoId] = System.currentTimeMillis()
            }
        }
        val youTube = resolveFromYouTube(
            videoId, profile, forceRefresh, trackTitle, trackArtist, trackDurationSec, atmos
        )
        if (youTube.isSuccess || !saavn) return@withContext youTube
        resolveFromJioSaavn(profile, trackTitle, trackArtist, trackDurationSec)?.let { Result.success(it) } ?: youTube
    }

    private suspend fun resolveFromJioSaavn(
        profile: AudioQualityProfile,
        title: String,
        artist: String,
        durationSec: Int
    ): ResolvedAudioStream? {
        val found = jioSaavn.resolveStream(
            title = title,
            artist = artist,
            expectedDurationSeconds = durationSec.takeIf { it > 0 },
            maxBitrateKbps = when (profile) {
                AudioQualityProfile.DATA_SAVER -> 96
                AudioQualityProfile.BALANCED -> 160
                else -> null
            }
        ) ?: return null
        val kbps = found.bitrateKbps ?: 160
        return ResolvedAudioStream(
            url = found.url,
            candidate = com.example.audio.StreamFormatCandidate(
                found.url, 0, "audio/mp4; codecs=\"mp4a.40.2\"", kbps * 1000, 44_100, null,
                found.contentLengthBytes, (found.durationSeconds ?: durationSec) * 1000L
            ),
            headers = found.requestHeaders,
            clientName = "JioSaavn",
            mimeTypeOverride = found.mimeType,
            moduleId = JIOSAAVN_MODULE_ID
        )
    }

    private suspend fun resolveFromYouTube(
        videoId: String,
        profile: AudioQualityProfile,
        forceRefresh: Boolean = false,
        trackTitle: String = "",
        trackArtist: String = "",
        trackDurationSec: Int = 0,
        /**
         * Non-null only for real playback (never downloads or offline caching: a DASH manifest cannot be saved as a
         * file). The Atmos provider is asked first; any miss or failure falls straight through to the normal pipeline.
         */
        atmos: com.example.data.atmos.AtmosConfig? = null
    ): Result<ResolvedAudioStream> = withContext(Dispatchers.IO) {
        if (atmos != null) {
            val upgraded = atmosProvider.resolve(videoId, atmos, forceRefresh)
            if (upgraded != null) return@withContext Result.success(upgraded)
        }
        val resolveById: suspend (String) -> Result<ResolvedAudioStream> = { id ->
            playbackResolver.resolvePlaybackStream(id, profile, forceRefresh)
        }
        val fallbackPossible = trackTitle.isNotBlank()
        var loopFallbackTried = false

        // Already know a working replacement for this id: skip the attempt that is known to fail.
        if (fallbackPossible) {
            fallbackResolver.cachedSubstitute(videoId)?.let { alt ->
                val viaAlt = resolveById(alt)
                if (viaAlt.isSuccess) return@withContext viaAlt
                fallbackResolver.forget(videoId)
            }
        }

        // "Unavailable" keeps coming back for this id (extract fails, a retry resolves, the stream dies, repeat):
        // stop re-resolving the same dying entry and go for a regular-YouTube copy FIRST. If that finds nothing,
        // fall through to the original so a track that still plays is never skipped.
        if (fallbackPossible && musicApi.recentUnavailableHits(videoId, UNAVAILABLE_LOOP_WINDOW_MS) >= UNAVAILABLE_LOOP_HITS) {
            SafeLog.i("StreamFallback", "$videoId reported unavailable repeatedly; trying regular YouTube copy first")
            val viaFallback = fallbackResolver.resolve(
                FallbackRequest(videoId, trackTitle, trackArtist, trackDurationSec),
                resolveById
            )
            if (viaFallback.isSuccess) return@withContext viaFallback
            loopFallbackTried = true
        }

        // Hedge: a primary still silent after FALLBACK_HEDGE_MS races the regular-YouTube copy; first playable wins.
        // A primary that fails sooner takes the normal, failure-kind-gated fallback path below.
        // shortcut: fixed delay, make it adaptive (p90 of recent resolves) if it fires too often.
        var hedgeFired = false
        var primaryResult: Result<ResolvedAudioStream>? = null
        // A music video plays the catalogue song instead, so sound and synced lyrics line up.
        val effectiveVideoId = if (fallbackPossible) {
            songFor(videoId, trackTitle, trackArtist, trackDurationSec)?.videoId ?: videoId
        } else {
            videoId
        }
        val primary = if (!fallbackPossible || loopFallbackTried) resolveById(effectiveVideoId) else {
            val primaryDone = CompletableDeferred<Unit>()
            racePlaybackCandidates(
                first = {
                    try {
                        val atvAttempt = resolveById(effectiveVideoId)
                        val finalAttempt = if (atvAttempt.isFailure && effectiveVideoId != videoId) {
                            resolveById(videoId)
                        } else atvAttempt
                        finalAttempt.also { primaryResult = it }.getOrNull()
                    } finally {
                        primaryDone.complete(Unit)
                    }
                },
                second = {
                    if (withTimeoutOrNull(FALLBACK_HEDGE_MS) { primaryDone.await() } != null) null
                    else {
                        hedgeFired = true
                        fallbackResolver.resolve(FallbackRequest(videoId, trackTitle, trackArtist, trackDurationSec), resolveById).getOrNull()
                    }
                },
            )?.let { Result.success(it) } ?: primaryResult ?: resolveById(videoId)
        }
        if (hedgeFired && primary.isFailure) return@withContext primary   // the fallback search already ran and missed
        // The primary resolve itself can be what completes the evidence (extract failed, retry "succeeded"): check again.
        if (fallbackPossible && !loopFallbackTried &&
            musicApi.recentUnavailableHits(videoId, UNAVAILABLE_LOOP_WINDOW_MS) >= UNAVAILABLE_LOOP_HITS
        ) {
            val viaFallback = fallbackResolver.resolve(
                FallbackRequest(videoId, trackTitle, trackArtist, trackDurationSec),
                resolveById
            )
            if (viaFallback.isSuccess) return@withContext viaFallback
        }
        if (primary.isSuccess || !fallbackPossible) return@withContext primary

        val kind = musicApi.failureKindFor(videoId)
        if (kind == null || !kind.allowsFallback) return@withContext primary   // offline etc.: normal retry logic

        SafeLog.i("StreamFallback", "$videoId failed on YouTube Music ($kind); searching regular YouTube")
        fallbackResolver.resolve(
            FallbackRequest(videoId, trackTitle, trackArtist, trackDurationSec),
            resolveById
        )
    }

    /**
     * Personalised home feed (same recipe as the web app), built only from real catalogue data:
     *
     * - "Quick picks": the radio of a song the listener plays / likes, or what is trending for a new listener
     * - "Because you listened to ..." / "More like ..." shelves, one per seed song
     * - a time-of-day shelf, "More from <favourite artist>" shelves and an "Artists for you" row
     * - the real YouTube Music home shelves, then charts and genre song shelves
     *
     * Podcasts, interviews and other non-music results are filtered out everywhere.
     */
    /**
     * Caps how many feed requests are in flight at once. Firing ~25 searches simultaneously saturated the radio /
     * connection pool and delayed the stream resolve of the song the person had just tapped.
     */
    private val feedGate = kotlinx.coroutines.sync.Semaphore(2)

    data class HomeFeedCursor(
        val stage: Int,
        val year: Int,
        val taste: TasteProfile,
        val seenIds: Set<String>,
        val primaryArtistTracks: List<Pair<String, List<TrackItem>>>,
        val currentShelves: List<HomeShelf>
    )

    data class HomeFeedPage(
        val shelves: List<HomeShelf>,
        val cursor: HomeFeedCursor?
    )

    /** Songs marked "Don't recommend" (trackContentKey). Refreshed by [loadTaste], which every feed / autoplay build calls first. */
    @Volatile private var excludedKeys: Set<String> = emptySet()

    private fun takeUniqueTracks(
        list: List<TrackItem>,
        seen: MutableSet<String>,
        n: Int = 14,
        min: Int = 4
    ): List<TrackItem> {
        val out = list.filter { it.videoId !in seen && trackContentKey(it.title, it.artist) !in excludedKeys }
            .distinctBy { it.videoId }.take(n)
        if (out.size < min) return emptyList()
        out.forEach { seen += it.videoId }
        return out
    }

    private fun MutableList<HomeShelf>.addSongShelf(
        title: String,
        subtitle: String,
        tracks: List<TrackItem>
    ) {
        if (tracks.isNotEmpty()) {
            this += HomeShelf(title = title, subtitle = subtitle, items = tracks.map { it.toBrowseCard() })
        }
    }

    /**
     * Builds a resumption cursor from cached/existing shelves so scrolling past the cached top rows
     * can lazily fetch deeper personalized & genre stages without reloading page 0.
     */
    suspend fun resumeHomeCursor(existingShelves: List<HomeShelf>): HomeFeedCursor = withContext(Dispatchers.IO) {
        val taste = loadTaste()
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val seen = existingShelves.flatMap { it.items }.mapNotNull { it.id.takeIf(String::isNotBlank) }.toSet()
        HomeFeedCursor(
            stage = 1,
            year = year,
            taste = taste,
            seenIds = seen,
            primaryArtistTracks = emptyList(),
            currentShelves = existingShelves
        )
    }

    /**
     * Fetches only the initial above-the-fold Home shelves (stage 0) and returns a cursor for lazy scroll-time
     * loading of deeper personalized mixes, genre charts, and artist cards.
     */
    suspend fun fetchHomeInitialPage(): Result<HomeFeedPage> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            coroutineScope {
                val taste = loadTaste()
                val now = Calendar.getInstance()
                val mood = momentOf(now.get(Calendar.HOUR_OF_DAY))
                val year = now.get(Calendar.YEAR)

                val homeDeferred = async {
                    runCatchingCancellable {
                        InnerTubeJsonParser.parseHomeShelves(musicApi.browse("FEmusic_home"))
                    }.getOrDefault(emptyList())
                }
                val primarySeed = taste.seedTracks.take(1)
                val seedRadios = primarySeed.map { seed ->
                    async { seed to feedGate.withPermit { radioTracks(seed.videoId) } }
                }
                val favArtists = taste.topArtists.take(1)
                val artistSongs = favArtists.map { name ->
                    async { name to feedGate.withPermit { fetchMoodTracks(name).getOrDefault(emptyList()) } }
                }
                val moodDeferred = async { feedGate.withPermit { fetchMoodTracks(mood.query).getOrDefault(emptyList()) } }
                val trendingDeferred = async { feedGate.withPermit { fetchMoodTracks("top songs this week").getOrDefault(emptyList()) } }

                val radios = seedRadios.map { it.await() }
                val trending = trendingDeferred.await()

                val seen = HashSet<String>()
                val shelves = mutableListOf<HomeShelf>()

                val mostPlayedLocal = runCatchingCancellable { musicDao.getMostPlayedOnce(24) }.getOrDefault(emptyList())
                val likedLocal = runCatchingCancellable { musicDao.getLikedOnce(30) }.getOrDefault(emptyList())
                val recentLocal = runCatchingCancellable { musicDao.getRecentlyPlayedOnce(12) }.getOrDefault(emptyList())
                val recentTopIds = recentLocal.map { it.videoId }.toSet()

                val onRepeatTracks = mostPlayedLocal
                    .filter { it.playCount >= 2 }
                    .map { it.toTrackItem() }
                val forgottenFavTracks = likedLocal
                    .filter { it.videoId !in recentTopIds }
                    .map { it.toTrackItem() }

                val firstRadio = radios.firstOrNull()
                val radioPicks = firstRadio?.let { (seed, list) -> list.filter { it.videoId != seed.videoId } }.orEmpty()
                if (radioPicks.size >= 8) {
                    shelves.addSongShelf("Quick picks", "Start radio from a song", takeUniqueTracks(radioPicks, seen, 12, 8))
                } else {
                    shelves.addSongShelf("Quick picks", "Trending right now", takeUniqueTracks(trending, seen, 12, 8))
                }

                shelves.addSongShelf("On repeat", "Songs you can't stop playing", takeUniqueTracks(onRepeatTracks, seen, 12, 4))

                radios.forEachIndexed { i, (seed, list) ->
                    shelves.addSongShelf(
                        title = seed.title,
                        subtitle = if (i == 0) "Because you listened to" else "More like",
                        tracks = takeUniqueTracks(list.filter { it.videoId != seed.videoId }, seen)
                    )
                }

                shelves.addSongShelf(mood.title, mood.subtitle, takeUniqueTracks(moodDeferred.await(), seen))
                val primaryArtistTracks = artistSongs.map { it.await() }
                primaryArtistTracks.forEach { (name, list) ->
                    val byArtist = list.filter { firstArtistOf(it.artist).equals(name, ignoreCase = true) }
                    shelves.addSongShelf(name, "More from", takeUniqueTracks(byArtist, seen))
                }

                shelves.addSongShelf(
                    "Forgotten favorites",
                    "Liked songs you haven't played lately",
                    takeUniqueTracks(forgottenFavTracks, seen, 12, 4)
                )

                val real = homeDeferred.await().filter { shelf ->
                    shelf.items.size >= 3 && !shelf.title.contains("podcast", ignoreCase = true)
                }
                shelves += real

                val distinctShelves = shelves.distinctBy { it.title }
                distinctShelves.forEach { shelf ->
                    shelf.items.forEach { card -> if (card.id.isNotBlank()) seen += card.id }
                }

                HomeFeedPage(
                    shelves = distinctShelves.songsOnly(),
                    cursor = HomeFeedCursor(
                        stage = 1,
                        year = year,
                        taste = taste,
                        seenIds = seen.toSet(),
                        primaryArtistTracks = primaryArtistTracks,
                        currentShelves = distinctShelves
                    )
                )
            }
        }
    }

    /**
     * Fetches the next incremental batch of Home shelves for [cursor] (called lazily as the user scrolls near
     * the bottom of the Home feed). Returns updated cumulative shelves and the next cursor (`null` when done).
     */
    suspend fun fetchHomeNextPage(cursor: HomeFeedCursor): Result<HomeFeedPage> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            coroutineScope {
                val seen = cursor.seenIds.toMutableSet()
                val added = mutableListOf<HomeShelf>()
                val taste = cursor.taste

                val nextStage: Int? = when (cursor.stage) {
                    1 -> {
                        val extraSeeds = taste.seedTracks.drop(1).take(2)
                        val extraSeedRadios = extraSeeds.map { seed ->
                            async { seed to feedGate.withPermit { radioTracks(seed.videoId) } }
                        }
                        val extraFavArtists = taste.topArtists.drop(1).take(2)
                        val extraArtistSongs = extraFavArtists.map { name ->
                            async { name to feedGate.withPermit { fetchMoodTracks(name).getOrDefault(emptyList()) } }
                        }
                        val topArtist = taste.topArtists.firstOrNull()
                        val similarToTopDeferred = topArtist?.let { name ->
                            async { name to feedGate.withPermit { fetchMoodTracks("$name similar artists mix").getOrDefault(emptyList()) } }
                        }

                        val extraRadiosDone = extraSeedRadios.map { it.await() }
                        val extraArtistsDone = extraArtistSongs.map { it.await() }

                        val mixPool = buildList {
                            extraRadiosDone.forEach { (seed, list) -> addAll(list.filter { it.videoId != seed.videoId }) }
                            cursor.primaryArtistTracks.forEach { (_, list) -> addAll(list) }
                            extraArtistsDone.forEach { (_, list) -> addAll(list) }
                        }
                            .filter { it.videoId !in seen }
                            .distinctBy { it.videoId }
                            .sortedByDescending { taste.affinity(it.artist) + if (it.videoId !in taste.recentIds) 5f else 0f }
                        added.addSongShelf(
                            title = "Made for you",
                            subtitle = if (taste.topArtists.isNotEmpty()) {
                                "Inspired by ${taste.topArtists.take(2).joinToString(" & ")}"
                            } else {
                                "Your daily mix"
                            },
                            tracks = takeUniqueTracks(mixPool, seen, 14, 5)
                        )

                        extraRadiosDone.forEach { (seed, list) ->
                            added.addSongShelf(
                                title = seed.title,
                                subtitle = "More like",
                                tracks = takeUniqueTracks(list.filter { it.videoId != seed.videoId }, seen)
                            )
                        }

                        extraArtistsDone.forEach { (name, list) ->
                            val byArtist = list.filter { firstArtistOf(it.artist).equals(name, ignoreCase = true) }
                            added.addSongShelf(name, "More from", takeUniqueTracks(byArtist, seen))
                        }

                        similarToTopDeferred?.await()?.let { (name, list) ->
                            val discovery = list.filter { !firstArtistOf(it.artist).equals(name, ignoreCase = true) }
                            added.addSongShelf("Similar to $name", "Expand your taste", takeUniqueTracks(discovery, seen, 14, 5))
                        }
                        2
                    }

                    2 -> {
                        val batch1Queries = listOf(
                            "New releases" to "new songs this week",
                            "Top hits ${cursor.year}" to "top hits ${cursor.year} songs",
                            "Chill" to "chill vibes songs"
                        )
                        val chartDeferred = batch1Queries.map { (title, query) ->
                            title to async { feedGate.withPermit { fetchMoodTracks(query).getOrDefault(emptyList()) } }
                        }
                        val counts = LinkedHashMap<String, Int>()
                        cursor.currentShelves
                            .filter { s -> s.items.all { it.type == BrowseItemType.SONG } }
                            .flatMap { it.items }
                            .forEach { card ->
                                val name = firstArtistOf(card.subtitle)
                                if (name.isNotBlank() && !name.contains("various", ignoreCase = true)) {
                                    counts[name] = (counts[name] ?: 0) + 1
                                }
                            }
                        val allFavArtists = taste.topArtists.take(4)
                        val artistNames = (allFavArtists + counts.entries.sortedByDescending { it.value }.map { it.key })
                            .distinctBy { it.lowercase() }
                            .take(8)
                        val artistDeferred = artistNames.map { name ->
                            async {
                                runCatchingCancellable {
                                    feedGate.withPermit { categorySearchService.searchArtists(name).getOrNull() }
                                        ?.firstOrNull { it.type == BrowseItemType.ARTIST && it.id.isNotBlank() }
                                        ?.toBrowseCard()
                                }.getOrNull()
                            }
                        }

                        chartDeferred.forEach { (title, deferred) ->
                            added.addSongShelf(title, "", takeUniqueTracks(deferred.await(), seen, 16))
                        }
                        val artistCards = artistDeferred.mapNotNull { it.await() }.distinctBy { it.id }
                        if (artistCards.size >= 4) {
                            added += HomeShelf(
                                title = "Artists for you",
                                subtitle = if (allFavArtists.isNotEmpty()) "Based on your listening" else "Popular right now",
                                items = artistCards
                            )
                        }
                        3
                    }

                    3 -> {
                        val batch2Queries = listOf(
                            "Pop" to "best pop songs",
                            "Hip-hop & rap" to "best hip hop rap songs"
                        )
                        val chartDeferred = batch2Queries.map { (title, query) ->
                            title to async { feedGate.withPermit { fetchMoodTracks(query).getOrDefault(emptyList()) } }
                        }
                        chartDeferred.forEach { (title, deferred) ->
                            added.addSongShelf(title, "", takeUniqueTracks(deferred.await(), seen, 16))
                        }
                        null
                    }

                    else -> null
                }

                val merged = (cursor.currentShelves + added).distinctBy { it.title }
                HomeFeedPage(
                    shelves = merged.songsOnly(),
                    cursor = nextStage?.let {
                        cursor.copy(
                            stage = it,
                            seenIds = seen.toSet(),
                            currentShelves = merged
                        )
                    }
                )
            }
        }
    }

    /**
     * [onPartial] receives the quick shelves (history radios, time-of-day, YouTube's own shelves) as soon as they are
     * ready, so the home screen paints in a couple of seconds; remaining pages follow in order.
     */
    suspend fun fetchHomeFeed(
        onPartial: (List<HomeShelf>) -> Unit = {}
    ): Result<List<HomeShelf>> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val initial = fetchHomeInitialPage().getOrThrow()
            onPartial(initial.shelves)
            var current = initial
            while (true) {
                val nextCursor = current.cursor ?: break
                current = fetchHomeNextPage(nextCursor).getOrThrow()
            }
            current.shelves
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Taste, "more like this" and autoplay
    // ---------------------------------------------------------------------------------------------

    private data class Moment(val title: String, val subtitle: String, val query: String)

    private fun momentOf(hour: Int): Moment = when (hour) {
        in 5..10 -> Moment("Morning boost", "Start your day", "morning feel good songs")
        in 11..16 -> Moment("Daytime energy", "Keep the momentum", "upbeat focus songs")
        in 17..21 -> Moment("Evening chill", "Wind down", "evening chill songs")
        else -> Moment("After hours", "Late night", "late night lofi songs")
    }

    /** Builds the listener's [TasteProfile] from the local play history (no network). */
    suspend fun loadTaste(): TasteProfile = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            excludedKeys = musicDao.getExcludedKeys().toSet()
            val recents = musicDao.getRecentlyPlayedOnce(40)
            val liked = musicDao.getLikedOnce(20)
            val mostPlayed = musicDao.getMostPlayedOnce(60)
            val listens = musicDao.getRecentListensOnce(600)
            val now = System.currentTimeMillis()

            val weights = HashMap<String, Float>()
            val names = HashMap<String, String>()
            fun bump(artist: String, amount: Float) {
                val name = firstArtistOf(artist)
                if (name.isBlank() || name.equals("unknown", true) || name.contains("various", true)) return
                val key = name.lowercase()
                weights[key] = (weights[key] ?: 0f) + amount
                names.putIfAbsent(key, name)
            }
            // Lifetime play counts stay as a quarter-strength anchor; recent, completed listens carry the rest.
            mostPlayed.forEach { bump(it.artist, 0.25f * it.playCount) }
            listens.forEach { bump(it.artist, listenAmount(it, now)) }
            liked.forEach { bump(it.artist, 3f) }
            recents.take(10).forEach { bump(it.artist, 1f) }

            val seeds = (recents.take(2) + liked.take(3))
                .distinctBy { it.videoId }
                .take(3)
                .map { it.toTrackItem() }

            TasteProfile(
                seedTracks = seeds,
                artistWeights = weights,
                artistNames = names,
                recentIds = recents.take(25).map { it.videoId }.toSet(),
                recentKeys = recents.take(40).map { trackContentKey(it.title, it.artist) }.toSet(),
                familiarKeys = mostPlayed.filter { it.playCount >= 3 }.map { trackContentKey(it.title, it.artist) }.toSet()
            )
        }.getOrDefault(TasteProfile.EMPTY)
    }

    private val radioCache = HashMap<String, Pair<Long, List<TrackItem>>>()

    /** YouTube Music's radio for a song: songs only, no mood-search fallback, cached for 20 minutes. */
    private suspend fun radioTracks(videoId: String): List<TrackItem> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        synchronized(radioCache) { radioCache[videoId] }?.let { (at, list) ->
            if (now - at < RADIO_CACHE_MS) return@withContext list
        }
        val fresh = runCatchingCancellable {
            val seedId = songMatches.get(videoId)?.song?.videoId ?: videoId
            val all = InnerTubeJsonParser.parseNextRadio(musicApi.nextRadio(seedId)).tracks.filter { isStrictSong(it) }
            // songs only, unless that would leave almost nothing to play
            all.filterNot { isVideoFrame(it.thumbnailUrl) }.takeIf { it.size >= 5 } ?: all
        }.onFailure {
            com.example.security.SafeLog.w("Radio", "radio request failed for $videoId", it)
        }.getOrDefault(emptyList())
        if (fresh.isEmpty()) com.example.security.SafeLog.w("Radio", "radio for $videoId returned no songs")
        if (fresh.isNotEmpty()) {
            synchronized(radioCache) {
                if (radioCache.size > 60) radioCache.clear()
                radioCache[videoId] = now to fresh
            }
        }
        fresh
    }

    /**
     * Songs "more like" [seed], ranked for this listener:
     *
     * - YouTube Music's radio for the seed is the backbone
     * - the radio of one of the listener's favourite songs by a *different* artist is blended in, so a long
     *   session drifts through their taste instead of looping one artist
     * - songs by artists they play a lot get a boost; songs they just heard, or by artists they keep
     *   skipping this session, sink; never more than two songs by the same artist in a row
     */
    suspend fun fetchSimilarTracks(
        seed: TrackItem,
        limit: Int = 25,
        exclude: Set<String> = emptySet(),
        skippedArtists: Map<String, Int> = emptyMap(),
        /** [trackContentKey]s of everything already played / queued this session (same song, other upload). */
        excludeKeys: Set<String> = emptySet(),
        /** Earlier songs of this session: their radios are blended in so autoplay drifts instead of looping. */
        extraSeeds: List<TrackItem> = emptyList(),
        /** Songs skipped early this session: what their radios play is pushed down too, not just their artists. */
        skippedSeeds: List<TrackItem> = emptyList()
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        val taste = loadTaste()
        val seedArtist = firstArtistOf(seed.artist).lowercase()
        // Random (not always the first) favourite by another artist, so two autoplay runs don't start the same way
        val tasteSeeds = taste.seedTracks
            .filter { it.videoId != seed.videoId && firstArtistOf(it.artist).lowercase() != seedArtist }
            .shuffled()
            .take(2)
        val sessionSeeds = extraSeeds
            .filter { it.videoId != seed.videoId }
            .distinctBy { firstArtistOf(it.artist).lowercase() }
            .take(2)

        val (main, sides, extra) = coroutineScope {
            val mainJob = async { radioTracks(seed.videoId) }
            val sideJobs = tasteSeeds.map { t -> async { radioTracks(t.videoId) } }
            val extraJobs = sessionSeeds.map { s -> async { radioTracks(s.videoId) } }
            Triple(mainJob.await(), sideJobs.map { it.await() }, extraJobs.map { it.await() })
        }
        // "Similar of similar": the radio of a random song from the seed's radio, so the queue drifts to fresh songs
        // instead of replaying the exact same list every time the same song is the seed.
        val hop = run {
            val hopSeed = main
                .filter { it.videoId != seed.videoId && it.videoId !in exclude }
                .shuffled()
                .firstOrNull()
            hopSeed?.let { radioTracks(it.videoId) }.orEmpty()
        }

        fun normalizeTitle(raw: String): String = raw
            .lowercase()
            .replace(Regex("[(\\[].*?[)\\]]"), " ")
            .replace(Regex("\\b(feat|ft|remix|slowed|reverb|sped up|official|audio|video|lyrics|live|cover|version)\\b"), " ")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val seedNormTitle = normalizeTitle(seed.title)
        fun isSameTitle(candidateTitle: String): Boolean {
            if (seedNormTitle.length < 3) return false
            val cand = normalizeTitle(candidateTitle)
            return cand == seedNormTitle || cand.startsWith("$seedNormTitle ") || seedNormTitle.startsWith("$cand ")
        }
        val seedKey = trackContentKey(seed.title, seed.artist)
        // Songs that sit right next to a recently skipped song in its radio (the radios are cached, usually free)
        val skippedRadioKeys: Set<String> = if (skippedSeeds.isEmpty()) emptySet() else coroutineScope {
            skippedSeeds.takeLast(2)
                .map { s -> async { radioTracks(s.videoId).take(12).map { trackContentKey(it.title, it.artist) } } }
                .flatMap { it.await() }
                .toSet()
        }

        /** One scoring pass. [strict] also drops songs heard lately; it is relaxed only if too little is left. */
        fun buildPool(strict: Boolean): List<TrackItem> {
            val scored = LinkedHashMap<String, Pair<TrackItem, Float>>() // by song identity, not videoId
            fun consider(list: List<TrackItem>, base: Float) {
                list.forEachIndexed { i, track ->
                    val key = trackContentKey(track.title, track.artist)
                    if (track.videoId == seed.videoId || track.videoId in exclude || isSameTitle(track.title)) return@forEachIndexed
                    if (key == seedKey || key in excludeKeys || key in excludedKeys) return@forEachIndexed
                    val recent = track.videoId in taste.recentIds || key in taste.recentKeys
                    if (strict && recent) return@forEachIndexed
                    var score = base - i * 2f + taste.affinity(track.artist)
                    // jitter: ties and near-ties shuffle differently every time
                    score += autoplayRandom.nextFloat() * 28f - 14f
                    // already suggested by autoplay lately (another batch / session): sink hard
                    if (key in autoplayServed) score -= 70f
                    if (key in skippedRadioKeys) score -= 35f
                    if (recent) score -= 80f
                    // songs played many times before sink a little, so autoplay brings fresh ones too
                    if (key in taste.familiarKeys) score -= 25f
                    score -= 20f * (skippedArtists[track.artist] ?: skippedArtists[firstArtistOf(track.artist)] ?: 0)
                    val old = scored[key]
                    if (old == null || old.second < score) scored[key] = track to score
                }
            }
            consider(main, 100f)
            consider(hop, 90f)
            extra.forEachIndexed { i, list -> consider(list, 84f - i * 8f) }
            sides.forEachIndexed { i, list -> consider(list, 66f - i * 6f) }
            return scored.values.sortedByDescending { it.second }.map { it.first }
        }

        var pool = buildPool(strict = true)
        if (pool.size < limit / 2) pool = buildPool(strict = false)
        if (pool.isEmpty()) {
            // Radio unavailable: fall back to more songs by the same artist (excluding same-title duplicates).
            pool = fetchMoodTracks(firstArtistOf(seed.artist).ifBlank { seed.title }).getOrDefault(emptyList())
                .filter {
                    val k = trackContentKey(it.title, it.artist)
                    it.videoId != seed.videoId && it.videoId !in exclude && k !in excludeKeys && k !in excludedKeys && k != seedKey && !isSameTitle(it.title)
                }
                .distinctBy { trackContentKey(it.title, it.artist) }
        }
        // Like a music app: a batch is a mix, not one artist's catalogue (max 3 songs per artist per batch)
        val perArtist = HashMap<String, Int>()
        val mixed = spreadArtists(pool).filter { t ->
            val a = firstArtistOf(t.artist).lowercase()
            val n = (perArtist[a] ?: 0) + 1
            perArtist[a] = n
            n <= 3
        }
        val result = withFreshArtists(
            (if (mixed.size >= limit / 2) mixed else spreadArtists(pool)).take(limit),
            taste
        )
        synchronized(autoplayServed) {
            result.forEach { autoplayServed += trackContentKey(it.title, it.artist) }
            while (autoplayServed.size > 160) autoplayServed.remove(autoplayServed.first())
        }
        result
    }

    /** Songs autoplay already suggested (any batch, this app run): the next batch avoids them. */
    private val autoplayServed = LinkedHashSet<String>()
    private val autoplayRandom = kotlin.random.Random(System.nanoTime())

    /**
     * Variety: after every three songs by artists the listener already plays, one by an artist they don't (yet), so a
     * long autoplay session drifts instead of looping the same circle of artists. Order inside each group is kept.
     */
    private fun withFreshArtists(list: List<TrackItem>, taste: TasteProfile): List<TrackItem> {
        val familiar = list.filter { taste.affinity(it.artist) > 0f }
        val fresh = list.filter { taste.affinity(it.artist) <= 0f }
        if (familiar.isEmpty() || fresh.isEmpty()) return list
        val out = ArrayList<TrackItem>(list.size)
        val f = familiar.iterator()
        val n = fresh.iterator()
        var sinceFresh = 0
        while (f.hasNext() || n.hasNext()) {
            if (n.hasNext() && (sinceFresh >= 3 || !f.hasNext())) {
                out += n.next()
                sinceFresh = 0
            } else {
                out += f.next()
                sinceFresh++
            }
        }
        return out
    }

    /** Never plays more than two songs by the same artist back to back (keeps the order otherwise). */
    private fun spreadArtists(sorted: List<TrackItem>): List<TrackItem> {
        val remaining = sorted.toMutableList()
        val out = ArrayList<TrackItem>(sorted.size)
        while (remaining.isNotEmpty()) {
            val a1 = out.getOrNull(out.lastIndex)?.let { firstArtistOf(it.artist).lowercase() }
            val a2 = out.getOrNull(out.lastIndex - 1)?.let { firstArtistOf(it.artist).lowercase() }
            val pick = remaining.firstOrNull {
                val a = firstArtistOf(it.artist).lowercase()
                !(a1 != null && a1 == a && a2 == a)
            } ?: remaining.first()
            remaining.remove(pick)
            out += pick
        }
        return out
    }

    /**
     * "More like this artist": resolves the real artist page & tracks credited to [artist]
     * (never songs that merely mention the artist's name in their title), then blends with
     * YouTube Music's Up Next radio from a verified track by that artist.
     */
    suspend fun fetchArtistMix(
        artist: String,
        limit: Int = 30,
        /** The song playing now: when it is by [artist] its radio (same genre / era) seeds and ranks the mix. */
        context: TrackItem? = null,
        exclude: Set<String> = emptySet()
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        val name = firstArtistOf(artist).ifBlank { artist }.trim()
        if (name.isBlank()) return@withContext emptyList()
        val ctx = context?.takeIf { matchesArtistName(it.artist, name) }

        // 1. Prefer the actual YouTube Music artist page (top songs by this artist). Exact name first, then a loose match.
        val cards = searchArtists(name).getOrNull().orEmpty().filter { it.type == BrowseItemType.ARTIST }
        val artistCard = cards.firstOrNull { it.title.trim().equals(name, ignoreCase = true) }
            ?: cards.firstOrNull { it.title.contains(name, ignoreCase = true) }
            ?: cards.firstOrNull()
        val artistPageTracks = artistCard?.let { card ->
            fetchCollectionDetail(card.id, BrowseItemType.ARTIST).getOrNull()?.tracks.orEmpty()
                .filter { isStrictSong(it) && matchesArtistName(it.artist, name) }
        }.orEmpty()

        // 2. Supplement with strict song search matches credited to this artist (by artist field, not title).
        val searchedOwn = if (artistPageTracks.size < 8) {
            search(name, songsOnly = false).getOrNull()?.songs.orEmpty()
                .filter { isStrictSong(it) && matchesArtistName(it.artist, name) }
        } else emptyList()

        val own = (listOfNotNull(ctx) + artistPageTracks + searchedOwn)
            .distinctBy { it.videoId }
            .ifEmpty { loadTaste().seedTracks.filter { matchesArtistName(it.artist, name) } }
        if (own.isEmpty() && context == null) return@withContext emptyList()

        // 3. Genre tuning: radios of the playing song (even by another artist) and of the artist's top songs.
        val seeds = (listOfNotNull(context) + own).distinctBy { it.videoId }.take(3)
        val radios = coroutineScope { seeds.map { s -> async { radioTracks(s.videoId) } }.map { it.await() } }
        val genreIds = radios.firstOrNull().orEmpty().map { it.videoId }.toSet()
        val taste = loadTaste()
        val seedIds = seeds.map { it.videoId }.toSet() + exclude
        val ranked = radios.flatten()
            .filter { it.videoId !in seedIds }
            .distinctBy { it.videoId }
            .sortedByDescending {
                (if (it.videoId in genreIds) 60f else 0f) +
                    (if (matchesArtistName(it.artist, name)) 30f else 0f) +
                    taste.affinity(it.artist) - (if (it.videoId in taste.recentIds) 40f else 0f)
            }

        val ownQueue = own.filter { it.videoId !in exclude && it.videoId != context?.videoId }
        val out = ArrayList<TrackItem>()
        val a = ownQueue.take(8).iterator()
        val b = ranked.iterator()
        while ((a.hasNext() || b.hasNext()) && out.size < limit) {
            repeat(2) { if (a.hasNext()) out += a.next() }
            if (b.hasNext()) out += b.next()
        }
        out.distinctBy { it.videoId }
    }

    suspend fun fetchMoodTracks(query: String): Result<List<TrackItem>> = withContext(Dispatchers.IO) {
        try {
            val json = musicApi.search(query = query, params = FILTER_SONGS_PARAMS)
            Result.success(
                InnerTubeJsonParser.parseSearchResults(json).songs.filter { track ->
                    isStrictSong(track)
                }
            )
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun search(query: String, songsOnly: Boolean = false): Result<SearchResultsBundle> =
        withContext(Dispatchers.IO) {
            try {
                val bundle = try {
                    val json = musicApi.search(
                        query = query,
                        params = if (songsOnly) FILTER_SONGS_PARAMS else null
                    )
                    val parsed = InnerTubeJsonParser.parseSearchResults(json)
                    val filteredSongs = parsed.songs.filter { track -> isStrictSong(track) }
                    val clean = parsed.copy(songs = filteredSongs)
                    if (!clean.isEmpty) clean else {
                        val songs = InnerTuneApi.searchSongs(query).getOrNull().orEmpty()
                            .filter { track -> isStrictSong(track) }
                        if (songs.isEmpty()) clean else clean.copy(songs = songs)
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (firstError: Throwable) {
                    val songs = InnerTuneApi.searchSongs(query).getOrNull().orEmpty()
                        .filter { track -> isStrictSong(track) }
                    if (songs.isEmpty()) throw firstError else SearchResultsBundle(songs = songs)
                }
                Result.success(bundle)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    suspend fun searchCategory(
        query: String,
        category: com.example.data.constants.SearchCategory
    ): Result<List<com.example.data.model.SearchResultItem>> = withContext(Dispatchers.IO) {
        categorySearchService.search(query, category)
    }

    suspend fun searchSongs(query: String) = categorySearchService.searchSongs(query)
    suspend fun searchAlbums(query: String) = categorySearchService.searchAlbums(query)
    suspend fun searchArtists(query: String) = categorySearchService.searchArtists(query)
    suspend fun searchPlaylists(query: String) = categorySearchService.searchPlaylists(query)

    suspend fun searchLyricsByLine(lineQuery: String): Result<List<com.example.lyrics.provider.LyricsLineSearchHit>> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(multiSourceLyricsProvider.searchByLyricsLine(lineQuery))
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    suspend fun getSearchSuggestions(input: String): List<String> = withContext(Dispatchers.IO) {
        val refined = com.example.data.search.SearchQueryRefiner.refineQuery(input)
        if (refined.isBlank()) return@withContext emptyList()
        val fromMusic = try {
            val raw = musicApi.getSearchSuggestions(refined)
            InnerTubeJsonParser.parseSearchSuggestions(raw)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            emptyList()
        }
        val combined = fromMusic.ifEmpty {
            try {
                InnerTuneApi.searchSuggestions(refined).getOrDefault(emptyList())
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                emptyList()
            }
        }
        com.example.data.search.SearchQueryRefiner.refineSuggestions(refined, combined)
    }

    suspend fun fetchCollectionDetail(
        browseId: String,
        type: BrowseItemType
    ): Result<BrowseCollectionDetail> = withContext(Dispatchers.IO) {
        try {
            val raw = musicApi.browse(browseId = browseId)
            val parsed = InnerTubeJsonParser.parseCollectionDetail(
                browseId = browseId,
                fallbackType = type,
                rawJson = raw
            ) ?: error("Unable to parse collection: $browseId")
            Result.success(parsed)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun fetchUpNextRadio(videoId: String): Result<List<TrackItem>> =
        withContext(Dispatchers.IO) {
            runCatchingCancellable {
                val raw = musicApi.nextRadio(videoId)
                val parsed = InnerTubeJsonParser.parseNextRadio(raw)
                val filtered = parsed.tracks.filter { track -> isStrictSong(track) }
                filtered.ifEmpty {
                    InnerTuneApi.radio(videoId).getOrNull().orEmpty().filter { track -> isStrictSong(track) }
                }.ifEmpty {
                    fetchMoodTracks("songs radio mix").getOrDefault(emptyList())
                }
            }
        }

    /** The album page id of [track], read from its watch-next entry (queue tracks carry no album link until then). */
    suspend fun albumBrowseIdOf(track: TrackItem): String? = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val tracks = InnerTubeJsonParser.parseNextRadio(musicApi.nextRadio(track.videoId)).tracks
            (tracks.firstOrNull { it.videoId == track.videoId } ?: tracks.firstOrNull())?.albumBrowseId
        }.getOrNull()
    }

    suspend fun fetchLyrics(videoId: String): Result<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            runCatchingCancellable {
                val radioRaw = musicApi.nextRadio(videoId)
                val nextData = InnerTubeJsonParser.parseNextRadio(radioRaw)
                val lyricsBrowseId = nextData.lyricsBrowseId
                    ?: error("No lyrics browseId provided for track $videoId")

                YtTimedLyrics.fetch(lyricsBrowseId)?.let { return@runCatchingCancellable Pair(it, "YouTube Music") }

                val lyricsRaw = musicApi.browse(lyricsBrowseId)
                val (lyrics, source) = InnerTubeJsonParser.parseLyricsText(lyricsRaw)
                    ?: error("Could not parse lyrics text")
                Pair(lyrics, source ?: "YouTube Music")
            }
        }

    data class MusicVideoSource(
        val url: String,
        val resolvedVideoId: String,
        val isAlternateVideo: Boolean
    ) {
        /** HLS: the player picks / pins the picture size itself. Anything else is one file of one fixed size. */
        val isAdaptive: Boolean get() = url.contains(".m3u8", ignoreCase = true)
    }

    private class CachedVideo(val source: MusicVideoSource, val atMs: Long)

    // Stream URLs are signed and expire: keep them only briefly instead of for the whole session.
    private val musicVideoCache = java.util.concurrent.ConcurrentHashMap<String, CachedVideo>()
    private val VIDEO_CACHE_TTL_MS = 30L * 60L * 1000L

    private fun coreTitle(title: String): String =
        title.substringBefore(" (").substringBefore(" [").substringBefore(" - ")
            .lowercase().filter { it.isLetterOrDigit() }

    /**
     * Resolves a silent-playable music video stream for [track].
     *  1. YouTube Music's own link from the song to its video (the "counterpart" of the watch-next entry) - exact.
     *  2. Otherwise a YouTube search, accepted only when the result's title contains the song title and its length is
     *     close, so a different song's video is never shown.
     *  3. Otherwise the track's own video - only when YouTube Music confirms it is a real video, never an Art Track (a still cover pretending
     *     to be a video): the player then says no music video exists.
     */
    /**
     * [maxHeight] is the tallest picture wanted, in px. It only changes the result for a source that is one fixed
     * file; an HLS source holds every size, so one cached HLS result serves every quality choice.
     */
    suspend fun resolveMusicVideo(track: TrackItem, maxHeight: Int = 720): Result<MusicVideoSource> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        for (key in listOf("${track.videoId}@hls", "${track.videoId}@$maxHeight")) {
            musicVideoCache[key]?.let { c ->
                if (now - c.atMs < VIDEO_CACHE_TTL_MS) return@withContext Result.success(c.source)
                musicVideoCache.remove(key)
            }
        }
        runCatchingCancellable {
            fun remember(src: MusicVideoSource) = src.also {
                val key = if (it.isAdaptive) "${track.videoId}@hls" else "${track.videoId}@$maxHeight"
                musicVideoCache[key] = CachedVideo(it, System.currentTimeMillis())
            }

            // 1. official counterpart
            val decision = runCatchingCancellable {
                MusicVideoCounterpart.decide(musicApi.nextRadio(track.videoId), track.videoId)
            }.getOrNull()
            // An own id whose type is unknown may be a square Art Track: try the search first, own video stays the last resort (3).
            val officialTypes = setOf(MusicVideoCounterpart.OMV, MusicVideoCounterpart.OFFICIAL_SOURCE)
            val linkedType = decision?.videoType
            decision?.videoId?.takeIf { linkedType in officialTypes }?.let { id ->
                musicApi.resolveVideoStreamUrl(id, maxHeight)?.let { resolved ->
                    return@runCatchingCancellable remember(MusicVideoSource(resolved.first, id, id != track.videoId))
                }
            }

            // 2. guarded search
            val cleanArtist = com.example.data.recommend.firstArtistOf(track.artist).ifBlank { track.artist }
            val wanted = coreTitle(track.title)
            val candidates = if (track.title.isNotBlank()) run {
                // second, looser query only when the first finds nothing usable
                for (suffix in listOf("official music video", "music video")) {
                    val hits = runCatchingCancellable { YouTubeSearchParser.parseVideos(musicApi.searchYouTube("$cleanArtist ${track.title} $suffix".trim())) }
                        .getOrDefault(emptyList())
                        .filter { c ->
                            val tolerance = if (track.durationSeconds > 0) maxOf(15, track.durationSeconds / 5) else Int.MAX_VALUE
                            // official videos often add a story intro or outro, so they may run much longer than the song
                            val longest = if (MusicVideoCounterpart.looksOfficial(c.title, c.channel, cleanArtist))
                                maxOf(tolerance, 180) else tolerance
                            (track.durationSeconds <= 0 || c.durationSec - track.durationSeconds in -tolerance..longest) &&
                                MusicVideoCounterpart.isCandidate(c.title, c.channel, wanted)
                        }
                        .sortedBy { c ->
                            val durDiff = if (track.durationSeconds > 0) kotlin.math.abs(c.durationSec - track.durationSeconds) else 0
                            val penalty = if (MusicVideoCounterpart.looksOfficial(c.title, c.channel, cleanArtist))
                                minOf(durDiff, 20) else durDiff
                            MusicVideoCounterpart.searchScore(c.title, c.channel, cleanArtist, track.title, penalty)
                        }
                        .take(2)
                    if (hits.isNotEmpty()) return@run hits
                }
                emptyList()
            } else emptyList()
            com.example.security.SafeLog.w("MusicVideo", "resolve ${track.videoId}: ownType=${decision?.ownType} counterpart=${decision?.videoId} searchHits=${candidates.map { it.videoId }}")
            for (cand in candidates) {
                musicApi.resolveVideoStreamUrl(cand.videoId, maxHeight)?.let { resolved ->
                    return@runCatchingCancellable remember(MusicVideoSource(resolved.first, cand.videoId, cand.videoId != track.videoId))
                }
            }

            // a linked user upload is better than nothing once no official video was found
            decision?.videoId?.takeIf { linkedType == MusicVideoCounterpart.UGC && it != track.videoId }?.let { id ->
                musicApi.resolveVideoStreamUrl(id, maxHeight)?.let { resolved ->
                    return@runCatchingCancellable remember(MusicVideoSource(resolved.first, id, true))
                }
            }

            // 3. the track's own video, unless it is only a still cover
            // only a video YouTube Music confirms as a real video: an unconfirmed own id is usually the square Topic art track
            if (decision?.ownType !in setOf(MusicVideoCounterpart.OMV, MusicVideoCounterpart.UGC, MusicVideoCounterpart.OFFICIAL_SOURCE)) error("No music video found for \"${track.title}\"")
            val direct = musicApi.resolveVideoStreamUrl(track.videoId, maxHeight)
                ?: error("No music video stream found for \"${track.title}\"")
            remember(MusicVideoSource(direct.first, track.videoId, false))
        }
    }

    private val videoOffsetCache = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * How far ahead of the song the music video is, in ms (add it to a song position to get the video position), or
     * null when it could not be measured reliably. The official video of the same recording is the usual case: it
     * often opens with an intro. Measured once per song/video pair, then remembered. A video that is the track's own
     * stream needs no correction. Never throws: no result just means no correction.
     */
    suspend fun measureMusicVideoOffsetMs(track: TrackItem, source: MusicVideoSource): Long? = withContext(Dispatchers.IO) {
        if (source.resolvedVideoId == track.videoId) return@withContext 0L
        val key = "${track.videoId}|${source.resolvedVideoId}"
        videoOffsetCache[key]?.let { return@withContext it }
        runCatchingCancellable {
            val songAudio = musicApi.resolveAlignmentAudio(track.videoId) ?: return@runCatchingCancellable null
            val videoAudio = musicApi.resolveAlignmentAudio(source.resolvedVideoId) ?: return@runCatchingCancellable null
            com.example.data.video.MusicVideoAligner(com.example.net.NetworkResilience.newBuilder().build(), appCacheDir)
                .measureOffsetMs(
                    com.example.data.video.AlignmentSource(songAudio.url, songAudio.headers, songAudio.bitrateBps),
                    com.example.data.video.AlignmentSource(videoAudio.url, videoAudio.headers, videoAudio.bitrateBps)
                )
        }.getOrNull()?.also { videoOffsetCache[key] = it }
    }

    fun observeLikedTracks(): Flow<List<TrackItem>> =
        musicDao.observeLikedTracks().map { list -> list.map { it.toTrackItem() } }

    /** Liked songs with their dates and play counts, for the smart playlists. */
    fun observeLikedEntities(): Flow<List<CachedTrackEntity>> = musicDao.observeLikedTracks()

    fun observeLikedIds(): Flow<Set<String>> =
        musicDao.observeLikedIds().map { it.toSet() }

    suspend fun toggleLike(track: TrackItem): Boolean = withContext(Dispatchers.IO) {
        val existing = musicDao.getTrackById(track.videoId)
        val shouldLike = !(existing?.isLiked ?: false)
        val entity = (existing ?: CachedTrackEntity(
            videoId = track.videoId,
            title = track.title,
            artist = track.artist,
            album = track.album,
            thumbnailUrl = track.thumbnailUrl,
            durationSeconds = track.durationSeconds,
            isExplicit = track.isExplicit
        )).copy(
            isLiked = shouldLike,
            likedAt = if (shouldLike) System.currentTimeMillis() else 0L,
            isExplicit = track.isExplicit || (existing?.isExplicit == true)
        )
        musicDao.upsertTrack(entity)
        shouldLike
    }

    fun observeRecentlyPlayed(): Flow<List<CachedTrackEntity>> =
        musicDao.observeRecentlyPlayed()

    fun observePlayedTracks(): Flow<List<CachedTrackEntity>> =
        musicDao.observePlayedTracks()

    suspend fun recordPlay(track: TrackItem) = withContext(Dispatchers.IO) {
        val existing = musicDao.getTrackById(track.videoId)
        val entity = (existing ?: CachedTrackEntity(
            videoId = track.videoId,
            title = track.title,
            artist = track.artist,
            album = track.album,
            thumbnailUrl = track.thumbnailUrl,
            durationSeconds = track.durationSeconds,
            isExplicit = track.isExplicit
        )).copy(
            lastPlayedAt = System.currentTimeMillis(),
            playCount = (existing?.playCount ?: 0) + 1,
            isExplicit = track.isExplicit || (existing?.isExplicit == true)
        )
        musicDao.upsertTrack(entity)
    }

    /** Stores one qualified listen (>= the ListenTracker threshold) for the period stats. */
    suspend fun recordListen(track: TrackItem, listenedMs: Long) = withContext(Dispatchers.IO) {
        musicDao.insertListen(
            ListenEntity(
                videoId = track.videoId, title = track.title, artist = track.artist, album = track.album,
                thumbnailUrl = track.thumbnailUrl, durationSeconds = track.durationSeconds,
                listenedMs = listenedMs, listenedAt = System.currentTimeMillis()
            )
        )
    }

    fun observeListensSince(since: Long): Flow<List<ListenEntity>> = musicDao.observeListensSince(since)

    /** "Don't recommend": the song never comes back in Home shelves or autoplay. Local libraries and search are untouched. */
    suspend fun excludeFromRecommendations(track: TrackItem) = withContext(Dispatchers.IO) {
        val key = trackContentKey(track.title, track.artist)
        musicDao.upsertExclusion(RecommendationExclusionEntity(key))
        excludedKeys = excludedKeys + key
    }

    fun observeSearchHistory(): Flow<List<String>> =
        musicDao.observeSearchHistory().map { list -> list.map { it.query } }

    suspend fun saveSearchQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            musicDao.insertSearchQuery(SearchHistoryEntity(query = trimmed))
        }
    }

    suspend fun deleteSearchQuery(query: String) {
        musicDao.deleteSearchQuery(query)
    }

    suspend fun clearSearchHistory() {
        musicDao.clearSearchHistory()
    }

    private fun isStrictSong(track: TrackItem): Boolean {
        if (track.title.isBlank() || track.artist.isBlank()) return false
        val t = track.title.lowercase()
        val a = track.artist.lowercase()
        val blacklist = listOf(
            "podcast", "episode", "interview", "talk show", "talkshow",
            "livestream", "live stream", "reaction", "audiobook", "official trailer",
            "teaser", "documentary", "stand up", "lecture", "news", "behind the scenes"
        )
        if (blacklist.any { t.contains(it) || a.contains(it) }) return false
        // Skip audio tracks longer than 15 minutes (900 seconds) - almost certainly not single songs
        if (track.durationSeconds > 900) return false
        return true
    }

    private fun TrackItem.toBrowseCard(): BrowseCard {
        return BrowseCard(
            id = videoId,
            title = title,
            subtitle = artist,
            thumbnailUrl = thumbnailUrl,
            type = BrowseItemType.SONG,
            durationSeconds = durationSeconds,
            isExplicit = isExplicit
        )
    }

    companion object {
        // YouTube Music InnerTube search param for "Songs" filter
        private const val FILTER_SONGS_PARAMS = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
        private const val RADIO_CACHE_MS = 20 * 60_000L
    }
}

private const val UNAVAILABLE_LOOP_WINDOW_MS = 90_000L
private const val UNAVAILABLE_LOOP_HITS = 2
private const val FALLBACK_HEDGE_MS = 7_500L
