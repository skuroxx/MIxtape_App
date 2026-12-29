package com.example.canvas

import android.content.Context
import com.example.lyrics.provider.SpotifyLyricsMapper
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Spotify Canvas (9:16 looping MP4), using the same flow SimpMusic uses
 * (maxrave-dev/SimpMusic -> core/service/spotify, `Spotify.kt` / `SpotifyClient.kt` / `SpotifyAuth.kt`):
 *
 *   server time -> TOTP -> web access token (open.spotify.com/api/token, with the sp_dc cookie when there is one)
 *     -> client token (clienttoken.spotify.com) -> Pathfinder `searchTracks` -> canvaz-cache (protobuf)
 *
 * LOGIN MODE, PLUS A QUIET GUEST ATTEMPT
 *  - With a saved `sp_dc` cookie ([SpotifySession]) this is the full logged-in flow below.
 *  - Never signed in: one guest attempt with a cookie-less web-player token ([fetchAsGuest]). Spotify may refuse it
 *    for the canvas endpoint; then the attempt pauses for hours and Apple Music motion artwork is used instead.
 *    A saved session that is cooling down or expired is not retried as a guest.
 *  - With a cookie, the token request carries `Cookie: sp_dc=...`. If Spotify answers 401/403, or hands back an
 *    anonymous token (its way of saying the cookie is dead), the provider reports it to [gate], drops its tokens and
 *    fails quietly, so the resolver falls through to Apple Music. No exception ever reaches the UI.
 *  - These are private web-player endpoints and they change without notice, so every hop can break. If Spotify
 *    refuses the anonymous token for the canvas hop, the provider simply returns nothing and the next source
 *    (Apple Music, Tidal, ...) wins, so playback never waits on it.
 *  - Safety rails built in: every Spotify request goes through [throttle], HTTP 429 pauses the provider for the
 *    server's Retry-After (min 2 min) and three 403s in a row pause it for 5 min.
 *  - Token acquisition is isolated in [tokenSource] so it can be swapped without touching the rest.
 */
