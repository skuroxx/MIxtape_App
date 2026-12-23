package com.example.data.model

import androidx.compose.runtime.Immutable
import com.example.data.local.CachedTrackEntity

@Immutable
data class TrackItem(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val thumbnailUrl: String = "",
    val durationSeconds: Int = 0,
    val artistBrowseId: String? = null,
    val albumBrowseId: String? = null,
    val isExplicit: Boolean = false
)

enum class BrowseItemType {
    SONG,
    ALBUM,
    PLAYLIST,
    ARTIST
}

@Immutable
data class BrowseCard(
    val id: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String,
    val type: BrowseItemType,
    val durationSeconds: Int = 0,
    val params: String? = null,
    val isExplicit: Boolean = false
) {
    fun toTrackItem(): TrackItem = TrackItem(
        videoId = id,
        title = title,
        artist = subtitle,
        thumbnailUrl = thumbnailUrl,
        durationSeconds = durationSeconds,
        isExplicit = isExplicit
    )
}

@Immutable
data class HomeShelf(
    val title: String,
    val subtitle: String = "",
    val items: List<BrowseCard>
)

@Immutable
data class MoodFilter(
    val label: String,
    val query: String,
    val browseId: String? = null,
    val params: String? = null
)

@Immutable
data class BrowseCollectionDetail(
    val id: String,
    val title: String,
    val subtitle: String,
    val description: String = "",
    val thumbnailUrl: String = "",
    val type: BrowseItemType,
    val tracks: List<TrackItem>,
    val relatedShelves: List<HomeShelf> = emptyList()
)

@Immutable
data class SearchResultsBundle(
    val songs: List<TrackItem> = emptyList(),
    val albums: List<BrowseCard> = emptyList(),
    val artists: List<BrowseCard> = emptyList(),
    val playlists: List<BrowseCard> = emptyList()
) {
    val isEmpty: Boolean
        get() = songs.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()
}

@Immutable
sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Immutable
sealed interface LyricsState {
    data object Idle : LyricsState
    data object Loading : LyricsState
    data class Loaded(
        val text: String,
        val source: String = "InnerTubeX",
        val synced: com.example.lyrics.model.SyncedLyrics? = null
    ) : LyricsState
    data object Unavailable : LyricsState
}

enum class RepeatModeState {
    OFF,
    ALL,
    ONE
}

@Immutable
sealed interface PlaybackTransitionState {
    data object Idle : PlaybackTransitionState

    /** Next track is preparing on standby while the outgoing track keeps playing cleanly. */
    data class Preparing(
        val outgoingTrackId: String,
        val incomingTrackId: String
    ) : PlaybackTransitionState

    /** Playback handoff has committed to [incomingTrack]; [outgoingTrack] is fading out. */
    data class Crossfading(
        val outgoingTrack: TrackItem,
        val incomingTrack: TrackItem
    ) : PlaybackTransitionState
}

@Immutable
data class PlaybackState(
    val currentTrack: TrackItem? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val queue: List<TrackItem> = emptyList(),
    val currentIndex: Int = -1,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatModeState = RepeatModeState.OFF,
    val activeFormatBadge: String = "",
    val audioBitrateKbps: Int = 0,
    val audioSampleRateHz: Int = 0,
    val transitionState: PlaybackTransitionState = PlaybackTransitionState.Idle,
    /** Why autoplay queued a song (videoId -> "Because you played ..."). */
    val queueReasons: Map<String, String> = emptyMap(),
    val errorMessage: String? = null,
    /** Quiet, non-error progress note while playback recovers ("Retrying with another source…"). Shown only while buffering. */
    val statusMessage: String? = null,
    val lyricsState: LyricsState = LyricsState.Idle,
    /** Songs of the current queue that already played (matters for shuffle, where "after" has no meaning). */
    val playedQueueIds: Set<String> = emptySet(),
    /** Automatic retries are used up: the next retry should go to a different version of the song, not the same stream. */
    val canTryAlternate: Boolean = false
) {
    /**
     * What a music app shows as the queue: the song playing now, then only what is still to come.
     * Songs that already played are not listed (Previous still goes back to them). Each entry keeps its real
     * index in [queue] so selecting / removing it acts on the right song.
     */
    val upNext: List<IndexedValue<TrackItem>>
        get() = queue.withIndex().filter { (i, t) ->
            i == currentIndex || if (shuffleEnabled) t.videoId !in playedQueueIds else i > currentIndex
        }

    /** Number of songs still to come (the current one not counted). */
    val upcomingCount: Int get() = (upNext.size - 1).coerceAtLeast(0)
}

fun CachedTrackEntity.toTrackItem(): TrackItem = TrackItem(
    videoId = videoId,
    title = title,
    artist = artist,
    album = album,
    thumbnailUrl = thumbnailUrl,
    durationSeconds = durationSeconds,
    isExplicit = isExplicit
)
