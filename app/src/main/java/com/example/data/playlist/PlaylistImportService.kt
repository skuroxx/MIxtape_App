package com.example.data.playlist

import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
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
    val sourceId: String = "",
    /** False when only part of the list could be read: saving then keeps the songs already saved. */
    val complete: Boolean = true
)

class PlaylistImportService(
    private val repository: InnerTubeRepository
) {
    /** Set by the app: the songs of a playlist via the person's own Spotify session, or null. */
    var signedInTracks: suspend (String) -> com.example.canvas.SpotifyTrackList? = { null }

    /** Set by the app: a song an earlier sync already matched, so it is not searched for again. */
    var knownMatch: (title: String, artist: String) -> TrackItem? = { _, _ -> null }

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
            trimmed.contains("collection/tracks", ignoreCase = true) || trimmed.equals("spotify:collection:tracks", ignoreCase = true) -> {
                importSpotifyLikedSongs()
            }
            trimmed.contains("spotify.com") || trimmed.startsWith("spotify:playlist:") -> {
                importSpotifyPlaylist(trimmed)
            }
            else -> {
                Result.failure(IllegalArgumentException("Unsupported link. Please enter a valid Spotify or YouTube Music playlist link."))
            }
        }
    }

    private fun reason(): String =
        com.example.canvas.CanvasServices.spotifyLibraryError()?.let { ": $it." }
            ?: ". Check you are signed in to Spotify, then try again."

    private suspend fun importSpotifyLikedSongs(): Result<ImportedPlaylistResult> {
        val liked = signedInTracks("liked")
            ?: return Result.failure(IllegalStateException("Couldn't read your Spotify Liked Songs" + reason()))
        val (tracks, allSearched) = resolve(liked.tracks)
        if (tracks.isEmpty()) {
            return Result.failure(IllegalStateException("Couldn't find matching songs for your Spotify Liked Songs."))
        }
        return Result.success(
            ImportedPlaylistResult(
                title = "Spotify Liked Songs",
                description = "Synced from Spotify Liked Songs (${tracks.size} tracks)",
                thumbnailUrl = tracks.first().thumbnailUrl,
                tracks = tracks,
                source = "Spotify",
                sourceId = "liked",
                complete = liked.complete && allSearched
            )
        )
    }

    /**
     * Matches Spotify songs on YouTube Music, four at a time, keeping their order. The flag is false when a search
     * itself failed (not merely found nothing), so the caller knows songs may be missing for a temporary reason.
     */
    private suspend fun resolve(queries: List<Pair<String, String>>): Pair<List<TrackItem>, Boolean> {
        var allSearched = true
        val resolved = mutableListOf<TrackItem>()
        for (batch in queries.chunked(4)) {
            val outcomes = kotlinx.coroutines.coroutineScope {
                batch.map { (title, artist) ->
                    async {
                        knownMatch(title, artist)?.let { return@async it to true }
                        var result = repository.search("$title $artist".trim(), songsOnly = true)
                        if (result.isFailure) {
                            kotlinx.coroutines.delay(1_200)
                            result = repository.search("$title $artist".trim(), songsOnly = true)
                        }
                        val songs = result.getOrNull()?.songs.orEmpty()
                        val best = songs.firstOrNull {
                            com.example.canvas.SpotifyTrackMatch.sameSong(title, artist, it.title, it.artist)
                        // never another artist's song under this artist's name: better to leave it out
                        } ?: songs.firstOrNull { sharesArtistAndTitle(title, artist, it.title, it.artist) }
                        best?.copy(title = title, artist = artist.ifBlank { best.artist }) to result.isSuccess
                    }
                }.awaitAll()
            }
            outcomes.forEach { (track, searched) ->
                if (track != null) resolved += track
                if (!searched) allSearched = false
            }
        }
        // two entries can resolve to the same YouTube Music song: keep it once
        return resolved.distinctBy { it.videoId } to allSearched
    }

    /** A looser match than "same song" that still needs a common artist and a common title word. */
    private fun sharesArtistAndTitle(title: String, artist: String, candTitle: String, candArtist: String): Boolean {
        fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }.toSet()
        val sameArtist = artist.isBlank() || words(artist).intersect(words(candArtist)).isNotEmpty()
        return sameArtist && words(title).intersect(words(candTitle)).isNotEmpty()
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

        // Signed in: private playlists and lists longer than 100 songs work. Read once.
        val signedIn = signedInTracks(playlistId)
        var title = signedIn?.name.orEmpty()
        var queries = signedIn?.tracks.orEmpty()
        var complete = signedIn?.complete == true

        // The public embed page: signed out, or when the signed-in read failed or stopped early. It stops at 100.
        if (signedIn == null || !signedIn.complete || title.isBlank()) {
            val embed = readEmbed(playlistId)
            if (title.isBlank()) title = embed?.first.orEmpty()
            val public = embed?.second.orEmpty()
            if (public.size > queries.size) {
                queries = public
                complete = public.size < EMBED_LIMIT
            }
        }

        if (queries.isEmpty()) {
            return Result.failure(IllegalStateException("Couldn't read that Spotify playlist" + reason()))
        }

        val (tracks, allSearched) = resolve(queries)
        if (tracks.isEmpty()) {
            return Result.failure(IllegalStateException("Couldn't find matching songs for this playlist."))
        }

        return Result.success(
            ImportedPlaylistResult(
                title = title.ifBlank { "Imported Spotify Playlist" },
                description = "Imported from Spotify (${tracks.size} tracks)",
                thumbnailUrl = tracks.first().thumbnailUrl,
                tracks = tracks,
                source = "Spotify",
                sourceId = playlistId,
                complete = complete && allSearched
            )
        )
    }

    /** Title and songs from the public embed page, or null when it cannot be read. */
    private fun readEmbed(playlistId: String): Pair<String, List<Pair<String, String>>>? = runCatching {
        val request = Request.Builder()
            .url("https://open.spotify.com/embed/playlist/$playlistId")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            .build()
        val html = httpClient.newCall(request).execute().use { it.body.string() }
        val matcher = Pattern.compile("<script id=\"__NEXT_DATA__\" type=\"application/json\">(.*?)</script>").matcher(html)
        if (!matcher.find()) return@runCatching null
        val entity = JSONObject(matcher.group(1).orEmpty())
            .getJSONObject("props").getJSONObject("pageProps").getJSONObject("state")
            .getJSONObject("data").getJSONObject("entity")
        val list = entity.optJSONArray("trackList")
        val songs = (0 until (list?.length() ?: 0)).mapNotNull { i ->
            val item = list!!.getJSONObject(i)
            item.optString("title").takeIf { it.isNotBlank() }?.let { it to item.optString("subtitle") }
        }
        entity.optString("title") to songs
    }.getOrNull()

    private companion object {
        const val EMBED_LIMIT = 100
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
