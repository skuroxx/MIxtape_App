package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MusicDao {
    @Query("SELECT * FROM cached_tracks WHERE isLiked = 1 ORDER BY likedAt DESC")
    fun observeLikedTracks(): Flow<List<CachedTrackEntity>>

    @Query("SELECT * FROM cached_tracks WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT 50")
    fun observeRecentlyPlayed(): Flow<List<CachedTrackEntity>>

    /** One-shot reads used to build the listener's taste profile (seeds, favourite artists). */
    @Query("SELECT * FROM cached_tracks WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT :limit")
    suspend fun getRecentlyPlayedOnce(limit: Int): List<CachedTrackEntity>

    @Query("SELECT * FROM cached_tracks WHERE isLiked = 1 ORDER BY likedAt DESC LIMIT :limit")
    suspend fun getLikedOnce(limit: Int): List<CachedTrackEntity>

    @Query("SELECT * FROM cached_tracks WHERE playCount > 0 ORDER BY playCount DESC, lastPlayedAt DESC LIMIT :limit")
    suspend fun getMostPlayedOnce(limit: Int): List<CachedTrackEntity>

    @Query("SELECT * FROM cached_tracks WHERE playCount > 0 ORDER BY playCount DESC, lastPlayedAt DESC")
    fun observePlayedTracks(): Flow<List<CachedTrackEntity>>

    @Query("SELECT videoId FROM cached_tracks WHERE isLiked = 1")
    fun observeLikedIds(): Flow<List<String>>

    @Query("SELECT * FROM cached_tracks WHERE videoId = :videoId LIMIT 1")
    suspend fun getTrackById(videoId: String): CachedTrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrack(track: CachedTrackEntity)

    @Query("SELECT * FROM search_history ORDER BY timestamp DESC LIMIT 15")
    fun observeSearchHistory(): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSearchQuery(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun deleteSearchQuery(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()

    @Insert
    suspend fun insertListen(listen: ListenEntity)

    /** Newest qualified listens first; the taste profile weights them by age and completion. */
    @Query("SELECT * FROM listening_history ORDER BY listenedAt DESC LIMIT :limit")
    suspend fun getRecentListensOnce(limit: Int): List<ListenEntity>

    @Query("SELECT * FROM listening_history WHERE listenedAt >= :since")
    fun observeListensSince(since: Long): Flow<List<ListenEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExclusion(entry: RecommendationExclusionEntity)

    @Query("SELECT trackKey FROM recommendation_exclusions")
    suspend fun getExcludedKeys(): List<String>
}
