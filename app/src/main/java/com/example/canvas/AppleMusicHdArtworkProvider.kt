package com.example.canvas

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Resolves high-definition album art from Apple Music / iTunes matched to [targetSizePx]
 * (default 1080x1080 for Now Playing, avoiding unnecessary 3000x3000 bitmap downloads).
 */
class AppleMusicHdArtworkProvider(
    private val http: OkHttpClient,
    private val targetSizePx: Int = 1080
) : HdArtworkProvider {

    override val name = "apple_hd"
    private val safeTargetPx = targetSizePx.coerceIn(300, 2048)
    private val appleSizeRegex = Regex("""\d+x\d+bb\.\w+""")

    override suspend fun fetch(query: CanvasQuery, fallbackUrl: String): Result<String?> = suspendRunCatching {
        // 1. iTunes Catalog Search (3000x3000bb.jpg)
        val itunesArt = fetchFromItunes(query)
        if (itunesArt != null) return@suspendRunCatching itunesArt

        // 2. M8tec Apple Music Animated/Static Artwork API
        fetchFromM8tec(query)
    }

    private suspend fun fetchFromItunes(query: CanvasQuery): String? {
        val searchTerm = "${query.artist} ${query.title}".trim()
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", searchTerm)
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", "15")
            .build()

        val reply = http.exec(
            Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .header("Accept", "application/json")
                .build()
        )
        if (!reply.ok) return null

        val json = runCatching { JSONObject(reply.text) }.getOrNull() ?: return null
        val results = json.optJSONArray("results") ?: return null

        // The same song is often on a single, an album and a compilation, each with a different cover. Take the
        // release whose album matches the playing track; only if none does, fall back to the first song match.
        var firstMatch: String? = null
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            if (!CanvasValidator.artistMatches(query.artist, item.optString("artistName"))) continue
            if (!CanvasValidator.titleMatches(query.title, item.optString("trackName"))) continue

            val rawUrl = item.optString("artworkUrl100")
            if (rawUrl.isBlank()) continue
            // Request dimensions matched to target container rather than 3000x3000 raw masters
            val sizedUrl = appleSizeRegex.replace(rawUrl, "${safeTargetPx}x${safeTargetPx}bb.jpg")

            val albumOk = query.album.isBlank() ||
                CanvasValidator.albumMatches(query.album, item.optString("collectionName"))
            if (albumOk) return sizedUrl
            if (firstMatch == null) firstMatch = sizedUrl
        }
        // An album that never matched means another release: only accept it when the track has no album to compare
        return if (query.album.isBlank()) firstMatch else null
    }

    private suspend fun fetchFromM8tec(query: CanvasQuery): String? {
        val url = "https://artwork.m8tec.top/api/artwork".toHttpUrl().newBuilder()
            .addQueryParameter("artist", query.artist)
            .addQueryParameter("track", query.title)
            .addQueryParameter("album", query.album)
            .build()

        val reply = http.exec(
            Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .build()
        )
        if (!reply.ok) return null

        val json = runCatching { JSONObject(reply.text) }.getOrNull() ?: return null
        val raw = json.optString("artwork_url").takeIf { it.startsWith("https://") } ?: return null
        return appleSizeRegex.replace(raw, "${safeTargetPx}x${safeTargetPx}bb.jpg")
    }
}
