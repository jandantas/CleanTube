package com.cleantube.app.core.domain

import com.cleantube.app.core.model.AppSettings
import com.cleantube.app.core.model.ChannelDetails
import com.cleantube.app.core.model.ChannelSummary
import com.cleantube.app.core.model.ChannelTabType
import com.cleantube.app.core.model.CommentItem
import com.cleantube.app.core.model.HomeCategory
import com.cleantube.app.core.model.PagedResult
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.PlaylistWithVideos
import com.cleantube.app.core.model.SearchFilter
import com.cleantube.app.core.model.SearchResultItem
import com.cleantube.app.core.model.ShortsDeepLinkBehavior
import com.cleantube.app.core.model.ThemeMode
import com.cleantube.app.core.model.VideoDetails
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.model.VideoReaction
import com.cleantube.app.core.model.YouTubeAccount
import kotlinx.coroutines.flow.Flow

interface VideoRepository {
    suspend fun getHomeFeed(
        category: HomeCategory,
        pageToken: String? = null,
        subscribedChannelUrls: List<String> = emptyList(),
        forceRefresh: Boolean = false,
        excludeVideoIds: Set<String> = emptySet(),
        refreshContinuationToken: String? = null
    ): Result<PagedResult<VideoItem>>

    suspend fun getVideoDetails(videoUrl: String): Result<VideoDetails>

    suspend fun getComments(
        videoUrl: String,
        pageToken: String? = null
    ): Result<PagedResult<CommentItem>>

    suspend fun getCommentReplies(
        videoUrl: String,
        repliesPageToken: String
    ): Result<PagedResult<CommentItem>>

    suspend fun getNotificationVideos(
        subscribedChannelUrls: List<String>
    ): Result<List<VideoItem>>
}

interface ChannelRepository {
    suspend fun getChannelDetails(channelUrl: String): Result<ChannelDetails>

    suspend fun getChannelTabContent(
        channelUrl: String,
        tab: ChannelTabType,
        tabToken: String? = null,
        pageToken: String? = null
    ): Result<PagedResult<Any>> // VideoItem or PlaylistSummary

    suspend fun getChannelLatestVideos(
        channelUrl: String,
        includeLives: Boolean = true
    ): Result<List<VideoItem>>
}

interface SearchRepository {
    suspend fun search(
        query: String,
        filter: SearchFilter = SearchFilter(),
        pageToken: String? = null
    ): Result<PagedResult<SearchResultItem>>

    suspend fun getSuggestions(query: String): Result<List<String>>
}

interface LibraryRepository {
    // Subscriptions
    fun observeSubscriptions(): Flow<List<ChannelSummary>>
    fun observeIsSubscribed(channelUrl: String): Flow<Boolean>
    suspend fun subscribe(channel: ChannelSummary)
    suspend fun unsubscribe(channelUrl: String)
    suspend fun markChannelSeen(channelUrl: String, hasNewVideos: Boolean)

    // Watch History & Progress
    fun observeWatchHistory(): Flow<List<VideoItem>>
    suspend fun getSavedPositionMs(videoId: String): Long
    suspend fun upsertWatchHistory(video: VideoItem, positionMs: Long, durationMs: Long)
    suspend fun removeFromHistory(videoId: String)
    suspend fun clearWatchHistory()

    // Playlists (including Watch Later & Liked Videos)
    fun observePlaylists(): Flow<List<PlaylistSummary>>
    fun observePlaylistWithVideos(playlistId: String): Flow<PlaylistWithVideos?>
    fun observeIsInWatchLater(videoId: String): Flow<Boolean>
    fun observeVideoPlaylistIds(videoId: String): Flow<Set<String>>
    suspend fun createPlaylist(title: String): PlaylistSummary
    suspend fun deletePlaylist(playlistId: String)
    suspend fun addVideoToPlaylist(playlistId: String, video: VideoItem)
    suspend fun removeVideoFromPlaylist(playlistId: String, videoId: String)
    suspend fun toggleWatchLater(video: VideoItem): Boolean

    // Local Like / Dislike
    fun observeReaction(videoId: String): Flow<VideoReaction>
    suspend fun setReaction(video: VideoItem, reaction: VideoReaction)

    // Search History
    fun observeSearchHistory(): Flow<List<String>>
    suspend fun addSearchQuery(query: String)
    suspend fun removeSearchQuery(query: String)
    suspend fun clearSearchHistory()

    // Backup & Takeout Import
    suspend fun exportBackupJson(): Result<String>
    suspend fun importBackupJson(json: String): Result<Unit>
    suspend fun importTakeoutSubscriptions(content: String, fileName: String? = null): Result<Int>
}

interface PreferencesRepository {
    val settings: Flow<AppSettings>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setDefaultQualityHeight(height: Int)
    suspend fun setAutoplayEnabled(enabled: Boolean)
    suspend fun setStrictShortDurationFilterEnabled(enabled: Boolean)
    suspend fun setShortsDeepLinkBehavior(behavior: ShortsDeepLinkBehavior)
    suspend fun setHideComments(hidden: Boolean)
    suspend fun setHideRecommendations(hidden: Boolean)
}

interface AuthRepository {
    val account: Flow<YouTubeAccount>
    suspend fun getCookieHeader(): String?
    suspend fun saveSessionAndFetchProfile(cookieHeader: String): Result<YouTubeAccount>
    suspend fun refreshProfile(): Result<YouTubeAccount>
    suspend fun syncAccountSubscriptions(): Result<Int>
    suspend fun syncSubscribe(channelIdOrUrl: String, subscribe: Boolean)
    suspend fun syncReaction(videoId: String, reaction: VideoReaction)
    suspend fun signOut()
}
