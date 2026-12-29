package com.example.canvas

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/**
 * Apple Music animated motion artwork via Apple Music's AMP API (Web Player).
 *
 * Uses the public read-only Apple Music Web Player JWT (by OpenTune / Vivi Music) so no private
 * Apple Developer account is required. If a custom [developerToken] is configured, it is used instead.
 *
 * Extracts HLS master playlists (.m3u8) from editorialVideo attributes:
 *  - motionTallVideo3x4 / motionDetailTall / motionDetailRaw (portrait full-bleed video)
 *  - motionDetailSquare / motionSquareVideo1x1 (square looping video)
 */
class AppleMusicCanvasProvider(
    private val http: OkHttpClient,
    private val developerToken: () -> String? = { null },
    private val storefront: () -> String = { "us" },
    /** Keeps the scraped web-player token across launches, so the first cover does not wait for a new scrape. */
    private val loadToken: () -> String? = { null },
    private val saveToken: (String) -> Unit = {}
) : CanvasProvider {

    override val name = "apple"

    // the first lookup may have to fetch the web player's script for a token before it can search
    override val timeoutMs: Long get() = 12_000L
    private val tokenLock = Mutex()

    @Volatile private var livePublicToken: String? = null
    @Volatile private var tokenFetchAttemptedAtMs: Long = 0L

    override suspend fun fetch(query: CanvasQuery): Result<CanvasCandidate?> = suspendRunCatching {
        val custom = developerToken()?.takeIf { it.isNotBlank() }
        val token = custom ?: activePublicToken()
        val sf = storefront().ifBlank { "us" }.lowercase(Locale.ROOT)

        // 1. Search for songs with editorialVideo extended and albums included
        val songCandidate = searchSongMotion(token, sf, query)
        if (songCandidate != null) return@suspendRunCatching songCandidate

        // 2. Fallback: Search albums directly
        val albumCandidate = searchAlbumMotion(token, sf, query)
        if (albumCandidate != null) return@suspendRunCatching albumCandidate

        // 3. Storefront fallback: many editorial motion loops exist in US even if missing in localized storefronts.
        if (sf != "us") {
            return@suspendRunCatching searchSongMotion(token, "us", query) ?: searchAlbumMotion(token, "us", query)
        }
        null
    }

    /**
     * Fetches the artist's own Apple Music editorial video/artwork (NOT a top song's motion artwork).
     * Mirrors SimpMusic's `lyricsCanvasRepository.getArtistEditorial(artistName)`.
     */
    suspend fun fetchArtistEditorial(artistName: String): Result<ArtistEditorial?> = suspendRunCatching {
        val cleaned = artistName.trim()
        if (cleaned.isBlank()) return@suspendRunCatching null
        val custom = developerToken()?.takeIf { it.isNotBlank() }
        val token = custom ?: activePublicToken()
        val sf = storefront().ifBlank { "us" }.lowercase(Locale.ROOT)

        val primary = searchArtistEditorial(token, sf, cleaned)
        if (primary != null && primary.hasVideo) return@suspendRunCatching primary

        if (sf != "us") {
            val usFallback = searchArtistEditorial(token, "us", cleaned)
            if (usFallback != null && (usFallback.hasVideo || primary == null)) {
                return@suspendRunCatching usFallback
            }
        }
        primary
    }

    private suspend fun searchArtistEditorial(token: String, sf: String, artistName: String): ArtistEditorial? {
        val url = "$AMP_BASE_URL/v1/catalog/$sf/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", artistName)
            .addQueryParameter("types", "artists")
            .addQueryParameter("limit", "5")
            .addQueryParameter("extend", "editorialVideo,editorialArtwork")
            .build()

        val json = get(url, token) ?: return null
        val data = json.optJSONObject("results")?.optJSONObject("artists")?.optJSONArray("data") ?: return null

        var bestItem: JSONObject? = null
        var bestScore = -1
        val targetNorm = artistName.trim().lowercase(Locale.ROOT)

        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val attrs = item.optJSONObject("attributes") ?: continue
            val candName = attrs.optString("name").trim()
            if (candName.isBlank()) continue
            val candNorm = candName.lowercase(Locale.ROOT)
            val score = when {
                candNorm == targetNorm -> 100
                CanvasValidator.artistMatches(artistName, candName) -> 70 - i
                else -> -1
            }
            if (score > bestScore) {
                bestScore = score
                bestItem = item
            }
        }

        val chosen = bestItem ?: return null
        val artistId = chosen.optString("id").trim()
        val attrs = chosen.optJSONObject("attributes") ?: return null
        val matchedName = attrs.optString("name").ifBlank { artistName }

        var ev = attrs.optJSONObject("editorialVideo")
        var ea = attrs.optJSONObject("editorialArtwork")

        // Search responses often omit editorialVideo until the artist resource is queried directly.
        if ((ev == null || !hasAnyArtistVideo(ev)) && artistId.isNotBlank()) {
            val detailUrl = "$AMP_BASE_URL/v1/catalog/$sf/artists/$artistId".toHttpUrl().newBuilder()
                .addQueryParameter("extend", "editorialVideo,editorialArtwork")
                .build()
            val detailJson = get(detailUrl, token)
            val detailAttrs = detailJson?.optJSONArray("data")?.optJSONObject(0)?.optJSONObject("attributes")
            if (detailAttrs != null) {
                ev = detailAttrs.optJSONObject("editorialVideo") ?: ev
                ea = detailAttrs.optJSONObject("editorialArtwork") ?: ea
            }
        }

        val squareUrl = pickVideoUrl(ev, "motionArtistSquare1x1", "motionDetailSquare", "motionSquareVideo1x1")
        val tallUrl = pickVideoUrl(ev, "motionDetailTall", "motionTallVideo3x4", "motionDetailRaw")
        val wideUrl = pickVideoUrl(ev, "motionArtistWide16x9", "motionArtistFullscreen16x9")
        val heroImage = pickEditorialImageUrl(ea)
        val (logoUrl, logoAccentHex) = pickEditorialLogo(ea)

        com.example.security.SafeLog.d(
            "AppleArtistEditorial",
            "artist='$artistName' matched='$matchedName' id=$artistId sf=$sf square=${squareUrl != null} tall=${tallUrl != null} wide=${wideUrl != null} logo=${logoUrl != null}"
        )

        if (squareUrl == null && tallUrl == null && wideUrl == null && heroImage == null && logoUrl == null) return null
        return ArtistEditorial(
            artistName = matchedName,
            squareVideoUrl = squareUrl,
            tallVideoUrl = tallUrl,
            wideVideoUrl = wideUrl,
            heroImageUrl = heroImage,
            logoUrl = logoUrl,
            logoAccentHex = logoAccentHex
        )
    }

    private fun hasAnyArtistVideo(ev: JSONObject): Boolean =
        pickVideoUrl(
            ev,
            "motionArtistSquare1x1", "motionDetailSquare", "motionSquareVideo1x1",
            "motionDetailTall", "motionTallVideo3x4", "motionDetailRaw",
            "motionArtistWide16x9", "motionArtistFullscreen16x9"
        ) != null

    private fun pickVideoUrl(ev: JSONObject?, vararg keys: String): String? {
        if (ev == null) return null
        for (key in keys) {
            val node = ev.optJSONObject(key) ?: continue
            val url = node.optString("video").takeIf { it.startsWith("https://") }
                ?: node.optString("videoUrl").takeIf { it.startsWith("https://") }
                ?: node.optString("hlsUrl").takeIf { it.startsWith("https://") }
                ?: node.optString("url").takeIf { it.startsWith("https://") }
            if (url != null) return url
        }
        return null
    }

    private fun pickEditorialLogo(ea: JSONObject?): Pair<String?, String?> {
        if (ea == null) return null to null
        // Apple Music stores artist wordmarks under these editorialArtwork keys (varies by artist/storefront).
        val keys = listOf(
            "musicContentColorLogoTrimmed",
            "contentLogo",
            "contentLogoTrimmed",
            "brandLogo",
            "nameLogo",
            "artistLogo"
        )
        for (key in keys) {
            val node = ea.optJSONObject(key) ?: continue
            val raw = node.optString("url")
            if (!raw.startsWith("https://")) continue
            val w = node.optInt("width", 1200).coerceIn(400, 1600)
            val h = node.optInt("height", 400).coerceIn(150, 800)
            // Apple Music logos must be requested as PNG to preserve alpha transparency;
            // JPEG/default responses fill transparent areas with a solid white rectangle.
            val pngTemplate = raw
                .replace("{w}", w.toString())
                .replace("{h}", h.toString())
                .replace("{f}", "png")
                .replace("{c}", "bb")
            val url = pngTemplate.replace(Regex("""\.(jpe?g|webp)(?=\?|$)""", RegexOption.IGNORE_CASE), ".png")
            val hex = node.optString("bgColor").takeIf { it.isNotBlank() }
                ?: node.optString("textColor1").takeIf { it.isNotBlank() }
            return url to hex
        }
        return null to null
    }

    private fun pickEditorialImageUrl(ea: JSONObject?): String? {
        if (ea == null) return null
        val keys = listOf(
            "centeredFullscreenBackground",
            "bannerUber",
            "storeFlowcase",
            "subscriptionHero",
            "staticDetailTall",
            "staticDetailSquare"
        )
        for (key in keys) {
            val raw = ea.optJSONObject(key)?.optString("url").orEmpty()
            if (raw.startsWith("https://")) {
                return raw.replace("{w}", "1200").replace("{h}", "1200")
            }
        }
        return null
    }

    // Locked: songs looked up at the same time must wait for one scrape, not fall back to the expired built-in token.
    private suspend fun activePublicToken(): String = tokenLock.withLock {
        livePublicToken?.takeIf { !isJwtExpired(it) }
            ?: loadToken()?.takeIf { !isJwtExpired(it) }?.also { livePublicToken = it }
            ?: DEFAULT_APPLE_MUSIC_TOKEN.takeIf { !isJwtExpired(it) }
            ?: refreshPublicToken()
            ?: DEFAULT_APPLE_MUSIC_TOKEN
    }

    private suspend fun refreshPublicToken(): String? {
        val now = System.currentTimeMillis()
        if (now - tokenFetchAttemptedAtMs < 60_000L) return livePublicToken
        tokenFetchAttemptedAtMs = now
        return try {
            val homeReply = http.exec(
                Request.Builder()
                    .url("https://music.apple.com/us/browse")
                    .header("User-Agent", WEB_UA)
                    .build()
            )
            if (!homeReply.ok) return null
            // The web player's token lives in one of its main bundles. Try each (the name pattern changes now and then).
            val scripts = SCRIPT_PATH.findAll(homeReply.text).map { it.value }.distinct().take(4).toList()
            for (jsPath in scripts) {
                val jsUrl = if (jsPath.startsWith("http")) jsPath else "https://music.apple.com$jsPath"
                val jsReply = http.exec(
                    Request.Builder().url(jsUrl).header("User-Agent", WEB_UA).build()
                )
                if (!jsReply.ok) continue
                val jwt = findWebPlayerJwt(jsReply.text, System.currentTimeMillis() / 1000L) ?: continue
                livePublicToken = jwt
                saveToken(jwt)
                return jwt
            }
            null
        } catch (c: kotlinx.coroutines.CancellationException) {
            tokenFetchAttemptedAtMs = 0L
            throw c
        } catch (e: Exception) {
            null
        }
    }

    private fun isJwtExpired(jwt: String): Boolean = runCatching {
        val parts = jwt.split('.')
        if (parts.size < 2) return true
        val payloadBytes = android.util.Base64.decode(parts[1], android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING)
        val expSec = JSONObject(String(payloadBytes, Charsets.UTF_8)).optLong("exp", 0L)
        expSec <= 0L || System.currentTimeMillis() / 1000L >= (expSec - 300L)
    }.getOrDefault(false)

    private suspend fun searchSongMotion(token: String, sf: String, query: CanvasQuery): CanvasCandidate? {
        val term = buildSearchTerm(query)
        val url = "$AMP_BASE_URL/v1/catalog/$sf/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", term)
            .addQueryParameter("types", "songs")
            .addQueryParameter("limit", "10")
            .addQueryParameter("extend", "editorialVideo")
            .addQueryParameter("include", "albums")
            .build()

        val json = get(url, token) ?: return null
        val data = json.optJSONObject("results")?.optJSONObject("songs")?.optJSONArray("data") ?: return null

        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val attrs = item.optJSONObject("attributes") ?: continue
            val songName = attrs.optString("name")
            val artistName = attrs.optString("artistName")
            val collectionName = attrs.optString("albumName").ifBlank { attrs.optString("collectionName") }

            if (isBlacklisted(songName) || isBlacklisted(collectionName)) continue
            if (!CanvasValidator.artistMatches(query.artist, artistName)) continue
            if (!CanvasValidator.titleMatches(query.title, songName)) continue
            // the same song sits on singles, albums and compilations, each with its own cover: keep to the playing one
            if (query.album.isNotBlank() && collectionName.isNotBlank() &&
                !CanvasValidator.albumMatches(query.album, collectionName)
            ) continue

            // A. Check if editorialVideo is present directly on the song
            val directVideo = attrs.optJSONObject("editorialVideo")?.let(::pickVideo)
            if (directVideo != null) {
                return CanvasCandidate(directVideo, songName, artistName, collectionName)
            }

            // B. Extract album ID and fetch album's editorialVideo
            val albumId = resolveAlbumId(item, attrs)
            if (!albumId.isNullOrBlank() && !albumId.startsWith("pl.")) {
                val albumVideo = fetchAlbumEditorialVideo(token, sf, albumId)
                if (albumVideo != null) {
                    val resolvedAlbum = collectionName.ifBlank { albumVideo.second }
                    return CanvasCandidate(albumVideo.first, songName, artistName, resolvedAlbum)
                }
            }
        }
        return null
    }

    private suspend fun searchAlbumMotion(token: String, sf: String, query: CanvasQuery): CanvasCandidate? {
        val albumSearchTerm = "${query.artist} ${query.album.ifBlank { query.title }}".trim()
        val url = "$AMP_BASE_URL/v1/catalog/$sf/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", albumSearchTerm)
            .addQueryParameter("types", "albums")
            .addQueryParameter("limit", "8")
            .addQueryParameter("extend", "editorialVideo")
            .build()

        val json = get(url, token) ?: return null
        val data = json.optJSONObject("results")?.optJSONObject("albums")?.optJSONArray("data") ?: return null

        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val attrs = item.optJSONObject("attributes") ?: continue
            val albumName = attrs.optString("name")
            val artistName = attrs.optString("artistName")

            if (isBlacklisted(albumName)) continue
            if (!CanvasValidator.artistMatches(query.artist, artistName)) continue
            // With no album to compare, only a release named after the song (its single) is safe. Accepting any album
            // by the artist is what put another record's animation on a song.
            val wanted = query.album.ifBlank { query.title }
            if (!CanvasValidator.albumMatches(wanted, albumName)) continue

            val video = attrs.optJSONObject("editorialVideo")?.let(::pickVideo)
                ?: attrs.optString("id").takeIf { it.isNotBlank() }?.let { id ->
                    fetchAlbumEditorialVideo(token, sf, id)?.first
                } ?: continue

            return CanvasCandidate(video, query.title, artistName, albumName)
        }
        return null
    }

    private suspend fun fetchAlbumEditorialVideo(token: String, sf: String, albumId: String): Pair<CanvasArtwork, String>? {
        val url = "$AMP_BASE_URL/v1/catalog/$sf/albums/$albumId".toHttpUrl().newBuilder()
            .addQueryParameter("extend", "editorialVideo")
            .addQueryParameter("include", "tracks")
            .build()

        val json = get(url, token) ?: return null
        val albumData = json.optJSONArray("data")?.optJSONObject(0) ?: return null
        val attrs = albumData.optJSONObject("attributes") ?: return null
        val albumName = attrs.optString("name")

        if (isBlacklisted(albumName)) return null

        val ev = attrs.optJSONObject("editorialVideo") ?: return null
        val video = pickVideo(ev) ?: return null
        return video to albumName
    }

    private fun resolveAlbumId(songItem: JSONObject, attrs: JSONObject): String? {
        // relationships.albums.data[0].id
        val relId = songItem.optJSONObject("relationships")
            ?.optJSONObject("albums")
            ?.optJSONArray("data")
            ?.optJSONObject(0)
            ?.optString("id")
        if (!relId.isNullOrBlank()) return relId

        // attributes.collectionId
        val collectionId = attrs.optString("collectionId")
        if (collectionId.isNotBlank() && collectionId != "0") return collectionId

        // attributes.url regex fallback
        val url = attrs.optString("url")
        if (url.isNotBlank() && "/album/" in url) {
            val id = url.substringAfter("/album/", "").substringBefore("?").substringAfterLast("/", "")
            if (id.isNotBlank() && id.all { it.isDigit() }) return id
        }
        return null
    }

    private fun pickVideo(ev: JSONObject): CanvasArtwork? {
        val order = listOf(
            "motionTallVideo3x4" to 0.75f,
            "motionDetailTall" to 0.75f,
            "motionDetailRaw" to 0.5625f,
            "motionDetailSquare" to 1f,
            "motionSquareVideo1x1" to 1f,
            "motionDetailStatic" to 1f
        )
        for ((key, fallbackAspect) in order) {
            val node = ev.optJSONObject(key) ?: continue
            val url = node.optString("video").takeIf { it.startsWith("https://") }
                ?: node.optString("videoUrl").takeIf { it.startsWith("https://") }
                ?: node.optString("hlsUrl").takeIf { it.startsWith("https://") }
                ?: node.optString("url").takeIf { it.startsWith("https://") }
                ?: continue

            val frame = node.optJSONObject("previewFrame")
            val w = frame?.optDouble("width", 0.0) ?: 0.0
            val h = frame?.optDouble("height", 0.0) ?: 0.0
            val aspect = if (w > 0 && h > 0) (w / h).toFloat() else fallbackAspect
            return CanvasArtwork(url, aspect, name)
        }
        return null
    }

    private suspend fun get(url: okhttp3.HttpUrl, token: String): JSONObject? {
        fun buildReq(tok: String) = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $tok")
            .header("Origin", "https://music.apple.com")
            .header("Referer", "https://music.apple.com/")
            .header("User-Agent", WEB_UA)
            .build()

        var reply = http.exec(buildReq(token))
        if ((reply.code == 401 || reply.code == 403) && developerToken().isNullOrBlank()) {
            val refreshed = tokenLock.withLock {
                livePublicToken?.takeIf { it != token && !isJwtExpired(it) } ?: refreshPublicToken()
            }
            if (!refreshed.isNullOrBlank() && refreshed != token) {
                reply = http.exec(buildReq(refreshed))
            }
        }
        return when {
            reply.ok -> runCatching { JSONObject(reply.text) }.getOrNull()
            // Expired token, rate limit, outage: report a FAILURE. Returning null here meant "no video for this song"
            // and was cached for 12 hours, so an expired token switched motion artwork off for every song.
            reply.transientFailure -> throw IOException("apple music http ${reply.code}")
            else -> null   // 404 and friends: that song / album is not in the catalogue
        }
    }

    private fun buildSearchTerm(q: CanvasQuery): String {
        return if (q.album.isNotBlank() && !q.album.equals(q.title, ignoreCase = true)) {
            "${q.artist} ${q.title} ${q.album}"
        } else {
            "${q.artist} ${q.title}"
        }.trim()
    }

    private fun isBlacklisted(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return BLACKLIST.any { lower.contains(it) }
    }

    companion object {
        private val SCRIPT_PATH = Regex("""/assets/index[^"'\s<>]*\.js""")
        private val JWT_SHAPE = Regex("""eyJ[A-Za-z0-9_-]{8,}\.eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{20,}""")
        private val EXP_FIELD = Regex(""""exp"\s*:\s*(\d+)""")

        /**
         * The web player's token inside a JavaScript bundle: any JWT whose payload says it was issued by `AMPWebPlay`
         * and is still valid (5 min margin); the one that lasts longest wins. Header order does not matter (the old
         * search only accepted headers that start with `alg`, but Apple also ships `typ`-first ones).
         */
        internal fun findWebPlayerJwt(script: String, nowSec: Long): String? =
            JWT_SHAPE.findAll(script).mapNotNull { m ->
                val payload = decodeBase64Url(m.value.split('.')[1]) ?: return@mapNotNull null
                if ("AMPWebPlay" !in payload) return@mapNotNull null
                val exp = EXP_FIELD.find(payload)?.groupValues?.get(1)?.toLongOrNull() ?: return@mapNotNull null
                if (exp <= nowSec + 300L) null else m.value to exp
            }.maxByOrNull { it.second }?.first

        /** Base64url (no padding needed) to text; no Android classes, so it also runs in plain unit tests. */
        internal fun decodeBase64Url(s: String): String? {
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
            val out = java.io.ByteArrayOutputStream()
            var acc = 0
            var bits = 0
            for (ch in s) {
                val v = alphabet.indexOf(ch)
                if (v < 0) return null
                acc = (acc shl 6) or v
                bits += 6
                if (bits >= 8) {
                    bits -= 8
                    out.write((acc shr bits) and 0xFF)
                }
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        }

        private const val AMP_BASE_URL = "https://amp-api.music.apple.com"
        private const val WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"

        /** Public read-only Apple Music Web Player JWT (from OpenTune / Vivi Music). */
        const val DEFAULT_APPLE_MUSIC_TOKEN =
            "eyJ0eXAiOiJKV1QiLCJhbGciOiJFUzI1NiIsImtpZCI6IldlYlBsYXlLaWQifQ" +
            ".eyJpc3MiOiJBTVBXZWJQbGF5IiwiaWF0IjoxNzgxMDMyODU1LCJleHAiOjE3ODQw" +
            "NTY4NTUsInJvb3RfaHR0cHNfb3JpZ2luIjpbImFwcGxlLmNvbSJdfQ" +
            ".fiMFcJWkfSlxKP9NVA0UW9CbItD1Rge0SISuepz203XcpU762OqdCpU9M-YkmtKkjRmaIWtjsfGgqZPrlMonpA"

        private val BLACKLIST = listOf(
            "playlist", "set list", "essentials", "dj mix", "mixed",
            "apple music", "today's hits", "session"
        )
    }
}
