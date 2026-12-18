package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "cached_tracks")
data class CachedTrackEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val thumbnailUrl: String = "",
    val durationSeconds: Int = 0,
    val isLiked: Boolean = false,
    val likedAt: Long = 0L,
    val lastPlayedAt: Long = 0L,
    val playCount: Int = 0,
    val isExplicit: Boolean = false
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val timestamp: Long = System.currentTimeMillis()
)

/** One qualified listen (see ListenTracker). Powers the period-based Listening Stats. */
@Entity(tableName = "listening_history", indices = [Index("listenedAt")])
data class ListenEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val thumbnailUrl: String = "",
    val durationSeconds: Int = 0,
    val listenedMs: Long,
    val listenedAt: Long
)

/** A song the listener marked "Don't recommend". [trackKey] is trackContentKey(title, artist). */
@Entity(tableName = "recommendation_exclusions")
data class RecommendationExclusionEntity(
    @PrimaryKey val trackKey: String,
    val excludedAt: Long = System.currentTimeMillis()
)

/**
 * Resolved motion artwork (or a remembered "none") per song, kept in the database so it still shows during offline
 * playback. [videoUrl] == null means "looked up, no video". [fetchedAt] == 0 marks an entry as stale: it is still
 * shown when the network is unavailable, but re-checked as soon as a lookup can run.
 */
@Entity(tableName = "canvas_cache")
data class CanvasCacheEntity(
    @PrimaryKey val cacheKey: String,
    val videoUrl: String?,
    val aspect: Float,
    val source: String?,
    val fetchedAt: Long
)
