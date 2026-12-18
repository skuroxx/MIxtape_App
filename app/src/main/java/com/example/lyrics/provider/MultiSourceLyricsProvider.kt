package com.example.lyrics.provider

import com.example.player.runCatchingCancellable
import com.example.lyrics.model.SyncedLyrics
import com.example.lyrics.parser.LrcParser
import com.example.lyrics.parser.LyricsPlusParser
import com.example.lyrics.parser.TtmlParser
import com.example.security.SafeLog
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A song matched by searching lyrics text (e.g. a remembered line).
 */
data class LyricsLineSearchHit(
    val trackName: String,
    val artistName: String,
    val albumName: String = "",
    val durationSeconds: Int = 0,
    val matchedLine: String = ""
)

/**
 * Multi-source lyrics engine implementing concurrent queries across providers
 * with fallback selection, matching the AMLyrics frontend provider specifications:
 * - LyricsPlus / KPoe (Apple Music word-by-word JSON, with Spotify & Musixmatch fallbacks)
 * - LRCLIB (synced .lrc with timestamps)
 * - NetEase Cloud Music (synced .lrc)
 * - InnerTube (fallback unsynced)
 */
class MultiSourceLyricsProvider(
    private val httpClient: HttpClient,
    /**
     * Spotify's own lyrics as LRC text for (title, artist, album, durationSeconds), or null. Supplied by the app so this
     * class stays free of Spotify login details. Null/absent = the Spotify source simply returns nothing.
     */
    private val spotifyLyrics: (suspend (String, String, String, Int) -> String?)? = null
) {
    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    companion object {
        private const val TAG = "LyricsProvider"
        private const val USER_AGENT = "MixTape/1.0 (Android)"
        private const val PROVIDER_TIMEOUT_MS = 7_000L
        private const val LYRICSPLUS_TIMEOUT_MS = 16_000L
        private const val LYRICSPLUS_MIRROR_TIMEOUT_MS = 5_000L

        /** Once any synced result is in hand, how long a slower provider may still beat it with word-level timing. */
        private const val WORD_SYNC_GRACE_MS = 8_000L

        /**
         * How far a lyrics record's own length may be from the playing song before it is treated as another
         * version (radio edit, extended, live). A few seconds of mismatch shifts every line by that much.
         */
        private const val STRICT_DURATION_TOLERANCE_S = 3.0
        private const val LOOSE_DURATION_TOLERANCE_S = 5.0

        /** Public LyricsPlus mirrors, tried in order until one answers. */
        private val LYRICSPLUS_MIRRORS = listOf(
            "https://lyricsplus.binimum.org",
            "https://lyricsplus.prjktla.workers.dev",
            "https://lyricsplus.atomix.one",
            "https://lyricsplus-seven.vercel.app"
        )
        private val NETEASE_CREDIT_LINE = Regex(
            "^\\[\\d+:\\d+(?:[.:]\\d+)?]\\s*(?:作词|作曲|编曲|制作人|制作|词|曲|监制|混音|母带|录音|吉他|贝斯|鼓|和声|lyrics?\\s*by|composed?\\s*by|music\\s*by|arranged?\\s*by|produced?\\s*by|producer|written\\s*by)\\s*[:：].*$",
            RegexOption.IGNORE_CASE
        )
        private const val RANK_PLAIN = 1
        private const val RANK_LINE = 2
        private const val RANK_WORD = 3

        const val SOURCE_AUTO = "Auto"
        const val SOURCE_SIMPMUSIC = "SimpMusic"
        const val SOURCE_LYRICSPLUS = "LyricsPlus"
        const val SOURCE_BETTERLYRICS = "BetterLyrics"
        const val SOURCE_LRCLIB = "LRCLIB"
        const val SOURCE_NETEASE = "NetEase"
        const val SOURCE_SPOTIFY = "Spotify"
        val SOURCES = listOf(SOURCE_AUTO, SOURCE_LYRICSPLUS, SOURCE_SIMPMUSIC, SOURCE_BETTERLYRICS, SOURCE_LRCLIB, SOURCE_NETEASE, SOURCE_SPOTIFY)

        /** Token + client token + search + lyrics are 4 sequential calls, so Spotify gets longer than the quick sources. */
        private const val SPOTIFY_TIMEOUT_MS = 12_000L
    }

    /**
     * Queries every provider concurrently and returns the best [SyncedLyrics].
     *
     * Quality ranking: word-synced (syllable timing, duets, background vocals) > line-synced > plain.
     * A [preferred] source (one of [SOURCES]) is tried first and used whenever it has anything
     * synced; otherwise (or on "Auto") the best-ranked result wins. Word-synced results short-circuit
     * as soon as they arrive, so slower providers never delay them.
     */
    suspend fun fetchBestLyrics(
        title: String,
        artist: String,
        album: String = "",
        durationSeconds: Int = 0,
        innerTubeFallback: Pair<String, String>? = null,
        videoId: String = "",
        preferred: String = SOURCE_AUTO
    ): SyncedLyrics? = withContext(Dispatchers.IO) {
        val cleanTitle = cleanSongTitle(title)
        val cleanArtist = cleanArtistName(artist)
        SafeLog.d(TAG, "Fetching lyrics (dur: ${durationSeconds}s, pref: $preferred)")

        coroutineScope {
            // Every provider reports into this channel the moment it finishes, so a slow or dead provider never
            // holds back one that already answered (the old code awaited them in a fixed order).
            val arrivals = Channel<Arrival>(Channel.UNLIMITED)
            fun launchSource(name: String, timeoutMs: Long = PROVIDER_TIMEOUT_MS, block: suspend () -> SyncedLyrics?): Pair<String, Deferred<SyncedLyrics?>> =
                name to async {
                    // A record that is clearly for another cut of the song would show every line at the wrong time.
                    val result = timed(timeoutMs) { block() }?.takeIf { it.fitsDuration(durationSeconds) }
                    arrivals.trySend(Arrival(result))
                    result
                }

            val jobs: List<Pair<String, Deferred<SyncedLyrics?>>> = listOf(
                launchSource(SOURCE_SIMPMUSIC) { fetchSimpMusic(videoId, durationSeconds) },
                launchSource(SOURCE_LYRICSPLUS, LYRICSPLUS_TIMEOUT_MS) { fetchLyricsPlus(cleanTitle, cleanArtist, album, durationSeconds) },
                launchSource(SOURCE_BETTERLYRICS) { fetchBetterLyrics(cleanTitle, cleanArtist, album, durationSeconds) },
                launchSource(SOURCE_LRCLIB) { fetchLrcLib(cleanTitle, cleanArtist, album, durationSeconds) },
                launchSource(SOURCE_NETEASE) { fetchNetEase(cleanTitle, cleanArtist, durationSeconds) },
                launchSource(SOURCE_SPOTIFY, SPOTIFY_TIMEOUT_MS) { fetchSpotify(cleanTitle, cleanArtist, album, durationSeconds) }
            )

            // 1. The user's preferred source, if it has synced lyrics.
            if (preferred != SOURCE_AUTO) {
                jobs.firstOrNull { it.first == preferred }?.second?.await()
                    ?.takeIf { it.rank() >= RANK_LINE }
                    ?.let { jobs.forEach { j -> j.second.cancel() }; return@coroutineScope it }
            }

            // 2. Automatic: first word-synced result wins, else the best-ranked one. Once something synced is in
            //    hand a slower provider only gets a short grace period to beat it with word timing.
            var best: SyncedLyrics? = null
            var received = 0
            while (received < jobs.size) {
                val current = best
                val arrival: Arrival = if (current != null && current.rank() >= RANK_LINE) {
                    // grace period over: stop waiting for the rest
                    withTimeoutOrNull(WORD_SYNC_GRACE_MS) { arrivals.receive() } ?: break
                } else {
                    arrivals.receive()
                }
                received++
                val result = arrival.lyrics ?: continue
                if (result.rank() == RANK_WORD) {
                    best = result
                    break
                }
                val b = best
                if (b == null || result.rank() > b.rank()) best = result
            }
            jobs.forEach { it.second.cancel() }
            arrivals.close()
            best?.let { return@coroutineScope it }

            // 3. InnerTube plain text fallback.
            if (innerTubeFallback != null && innerTubeFallback.first.isNotBlank()) {
                return@coroutineScope LrcParser.parse(
                    raw = innerTubeFallback.first,
                    source = innerTubeFallback.second,
                    trackDurationSec = durationSeconds.toFloat()
                )
            }
            null
        }
    }

    private suspend fun timed(
        timeoutMs: Long = PROVIDER_TIMEOUT_MS,
        block: suspend () -> SyncedLyrics?
    ): SyncedLyrics? =
        runCatchingCancellable { withTimeoutOrNull(timeoutMs) { block() } }.getOrNull()

    /** One provider's answer (null = nothing usable); wrapped so "no result" is distinguishable from a timeout. */
    private class Arrival(val lyrics: SyncedLyrics?)

    /** False when the last sung line starts after the song has ended or impossibly early on a long song. */
    private fun SyncedLyrics.fitsDuration(durationSeconds: Int): Boolean {
        if (durationSeconds <= 0 || !isTimeSynced) return true
        val lastStart = lines.lastOrNull { it.kind != "break" }?.t ?: return true
        if (lastStart > durationSeconds + 2f) return false
        if (durationSeconds >= 45 && lastStart < durationSeconds * 0.12f) return false
        return true
    }

    private fun kotlinx.serialization.json.JsonObject.strOrNull(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)
            ?.takeIf { it.isString }
            ?.content
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

    private fun SyncedLyrics.rank(): Int = when {
        lines.isEmpty() -> 0
        !isTimeSynced -> RANK_PLAIN
        realWordSync -> RANK_WORD
        else -> RANK_LINE
    }

    /** Spotify lyrics (logged-in session). Line-synced when Spotify has timing; returns null when not connected. */
    private suspend fun fetchSpotify(title: String, artist: String, album: String, durationSeconds: Int): SyncedLyrics? {
        val fetch = spotifyLyrics ?: return null
        return try {
            val text = fetch(title, artist, album, durationSeconds)?.takeIf { it.isNotBlank() } ?: return null
            LrcParser.parse(text, SOURCE_SPOTIFY, durationSeconds.toFloat())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(TAG, "Spotify lyrics failed: ${e.message}")
            null
        }
    }

    /**
     * SimpMusic: community database keyed on the playing video id (exact cut, not a same-name edit).
     * `richSyncLyrics` is enhanced LRC with per-word stamps.
     */
    private suspend fun fetchSimpMusic(videoId: String, durationSeconds: Int): SyncedLyrics? {
        if (videoId.isBlank()) return null
        return try {
            val response = httpClient.get("https://api-lyrics.simpmusic.org/v1/${videoId.trim()}") {
                header("User-Agent", USER_AGENT)
                header("Accept", "application/json")
            }
            if (!response.status.isSuccess()) return null
            val root = jsonParser.parseToJsonElement(response.bodyAsText()).jsonObject
            if (root["success"]?.jsonPrimitive?.booleanOrNull == false) return null
            val data = root["data"]?.jsonArray ?: return null
            val candidates = data.map { it.jsonObject }
                .filter { o ->
                    val d = o["duration"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                    durationSeconds <= 0 || d <= 0 || kotlin.math.abs(d - durationSeconds) <= LOOSE_DURATION_TOLERANCE_S
                }
            var plainFallback: SyncedLyrics? = null
            for (track in candidates) {
                val rich = track.strOrNull("richSyncLyrics")
                val synced = track.strOrNull("syncedLyrics")
                val parsed = rich?.let { LrcParser.parse(it, SOURCE_SIMPMUSIC, durationSeconds.toFloat()) }
                    ?.takeIf { it.isTimeSynced && it.lines.isNotEmpty() }
                    ?: synced?.let { LrcParser.parse(it, SOURCE_SIMPMUSIC, durationSeconds.toFloat()) }
                        ?.takeIf { it.isTimeSynced && it.lines.isNotEmpty() }
                if (parsed != null) return parsed
                if (plainFallback == null) {
                    val plain = track.strOrNull("plainLyrics") ?: synced
                    if (plain != null) {
                        plainFallback = LrcParser.parse(plain, SOURCE_SIMPMUSIC, durationSeconds.toFloat())
                    }
                }
            }
            return plainFallback
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(TAG, "SimpMusic failed: ${e.message}")
            null
        }
    }

    /**
     * LyricsPlus (KPoe): Apple Music TTML converted to JSON, falling back to Spotify / Musixmatch word sync.
     * `type: "Word"` carries per-syllable timing, duet singers and background vocals; `"Line"` is line-synced.
     * No key needed. Mirrors are tried in order; a 404 means the song simply isn't there, so we stop.
     */
    private suspend fun fetchLyricsPlus(
        title: String,
        artist: String,
        album: String,
        durationSeconds: Int
    ): SyncedLyrics? {
        if (title.isBlank() || artist.isBlank()) return null
        for (base in LYRICSPLUS_MIRRORS) {
            var notFound = false
            val parsed = try {
                withTimeoutOrNull(LYRICSPLUS_MIRROR_TIMEOUT_MS) {
                    val response = httpClient.get("$base/v2/lyrics/get") {
                        header("User-Agent", USER_AGENT)
                        header("Accept", "application/json")
                        parameter("title", title)
                        parameter("artist", artist)
                        if (album.isNotBlank()) parameter("album", album)
                        if (durationSeconds > 0) parameter("duration", durationSeconds)
                        parameter("source", "apple,lyricsplus,musixmatch-word,spotify,musixmatch")
                    }
                    when {
                        response.status.value == 404 -> { notFound = true; null }
                        !response.status.isSuccess() -> null
                        else -> LyricsPlusParser.parse(response.bodyAsText(), SOURCE_LYRICSPLUS)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLog.w(TAG, "LyricsPlus ($base) failed: ${e.message}")
                null
            }
            if (parsed != null && parsed.lines.isNotEmpty()) return parsed
            if (notFound) return null
        }
        return null
    }

    /**
     * BetterLyrics: Apple-Music TTML with per-syllable timing, duet agents and background vocals.
     * Keyless access only works for songs already in its cache (others answer 401).
     */
    private suspend fun fetchBetterLyrics(
        title: String,
        artist: String,
        album: String,
        durationSeconds: Int
    ): SyncedLyrics? {
        if (title.isBlank() || artist.isBlank()) return null
        for (endpoint in listOf("getLyrics", "ttml/getLyrics")) {
            try {
                val response = httpClient.get("https://lyrics-api.boidu.dev/$endpoint") {
                    header("User-Agent", USER_AGENT)
                    header("Accept", "application/json")
                    parameter("s", title)
                    parameter("a", artist)
                    if (durationSeconds > 0) parameter("d", durationSeconds)
                    if (album.isNotBlank()) parameter("al", album)
                }
                if (response.status.value == 401) return null // not cached: every endpoint will 401
                if (!response.status.isSuccess()) continue
                val payload = unwrapPayload(response.bodyAsText()) ?: continue
                val parsed = if (TtmlParser.looksLikeTtml(payload)) {
                    TtmlParser.parse(payload, SOURCE_BETTERLYRICS)
                } else {
                    LrcParser.parse(payload, SOURCE_BETTERLYRICS, durationSeconds.toFloat())
                }
                if (parsed != null && parsed.lines.isNotEmpty()) return parsed
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLog.w(TAG, "BetterLyrics $endpoint failed: ${e.message}")
            }
        }
        return null
    }

    /** Responses are either raw TTML/LRC or JSON like {"ttml": "..."} / {"lyrics": "..."}. */
    private fun unwrapPayload(raw: String): String? {
        val text = raw.removePrefix("\uFEFF").trim()
        if (text.isEmpty()) return null
        if (!text.startsWith("{")) return text
        val obj = runCatching { jsonParser.parseToJsonElement(text).jsonObject }.getOrNull() ?: return text
        for (key in listOf("ttml", "ttmlContent", "lyrics", "lrc", "syncedLyrics", "content")) {
            val v = obj.strOrNull(key)
            if (!v.isNullOrEmpty()) return v
        }
        return null
    }

    /**
     * Fetch from LRCLIB: `https://lrclib.net/api/get`, then `/api/search` when there is no exact record.
     *
     * Sync only holds when the record was made for the same recording, so every candidate is checked against the
     * playing song's length: LRCLIB's own exact lookup allows +-2 s, the search fallback accepts +-3 s (or +-5 s when
     * title and artist match exactly). A record of another length is skipped instead of shown shifted.
     */
    private suspend fun fetchLrcLib(
        title: String,
        artist: String,
        album: String,
        durationSeconds: Int
    ): SyncedLyrics? {
        return try {
            val response = httpClient.get("https://lrclib.net/api/get") {
                header("User-Agent", USER_AGENT)
                parameter("track_name", title)
                parameter("artist_name", artist)
                if (album.isNotBlank()) parameter("album_name", album)
                if (durationSeconds > 0) parameter("duration", durationSeconds)
            }

            if (!response.status.isSuccess()) {
                return searchLrcLib(title, artist, durationSeconds)
            }

            val obj = jsonParser.parseToJsonElement(response.bodyAsText()).jsonObject

            val foundDuration = obj["duration"]?.jsonPrimitive?.content?.toDoubleOrNull()
            if (durationSeconds > 0 && foundDuration != null && kotlin.math.abs(foundDuration - durationSeconds) > 2.0) {
                return searchLrcLib(title, artist, durationSeconds)
            }

            val syncedLrc = obj["syncedLyrics"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() && it != "null" }
            val plainLyrics = obj["plainLyrics"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() && it != "null" }

            when {
                syncedLrc != null -> LrcParser.parse(syncedLrc, source = SOURCE_LRCLIB, trackDurationSec = durationSeconds.toFloat())
                // No synced text for this exact record: another record of the same song may have it
                else -> searchLrcLib(title, artist, durationSeconds)
                    ?: plainLyrics?.let { LrcParser.parse(it, source = "LRCLIB (Plain)", trackDurationSec = durationSeconds.toFloat()) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(TAG, "LRCLIB fetch failed: ${e.message}")
            searchLrcLib(title, artist, durationSeconds)
        }
    }

    private suspend fun searchLrcLib(
        title: String,
        artist: String,
        durationSeconds: Int
    ): SyncedLyrics? {
        val wantTitle = normalizeForMatch(title)
        val wantArtists = artist.split(',', '&').map { normalizeForMatch(it) }.filter { it.isNotEmpty() }
        // Field search first (precise), free-text search second (typos, odd titles)
        val attempts: List<List<Pair<String, String>>> = listOf(
            listOf("track_name" to title, "artist_name" to artist),
            listOf("q" to "$title $artist")
        )
        for (params in attempts) {
            try {
                val response = httpClient.get("https://lrclib.net/api/search") {
                    header("User-Agent", USER_AGENT)
                    params.forEach { (k, v) -> parameter(k, v) }
                }
                if (!response.status.isSuccess()) continue
                val list = jsonParser.parseToJsonElement(response.bodyAsText()).jsonArray

                class Candidate(val synced: String, val diff: Double, val score: Double, val exact: Boolean)

                val candidates = list.mapNotNull { elem ->
                    val obj = elem.jsonObject
                    val synced = obj["syncedLyrics"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() && it != "null" }
                        ?: return@mapNotNull null
                    val dur = obj["duration"]?.jsonPrimitive?.content?.toDoubleOrNull()
                    // Unknown length is accepted only when the playing song's length is unknown too.
                    if (durationSeconds > 0 && dur == null) return@mapNotNull null
                    val diff = if (durationSeconds > 0 && dur != null) kotlin.math.abs(dur - durationSeconds) else 0.0
                    val name = normalizeForMatch(obj["trackName"]?.jsonPrimitive?.content.orEmpty())
                    val by = normalizeForMatch(obj["artistName"]?.jsonPrimitive?.content.orEmpty())
                    val nameOk = name == wantTitle || (wantTitle.isNotEmpty() && (name.contains(wantTitle) || wantTitle.contains(name)) && name.isNotEmpty())
                    val artistOk = wantArtists.isEmpty() || wantArtists.any { a -> by.contains(a) || a.contains(by) && by.isNotEmpty() }
                    if (!nameOk) return@mapNotNull null // a different song's lyrics are never "close enough"
                    val exact = name == wantTitle && artistOk
                    val limit = if (exact) LOOSE_DURATION_TOLERANCE_S else STRICT_DURATION_TOLERANCE_S
                    if (diff > limit) return@mapNotNull null
                    Candidate(synced, diff, diff + (if (artistOk) 0.0 else 4.0) + (if (name == wantTitle) 0.0 else 1.0), exact)
                }.sortedBy { it.score }

                candidates.firstOrNull()?.let {
                    return LrcParser.parse(it.synced, source = SOURCE_LRCLIB, trackDurationSec = durationSeconds.toFloat())
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLog.w(TAG, "LRCLIB search failed: ${e.message}")
            }
        }
        return null
    }

    /** Lower-case letters and digits only, so "Don't Stop (Remastered)" and "dont stop" compare equal. */
    private fun normalizeForMatch(text: String): String =
        text.lowercase()
            .replace(Regex("[(\\[][^)\\]]*[)\\]]"), " ")
            .filter { it.isLetterOrDigit() }

    /**
     * Fetch from NetEase Cloud Music: search -> lyric.
     *
     * The first search hit used to be taken blindly, which regularly meant a cover, a live take or another song
     * entirely (lyrics that never line up). Now the hit must match the title and, when NetEase reports its length,
     * be within [STRICT_DURATION_TOLERANCE_S] of the playing song. Credit lines ("作词 : ...") that NetEase stores
     * as timed lyrics are dropped so they don't show as the first sung line.
     */
    private suspend fun fetchNetEase(title: String, artist: String, durationSeconds: Int): SyncedLyrics? {
        return try {
            val searchResp = httpClient.get("https://music.163.com/api/search/get") {
                parameter("s", "$title $artist")
                parameter("type", 1)
                parameter("offset", 0)
                parameter("limit", 6)
            }
            if (!searchResp.status.isSuccess()) return null

            val searchObj = jsonParser.parseToJsonElement(searchResp.bodyAsText()).jsonObject
            val songs = searchObj["result"]?.jsonObject?.get("songs")?.jsonArray ?: return null

            val wantTitle = normalizeForMatch(title)
            val wantArtist = normalizeForMatch(artist)
            val best = songs.mapNotNull { el ->
                val o = el.jsonObject
                val id = o["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val name = normalizeForMatch(o["name"]?.jsonPrimitive?.content.orEmpty())
                if (name.isEmpty() || !(name.contains(wantTitle) || wantTitle.contains(name))) return@mapNotNull null
                val artists = o["artists"]?.jsonArray
                    ?.mapNotNull { a -> a.jsonObject["name"]?.jsonPrimitive?.content }
                    ?.joinToString(" ") { normalizeForMatch(it) }
                    .orEmpty()
                val artistOk = artists.isEmpty() || wantArtist.isEmpty() || artists.contains(wantArtist) || wantArtist.contains(artists)
                val durMs = (o["duration"] ?: o["dt"])?.jsonPrimitive?.content?.toDoubleOrNull()
                val diff = if (durationSeconds > 0 && durMs != null && durMs > 0) kotlin.math.abs(durMs / 1000.0 - durationSeconds) else 0.0
                if (diff > STRICT_DURATION_TOLERANCE_S) return@mapNotNull null
                Triple(id, diff + (if (artistOk) 0.0 else 6.0) + (if (name == wantTitle) 0.0 else 1.0), artistOk)
            }.minByOrNull { it.second }
            val chosen = best ?: return null
            val songId = chosen.first
            if (!chosen.third && wantArtist.isNotEmpty()) return null

            val lyricResp = httpClient.get("https://music.163.com/api/song/lyric") {
                parameter("id", songId)
                parameter("lv", -1)
                parameter("kv", -1)
                parameter("tv", -1)
            }
            if (!lyricResp.status.isSuccess()) return null

            val lyricObj = jsonParser.parseToJsonElement(lyricResp.bodyAsText()).jsonObject
            val rawLrc = lyricObj["lrc"]?.jsonObject?.strOrNull("lyric") ?: return null
            val lrcText = rawLrc.lines().filterNot { NETEASE_CREDIT_LINE.containsMatchIn(it.trim()) }.joinToString("\n")

            if (lrcText.isNotBlank()) {
                LrcParser.parse(lrcText, source = SOURCE_NETEASE, trackDurationSec = durationSeconds.toFloat())
            } else null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(TAG, "NetEase fetch failed: ${e.message}")
            null
        }
    }

    private fun cleanSongTitle(title: String): String {
        return title
            .replace(Regex("\\(From [^)]+\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\[From [^\\]]+\\]", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\(Official[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\[Official[^\\]]*\\]", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\(Lyric[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\[Lyric[^\\]]*\\]", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\(Audio\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\(Video\\)", RegexOption.IGNORE_CASE), "")
            // "(feat. X)" / "[ft. X]" / "(with X)": the lyrics databases list the song without its guests
            .replace(Regex("\\s*[(\\[]\\s*(?:feat|ft|featuring|with)\\b\\.?[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+-\\s+(?:feat|ft|featuring)\\b\\.?.*$", RegexOption.IGNORE_CASE), "")
            // "(Remastered 2011)" / "- 2011 Remaster": same recording, different label text
            .replace(Regex("\\s*[(\\[][^)\\]]*remaster(?:ed)?[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+-\\s+(?:\\d{4}\\s+)?remaster(?:ed)?(?:\\s+\\d{4})?\\s*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\"[^\"]+\""), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    private fun cleanArtistName(artist: String): String {
        // "Arijit Singh, Shashwat Sachdev & Armaan Khan" -> "Arijit Singh"
        return artist
            .split(Regex("[,&]"))
            .firstOrNull()
            ?.trim()
            ?: artist
    }

    /**
     * Searches LRCLIB by a remembered lyrics line or phrase and returns matching songs with the closest lyric line.
     */
    suspend fun searchByLyricsLine(query: String, limit: Int = 20): List<LyricsLineSearchHit> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.length < 2) return@withContext emptyList()
            val queryLower = trimmed.lowercase()
            val queryWords = queryLower.split(Regex("\\s+")).filter { it.length >= 2 }

            val response = withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                httpClient.get("https://lrclib.net/api/search") {
                    header("User-Agent", USER_AGENT)
                    parameter("q", trimmed)
                }
            } ?: return@withContext emptyList()
            if (!response.status.isSuccess()) return@withContext emptyList()

            val list = runCatching {
                jsonParser.parseToJsonElement(response.bodyAsText()).jsonArray
            }.getOrNull() ?: return@withContext emptyList()

            val timestampRegex = Regex("\\[\\d+:\\d+(?:[.:]\\d+)?]\\s*")

            data class ScoredHit(val hit: LyricsLineSearchHit, val matchScore: Int)

            val seen = HashSet<String>()
            list.mapNotNull { elem ->
                val obj = elem.jsonObject
                val trackName = obj["trackName"]?.jsonPrimitive?.content?.trim().orEmpty()
                val artistName = obj["artistName"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (trackName.isBlank() || artistName.isBlank()) return@mapNotNull null

                val key = "${trackName.lowercase()}|${artistName.lowercase()}"
                if (!seen.add(key)) return@mapNotNull null

                val albumName = obj["albumName"]?.jsonPrimitive?.content
                    ?.takeIf { it.isNotBlank() && it != "null" }.orEmpty()
                val durationSeconds = obj["duration"]?.jsonPrimitive?.content?.toDoubleOrNull()?.toInt() ?: 0

                val rawPlain = obj["plainLyrics"]?.jsonPrimitive?.content
                    ?.takeIf { it.isNotBlank() && it != "null" }
                val rawSynced = obj["syncedLyrics"]?.jsonPrimitive?.content
                    ?.takeIf { it.isNotBlank() && it != "null" }

                val lines = (rawPlain ?: rawSynced?.replace(timestampRegex, "")).orEmpty()
                    .lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .toList()

                if (lines.isEmpty()) return@mapNotNull null

                val exactLine = lines.firstOrNull { it.lowercase().contains(queryLower) }
                val wordLine = if (exactLine == null && queryWords.isNotEmpty()) {
                    lines.maxByOrNull { line ->
                        val lower = line.lowercase()
                        queryWords.count { word -> lower.contains(word) }
                    }?.takeIf { line ->
                        val lower = line.lowercase()
                        queryWords.any { lower.contains(it) }
                    }
                } else null

                val score = when {
                    exactLine != null -> 2
                    wordLine != null -> 1
                    else -> 0
                }
                val snippet = exactLine ?: wordLine ?: lines.first()
                ScoredHit(
                    hit = LyricsLineSearchHit(
                        trackName = trackName,
                        artistName = artistName,
                        albumName = albumName,
                        durationSeconds = durationSeconds,
                        matchedLine = snippet
                    ),
                    matchScore = score
                )
            }
                .sortedByDescending { it.matchScore }
                .take(limit)
                .map { it.hit }
        }
}
