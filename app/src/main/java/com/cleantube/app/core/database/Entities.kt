package com.cleantube.app.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cleantube.app.core.model.ChannelSummary
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.VideoItem

@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey
    val channelUrl: String,
    val channelId: String,
    val name: String,
    val handle: String? = null,
    val avatarUrl: String? = null,
    val subscriberCount: Long = -1L,
    val videoCount: Long = -1L,
    val description: String? = null,
    val hasNewVideos: Boolean = false,
    val lastCheckedAt: Long = 0L,
    val subscribedAt: Long = 0L
) {
    fun toModel(): ChannelSummary = ChannelSummary(
        id = channelId,
        url = channelUrl,
        name = name,
        handle = handle,
        avatarUrl = avatarUrl,
        subscriberCount = subscriberCount,
        videoCount = videoCount,
        description = description,
        hasNewVideos = hasNewVideos,
        lastCheckedAt = lastCheckedAt,
        subscribedAt = subscribedAt
    )
}

fun ChannelSummary.toEntity(defaultSubscribedAt: Long = System.currentTimeMillis()): SubscriptionEntity =
    SubscriptionEntity(
        channelUrl = url,
        channelId = id,
        name = name,
        handle = handle,
        avatarUrl = avatarUrl,
        subscriberCount = subscriberCount,
        videoCount = videoCount,
        description = description,
        hasNewVideos = hasNewVideos,
        lastCheckedAt = lastCheckedAt,
        subscribedAt = if (subscribedAt > 0L) subscribedAt else defaultSubscribedAt
    )

@Entity(tableName = "watch_history")
data class WatchHistoryEntity(
    @PrimaryKey
    val videoId: String,
    val url: String,
    val title: String,
    val channelName: String,
    val channelUrl: String,
    val channelAvatarUrl: String? = null,
    val thumbnailUrl: String,
    val durationSeconds: Long = 0L,
    val viewCount: Long = -1L,
    val uploadDateText: String? = null,
    val isLive: Boolean = false,
    val lastPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val watchedAt: Long = 0L
) {
    fun toVideoItem(): VideoItem {
        val effectiveDurationMs = if (durationMs > 0L) durationMs else durationSeconds * 1000L
        val progress = if (effectiveDurationMs > 0L && lastPositionMs > 0L) {
            (lastPositionMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        return VideoItem(
            id = videoId,
            url = url,
            title = title,
            channelName = channelName,
            channelUrl = channelUrl,
            channelAvatarUrl = channelAvatarUrl,
            thumbnailUrl = thumbnailUrl,
            durationSeconds = durationSeconds,
            viewCount = viewCount,
            uploadDateText = uploadDateText,
            isLive = isLive,
            watchedProgress = progress,
            savedPositionMs = lastPositionMs
        )
    }
}

fun VideoItem.toWatchHistoryEntity(
    positionMs: Long,
    durationMs: Long,
    watchedAt: Long = System.currentTimeMillis()
): WatchHistoryEntity = WatchHistoryEntity(
    videoId = id,
    url = url,
    title = title,
    channelName = channelName,
    channelUrl = channelUrl,
    channelAvatarUrl = channelAvatarUrl,
    thumbnailUrl = thumbnailUrl,
    durationSeconds = if (durationSeconds > 0L) durationSeconds else (durationMs / 1000L).coerceAtLeast(0L),
    viewCount = viewCount,
    uploadDateText = uploadDateText,
    isLive = isLive,
    lastPositionMs = positionMs.coerceAtLeast(0L),
    durationMs = durationMs.coerceAtLeast(0L),
    watchedAt = watchedAt
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    val isSystem: Boolean = false,
    val createdAt: Long = 0L
) {
    fun toSummary(
        videoCount: Long = 0L,
        thumbnailUrl: String? = null
    ): PlaylistSummary = PlaylistSummary(
        id = id,
        title = title,
        thumbnailUrl = thumbnailUrl,
        videoCount = videoCount,
        isSystem = isSystem,
        isLocal = true,
        createdAt = createdAt
    )
}

@Entity(
    tableName = "playlist_items",
    primaryKeys = ["playlistId", "videoId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["playlistId"])]
)
data class PlaylistItemEntity(
    val playlistId: String,
    val videoId: String,
    val url: String,
    val title: String,
    val channelName: String,
    val channelUrl: String,
    val channelAvatarUrl: String? = null,
    val thumbnailUrl: String,
    val durationSeconds: Long = 0L,
    val viewCount: Long = -1L,
    val uploadDateText: String? = null,
    val isLive: Boolean = false,
    val addedAt: Long = 0L
) {
    fun toVideoItem(): VideoItem = VideoItem(
        id = videoId,
        url = url,
        title = title,
        channelName = channelName,
        channelUrl = channelUrl,
        channelAvatarUrl = channelAvatarUrl,
        thumbnailUrl = thumbnailUrl,
        durationSeconds = durationSeconds,
        viewCount = viewCount,
        uploadDateText = uploadDateText,
        isLive = isLive
    )
}

fun VideoItem.toPlaylistItemEntity(
    playlistId: String,
    addedAt: Long = System.currentTimeMillis()
): PlaylistItemEntity = PlaylistItemEntity(
    playlistId = playlistId,
    videoId = id,
    url = url,
    title = title,
    channelName = channelName,
    channelUrl = channelUrl,
    channelAvatarUrl = channelAvatarUrl,
    thumbnailUrl = thumbnailUrl,
    durationSeconds = durationSeconds,
    viewCount = viewCount,
    uploadDateText = uploadDateText,
    isLive = isLive,
    addedAt = addedAt
)

@Entity(tableName = "video_reactions")
data class VideoReactionEntity(
    @PrimaryKey
    val videoId: String,
    val reaction: String,
    val updatedAt: Long = 0L
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey
    val query: String,
    val timestamp: Long = 0L
)

data class PlaylistWithMeta(
    val id: String,
    val title: String,
    val isSystem: Boolean,
    val createdAt: Long,
    val videoCount: Long,
    val thumbnailUrl: String?
) {
    fun toSummary(): PlaylistSummary = PlaylistSummary(
        id = id,
        title = title,
        thumbnailUrl = thumbnailUrl,
        videoCount = videoCount,
        isSystem = isSystem,
        isLocal = true,
        createdAt = createdAt
    )
}
