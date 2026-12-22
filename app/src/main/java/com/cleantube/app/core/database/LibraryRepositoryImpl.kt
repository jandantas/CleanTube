package com.cleantube.app.core.database

import androidx.room.withTransaction
import com.cleantube.app.core.domain.LibraryRepository
import com.cleantube.app.core.model.ChannelSummary
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.PlaylistWithVideos
import com.cleantube.app.core.model.SystemPlaylistIds
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.model.VideoReaction
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class LibraryRepositoryImpl @Inject constructor(
    private val database: CleanTubeDatabase,
    private val subscriptionDao: SubscriptionDao,
    private val watchHistoryDao: WatchHistoryDao,
    private val playlistDao: PlaylistDao,
    private val reactionDao: ReactionDao,
    private val searchHistoryDao: SearchHistoryDao,
    private val backupManager: BackupManager
) : LibraryRepository {

    private val seedMutex = Mutex()

    @Volatile
    private var systemPlaylistsEnsured = false

    private suspend fun ensureSeeded() {
        if (systemPlaylistsEnsured) return
        seedMutex.withLock {
            if (!systemPlaylistsEnsured) {
                database.ensureSystemPlaylists()
                systemPlaylistsEnsured = true
            }
        }
    }

    // --- Subscriptions ---

    override fun observeSubscriptions(): Flow<List<ChannelSummary>> =
        subscriptionDao.observeAll().map { entities -> entities.map { it.toModel() } }

    override fun observeIsSubscribed(channelUrl: String): Flow<Boolean> =
        subscriptionDao.observeIsSubscribed(channelUrl)

    override suspend fun subscribe(channel: ChannelSummary) {
        subscriptionDao.upsert(channel.toEntity())
    }

    override suspend fun unsubscribe(channelUrl: String) {
        subscriptionDao.deleteByUrl(channelUrl)
    }

    override suspend fun markChannelSeen(channelUrl: String, hasNewVideos: Boolean) {
        subscriptionDao.updateSeenStatus(
            channelUrl = channelUrl,
            hasNewVideos = hasNewVideos,
            lastCheckedAt = System.currentTimeMillis()
        )
    }

    // --- Watch History & Progress ---

    override fun observeWatchHistory(): Flow<List<VideoItem>> =
        watchHistoryDao.observeAll().map { entities -> entities.map { it.toVideoItem() } }

    override suspend fun getSavedPositionMs(videoId: String): Long =
        watchHistoryDao.getPositionMs(videoId) ?: 0L

    override suspend fun upsertWatchHistory(video: VideoItem, positionMs: Long, durationMs: Long) {
        watchHistoryDao.upsert(video.toWatchHistoryEntity(positionMs, durationMs))
    }

    override suspend fun removeFromHistory(videoId: String) {
        watchHistoryDao.deleteById(videoId)
    }

    override suspend fun clearWatchHistory() {
        watchHistoryDao.clearAll()
    }

    // --- Playlists ---

    override fun observePlaylists(): Flow<List<PlaylistSummary>> =
        playlistDao.observePlaylistsWithMeta()
            .onStart { ensureSeeded() }
            .map { list ->
                list.map { it.toSummary() }
                    .sortedWith(PLAYLIST_ORDER_COMPARATOR)
            }

    override fun observePlaylistWithVideos(playlistId: String): Flow<PlaylistWithVideos?> =
        combine(
            playlistDao.observePlaylistById(playlistId).onStart { ensureSeeded() },
            playlistDao.observePlaylistItems(playlistId)
        ) { playlistEntity, itemEntities ->
            playlistEntity?.let { playlist ->
                PlaylistWithVideos(
                    playlist = playlist.toSummary(
                        videoCount = itemEntities.size.toLong(),
                        thumbnailUrl = itemEntities.firstOrNull()?.thumbnailUrl
                    ),
                    videos = itemEntities.map { it.toVideoItem() }
                )
            }
        }

    override fun observeIsInWatchLater(videoId: String): Flow<Boolean> =
        playlistDao.observeIsInPlaylist(SystemPlaylistIds.WATCH_LATER, videoId)

    override fun observeVideoPlaylistIds(videoId: String): Flow<Set<String>> =
        playlistDao.observePlaylistIdsForVideo(videoId).map { it.toSet() }

    override suspend fun createPlaylist(title: String): PlaylistSummary {
        ensureSeeded()
        val trimmedTitle = title.trim().ifEmpty { "Nova playlist" }
        val entity = PlaylistEntity(
            id = UUID.randomUUID().toString(),
            title = trimmedTitle,
            isSystem = false,
            createdAt = System.currentTimeMillis()
        )
        playlistDao.upsertPlaylist(entity)
        return entity.toSummary()
    }

    override suspend fun deletePlaylist(playlistId: String) {
        if (playlistId in SYSTEM_PLAYLIST_IDS) return
        playlistDao.deletePlaylistById(playlistId)
    }

    override suspend fun addVideoToPlaylist(playlistId: String, video: VideoItem) {
        ensureSeeded()
        playlistDao.upsertItem(video.toPlaylistItemEntity(playlistId))
    }

    override suspend fun removeVideoFromPlaylist(playlistId: String, videoId: String) {
        playlistDao.deleteItem(playlistId, videoId)
    }

    override suspend fun toggleWatchLater(video: VideoItem): Boolean {
        ensureSeeded()
        return database.withTransaction {
            val exists = playlistDao.existsItem(SystemPlaylistIds.WATCH_LATER, video.id)
            if (exists) {
                playlistDao.deleteItem(SystemPlaylistIds.WATCH_LATER, video.id)
                false
            } else {
                playlistDao.upsertItem(
                    video.toPlaylistItemEntity(SystemPlaylistIds.WATCH_LATER)
                )
                true
            }
        }
    }

    // --- Local Like / Dislike ---

    override fun observeReaction(videoId: String): Flow<VideoReaction> =
        reactionDao.observeReaction(videoId).map { raw ->
            raw?.let { value -> VideoReaction.entries.firstOrNull { it.name == value } }
                ?: VideoReaction.NONE
        }

    override suspend fun setReaction(video: VideoItem, reaction: VideoReaction) {
        ensureSeeded()
        val now = System.currentTimeMillis()
        database.withTransaction {
            when (reaction) {
                VideoReaction.NONE -> {
                    reactionDao.deleteById(video.id)
                    playlistDao.deleteItem(SystemPlaylistIds.LIKED_VIDEOS, video.id)
                }
                VideoReaction.LIKE -> {
                    reactionDao.upsert(
                        VideoReactionEntity(
                            videoId = video.id,
                            reaction = VideoReaction.LIKE.name,
                            updatedAt = now
                        )
                    )
                    playlistDao.upsertItem(
                        video.toPlaylistItemEntity(SystemPlaylistIds.LIKED_VIDEOS, now)
                    )
                }
                VideoReaction.DISLIKE -> {
                    reactionDao.upsert(
                        VideoReactionEntity(
                            videoId = video.id,
                            reaction = VideoReaction.DISLIKE.name,
                            updatedAt = now
                        )
                    )
                    playlistDao.deleteItem(SystemPlaylistIds.LIKED_VIDEOS, video.id)
                }
            }
        }
    }

    // --- Search History ---

    override fun observeSearchHistory(): Flow<List<String>> =
        searchHistoryDao.observeAll().map { entities -> entities.map { it.query } }

    override suspend fun addSearchQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        searchHistoryDao.upsert(
            SearchHistoryEntity(
                query = trimmed,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    override suspend fun removeSearchQuery(query: String) {
        searchHistoryDao.deleteByQuery(query.trim())
    }

    override suspend fun clearSearchHistory() {
        searchHistoryDao.clearAll()
    }

    // --- Backup & Takeout Import ---

    override suspend fun exportBackupJson(): Result<String> = runCatching {
        ensureSeeded()
        val subscriptions = subscriptionDao.getAll().map {
            BackupSubscription(
                channelUrl = it.channelUrl,
                channelId = it.channelId,
                name = it.name,
                handle = it.handle,
                avatarUrl = it.avatarUrl,
                subscriberCount = it.subscriberCount,
                videoCount = it.videoCount,
                description = it.description,
                hasNewVideos = it.hasNewVideos,
                lastCheckedAt = it.lastCheckedAt,
                subscribedAt = it.subscribedAt
            )
        }

        val itemsByPlaylist = playlistDao.getAllPlaylistItems().groupBy { it.playlistId }
        val playlists = playlistDao.getAllPlaylists().map { playlist ->
            val items = itemsByPlaylist[playlist.id].orEmpty().map { item ->
                BackupPlaylistItem(
                    videoId = item.videoId,
                    url = item.url,
                    title = item.title,
                    channelName = item.channelName,
                    channelUrl = item.channelUrl,
                    channelAvatarUrl = item.channelAvatarUrl,
                    thumbnailUrl = item.thumbnailUrl,
                    durationSeconds = item.durationSeconds,
                    viewCount = item.viewCount,
                    uploadDateText = item.uploadDateText,
                    isLive = item.isLive,
                    addedAt = item.addedAt
                )
            }
            BackupPlaylist(
                id = playlist.id,
                title = playlist.title,
                isSystem = playlist.isSystem,
                createdAt = playlist.createdAt,
                items = items
            )
        }

        val history = watchHistoryDao.getAll().map {
            BackupHistoryItem(
                videoId = it.videoId,
                url = it.url,
                title = it.title,
                channelName = it.channelName,
                channelUrl = it.channelUrl,
                channelAvatarUrl = it.channelAvatarUrl,
                thumbnailUrl = it.thumbnailUrl,
                durationSeconds = it.durationSeconds,
                viewCount = it.viewCount,
                uploadDateText = it.uploadDateText,
                isLive = it.isLive,
                lastPositionMs = it.lastPositionMs,
                durationMs = it.durationMs,
                watchedAt = it.watchedAt
            )
        }

        val reactions = reactionDao.getAll().map {
            BackupReaction(
                videoId = it.videoId,
                reaction = it.reaction,
                updatedAt = it.updatedAt
            )
        }

        backupManager.encodeBackup(
            BackupPayload(
                version = 1,
                exportedAt = System.currentTimeMillis(),
                subscriptions = subscriptions,
                playlists = playlists,
                watchHistory = history,
                reactions = reactions
            )
        )
    }.onFailure { if (it is CancellationException) throw it }

    override suspend fun importBackupJson(json: String): Result<Unit> = runCatching {
        val payload = backupManager.decodeBackup(json)
        val now = System.currentTimeMillis()
        database.withTransaction {
            database.ensureSystemPlaylists()
            systemPlaylistsEnsured = true

            if (payload.subscriptions.isNotEmpty()) {
                subscriptionDao.upsertAll(
                    payload.subscriptions.map {
                        SubscriptionEntity(
                            channelUrl = it.channelUrl,
                            channelId = it.channelId,
                            name = it.name,
                            handle = it.handle,
                            avatarUrl = it.avatarUrl,
                            subscriberCount = it.subscriberCount,
                            videoCount = it.videoCount,
                            description = it.description,
                            hasNewVideos = it.hasNewVideos,
                            lastCheckedAt = it.lastCheckedAt,
                            subscribedAt = if (it.subscribedAt > 0L) it.subscribedAt else now
                        )
                    }
                )
            }

            if (payload.playlists.isNotEmpty()) {
                val playlistEntities = payload.playlists.map {
                    val isSystem = it.isSystem || it.id in SYSTEM_PLAYLIST_IDS
                    val title = when (it.id) {
                        SystemPlaylistIds.WATCH_LATER -> CleanTubeDatabase.WATCH_LATER_TITLE
                        SystemPlaylistIds.LIKED_VIDEOS -> CleanTubeDatabase.LIKED_VIDEOS_TITLE
                        else -> it.title
                    }
                    PlaylistEntity(
                        id = it.id,
                        title = title,
                        isSystem = isSystem,
                        createdAt = it.createdAt
                    )
                }
                playlistDao.upsertPlaylists(playlistEntities)

                val allItems = payload.playlists.flatMap { playlist ->
                    playlist.items.map { item ->
                        PlaylistItemEntity(
                            playlistId = playlist.id,
                            videoId = item.videoId,
                            url = item.url,
                            title = item.title,
                            channelName = item.channelName,
                            channelUrl = item.channelUrl,
                            channelAvatarUrl = item.channelAvatarUrl,
                            thumbnailUrl = item.thumbnailUrl,
                            durationSeconds = item.durationSeconds,
                            viewCount = item.viewCount,
                            uploadDateText = item.uploadDateText,
                            isLive = item.isLive,
                            addedAt = if (item.addedAt > 0L) item.addedAt else now
                        )
                    }
                }
                if (allItems.isNotEmpty()) {
                    playlistDao.upsertItems(allItems)
                }
            }

            if (payload.watchHistory.isNotEmpty()) {
                watchHistoryDao.upsertAll(
                    payload.watchHistory.map {
                        WatchHistoryEntity(
                            videoId = it.videoId,
                            url = it.url,
                            title = it.title,
                            channelName = it.channelName,
                            channelUrl = it.channelUrl,
                            channelAvatarUrl = it.channelAvatarUrl,
                            thumbnailUrl = it.thumbnailUrl,
                            durationSeconds = it.durationSeconds,
                            viewCount = it.viewCount,
                            uploadDateText = it.uploadDateText,
                            isLive = it.isLive,
                            lastPositionMs = it.lastPositionMs,
                            durationMs = it.durationMs,
                            watchedAt = if (it.watchedAt > 0L) it.watchedAt else now
                        )
                    }
                )
            }

            if (payload.reactions.isNotEmpty()) {
                reactionDao.upsertAll(
                    payload.reactions.map {
                        VideoReactionEntity(
                            videoId = it.videoId,
                            reaction = it.reaction,
                            updatedAt = if (it.updatedAt > 0L) it.updatedAt else now
                        )
                    }
                )
            }
        }
    }.onFailure { if (it is CancellationException) throw it }

    override suspend fun importTakeoutSubscriptions(
        content: String,
        fileName: String?
    ): Result<Int> = runCatching {
        val channels = backupManager.parseTakeoutSubscriptions(content, fileName)
        if (channels.isNotEmpty()) {
            val now = System.currentTimeMillis()
            subscriptionDao.upsertAll(channels.map { it.toEntity(defaultSubscribedAt = now) })
        }
        channels.size
    }.onFailure { if (it is CancellationException) throw it }

    companion object {
        private val SYSTEM_PLAYLIST_IDS = setOf(
            SystemPlaylistIds.WATCH_LATER,
            SystemPlaylistIds.LIKED_VIDEOS
        )

        private val PLAYLIST_ORDER_COMPARATOR = compareBy<PlaylistSummary>(
            { playlist ->
                when (playlist.id) {
                    SystemPlaylistIds.WATCH_LATER -> 0
                    SystemPlaylistIds.LIKED_VIDEOS -> 1
                    else -> 2
                }
            },
            { it.createdAt },
            { it.title.lowercase() }
        )
    }
}
