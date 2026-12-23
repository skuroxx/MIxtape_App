package com.example.canvas

import org.json.JSONObject

/**
 * The web player's current way of asking for a track's Canvas: the persisted GraphQL query `canvas` on Pathfinder v2,
 * which replaced the old `canvaz-cache` protobuf endpoint. The query is named by a hash that changes when Spotify
 * rebuilds the web player, so the live one can be read from its scripts.
 */
internal object SpotifyCanvasQuery {
    const val ENDPOINT = "https://api-partner.spotify.com/pathfinder/v2/query"

    /** Last known good hash (2026). Used until, and unless, a newer one is found in the web player. */
    const val KNOWN_HASH = "575138ab27cd5c1b3e54da54d0a7cc8d85485402de26340c2145f0f6bb5e7a9f"

    fun body(trackUri: String, hash: String): String = JSONObject()
        .put("operationName", "canvas")
        .put("variables", JSONObject().put("trackUri", trackUri))
        .put("extensions", JSONObject().put("persistedQuery", JSONObject().put("version", 1).put("sha256Hash", hash)))
        .toString()

    sealed interface Answer {
        data class Found(val url: String) : Answer
        /** Spotify answered: this track has no video canvas. */
        data object None : Answer
        /** The query itself did not work (stale hash, unexpected shape). */
        data object Failed : Answer
    }

    fun parse(text: String): Answer {
        val data = runCatching { JSONObject(text).optJSONObject("data") }.getOrNull() ?: return Answer.Failed
        val track = data.optJSONObject("trackUnion") ?: return Answer.Failed
        val url = track.optJSONObject("canvas")?.optString("url").orEmpty()
        val isVideo = url.startsWith("https://") && url.substringBefore('?').endsWith(".mp4", ignoreCase = true)
        return if (isVideo) Answer.Found(url) else Answer.None
    }

    private val DECLARATION = Regex("""["']canvas["']\s*,\s*["']query["']\s*,\s*["']([0-9a-f]{64})["']""")
    private val SCRIPT = Regex("""https://open\.spotifycdn\.com/cdn/build/web-player/[A-Za-z0-9._~-]+\.js""")

    fun hashIn(script: String): String? = DECLARATION.find(script)?.groupValues?.get(1)
    fun scripts(html: String): List<String> = SCRIPT.findAll(html).map { it.value }.distinct().toList()
}
