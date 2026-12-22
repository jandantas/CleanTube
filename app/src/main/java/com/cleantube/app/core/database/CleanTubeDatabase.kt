package com.cleantube.app.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.cleantube.app.core.model.SystemPlaylistIds

@Database(
    entities = [
        SubscriptionEntity::class,
        WatchHistoryEntity::class,
        PlaylistEntity::class,
        PlaylistItemEntity::class,
        VideoReactionEntity::class,
        SearchHistoryEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class CleanTubeDatabase : RoomDatabase() {
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun reactionDao(): ReactionDao
    abstract fun searchHistoryDao(): SearchHistoryDao

    suspend fun ensureSystemPlaylists() {
        val dao = playlistDao()
        dao.insertPlaylistIgnore(
            PlaylistEntity(
                id = SystemPlaylistIds.WATCH_LATER,
                title = WATCH_LATER_TITLE,
                isSystem = true,
                createdAt = 0L
            )
        )
        dao.insertPlaylistIgnore(
            PlaylistEntity(
                id = SystemPlaylistIds.LIKED_VIDEOS,
                title = LIKED_VIDEOS_TITLE,
                isSystem = true,
                createdAt = 1L
            )
        )
    }

    companion object {
        const val DATABASE_NAME = "cleantube.db"
        const val WATCH_LATER_TITLE = "Assistir mais tarde"
        const val LIKED_VIDEOS_TITLE = "Vídeos marcados com gostei"

        fun seedSystemPlaylistsSql(db: SupportSQLiteDatabase) {
            db.execSQL(
                "INSERT OR IGNORE INTO playlists (id, title, isSystem, createdAt) VALUES (?, ?, 1, ?)",
                arrayOf<Any>(SystemPlaylistIds.WATCH_LATER, WATCH_LATER_TITLE, 0L)
            )
            db.execSQL(
                "INSERT OR IGNORE INTO playlists (id, title, isSystem, createdAt) VALUES (?, ?, 1, ?)",
                arrayOf<Any>(SystemPlaylistIds.LIKED_VIDEOS, LIKED_VIDEOS_TITLE, 1L)
            )
        }
    }
}
