package com.example.canvas

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Resolves high-definition album cover art from Tidal's catalog matched to [targetSizePx]
 * (640x640 for constrained/list targets, 1080x1080 for Now Playing).
 */
class TidalHdArtworkProvider(
    private val http: OkHttpClient,
    private val apiToken: () -> String? = { null },
    private val targetSizePx: Int = 1080
) : HdArtworkProvider {

    override val name = "tidal_hd"
    private val tidalImageSize: Int = when {
        targetSizePx <= 480 -> 480
        targetSizePx <= 640 -> 640
        targetSizePx <= 750 -> 750
        targetSizePx <= 1080 -> 1080
        else -> 1280
    }

    override suspend fun fetch(query: CanvasQuery, fallbackUrl: String): Result<String?> = suspendRunCatching {
        val token = apiToken()?.takeIf { it.isNotBlank() } ?: TidalCanvasProvider.DEFAULT_TIDAL_TOKEN
        val q = "${query.artist} ${query.title}".trim()
        val url = "https://api.tidal.com/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", q)
            .addQueryParameter("types", "TRACKS")
            .addQueryParameter("limit", "5")
            .addQueryParameter("countryCode", "US")
            .build()

        val reply = http.exec(
            Request.Builder()
                .url(url)
                .header("X-Tidal-Token", token)
                .build()
        )
        if (!reply.ok) return@suspendRunCatching null

        val json = runCatching { JSONObject(reply.text) }.getOrNull() ?: return@suspendRunCatching null
        val items = json.optJSONArray("items")
            ?: json.optJSONObject("tracks")?.optJSONArray("items")
            ?: return@suspendRunCatching null

        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val title = item.optString("title")
            val artists = item.optJSONArray("artists")
            val artist = if (artists != null && artists.length() > 0) {
                (0 until artists.length()).joinToString(", ") { artists.getJSONObject(it).optString("name") }
            } else {
                item.optJSONObject("artist")?.optString("name").orEmpty()
            }

            if (!CanvasValidator.artistMatches(query.artist, artist)) continue
            if (!CanvasValidator.titleMatches(query.title, title)) continue

            val album = item.optJSONObject("album")
            val coverId = album?.optString("cover")?.takeIf { it.isNotBlank() }
                ?: item.optString("cover").takeIf { it.isNotBlank() }

            if (coverId != null) {
                return@suspendRunCatching buildTidalCoverUrl(coverId, tidalImageSize)
            }
        }
        null
    }

    private fun buildTidalCoverUrl(uuid: String, size: Int): String {
        val clean = uuid.replace("-", "/")
        return "https://resources.tidal.com/images/$clean/${size}x${size}.jpg"
    }
}
