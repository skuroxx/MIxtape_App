package com.example.data.model

import androidx.compose.runtime.Immutable

/**
 * Standard search item model mapped from InnerTube category-isolated responses:
 * { id, type, title, artist, thumbnail, duration }.
 */
@Immutable
data class SearchResultItem(
    val id: String,
    val type: BrowseItemType,
    val title: String,
    val artist: String,
    val thumbnail: String,
    val duration: Long,
    val isExplicit: Boolean = false
) {
    fun toTrackItem(): TrackItem = TrackItem(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = thumbnail,
        durationSeconds = duration.toInt(),
        isExplicit = isExplicit
    )

    fun toBrowseCard(): BrowseCard = BrowseCard(
        id = id,
        title = title,
        subtitle = artist,
        thumbnailUrl = thumbnail,
        type = type,
        durationSeconds = duration.toInt(),
        isExplicit = isExplicit
    )
}
