package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.podcast.PodcastProgressDao
import com.example.data.podcast.PodcastProgressEntity

@Database(
    entities = [CachedTrackEntity::class, SearchHistoryEntity::class, CanvasCacheEntity::class, PodcastProgressEntity::class,
        ListenEntity::class, RecommendationExclusionEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class PulseDatabase : RoomDatabase() {
    abstract fun musicDao(): MusicDao
    abstract fun canvasDao(): CanvasCacheDao
    abstract fun podcastProgressDao(): PodcastProgressDao

    companion object {
        /** v1 -> v2: adds the canvas cache table. Existing liked songs / history / play counts are kept. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `canvas_cache` (`cacheKey` TEXT NOT NULL, `videoUrl` TEXT, " +
                        "`aspect` REAL NOT NULL, `source` TEXT, `fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`cacheKey`))"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `cached_tracks` ADD COLUMN `isExplicit` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v3 -> v4: podcast resume positions. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `podcast_progress` (`videoId` TEXT NOT NULL, `showId` TEXT, " +
                        "`positionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `completed` INTEGER NOT NULL, " +
                        "`updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`videoId`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_podcast_progress_showId` ON `podcast_progress` (`showId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_podcast_progress_updatedAtMillis` ON `podcast_progress` (`updatedAtMillis`)")
            }
        }

        /** v4 -> v5: per-listen history (period stats) and "Don't recommend" exclusions. Existing data is kept. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `listening_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, " +
                        "`thumbnailUrl` TEXT NOT NULL, `durationSeconds` INTEGER NOT NULL, `listenedMs` INTEGER NOT NULL, " +
                        "`listenedAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_listening_history_listenedAt` ON `listening_history` (`listenedAt`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `recommendation_exclusions` (`trackKey` TEXT NOT NULL, " +
                        "`excludedAt` INTEGER NOT NULL, PRIMARY KEY(`trackKey`))"
                )
            }
        }

        @Volatile
        private var INSTANCE: PulseDatabase? = null

        fun getInstance(context: Context): PulseDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PulseDatabase::class.java,
                    "pulsetube_local.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
