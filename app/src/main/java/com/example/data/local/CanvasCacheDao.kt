package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface CanvasCacheDao {
    @Query("SELECT * FROM canvas_cache WHERE cacheKey = :key LIMIT 1")
    suspend fun get(key: String): CanvasCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: CanvasCacheEntity)

    @Query("DELETE FROM canvas_cache WHERE cacheKey = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM canvas_cache")
    suspend fun clear()

    /** "No video" answers carry no offline value and may be wrong after a source change: always safe to drop. */
    @Query("DELETE FROM canvas_cache WHERE videoUrl IS NULL")
    suspend fun dropMisses()

    @Query("DELETE FROM canvas_cache WHERE source = :source")
    suspend fun dropSource(source: String)

    /** Keeps the videos (still usable offline) but forces a re-check, so a newly available better source can win. */
    @Query("UPDATE canvas_cache SET fetchedAt = 0 WHERE videoUrl IS NOT NULL AND (source IS NULL OR source != :keepSource)")
    suspend fun markStaleExcept(keepSource: String)

    @Query("DELETE FROM canvas_cache WHERE cacheKey IN (SELECT cacheKey FROM canvas_cache ORDER BY fetchedAt DESC LIMIT -1 OFFSET :keep)")
    suspend fun trim(keep: Int)
}
