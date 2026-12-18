package com.example.canvas

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Resolves high-definition album cover art from Deezer's public API matched to [targetSizePx]
 * (`cover_big` 500x500 for smaller/low-RAM targets, `cover_xl` 1000x1000 for standard Now Playing).
 */
class DeezerHdArtworkProvider(
    private val http: OkHttpClient,
    private val targetSizePx: Int = 1080
) : HdArtworkProvider {

    override val name = "deezer_hd"

    override suspend fun fetch(query: CanvasQuery, fallbackUrl: String): Result<String?> = suspendRunCatching {
        val q = "${query.artist} ${query.title}".trim()
        val url = "https://api.deezer.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("limit", "5")
            .build()

        val reply = http.exec(
            Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .header("Accept", "application/json")
                .build()
        )
        if (!reply.ok) return@suspendRunCatching null

        val json = runCatching { JSONObject(reply.text) }.getOrNull() ?: return@suspendRunCatching null
        val data = json.optJSONArray("data") ?: return@suspendRunCatching null

        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val title = item.optString("title")
            val artistName = item.optJSONObject("artist")?.optString("name").orEmpty()
            val album = item.optJSONObject("album") ?: continue

            if (!CanvasValidator.artistMatches(query.artist, artistName)) continue
            if (!CanvasValidator.titleMatches(query.title, title)) continue

            val cover = if (targetSizePx <= 600) {
                album.optString("cover_big").takeIf { it.startsWith("https://") }
                    ?: album.optString("cover_medium").takeIf { it.startsWith("https://") }
                    ?: album.optString("cover_xl").takeIf { it.startsWith("https://") }
            } else {
                album.optString("cover_xl").takeIf { it.startsWith("https://") }
                    ?: album.optString("cover_big").takeIf { it.startsWith("https://") }
            }
            if (cover != null) return@suspendRunCatching cover
        }
        null
    }
}