class SpotifyCanvasProvider(
    private val http: OkHttpClient,
    private val enabled: () -> Boolean,
    private val gate: SpotifyCredentialGate,
    // 400 ms between hops: the lookup is 4-5 sequential calls and was regularly timing out at 1 s each.
    private val throttle: RequestThrottle = RequestThrottle(400),
    private val now: () -> Long = System::currentTimeMillis,
    private val tokenSource: SpotifyTokenSource = SpotifySessionTokenSource(),
    /** Mirrors the "Spotify lyrics" switch. Lyrics have their own switch, separate from Canvas. */
    private val lyricsEnabled: () -> Boolean = { false }
) : CanvasProvider {

    override val name = "spotify"

    // token + client token + search + canvas = several sequential calls: give it more time than the quick providers
    // A guest lookup is a long shot, and the resolver waits for this provider before it accepts Apple Music's answer.
    override val timeoutMs: Long get() = if (gate.isLoggedOut()) GUEST_TIMEOUT_MS else 15_000L

    private val authLock = Mutex()
    private var access: SpotifyAccess? = null
    private var accessIsGuest = false
    @Volatile private var guestPausedUntil = 0L
    private val guestFailures = AtomicInteger(0)
    private var clientToken: Pair<String, Long>? = null   // token, expiry (ms)
    private val trackCache = android.util.LruCache<String, SpTrack>(64)
    private val deviceId = UUID.randomUUID().toString()
    @Volatile private var pausedUntil = 0L
    private val forbiddenStrikes = AtomicInteger(0)

    override suspend fun fetch(query: CanvasQuery): Result<CanvasCandidate?> = suspendRunCatching {
        if (!enabled()) return@suspendRunCatching null
        if (now() < pausedUntil) return@suspendRunCatching null
        val cookie = gate.cookie()
        if (cookie == null) {
            // Never signed in: one quiet guest attempt (Spotify may refuse it, then this pauses for hours and Apple Music
            // wins). Saved-but-cooling-down / expired sessions are NOT retried as guests.
            return@suspendRunCatching if (gate.isLoggedOut()) fetchAsGuest(query) else null
        }

        try {
            val acc = accessToken(cookie)
            val ct = runCatching { clientToken() }.getOrDefault("")
            val track = findTrack(query, acc.token, ct)
            gate.onAccepted()                     // search succeeded with this cookie: it is good
            if (track == null) {
                com.example.security.SafeLog.d("SpotifyCanvas", "no track match for '${query.title}' by '${query.artist}'")
                return@suspendRunCatching null
            }
            val url = canvasUrl(track.uri, acc.token, ct) ?: run {
                com.example.security.SafeLog.d("SpotifyCanvas", "no canvas returned for ${track.uri} ('${track.title}' by '${track.artist}')")
                return@suspendRunCatching null
            }
            com.example.security.SafeLog.d("SpotifyCanvas", "canvas FOUND for ${track.uri}: ${url.take(80)}")
            CanvasCandidate(CanvasArtwork(url, 9f / 16f, name), title = null, artist = null, album = null)  // already matched by SpotifyTrackMatch
        } catch (r: SpotifyAuthRejected) {
            access = null; clientToken = null
            // Only token-endpoint rejection (401/403 on cookie exchange or 401 on API) invalidates the saved sp_dc session;
            // endpoint-specific 403 on canvaz/pathfinder should not kill valid Spotify Lyrics sessions.
            if (r.fromTokenExchange || r.code == 401) {
                gate.onRejected()
            }
            throw r
        }
    }

    /**
     * No-login attempt: the same hops with a guest web-player token (no cookie). Spotify decides whether a guest token is
     * good enough for the canvas endpoint; every failure here is swallowed (never reported to [gate], never shown) and
     * repeated failures pause the attempt, so a refusal costs a handful of requests per few hours, not per song.
     */
    private suspend fun fetchAsGuest(query: CanvasQuery): CanvasCandidate? {
        if (now() < guestPausedUntil) return null
        return try {
            val acc = accessToken(null)
            val ct = clientToken()
            val track = findTrack(query, acc.token, ct)
            val url = if (track == null) null else canvasUrl(track.uri, acc.token, ct)
            guestFailures.set(0)
            if (track == null || url == null) null
            else CanvasCandidate(CanvasArtwork(url, 9f / 16f, name), title = null, artist = null, album = null)  // already matched by SpotifyTrackMatch
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (r: SpotifyAuthRejected) {
            // Spotify does not hand guests this data: stop asking for a long while.
            access = null; clientToken = null
            guestPausedUntil = now() + GUEST_REFUSED_PAUSE_MS
            com.example.security.SafeLog.d("SpotifyCanvas", "guest lookup refused (${r.code}); paused")
            null
        } catch (e: Exception) {
            if (guestFailures.incrementAndGet() >= 3) {
                guestFailures.set(0)
                guestPausedUntil = now() + GUEST_ERROR_PAUSE_MS
            }
            com.example.security.SafeLog.d("SpotifyCanvas", "guest lookup failed: ${e.message}")
            null
        }
    }

    /**
     * Spotify's own lyrics for the song as LRC text (or plain text when Spotify has no timing), or null when:
     * the lyrics switch is off, nobody is logged in, the provider is cooling down, no Spotify track matches the
     * title/artist/length, or Spotify has no lyrics for it. Never throws except for coroutine cancellation.
     */
    /** Artist picture, followers and genres. Signed-in sessions only; null when unsure it is the same artist. */
    suspend fun fetchArtist(name: String): SpotifyArtistInfo? {
        if (now() < pausedUntil) return null
        val cookie = gate.cookie() ?: return null
        return try {
            val acc = accessToken(cookie)
            val url = "https://api.spotify.com/v1/search".toHttpUrl().newBuilder()
                .addQueryParameter("type", "artist").addQueryParameter("limit", "5")
                .addQueryParameter("q", name).build()
            val reply = guarded(authed(Request.Builder().url(url), acc.token, clientToken()).build())
            gate.onAccepted()
            val items = JSONObject(reply.text).optJSONObject("artists")?.optJSONArray("items") ?: return null
            val a = (0 until items.length()).map { items.getJSONObject(it) }
                .firstOrNull { it.optString("name").equals(name.trim(), ignoreCase = true) } ?: return null
            val genres = a.optJSONArray("genres")
            SpotifyArtistInfo(
                imageUrl = a.optJSONArray("images")?.optJSONObject(0)?.optString("url").orEmpty(),
                followers = a.optJSONObject("followers")?.optLong("total") ?: 0L,
                genres = (0 until (genres?.length() ?: 0)).map { genres!!.getString(it) }
            )
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (r: SpotifyAuthRejected) {
            access = null; clientToken = null
            if (r.fromTokenExchange || r.code == 401) gate.onRejected()
            null
        } catch (e: Exception) {
            null
        }
    }

    /** The signed-in person's playlists as name to id, folders included. Null when signed out or Spotify refuses. */
    suspend fun fetchMyPlaylists(): List<Pair<String, String>>? =
        readAll(SpotifyLibraryQuery.LIBRARY, 50, MAX_PLAYLISTS, SpotifyLibraryQuery::libraryPage) { offset, limit ->
            SpotifyLibraryQuery.libraryVariables(offset, limit)
        }?.tracks?.distinctBy { it.second }

    /** A playlist's name and songs. Null when signed out or nothing could be read. */
    suspend fun fetchPlaylistTracks(playlistId: String): SpotifyTrackList? =
        readAll(SpotifyLibraryQuery.PLAYLIST, 100, MAX_IMPORT, SpotifyLibraryQuery::playlistPage) { offset, limit ->
            SpotifyLibraryQuery.playlistVariables(playlistId, offset, limit)
        }

    /** Liked songs, newest first. Null when signed out or nothing could be read. */
    suspend fun fetchLikedTracks(): SpotifyTrackList? =
        readAll(SpotifyLibraryQuery.LIKED, 50, MAX_IMPORT, SpotifyLibraryQuery::likedPage) { offset, limit ->
            SpotifyLibraryQuery.likedVariables(offset, limit)
        }

    private val libraryHashes = java.util.concurrent.ConcurrentHashMap(SpotifyLibraryQuery.KNOWN_HASHES)

    /** Why the last library read failed, in words for the person. Null after a read that worked. */
    @Volatile var lastLibraryError: String? = null
        private set

    /** What the web player itself holds: its token, its client token and the version it says it is. */
    private data class WebSession(val access: SpotifyAccess, val clientToken: String, val version: String)

    @Volatile private var webSession: WebSession? = null

    private suspend fun webSession(cookie: String): WebSession {
        webSession?.takeIf { it.access.expiresAtMs - 60_000 > now() }?.let { return it }
        val version = webPage()?.let(SpotifyLibraryQuery::clientVersionIn) ?: CLIENT_VERSION
        // The web player's own kind of token. If that is refused, the one that already serves lyrics and canvas.
        val token = try {
            throttle.acquire()
            tokenSource.fetchWebPlayer(http, cookie)
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (e: Exception) {
            accessToken(cookie)
        }
        // Some accounts are served without a client token, so failing to get one is not the end.
        val client = suspendRunCatching { libraryClientToken(token.clientId, version) }.getOrDefault("")
        return WebSession(token, client, version).also { webSession = it }
    }

    private suspend fun webPage(): String? = suspendRunCatching {
        http.exec(Request.Builder().url("https://open.spotify.com/").header("User-Agent", WEB_UA).build())
            .takeIf { it.ok }?.text
    }.getOrNull()

    private suspend fun libraryClientToken(clientId: String, version: String): String {
        val body = JSONObject().put("client_data", JSONObject()
            .put("client_version", version)
            .put("client_id", clientId.ifBlank { CLIENT_ID })
            .put("js_sdk_data", JSONObject()
                .put("device_brand", "Apple").put("device_model", "unknown")
                .put("os", "macos").put("os_version", "10.15.7")
                .put("device_id", deviceId).put("device_type", "computer")))
        val request = Request.Builder().url("https://clienttoken.spotify.com/v1/clienttoken")
            .header("Accept", "application/json")
            .header("User-Agent", WEB_UA)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return JSONObject(guarded(request).text).getJSONObject("granted_token").getString("token")
    }

    private fun libraryRequest(body: String, session: WebSession): Request =
        authed(
            Request.Builder().url(SpotifyCanvasQuery.ENDPOINT).post(body.toRequestBody("application/json".toMediaType())),
            session.access.token, session.clientToken
        )
            .header("Accept", "application/json")
            .header("Accept-Language", "en")
            .header("Spotify-App-Version", session.version)
            .header("Origin", "https://open.spotify.com")
            .header("Referer", "https://open.spotify.com/")
            .build()

    /** Pages through one library query. A failure part-way keeps what was read and marks the list incomplete. */
    private suspend fun readAll(
        operation: String,
        pageSize: Int,
        cap: Int,
        parse: (JSONObject) -> SpotifyLibraryQuery.Page<Pair<String, String>>?,
        variables: (Int, Int) -> JSONObject
    ): SpotifyTrackList? {
        if (now() < pausedUntil) {
            lastLibraryError = "Spotify asked to slow down. Try again in ${(pausedUntil - now()) / 60_000 + 1} min"
            return null
        }
        val cookie = gate.cookie() ?: run {
            lastLibraryError = "the Spotify sign-in has expired or is cooling down. Sign in again in Connections"
            return null
        }
        val found = mutableListOf<Pair<String, String>>()
        var name = ""
        var offset = 0
        var answered = false
        var complete = false
        var hashRetried = false
        var tokenRetried = false
        lastLibraryError = null
        while (offset < cap && now() >= pausedUntil) {
            var step = "sign-in"
            try {
                val session = webSession(cookie)
                step = operation
                val body = SpotifyLibraryQuery.body(operation, libraryHashes.getValue(operation), variables(offset, pageSize))
                val json = JSONObject(guarded(libraryRequest(body, session)).text)
                val page = parse(json) ?: throw IOException(
                    json.optJSONArray("errors")?.optJSONObject(0)?.optString("message")?.takeIf { it.isNotBlank() }
                        ?: "unexpected answer"
                )
                gate.onAccepted()
                answered = true
                if (page.name.isNotBlank()) name = page.name
                found += page.items
                offset += pageSize
                if (page.rows == 0 || offset >= page.total) {
                    complete = true
                    break
                }
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (r: SpotifyAuthRejected) {
                webSession = null
                // one fresh pair of tokens, then give up
                if (!tokenRetried) { tokenRetried = true; continue }
                // only a refused sign-in counts against the saved cookie, not one refused query
                if (r.fromTokenExchange) gate.onRejected()
                lastLibraryError = "$step was refused (HTTP ${r.code})"
                break
            } catch (e: Exception) {
                lastLibraryError = "$step failed: ${e.message ?: e.javaClass.simpleName}"
                com.example.security.SafeLog.d("SpotifyCanvas", "$lastLibraryError at $offset")
                // a stale hash is the usual cause: read the live one once and ask again
                if (step == operation && !hashRetried && now() >= pausedUntil) {
                    hashRetried = true
                    if (refreshLibraryHash(operation)) continue
                }
                break
            }
        }
        if (complete) lastLibraryError = null
        return if (answered) SpotifyTrackList(name, found.take(cap), complete) else null
    }

    private suspend fun refreshLibraryHash(operation: String): Boolean {
        val page = webPage() ?: return false
        for (script in SpotifyCanvasQuery.scripts(page).take(8)) {
            val source = suspendRunCatching {
                http.exec(Request.Builder().url(script).header("User-Agent", WEB_UA).build()).takeIf { it.ok }?.text
            }.getOrNull() ?: continue
            val found = SpotifyLibraryQuery.hashIn(source, operation) ?: continue
            return libraryHashes.put(operation, found) != found
        }
        return false
    }

    private val MAX_IMPORT = 2_000
    private val MAX_PLAYLISTS = 200

    suspend fun fetchLyricsLrc(query: CanvasQuery): String? {
        if (!lyricsEnabled()) return null
        if (now() < pausedUntil) return null
        val cookie = gate.cookie() ?: return null
        return try {
            val acc = accessToken(cookie)
            val ct = runCatching { clientToken() }.getOrDefault("")
            val track = findTrack(query, acc.token, ct)
            gate.onAccepted()
            if (track == null) {
                com.example.security.SafeLog.d("SpotifyCanvas", "lyrics: no track match for '${query.title}' by '${query.artist}'")
                return null
            }
            val id = track.uri.substringAfterLast(':').takeIf { it.isNotBlank() } ?: return null
            val url = "https://spclient.wg.spotify.com/color-lyrics/v2/track/$id".toHttpUrl().newBuilder()
                .addQueryParameter("format", "json")
                .addQueryParameter("vocalRemoval", "false")
                .addQueryParameter("market", "from_token")
                .build()
            val reply = guarded(authed(Request.Builder().url(url), acc.token, ct).build(), notFoundOk = true)
            if (reply.code == 404) return null
            SpotifyLyricsMapper.map(reply.text)?.text
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (r: SpotifyAuthRejected) {
            access = null; clientToken = null
            if (r.fromTokenExchange || r.code == 401) {
                gate.onRejected()
            }
            null
        } catch (e: Exception) {
            com.example.security.SafeLog.d("SpotifyCanvas", "lyrics fetch failed: ${e.message}")
            null
        }
    }

    /* ------------------------------------------------------------------------------------ auth */

    private suspend fun accessToken(cookie: String?): SpotifyAccess = authLock.withLock {
        val guest = cookie == null
        access?.takeIf { accessIsGuest == guest && it.expiresAtMs - 60_000 > now() }?.let { return it }
        // The token source does its own (Spotify) requests; one throttle slot covers the exchange.
        throttle.acquire()
        val fresh = try {
            tokenSource.fetch(http, cookie.orEmpty())
        } catch (r: SpotifyAuthRejected) {
            com.example.security.SafeLog.d("SpotifyCanvas", "sign-in token refused -> ${r.code}")
            throw if (r.fromTokenExchange) r else SpotifyAuthRejected(r.code, fromTokenExchange = true)
        }
        access = fresh
        accessIsGuest = guest
        fresh
    }

    private suspend fun clientToken(): String = authLock.withLock {
        clientToken?.takeIf { it.second - 60_000 > now() }?.let { return it.first }
        val body = JSONObject().put("client_data", JSONObject()
            .put("client_version", CLIENT_VERSION)
            .put("client_id", CLIENT_ID)
            .put("js_sdk_data", JSONObject()
                .put("device_brand", "Apple").put("device_model", "unknown")
                .put("os", "macos").put("os_version", "10.15.7")
                .put("device_id", deviceId).put("device_type", "computer")))
        val req = Request.Builder().url("https://clienttoken.spotify.com/v1/clienttoken")
            .header("Accept", "application/json")
            .header("User-Agent", WEB_UA)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        val reply = guarded(req)
        val granted = JSONObject(reply.text).optJSONObject("granted_token") ?: throw IOException("no client token")
        val token = granted.getString("token")
        clientToken = token to (now() + granted.optLong("expires_after_seconds", 3600) * 1000)
        token
    }

    /* ---------------------------------------------------------------------------------- lookups */

    private data class SpTrack(val uri: String, val title: String, val artist: String, val album: String, val durationMs: Int = 0)

    private suspend fun findTrack(q: CanvasQuery, token: String, clientToken: String): SpTrack? {
        val key = "${MetadataNormalizer.title(q.title)}|${MetadataNormalizer.artist(q.artist)}|${q.durationSeconds}".lowercase()
        trackCache.get(key)?.let { return it }
        val viaPathfinder = suspendRunCatching { searchPathfinder(q, token, clientToken) }
        viaPathfinder.getOrNull()?.let { pick(q, it) }?.let { matched ->
            trackCache.put(key, matched)
            return matched
        }
        // Pathfinder's persisted-query hash rotates; fall back to the public search endpoint unless we were rate limited.
        if (now() < pausedUntil) return null
        return pick(q, searchPublicApi(q, token, clientToken))?.also { matched ->
            trackCache.put(key, matched)
        }
    }

    /** Spotify's own "searchTracks" Pathfinder query (what SimpMusic uses). */
    private suspend fun searchPathfinder(q: CanvasQuery, token: String, clientToken: String): List<SpTrack> {
        val term = "${MetadataNormalizer.title(q.title)} ${MetadataNormalizer.artist(q.artist)}".trim()
        val variables = JSONObject()
            .put("searchTerm", term).put("offset", 0).put("limit", 5).put("numberOfTopResults", 5)
            .put("includeAudiobooks", true).put("includePreReleases", false)
        val extensions = JSONObject().put("persistedQuery", JSONObject().put("version", 1).put("sha256Hash", SEARCH_TRACKS_HASH))
        val url = "https://api-partner.spotify.com/pathfinder/v1/query".toHttpUrl().newBuilder()
            .addQueryParameter("operationName", "searchTracks")
            .addQueryParameter("variables", variables.toString())
            .addQueryParameter("extensions", extensions.toString())
            .build()
        val reply = guarded(authed(Request.Builder().url(url), token, clientToken).build())
        val items = JSONObject(reply.text).optJSONObject("data")?.optJSONObject("searchV2")
            ?.optJSONObject("tracksV2")?.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val d = items.optJSONObject(i)?.optJSONObject("item")?.optJSONObject("data") ?: return@mapNotNull null
            val id = d.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val artists = d.optJSONObject("artists")?.optJSONArray("items")
            SpTrack(
                uri = "spotify:track:$id",
                title = d.optString("name"),
                artist = (0 until (artists?.length() ?: 0)).joinToString(", ") {
                    artists!!.optJSONObject(it)?.optJSONObject("profile")?.optString("name").orEmpty()
                },
                album = "",
                durationMs = d.optJSONObject("duration")?.optInt("totalMilliseconds") ?: 0
            )
        }
    }

    private suspend fun searchPublicApi(q: CanvasQuery, token: String, clientToken: String): List<SpTrack> {
        val url = "https://api.spotify.com/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("type", "track").addQueryParameter("limit", "5")
            .addQueryParameter("q", "track:${MetadataNormalizer.title(q.title)} artist:${MetadataNormalizer.artist(q.artist)}")
            .build()
        val reply = guarded(authed(Request.Builder().url(url), token, clientToken).build())
        val items = JSONObject(reply.text).optJSONObject("tracks")?.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val t = items.getJSONObject(i)
            val artists = t.optJSONArray("artists")
            SpTrack(
                uri = t.optString("uri"),
                title = t.optString("name"),
                artist = (0 until (artists?.length() ?: 0)).joinToString(", ") { artists!!.getJSONObject(it).optString("name") },
                album = t.optJSONObject("album")?.optString("name").orEmpty(),
                durationMs = t.optInt("duration_ms")
            )
        }
    }

    /** Title + artist must match; among those the one whose length is closest to the playing song wins. */
    private fun pick(q: CanvasQuery, tracks: List<SpTrack>): SpTrack? {
        val matching = tracks.filter { SpotifyTrackMatch.sameSong(q.title, q.artist, it.title, it.artist) }
        return matching.minByOrNull { t ->
            val duration = if (q.durationSeconds > 0 && t.durationMs > 0) Math.abs(t.durationMs / 1000 - q.durationSeconds) else 0
            val album = if (q.album.isBlank() || t.album.isBlank()) 0f
                else 1f - MetadataNormalizer.similarity(MetadataNormalizer.album(q.album), MetadataNormalizer.album(t.album))
            duration + album * 10f
        }
    }

    @Volatile private var canvasHash: String = SpotifyCanvasQuery.KNOWN_HASH
    @Volatile private var hashCheckedAt = 0L

    /** Asks the way today's web player does; falls back to legacy canvaz-cache protobuf if Pathfinder fails or returns no video. */
    private suspend fun canvasUrl(trackUri: String, token: String, clientToken: String): String? {
        var answer = queryCanvas(trackUri, token, clientToken)
        if (answer == SpotifyCanvasQuery.Answer.Failed && refreshCanvasHash()) {
            answer = queryCanvas(trackUri, token, clientToken)
        }
        return when (val a = answer) {
            is SpotifyCanvasQuery.Answer.Found -> a.url
            SpotifyCanvasQuery.Answer.None,
            SpotifyCanvasQuery.Answer.Failed -> {
                com.example.security.SafeLog.d("SpotifyCanvas", "pathfinder canvas=$a for $trackUri; trying legacy canvaz-cache")
                try {
                    legacyCanvasUrl(trackUri, token, clientToken)
                } catch (c: kotlinx.coroutines.CancellationException) {
                    throw c
                } catch (r: SpotifyAuthRejected) {
                    // Only rethrow auth rejection if Pathfinder itself failed outright; otherwise stay quiet.
                    if (a == SpotifyCanvasQuery.Answer.Failed) throw r else null
                } catch (e: Exception) {
                    com.example.security.SafeLog.d("SpotifyCanvas", "legacy canvaz-cache failed: ${e.message}")
                    null
                }
            }
        }
    }

    private suspend fun queryCanvas(trackUri: String, token: String, clientToken: String): SpotifyCanvasQuery.Answer {
        val body = SpotifyCanvasQuery.body(trackUri, canvasHash).toRequestBody("application/json".toMediaType())
        return try {
            val req = authed(Request.Builder().url(SpotifyCanvasQuery.ENDPOINT).post(body), token, clientToken).build()
            SpotifyCanvasQuery.parse(guarded(req).text)
        } catch (r: SpotifyAuthRejected) {
            throw r
        } catch (e: IOException) {
            if (now() < pausedUntil) throw e     // rate limited: do not try another route
            SpotifyCanvasQuery.Answer.Failed
        }
    }

    /** Reads the live query hash from the web player's scripts, at most every 30 minutes. True when it changed. */
    private suspend fun refreshCanvasHash(): Boolean {
        if (now() - hashCheckedAt < 30 * 60_000L) return false
        hashCheckedAt = now()
        suspend fun get(url: String): String? = suspendRunCatching {
            http.exec(Request.Builder().url(url).header("User-Agent", WEB_UA).build()).takeIf { it.ok }?.text
        }.getOrNull()
        val page = get("https://open.spotify.com/") ?: return false
        for (script in SpotifyCanvasQuery.scripts(page).take(6)) {
            val found = get(script)?.let(SpotifyCanvasQuery::hashIn) ?: continue
            val changed = found != canvasHash
            canvasHash = found
            return changed
        }
        return false
    }

    private suspend fun legacyCanvasUrl(trackUri: String, token: String, clientToken: String): String? {
        val bodyBytes = CanvazProto.encodeRequest(trackUri)
        val attempts = listOf(
            "WebPlayer" to WEB_UA,
            "iOS" to IOS_UA
        )
        for ((platform, ua) in attempts) {
            try {
                val builder = Request.Builder().url("https://spclient.wg.spotify.com/canvaz-cache/v0/canvases")
                    .header("Authorization", "Bearer $token")
                    .header("App-Platform", platform)
                    .header("Accept", "application/protobuf")
                    .header("User-Agent", ua)
                    .post(bodyBytes.toRequestBody("application/protobuf".toMediaType()))
                if (clientToken.isNotBlank()) builder.header("Client-Token", clientToken)
                val reply = guarded(builder.build())
                val found = CanvazProto.decodeResponse(reply.body)
                    .firstOrNull {
                        it.url.startsWith("https://") &&
                            it.url.substringBefore('?').endsWith(".mp4", ignoreCase = true) &&
                            (it.entityUri.isBlank() || it.entityUri == trackUri)
                    }
                    ?.url
                if (found != null) return found
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (e: Exception) {
                com.example.security.SafeLog.d("SpotifyCanvas", "canvaz-cache ($platform) failed: ${e.message}")
            }
        }
        return null
    }

    private fun authed(b: Request.Builder, token: String, clientToken: String) =
        b.header("Authorization", "Bearer $token")
            .apply { if (clientToken.isNotBlank()) header("Client-Token", clientToken) }
            .header("App-Platform", "WebPlayer")
            .header("User-Agent", WEB_UA)

    /** Every Spotify call: throttled, and failures translate into pauses so we never retry into a ban. */
    private suspend fun guarded(req: Request, notFoundOk: Boolean = false): HttpReply {
        throttle.acquire()
        val reply = http.exec(req)
        if (reply.code !in 200..299) com.example.security.SafeLog.d("SpotifyCanvas", "${req.url.host}${req.url.encodedPath} -> ${reply.code}")
        when (reply.code) {
            429 -> {
                pausedUntil = now() + maxOf((reply.retryAfterSec ?: 0) * 1000, 2 * 60_000L)
                throw IOException("spotify rate limited")
            }
            // One 403 is usually a stale token pair, not a ban: drop the tokens and let the next song start fresh.
            // Only three in a row pause the provider (and then for 5 min, not 30), so it no longer goes dark for
            // half an hour because of a single hiccup.
            403 -> {
                access = null; clientToken = null
                if (forbiddenStrikes.incrementAndGet() >= 3) {
                    pausedUntil = now() + 5 * 60_000L
                    forbiddenStrikes.set(0)
                }
                throw SpotifyAuthRejected(403)
            }
            401 -> { access = null; clientToken = null; throw SpotifyAuthRejected(401) }
        }
        if (notFoundOk && reply.code == 404) return reply
        if (!reply.ok) throw IOException("spotify http ${reply.code}")
        forbiddenStrikes.set(0)
        return reply
    }

    private companion object {
        // Values SimpMusic ships (core/service/spotify SpotifyClientBody / SpotifyClient).
        const val GUEST_TIMEOUT_MS = 10_000L
        const val GUEST_REFUSED_PAUSE_MS = 6 * 60 * 60_000L
        const val GUEST_ERROR_PAUSE_MS = 30 * 60_000L
        const val CLIENT_VERSION = "1.2.62.476.g2ad6e7f3"
        const val CLIENT_ID = "d8a5ed958d274c2e8ee717e6a4b0971d"
        const val SEARCH_TRACKS_HASH = "b02683192a98dde7966b5e6655a79eeb62713eab703eda9902c932818dd52751"
        const val WEB_UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36 Edg/135.0.0.0"
        const val IOS_UA = "Spotify/9.0.34.593 iOS/18.4 (iPhone15,3)"
    }
}

/* ------------------------------------------------------------------------------- token source */

data class SpotifyAccess(val token: String, val clientId: String, val expiresAtMs: Long)

fun interface SpotifyTokenSource {
    /** Gets an anonymous web-player access token (no account, no cookie). May be rate-limited by the caller. */
    suspend fun fetch(http: OkHttpClient, spDc: String): SpotifyAccess

    /** A signed-in token of the desktop web player's kind, which the library queries expect. */
    suspend fun fetchWebPlayer(http: OkHttpClient, spDc: String): SpotifyAccess = fetch(http, spDc)
}

/** Spotify refused the sp_dc session (HTTP 401/403, or an anonymous token instead of a logged-in one). */
class SpotifyAuthRejected(val code: Int, val fromTokenExchange: Boolean = false) : IOException("spotify auth rejected ($code)")

/** Remembers the last TOTP secret list that downloaded successfully, so one failed download is never "use a dead secret". */
interface TotpSecretStore {
    fun load(): String?
    fun save(json: String)
}

class PrefsTotpSecretStore(context: Context) : TotpSecretStore {
    private val prefs = context.applicationContext.getSharedPreferences("spotify_totp", Context.MODE_PRIVATE)
    override fun load(): String? = prefs.getString("secrets_json", null)
    override fun save(json: String) { prefs.edit().putString("secrets_json", json).apply() }
}

/**
 * `{"61":[44,55,...],"60":[...]}` -> versions with their secret bytes, NEWEST FIRST. Null when the text is not that
 * shape at all; single malformed entries are skipped.
 */
internal fun parseSecretDict(text: String): List<Pair<Int, List<Int>>>? = try {
    val json = JSONObject(text)
    json.keys().asSequence().mapNotNull { key ->
        val version = key.toIntOrNull() ?: return@mapNotNull null
        val arr = json.optJSONArray(key) ?: return@mapNotNull null
        val bytes = try { (0 until arr.length()).map { arr.getInt(it) } } catch (e: Exception) { return@mapNotNull null }
        if (bytes.isEmpty()) null else version to bytes
    }.sortedByDescending { it.first }.toList()
} catch (e: Exception) {
    null
}

/**
 * SimpMusic's logged-in token flow: Spotify server time -> TOTP made from the current web-player secret ->
 * `open.spotify.com/api/token` with `Cookie: sp_dc=...`.
 *
 * The secret rotates about every hour, so the current list is read from the community-maintained
 * xyloflake/spot-secrets-go file (the one SimpMusic reads) and refreshed every [SECRETS_TTL_MS]. When the download
 * fails, the last list that did download (kept on disk) is used, and only then the built-in copy.
 *
 * Failure semantics:
 *  - HTTP 401/403 on the token request, or a response with `isAnonymous: true`, means "not accepted". The secret list is
 *    reloaded and the request retried once before giving up.
 *  - That only counts against the cookie when the code was made from the LIVE list. If only a saved / built-in copy was
 *    available the failure is reported as a plain I/O error, so a GitHub hiccup can never push a good session into
 *    "expired" (three strikes used to do exactly that).
 *  - There is deliberately NO anonymous fallback here: without a valid cookie the app stays in no-login mode.
 */
class SpotifySessionTokenSource(
    private val secretsUrl: String = SECRETS_URL,
    private val store: TotpSecretStore? = null,
    private val now: () -> Long = System::currentTimeMillis
) : SpotifyTokenSource {

    private class Secrets(val newestFirst: List<Pair<Int, List<Int>>>, val live: Boolean, val loadedAtMs: Long)

    @Volatile private var secrets: Secrets? = null

    override suspend fun fetch(http: OkHttpClient, spDc: String): SpotifyAccess {
        var rejected: SpotifyAuthRejected? = null
        for (attempt in 0..1) {
            val current = secretsFor(http, forceReload = attempt == 1)
            for (secret in current.newestFirst.take(3)) {
                try {
                    return fetchOnce(http, spDc, secret)
                } catch (r: SpotifyAuthRejected) {
                    com.example.security.SafeLog.d("SpotifyCanvas", "totp ver=${secret.first} rejected (${r.code})")
                    rejected = r
                }
            }
            if (attempt == 1 && !current.live) {
                throw IOException("spotify TOTP secrets unavailable: could not download the current list")
            }
        }
        throw rejected ?: IOException("spotify token failed")
    }

    override suspend fun fetchWebPlayer(http: OkHttpClient, spDc: String): SpotifyAccess {
        val secret = secretsFor(http, forceReload = false).newestFirst.first()
        val otp = SpotifyTotp.at(serverTime(http, spDc) * 1000L, secret.second)
        val response = requestToken(http, spDc, otp, secret.first, "init", "web-player")
        if (response.optBoolean("isAnonymous", false)) throw SpotifyAuthRejected(401, fromTokenExchange = true)
        val token = response.optString("accessToken").ifBlank { throw IOException("spotify returned no access token") }
        return SpotifyAccess(token, response.optString("clientId"), response.optLong("accessTokenExpirationTimestampMs"))
    }

    private suspend fun secretsFor(http: OkHttpClient, forceReload: Boolean): Secrets {
        val have = secrets
        if (!forceReload && have != null && have.live && now() - have.loadedAtMs < SECRETS_TTL_MS) return have
        download(http)?.let { (list, raw) ->
            runCatching { store?.save(raw) }
            return Secrets(list, live = true, loadedAtMs = now()).also { secrets = it }
        }
        // Download failed: the best copy left. A live list from earlier in this run beats the one saved on disk,
        // which beats the built-in one.
        if (have != null && have.live) return have
        val saved = runCatching { store?.load()?.let(::parseSecretDict) }.getOrNull()?.takeIf { it.isNotEmpty() }
        return Secrets(saved ?: SpotifyTotp.FALLBACK_SECRETS, live = false, loadedAtMs = now()).also { secrets = it }
    }

    private suspend fun download(http: OkHttpClient): Pair<List<Pair<Int, List<Int>>>, String>? = try {
        val reply = http.exec(Request.Builder().url(secretsUrl).header("User-Agent", UA).build())
        if (!reply.ok) null else parseSecretDict(reply.text)?.takeIf { it.isNotEmpty() }?.let { it to reply.text }
    } catch (c: kotlinx.coroutines.CancellationException) {
        throw c
    } catch (e: Exception) {
        null
    }

    private suspend fun fetchOnce(http: OkHttpClient, spDc: String, secret: Pair<Int, List<Int>>): SpotifyAccess {
        val serverTime = serverTime(http, spDc)
        val otp = SpotifyTotp.at(serverTime * 1000L, secret.second)

        val guest = spDc.isBlank()
        var response = requestToken(http, spDc, otp, secret.first, "transport", "mobile-web-player")
        if (response.optString("accessToken").isBlank() || (!guest && response.optBoolean("isAnonymous", false))) {
            response = requestToken(http, spDc, otp, secret.first, "init", "mobile-web-player")
        }
        if (response.optString("accessToken").isBlank() || (!guest && response.optBoolean("isAnonymous", false))) {
            response = requestToken(http, spDc, otp, secret.first, "init", "web-player")
        }
        val isAnon = response.optBoolean("isAnonymous", false)
        val token = response.optString("accessToken")
        com.example.security.SafeLog.d(
            "SpotifyCanvas",
            "token result ver=${secret.first} guest=$guest anon=$isAnon hasToken=${token.isNotBlank()}"
        )
        // A dead / wrong cookie (or a wrong code) still gets HTTP 200 from Spotify, but with an anonymous token.
        // (A guest request has no cookie, so an anonymous token is exactly what it asks for.)
        if (!guest && isAnon) throw SpotifyAuthRejected(401, fromTokenExchange = true)
        if (token.isBlank()) throw IOException("spotify returned no access token")
        return SpotifyAccess(token, response.optString("clientId"), response.optLong("accessTokenExpirationTimestampMs"))
    }

    /** Same request SimpMusic makes: with the sp_dc cookie and the web player's app-version header. */
    private suspend fun serverTime(http: OkHttpClient, spDc: String): Long {
        val req = Request.Builder().url("https://open.spotify.com/api/server-time")
            .header("User-Agent", UA)
            .apply { if (spDc.isNotBlank()) header("Cookie", "sp_dc=$spDc") }
            .header("App-platform", "WebPlayer").header("Spotify-App-Version", APP_VERSION)
            .header("Accept", "application/json")
            .header("Origin", "https://open.spotify.com").header("Referer", "https://open.spotify.com/")
            .build()
        val reply = http.exec(req)
        if (!reply.ok) throw IOException("spotify server-time http ${reply.code}")
        return JSONObject(reply.text).optLong("serverTime", 0L).takeIf { it > 0 } ?: throw IOException("no spotify server time")
    }

    private suspend fun requestToken(
        http: OkHttpClient,
        spDc: String,
        otp: String,
        version: Int,
        reason: String,
        productType: String
    ): JSONObject {
        val url = "https://open.spotify.com/api/token".toHttpUrl().newBuilder()
            .addQueryParameter("reason", reason)
            .addQueryParameter("productType", productType)
            .addQueryParameter("totp", otp)
            .addQueryParameter("totpServer", otp)
            .addQueryParameter("totpVer", version.toString())
            .build()
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .header("App-Platform", "WebPlayer")
            .header("Spotify-App-Version", APP_VERSION)
            .header("Origin", "https://open.spotify.com")
            .header("Referer", "https://open.spotify.com/")
            .apply { if (spDc.isNotBlank()) header("Cookie", "sp_dc=$spDc") }
            .build()
        val reply = http.exec(req)
        if (reply.code == 401 || reply.code == 403) throw SpotifyAuthRejected(reply.code, fromTokenExchange = true)
        if (!reply.ok) throw IOException("spotify token http ${reply.code}")
        return JSONObject(reply.text)
    }

    private companion object {
        const val SECRETS_URL = "https://raw.githubusercontent.com/xyloflake/spot-secrets-go/refs/heads/main/secrets/secretDict.json"
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"
        const val APP_VERSION = "1.2.61.20.g3b4cd5b2"
        /** The published list changes about hourly. */
        const val SECRETS_TTL_MS = 30 * 60_000L
    }
}

/* ----------------------------------------------------------------------------------- protobuf */

/**
 * Just enough protobuf for the canvaz-cache messages (no library needed):
 *   EntityCanvazRequest  { repeated Entity entities = 1; }   Entity { string entity_uri = 1; }
 *   EntityCanvazResponse { repeated Canvaz canvases = 1; }   Canvaz { string id = 1; string url = 2; ... string entity_uri = 5; }
 * Unknown fields are skipped, so extra fields Spotify adds do not break parsing.
 */
internal object CanvazProto {
    data class Canvaz(val id: String, val url: String, val entityUri: String)

    fun encodeRequest(trackUri: String): ByteArray {
        val entity = lenField(1, trackUri.toByteArray())
        return lenField(1, entity)
    }

    fun decodeResponse(bytes: ByteArray): List<Canvaz> {
        val out = ArrayList<Canvaz>()
        val r = Reader(bytes)
        while (r.hasMore()) {
            val tag = r.varint(); val field = (tag shr 3).toInt(); val wire = (tag and 7).toInt()
            if (field == 1 && wire == 2) out += decodeCanvaz(r.bytes()) else r.skip(wire)
        }
        return out
    }

    private fun decodeCanvaz(bytes: ByteArray): Canvaz {
        var id = ""; var url = ""; var uri = ""
        val r = Reader(bytes)
        while (r.hasMore()) {
            val tag = r.varint(); val field = (tag shr 3).toInt(); val wire = (tag and 7).toInt()
            if (wire == 2) {
                val b = r.bytes()
                when (field) { 1 -> id = String(b); 2 -> url = String(b); 5 -> uri = String(b) }
            } else r.skip(wire)
        }
        return Canvaz(id, url, uri)
    }

    private fun lenField(field: Int, payload: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        writeVarint(o, ((field shl 3) or 2).toLong()); writeVarint(o, payload.size.toLong()); o.write(payload)
        return o.toByteArray()
    }

    private fun writeVarint(o: ByteArrayOutputStream, value: Long) {
        var v = value
        while (v >= 0x80) { o.write(((v and 0x7F) or 0x80).toInt()); v = v ushr 7 }
        o.write(v.toInt())
    }

    private class Reader(val b: ByteArray) {
        var p = 0
        fun hasMore() = p < b.size
        fun varint(): Long {
            var shift = 0; var result = 0L
            while (true) {
                if (p >= b.size) throw IOException("truncated protobuf")
                val x = b[p++].toInt()
                result = result or ((x and 0x7F).toLong() shl shift)
                if (x and 0x80 == 0) return result
                shift += 7
                if (shift > 63) throw IOException("bad varint")
            }
        }
        fun bytes(): ByteArray {
            val len = varint().toInt()
            if (len < 0 || p + len > b.size) throw IOException("truncated protobuf")
            return b.copyOfRange(p, p + len).also { p += len }
        }
        fun skip(wire: Int) {
            when (wire) {
                0 -> varint()
                1 -> p += 8
                2 -> bytes()
                5 -> p += 4
                else -> throw IOException("unsupported wire type $wire")
            }
        }
    }
}

/**
 * The same-song rule SimpMusic uses for Spotify results (core `trackMatchScore`): the words that name a recording
 * (remix, live, acoustic, ...) must agree, the titles share at least 60% of their words (Dice; "feat." parts and
 * "official video" style words left out), and at least one artist is the same. The generic validator's 80% word
 * overlap rejected "Tum Hi Ho - From Aashiqui 2" for "Tum Hi Ho", so most film songs never got a Canvas.
 */
internal object SpotifyTrackMatch {
    private val featuring = setOf("feat", "ft", "featuring")
    private val decoration = setOf("official", "video", "audio", "lyric", "lyrics", "mv", "hd", "visualizer")
    private val versionWords = setOf(
        "remix", "remixed", "mix", "edit", "live", "acoustic", "unplugged", "instrumental", "karaoke", "cover", "demo",
        "extended", "vip", "bootleg", "rework", "flip", "slowed", "sped", "reverb", "nightcore", "orchestral"
    )

    private fun words(s: String): List<String> =
        s.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }

    private fun titleWords(s: String) = words(s).takeWhile { it !in featuring }.filter { it !in decoration }.toSet()

    private fun dice(a: Set<String>, b: Set<String>): Float =
        if (a.isEmpty() || b.isEmpty()) 0f else 2f * a.intersect(b).size / (a.size + b.size)

    private fun artists(s: String) = MetadataNormalizer.artists(s).ifEmpty { listOf(s) }.filter { it.isNotBlank() }

    fun sameSong(title: String, artist: String, candTitle: String, candArtist: String): Boolean {
        if (words(title).filter { it in versionWords }.toSet() != words(candTitle).filter { it in versionWords }.toSet()) return false
        if (dice(titleWords(title), titleWords(candTitle)) < 0.6f) return false
        val mine = artists(artist); val theirs = artists(candArtist)
        if (mine.isEmpty() || theirs.isEmpty()) return true
        return mine.any { a -> theirs.any { b -> dice(words(a).toSet(), words(b).toSet()) >= 0.5f } }
    }
}
