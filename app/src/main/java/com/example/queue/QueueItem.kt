package com.example.queue

import androidx.compose.runtime.Immutable
import com.example.data.model.TrackItem
import kotlinx.serialization.Serializable
import java.util.UUID

enum class QueueSource {
    USER_ADDED,
    AUTOPLAY,
    RECOMMENDATION,
    RADIO
}

@Immutable
@Serializable
data class QueueItem(
    val id: String = UUID.randomUUID().toString(),
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val artworkUrl: String? = null,
    val durationMs: Long = 0L,
    val source: QueueSource = QueueSource.USER_ADDED,
    val addedAt: Long = System.currentTimeMillis(),
    val isExplicit: Boolean = false
) {
    fun toTrackItem(): TrackItem = TrackItem(
        videoId = trackId,
        title = title,
        artist = artist,
        album = album,
        thumbnailUrl = artworkUrl.orEmpty(),
        durationSeconds = (durationMs / 1000L).toInt(),
        isExplicit = isExplicit
    )
}

fun TrackItem.toQueueItem(
    source: QueueSource = QueueSource.USER_ADDED,
    customId: String = UUID.randomUUID().toString()
): QueueItem = QueueItem(
    id = customId,
    trackId = videoId,
    title = title,
    artist = artist,
    album = album,
    artworkUrl = thumbnailUrl.takeIf { it.isNotBlank() },
    durationMs = durationSeconds * 1000L,
    source = source,
    addedAt = System.currentTimeMillis(),
    isExplicit = isExplicit
)
