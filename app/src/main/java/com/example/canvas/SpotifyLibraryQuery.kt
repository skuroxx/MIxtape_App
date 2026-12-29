package com.example.canvas

import org.json.JSONArray
import org.json.JSONObject

/** Songs read from a Spotify list. [complete] is false when the read stopped early (rate limit, network, cap). */
data class SpotifyTrackList(
    val name: String,
    /** Title to first artist, in Spotify's order. */
    val tracks: List<Pair<String, String>>,
    val complete: Boolean
)

/**
 * The web player's own library queries on Pathfinder. Spotify answers web-player tokens on the public
 * `api.spotify.com` library endpoints with HTTP 429, so the library is read the way the web player reads it.
 * Each query is named by a hash that changes when Spotify rebuilds the player: [hashIn] reads the live one.
 */
internal object SpotifyLibraryQuery {
    const val LIKED = "fetchLibraryTracks"
    const val PLAYLIST = "fetchPlaylist"
    const val LIBRARY = "libraryV3"

    /** Last known good hashes (December 2026), used until a newer one is found in the web player. */
    val KNOWN_HASHES = mapOf(
        LIKED to "087278b20b743578a6262c2b0b4bcd20d879c503cc359a2285baf083ef944240",
        PLAYLIST to "5c94045b048151be305a86df3e5c339309cbe07082e2f7975dbf14b055b06e6b",
        LIBRARY to "83c39c86ce0bd2f045ba068154ef1bf7a75483951fa1c7f1bf28a77b9540f38c"
    )

    /** The version the web player page announces, from its base64 `appServerConfig` block. */
    fun clientVersionIn(page: String): String? {
        val encoded = Regex("""<script id="appServerConfig" type="text/plain">([^<]+)</script>""")
            .find(page)?.groupValues?.get(1)?.trim() ?: return null
        return runCatching {
            JSONObject(String(java.util.Base64.getDecoder().decode(encoded))).optString("clientVersion")
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun hashIn(script: String, operation: String): String? =
        Regex("[\"']$operation[\"']\\s*,\\s*[\"']query[\"']\\s*,\\s*[\"']([0-9a-f]{64})[\"']")
            .find(script)?.groupValues?.get(1)

    fun body(operation: String, hash: String, variables: JSONObject): String = JSONObject()
        .put("operationName", operation)
        .put("variables", variables)
        .put("extensions", JSONObject().put("persistedQuery", JSONObject().put("version", 1).put("sha256Hash", hash)))
        .toString()

    fun likedVariables(offset: Int, limit: Int): JSONObject =
        JSONObject().put("offset", offset).put("limit", limit)

    fun playlistVariables(id: String, offset: Int, limit: Int): JSONObject = JSONObject()
        .put("uri", "spotify:playlist:$id").put("offset", offset).put("limit", limit)
        .put("enableWatchFeedEntrypoint", false)
        .put("includeEpisodeContentRatingsV2", false).put("locale", "")

    fun libraryVariables(offset: Int, limit: Int): JSONObject = JSONObject()
        .put("filters", JSONArray().put("Playlists"))
        .put("order", JSONObject.NULL)
        .put("textFilter", "")
        .put("features", JSONArray().put("LIKED_SONGS").put("YOUR_EPISODES_V2"))
        .put("offset", offset).put("limit", limit)
        .put("flatten", true)              // playlists inside folders too
        .put("folderUri", JSONObject.NULL)
        .put("expandedFolders", JSONArray())
        .put("withCuration", false)
        .put("includeFoldersWhenFlattening", false)

    /** [rows] is the number of entries Spotify returned (including ones that are not songs), for paging. */
    data class Page<T>(val name: String, val total: Int, val rows: Int, val items: List<T>)

    fun likedPage(json: JSONObject): Page<Pair<String, String>>? {
        val tracks = json.optJSONObject("data")?.optJSONObject("me")?.optJSONObject("library")
            ?.optJSONObject("tracks") ?: return null
        val items = tracks.optJSONArray("items") ?: return null
        return Page("", tracks.optInt("totalCount"), items.length(), items.objects().mapNotNull {
            song(it.optJSONObject("track")?.optJSONObject("data"))
        })
    }

    fun playlistPage(json: JSONObject): Page<Pair<String, String>>? {
        val playlist = json.optJSONObject("data")?.optJSONObject("playlistV2") ?: return null
        val content = playlist.optJSONObject("content") ?: return null
        val items = content.optJSONArray("items") ?: return null
        return Page(playlist.optString("name"), content.optInt("totalCount"), items.length(), items.objects().mapNotNull {
            song(it.optJSONObject("itemV2")?.optJSONObject("data"))
        })
    }

    /** Playlists as name to id. Liked Songs, episodes and folders are skipped. */
    fun libraryPage(json: JSONObject): Page<Pair<String, String>>? {
        val library = json.optJSONObject("data")?.optJSONObject("me")?.optJSONObject("libraryV3") ?: return null
        val items = library.optJSONArray("items") ?: return null
        return Page("", library.optInt("totalCount"), items.length(), items.objects().mapNotNull { row ->
            val item = row.optJSONObject("item") ?: return@mapNotNull null
            val data = item.optJSONObject("data") ?: return@mapNotNull null
            val uri = data.optString("uri").ifBlank { item.optString("_uri") }
            val name = data.optString("name")
            if (name.isBlank() || !uri.startsWith("spotify:playlist:")) null
            else name to uri.substringAfterLast(':')
        })
    }

    private fun song(data: JSONObject?): Pair<String, String>? {
        val title = data?.optString("name").orEmpty()
        if (title.isBlank()) return null
        val artist = data?.optJSONObject("artists")?.optJSONArray("items")?.optJSONObject(0)
            ?.optJSONObject("profile")?.optString("name").orEmpty()
        // an episode has a name but no artists
        return if (artist.isBlank()) null else title to artist
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
}
