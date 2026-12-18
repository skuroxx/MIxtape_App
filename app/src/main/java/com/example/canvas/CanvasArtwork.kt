package com.example.canvas

import androidx.compose.runtime.Immutable
import com.example.data.model.TrackItem

/** A resolved looping video for a track. [source] is "apple", "tidal" or "spotify" (for logs only; never shown). */
@Immutable
data class CanvasArtwork(
    val videoUrl: String,
    /** width / height. 0.5625 = 9:16 portrait, 1 = square. */
    val aspectRatio: Float,
    val source: String
)

/** What we know about the song we want a Canvas for. */
data class CanvasQuery(
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSeconds: Int = 0
)

fun TrackItem.toCanvasQuery() = CanvasQuery(title, artist, album, durationSeconds)

/**
 * What a provider found, together with the metadata of the catalogue entry it came from, so the resolver can
 * check that it really is the same song before accepting it. A null field means the source could not tell.
 */
data class CanvasCandidate(
    val artwork: CanvasArtwork,
    val title: String?,
    val artist: String?,
    val album: String?
)

/** One source of motion artwork. Returns Result.success(null) for "no video for this song / not configured". */
interface CanvasProvider {
    val name: String
    /** Longer than the default for sources whose lookup makes several sequential calls (Spotify). null = default. */
    val timeoutMs: Long? get() = null
    suspend fun fetch(query: CanvasQuery): Result<CanvasCandidate?>
}
