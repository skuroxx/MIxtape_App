package com.example.canvas

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale

/**
 * Tidal "video cover" (looping MP4 album artwork).
 *
 * Uses Tidal's public embed player token (`vNVdglQOjFJJGG2U` from OpenTune) by default so no user
 * subscription or API key configuration is required.
 *
 * Tidal catalogues expose motion artwork as a `videoCover` UUID on the album.
 * The high-definition 1280x1280 MP4 video loop lives at:
 * `https://resources.tidal.com/videos/<uuid parts with / instead of ->/1280x1280.mp4`
 */
class TidalCanvasProvider(
    private val http: OkHttpClient,
    private val apiToken: () -> String? = { null },
    private val countryCode: () -> String = {
        val country = Locale.getDefault().country
        if (country.length == 2) country.uppercase(Locale.ROOT) else "US"
    },
    private val videoSize: String = "1280x1280"
) : CanvasProvider {

    override val name = "tidal"

    override suspend fun fetch(query: CanvasQuery): Result<CanvasCandidate?> = suspendRunCatching {
        val token = apiToken()?.takeIf { it.isNotBlank() } ?: DEFAULT_TIDAL_TOKEN
        val cc = countryCode()

        val searchQuery = if (query.album.isNotBlank() && !query.album.equals(query.title, ignoreCase = true)) {
            "${query.artist} ${query.title} ${query.album}"
        } else {
            "${query.artist} ${query.title}"
        }.trim()

        val url = "$BASE_URL/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", searchQuery)
            .addQueryParameter("types", "TRACKS")
            .addQueryParameter("limit", "10")
            .addQueryParameter("countryCode", cc)
            .build()

        val responseJson = get(url, token) ?: return@suspendRunCatching null
        val items = findItemsArray(responseJson) ?: return@suspendRunCatching null

        data class Hit(val title: String, val artist: String, val albumId: String, val album: String, val cover: String, val score: Float)
        val hits = (0 until items.length()).mapNotNull { i ->
            val t = items.optJSONObject(i) ?: return@mapNotNull null
            val title = t.optString("title")
            val artists = t.optJSONArray("artists")
            val artist = if (artists != null && artists.length() > 0) {
                (0 until artists.length()).joinToString(", ") { artists.getJSONObject(it).optString("name") }
            } else {
                t.optJSONObject("artist")?.optString("name").orEmpty()
            }
            val album = t.optJSONObject("album") ?: return@mapNotNull null

            if (!CanvasValidator.titleMatches(query.title, title) || !CanvasValidator.artistMatches(query.artist, artist)) {
                return@mapNotNull null
            }

            val albumTitle = album.optString("title")
            val albumScore = if (query.album.isBlank()) 0.5f
            else MetadataNormalizer.similarity(MetadataNormalizer.album(query.album), MetadataNormalizer.album(albumTitle))
            Hit(title, artist, album.optString("id"), albumTitle, album.optString("videoCover").takeUnless { album.isNull("videoCover") } ?: "", albumScore)
        }.sortedByDescending { it.score }

        // another release of the song has a different cover: with a known album, only that album counts
        for (hit in hits.filter { query.album.isBlank() || it.score >= CanvasValidator.ALBUM_MIN }.take(3)) {
            var cover = hit.cover
            if (cover.isBlank() && hit.albumId.isNotBlank()) {
                // Track objects do not always carry videoCover directly; query the album once
                val albumUrl = "$BASE_URL/albums/${hit.albumId}".toHttpUrl().newBuilder()
                    .addQueryParameter("countryCode", cc).build()
                val a = get(albumUrl, token)
                cover = if (a == null || a.isNull("videoCover")) "" else a.optString("videoCover")
            }
            if (cover.isBlank()) continue

            val formattedUrl = formatVideoUrl(cover, videoSize) ?: continue
            return@suspendRunCatching CanvasCandidate(CanvasArtwork(formattedUrl, 1f, name), hit.title, hit.artist, hit.album)
        }
        null
    }

    private fun findItemsArray(root: JSONObject): org.json.JSONArray? {
        // Direct "items"
        root.optJSONArray("items")?.let { return it }
        // "tracks.items"
        root.optJSONObject("tracks")?.optJSONArray("items")?.let { return it }
        return null
    }

    private fun formatVideoUrl(coverId: String, size: String): String? {
        val parts = coverId.split("-")
        return if (parts.size == 5) {
            "https://resources.tidal.com/videos/${parts[0]}/${parts[1]}/${parts[2]}/${parts[3]}/${parts[4]}/$size.mp4"
        } else if (coverId.isNotBlank()) {
            "https://resources.tidal.com/videos/${coverId.replace('-', '/')}/$size.mp4"
        } else {
            null
        }
    }

    private suspend fun get(url: okhttp3.HttpUrl, token: String): JSONObject? {
        val reply = http.exec(
            Request.Builder()
                .url(url)
                .header("X-Tidal-Token", token)
                .build()
        )
        return if (reply.ok) runCatching { JSONObject(reply.text) }.getOrNull() else null
    }

    companion object {
        private const val BASE_URL = "https://api.tidal.com/v1"

        /** Public Tidal Embed API token from OpenTune. */
        const val DEFAULT_TIDAL_TOKEN = "vNVdglQOjFJJGG2U"
    }
}
