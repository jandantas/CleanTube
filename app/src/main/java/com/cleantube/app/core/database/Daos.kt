package com.cleantube.app.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<SubscriptionEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM subscriptions WHERE channelUrl = :channelUrl)")
    fun observeIsSubscribed(channelUrl: String): Flow<Boolean>

    @Query("SELECT * FROM subscriptions ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAll(): List<SubscriptionEntity>

    @Upsert
    suspend fun upsert(entity: SubscriptionEntity)

    @Upsert
    suspend fun upsertAll(entities: List<SubscriptionEntity>)

    @Query("DELETE FROM subscriptions WHERE channelUrl = :channelUrl")
    suspend fun deleteByUrl(channelUrl: String)

    @Query(
        "UPDATE subscriptions SET hasNewVideos = :hasNewVideos, lastCheckedAt = :lastCheckedAt " +
            "WHERE channelUrl = :channelUrl"
    )
    suspend fun updateSeenStatus(channelUrl: String, hasNewVideos: Boolean, lastCheckedAt: Long)

    @Query("DELETE FROM subscriptions")
    suspend fun clearAll()
}

@Dao
interface WatchHistoryDao {
    @Query("SELECT * FROM watch_history ORDER BY watchedAt DESC")
    fun observeAll(): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history ORDER BY watchedAt DESC")
    suspend fun getAll(): List<WatchHistoryEntity>

    @Query("SELECT lastPositionMs FROM watch_history WHERE videoId = :videoId LIMIT 1")
    suspend fun getPositionMs(videoId: String): Long?

    @Upsert
    suspend fun upsert(entity: WatchHistoryEntity)

    @Upsert
    suspend fun upsertAll(entities: List<WatchHistoryEntity>)

    @Query("DELETE FROM watch_history WHERE videoId = :videoId")
    suspend fun deleteById(videoId: String)

    @Query("DELETE FROM watch_history")
    suspend fun clearAll()
}

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.id, p.title, p.isSystem, p.createdAt,
               (SELECT COUNT(*) FROM playlist_items pi WHERE pi.playlistId = p.id) AS videoCount,
               (SELECT pi.thumbnailUrl FROM playlist_items pi
                WHERE pi.playlistId = p.id
                ORDER BY pi.addedAt DESC
                LIMIT 1) AS thumbnailUrl
        FROM playlists p
        ORDER BY p.isSystem DESC, p.createdAt ASC
        """
    )
    fun observePlaylistsWithMeta(): Flow<List<PlaylistWithMeta>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    fun observePlaylistById(playlistId: String): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlist_items WHERE playlistId = :playlistId ORDER BY addedAt DESC")
    fun observePlaylistItems(playlistId: String): Flow<List<PlaylistItemEntity>>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM playlist_items " +
            "WHERE playlistId = :playlistId AND videoId = :videoId)"
    )
    fun observeIsInPlaylist(playlistId: String, videoId: String): Flow<Boolean>

    @Query("SELECT playlistId FROM playlist_items WHERE videoId = :videoId")
    fun observePlaylistIdsForVideo(videoId: String): Flow<List<String>>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM playlist_items " +
            "WHERE playlistId = :playlistId AND videoId = :videoId)"
    )
    suspend fun existsItem(playlistId: String, videoId: String): Boolean

    @Query("SELECT * FROM playlists ORDER BY isSystem DESC, createdAt ASC")
    suspend fun getAllPlaylists(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_items ORDER BY addedAt DESC")
    suspend fun getAllPlaylistItems(): List<PlaylistItemEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistIgnore(entity: PlaylistEntity): Long

    @Upsert
    suspend fun upsertPlaylist(entity: PlaylistEntity)

    @Upsert
    suspend fun upsertPlaylists(entities: List<PlaylistEntity>)

    @Query("DELETE FROM playlists WHERE id = :playlistId AND isSystem = 0")
    suspend fun deletePlaylistById(playlistId: String)

    @Upsert
    suspend fun upsertItem(item: PlaylistItemEntity)

    @Upsert
    suspend fun upsertItems(items: List<PlaylistItemEntity>)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId AND videoId = :videoId")
    suspend fun deleteItem(playlistId: String, videoId: String)
}

@Dao
interface ReactionDao {
    @Query("SELECT reaction FROM video_reactions WHERE videoId = :videoId LIMIT 1")
    fun observeReaction(videoId: String): Flow<String?>

    @Query("SELECT * FROM video_reactions")
    suspend fun getAll(): List<VideoReactionEntity>

    @Upsert
    suspend fun upsert(entity: VideoReactionEntity)

    @Upsert
    suspend fun upsertAll(entities: List<VideoReactionEntity>)

    @Query("DELETE FROM video_reactions WHERE videoId = :videoId")
    suspend fun deleteById(videoId: String)

    @Query("DELETE FROM video_reactions")
    suspend fun clearAll()
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY timestamp DESC LIMIT 50")
    fun observeAll(): Flow<List<SearchHistoryEntity>>

    @Upsert
    suspend fun upsert(entity: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE `query` = :query")
    suspend fun deleteByQuery(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearAll()
}
