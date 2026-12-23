package com.example.data.playlist

import com.example.data.innertube.InnerTubeRepository
import com.example.data.model.BrowseItemType
import com.example.data.model.TrackItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

data class ImportedPlaylistResult(
    val title: String,
    val description: String = "",
    val thumbnailUrl: String = "",
    val tracks: List<TrackItem>,
    val source: String,
    /** The playlist's id on [source] (blank if unknown): importing it again updates the saved copy. */
    val sourceId: String = ""
)

class PlaylistImportService(
    private val repository: InnerTubeRepository
) {
    private val httpClient = com.example.net.NetworkResilience.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun importPlaylist(url: String): Result<ImportedPlaylistResult> = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        when {
            trimmed.contains("youtube.com") || trimmed.contains("youtu.be") || trimmed.startsWith("VL") || trimmed.startsWith("PL") -> {
                importYouTubePlaylist(trimmed)
            }
            trimmed.contains("spotify.com") || trimmed.startsWith("spotify:playlist:") -> {
                importSpotifyPlaylist(trimmed)
            }
            else -> {
                Result.failure(IllegalArgumentException("Unsupported link. Please enter a valid Spotify or YouTube Music playlist link."))
            }
        }
    }

    private suspend fun importYouTubePlaylist(url: String): Result<ImportedPlaylistResult> {
        val listId = extractYouTubeListId(url)
            ?: return Result.failure(IllegalArgumentException("Couldn't find a playlist in that YouTube link."))

        val browseId = if (listId.startsWith("VL")) listId else "VL$listId"
        val detailResult = repository.fetchCollectionDetail(browseId, BrowseItemType.PLAYLIST)

        return detailResult.map { detail ->
            ImportedPlaylistResult(
                title = detail.title,
                description = detail.description,
                thumbnailUrl = detail.thumbnailUrl,
                tracks = detail.tracks.distinctBy { it.videoId },
                source = "YouTube Music",
                sourceId = browseId.removePrefix("VL")
            )
        }
    }

    private suspend fun importSpotifyPlaylist(url: String): Result<ImportedPlaylistResult> {
        val playlistId = extractSpotifyPlaylistId(url)
            ?: return Result.failure(IllegalArgumentException("Couldn't find a playlist in that Spotify link."))

        val embedUrl = "https://open.spotify.com/embed/playlist/$playlistId"
        val request = Request.Builder()
            .url(embedUrl)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            .build()

        val response = runCatching { httpClient.newCall(request).execute() }.getOrNull()
            ?: return Result.failure(IllegalStateException("Couldn't connect to Spotify right now."))

        val html = response.body?.string().orEmpty()
        if (html.isBlank()) {
            return Result.failure(IllegalStateException("Couldn't read that Spotify playlist."))
        }

        // Parse Next.js __NEXT_DATA__ JSON script or regex extract title and tracks
        val nextDataPattern = Pattern.compile("<script id=\"__NEXT_DATA__\" type=\"application/json\">(.*?)</script>")
        val matcher = nextDataPattern.matcher(html)

        val trackQueries = mutableListOf<Pair<String, String>>() // (Title, Artist)
        var playlistTitle = "Imported Spotify Playlist"

        if (matcher.find()) {
            val jsonText = matcher.group(1).orEmpty()
            runCatching {
                val root = JSONObject(jsonText)
                val props = root.getJSONObject("props")
                val pageProps = props.getJSONObject("pageProps")
                val state = pageProps.getJSONObject("state")
                val data = state.getJSONObject("data")
                val entity = data.getJSONObject("entity")
                playlistTitle = entity.optString("title", playlistTitle)

                val trackList = entity.optJSONArray("trackList")
                if (trackList != null) {
                    for (i in 0 until trackList.length()) {
                        val item = trackList.getJSONObject(i)
                        val title = item.optString("title")
                        val subtitle = item.optString("subtitle")
                        if (title.isNotBlank()) {
                            trackQueries.add(title to subtitle)
                        }
                    }
                }
            }
        }

        // Fallback simple regex extraction if JSON was absent or empty
        if (trackQueries.isEmpty()) {
            val titleMatcher = Pattern.compile("<title>(.*?)</title>").matcher(html)
            if (titleMatcher.find()) {
                playlistTitle = titleMatcher.group(1)?.replace("| Spotify", "")?.trim() ?: playlistTitle
            }
        }

        if (trackQueries.isEmpty()) {
            return Result.failure(IllegalStateException("Could not find tracks in Spotify playlist. Please ensure it is a public playlist."))
        }

        // Resolve top matches on YouTube Music
        val resolvedTracks = mutableListOf<TrackItem>()
        for ((title, artist) in trackQueries.take(30)) {
            val query = "$title $artist".trim()
            val searchResult = repository.search(query).getOrNull()
            val matchedTrack = searchResult?.songs?.firstOrNull()
            if (matchedTrack != null) {
                resolvedTracks.add(
                    matchedTrack.copy(
                        title = title,
                        artist = artist.ifBlank { matchedTrack.artist }
                    )
                )
            }
        }

        // two entries can resolve to the same YouTube Music song: keep it once
        val uniqueTracks = resolvedTracks.distinctBy { it.videoId }
        if (uniqueTracks.isEmpty()) {
            return Result.failure(IllegalStateException("Couldn't find matching songs for this playlist."))
        }

        return Result.success(
            ImportedPlaylistResult(
                title = playlistTitle,
                description = "Imported from Spotify (${uniqueTracks.size} tracks)",
                thumbnailUrl = uniqueTracks.firstOrNull()?.thumbnailUrl.orEmpty(),
                tracks = uniqueTracks,
                source = "Spotify",
                sourceId = playlistId
            )
        )
    }

    private fun extractYouTubeListId(url: String): String? {
        val pattern = Pattern.compile("(?:list=|/playlist/)([a-zA-Z0-9_-]+)")
        val matcher = pattern.matcher(url)
        return if (matcher.find()) matcher.group(1) else null
    }

    private fun extractSpotifyPlaylistId(url: String): String? {
        val pattern = Pattern.compile("(?:playlist/|playlist:)([a-zA-Z0-9]+)")
        val matcher = pattern.matcher(url)
        return if (matcher.find()) matcher.group(1) else null
    }
}
