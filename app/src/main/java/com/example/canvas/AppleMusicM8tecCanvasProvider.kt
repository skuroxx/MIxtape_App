package com.example.canvas

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException

/**
 * Apple Music animated motion artwork provider using the apple-music-animated-artworks service (from OpenTune).
 * API: https://artwork.m8tec.top/api/v1/
 */
class AppleMusicM8tecCanvasProvider(
    private val http: OkHttpClient
) : CanvasProvider {

    override val name = "apple_artwork"

    override suspend fun fetch(query: CanvasQuery): Result<CanvasCandidate?> = suspendRunCatching {
        val url = "$API_BASE_URL/artwork/search".toHttpUrl().newBuilder()
            .addQueryParameter("artist", query.artist)
            .addQueryParameter("album", query.album.ifBlank { query.title })
            .addQueryParameter("title", query.title)
            .build()

        val reply = http.exec(
            Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .header("Accept", "application/json")
                .build()
        )
        // an outage / rate limit is a failure, not "no artwork" (that would be cached as "none")
        if (reply.transientFailure) throw IOException("artwork service http ${reply.code}")
        if (!reply.ok) return@suspendRunCatching null

        val json = runCatching { JSONObject(reply.text) }.getOrNull() ?: return@suspendRunCatching null
        parseArtworkResponse(json, query)
    }

    private fun parseArtworkResponse(root: JSONObject, query: CanvasQuery): CanvasCandidate? {
        val json = root.optJSONObject("data") ?: root

        // A reply that does not say which release it is cannot be checked, so it is not used (filling the gaps with the
        // playing song's own names made every reply "match").
        val artist = json.optString("artistName").ifBlank { json.optString("artist") }.takeIf { it.isNotBlank() } ?: return null
        val album = json.optString("albumName").ifBlank { json.optString("album") }
            .ifBlank { json.optString("name") }.takeIf { it.isNotBlank() } ?: return null
        if (!CanvasValidator.albumMatches(query.album.ifBlank { query.title }, album)) return null

        val tallUrl = json.optString("tallUrl").takeIf { it.startsWith("https://") }
            ?: json.optString("verticalUrl").takeIf { it.startsWith("https://") }
            ?: json.optString("tall").takeIf { it.startsWith("https://") }
            ?: json.optString("animatedTallUrl").takeIf { it.startsWith("https://") }
            ?: json.optString("tallVideoUrl").takeIf { it.startsWith("https://") }

        val standardUrl = json.optString("url").takeIf { it.startsWith("https://") }
            ?: json.optString("hlsUrl").takeIf { it.startsWith("https://") }
            ?: json.optString("videoUrl").takeIf { it.startsWith("https://") }
            ?: json.optString("animatedUrl").takeIf { it.startsWith("https://") }
            ?: json.optString("m3u8Url").takeIf { it.startsWith("https://") }

        val videoUrl = tallUrl ?: standardUrl ?: return null
        val aspect = if (tallUrl != null) 0.75f else 1f

        return CanvasCandidate(
            artwork = CanvasArtwork(videoUrl, aspect, source = this.name),
            title = null,
            artist = artist,
            album = album
        )
    }

    companion object {
        private const val API_BASE_URL = "https://artwork.m8tec.top/api/v1"
    }
}
