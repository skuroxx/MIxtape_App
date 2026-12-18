package com.example.data.innertune

import com.example.data.model.TrackItem
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.WatchEndpoint
import com.zionhuang.innertube.models.YouTubeLocale
import com.zionhuang.innertube.models.response.PlayerResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Thin adapter over InnerTune's InnerTube client (`com.zionhuang.innertube`, vendored as `:innertune`).
 *
 * It sits NEXT TO the existing InnerTubeX client: InnerTubeX stays the primary path, and this is
 * used as an independent second source for search / suggestions / radio and as a playback fallback.
 * Every call returns a [Result] so callers can fall through to the next source.
 */
object InnerTuneApi {

    @Volatile
    private var configured = false

    private fun ensureConfigured() {
        if (configured) return
        synchronized(this) {
            if (configured) return
            com.zionhuang.innertube.InnerTubeNetwork.client = com.example.net.NetworkResilience.apiClient(25)
            val country = Locale.getDefault().country.ifBlank { "US" }
            YouTube.locale = YouTubeLocale(gl = country, hl = "en")
            configured = true
        }
    }

    suspend fun searchSuggestions(input: String): Result<List<String>> = call {
        YouTube.searchSuggestions(input).getOrThrow().queries
    }

    suspend fun searchSongs(query: String): Result<List<TrackItem>> = call {
        YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).getOrThrow()
            .items.filterIsInstance<SongItem>().map { it.toTrackItem() }
    }

    /** "Up next" radio for [videoId] (same `RDAMVM` playlist the app already uses). */
    suspend fun radio(videoId: String): Result<List<TrackItem>> = call {
        YouTube.next(WatchEndpoint(videoId = videoId, playlistId = "RDAMVM$videoId"))
            .getOrThrow().items.map { it.toTrackItem() }.filter { it.videoId != videoId }
    }

    /** InnerTune's player cascade (ANDROID_MUSIC when signed in -> IOS -> TVHTML5). Direct URLs, no cipher needed. */
    suspend fun player(videoId: String): Result<PlayerResponse> = call {
        YouTube.player(videoId).getOrThrow()
    }

    private suspend fun <T> call(block: suspend () -> T): Result<T> = withContext(Dispatchers.IO) {
        try {
            ensureConfigured()
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private fun SongItem.toTrackItem() = TrackItem(
        videoId = id,
        title = title,
        artist = com.example.audio.TrackMetadataFormatter.tidyArtist(artists.joinToString(", ") { it.name }),
        album = album?.name.orEmpty(),
        thumbnailUrl = thumbnail,
        durationSeconds = duration ?: 0,
        artistBrowseId = artists.firstOrNull()?.id,
        albumBrowseId = album?.id
    )
}
