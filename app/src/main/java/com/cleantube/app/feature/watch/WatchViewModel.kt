package com.cleantube.app.feature.watch

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.exoplayer.ExoPlayer
import com.cleantube.app.core.domain.AuthRepository
import com.cleantube.app.core.domain.LibraryRepository
import com.cleantube.app.core.domain.PreferencesRepository
import com.cleantube.app.core.domain.VideoRepository
import com.cleantube.app.core.model.AppSettings
import com.cleantube.app.core.model.AudioTrackOption
import com.cleantube.app.core.model.ChannelSummary
import com.cleantube.app.core.model.CommentItem
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.StreamSource
import com.cleantube.app.core.model.SubtitleTrack
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.model.VideoReaction
import com.cleantube.app.core.player.PlayerManager
import com.cleantube.app.core.player.PlayerUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class CommentRepliesState(
    val isExpanded: Boolean = false,
    val isLoading: Boolean = false,
    val items: List<CommentItem> = emptyList(),
    val nextPageToken: String? = null,
    val errorMessage: String? = null
)

@Immutable
data class CommentsUiState(
    val videoId: String? = null,
    val comments: List<CommentItem> = emptyList(),
    val totalCount: Long = -1L,
    val nextPageToken: String? = null,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val repliesByCommentId: Map<String, CommentRepliesState> = emptyMap()
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class WatchViewModel @Inject constructor(
    private val playerManager: PlayerManager,
    private val videoRepository: VideoRepository,
    private val libraryRepository: LibraryRepository,
    private val authRepository: AuthRepository,
    preferencesRepository: PreferencesRepository
) : ViewModel() {

    val exoPlayer: ExoPlayer
        get() = playerManager.exoPlayer

    val playerState: StateFlow<PlayerUiState> = playerManager.uiState

    val appSettings: StateFlow<AppSettings> = preferencesRepository.settings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = AppSettings()
        )

    val reaction: StateFlow<VideoReaction> = playerState
        .map { it.currentVideo?.id }
        .distinctUntilChanged()
        .flatMapLatest { videoId ->
            if (videoId.isNullOrBlank()) flowOf(VideoReaction.NONE)
            else libraryRepository.observeReaction(videoId)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = VideoReaction.NONE
        )

    val isSubscribed: StateFlow<Boolean> = playerState
        .map { it.currentVideo?.channelUrl }
        .distinctUntilChanged()
        .flatMapLatest { channelUrl ->
            if (channelUrl.isNullOrBlank()) flowOf(false)
            else libraryRepository.observeIsSubscribed(channelUrl)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = false
        )

    val playlists: StateFlow<List<PlaylistSummary>> = libraryRepository.observePlaylists()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val selectedVideoPlaylistIds: StateFlow<Set<String>> = playerState
        .map { it.currentVideo?.id }
        .distinctUntilChanged()
        .flatMapLatest { videoId ->
            if (videoId.isNullOrBlank()) flowOf(emptySet())
            else libraryRepository.observeVideoPlaylistIds(videoId)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptySet()
        )

    val isInWatchLater: StateFlow<Boolean> = playerState
        .map { it.currentVideo?.id }
        .distinctUntilChanged()
        .flatMapLatest { videoId ->
            if (videoId.isNullOrBlank()) flowOf(false)
            else libraryRepository.observeIsInWatchLater(videoId)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = false
        )

    private val _commentsState = MutableStateFlow(CommentsUiState())
    val commentsState: StateFlow<CommentsUiState> = _commentsState.asStateFlow()

    private var commentsJob: Job? = null
    private var currentCommentsVideoUrl: String? = null

    init {
        viewModelScope.launch {
            combine(
                playerState
                    .map { state -> state.currentVideo?.let { it.id to it.url } }
                    .distinctUntilChanged(),
                appSettings
                    .map { it.hideComments }
                    .distinctUntilChanged()
            ) { videoPair, hideComments ->
                videoPair to hideComments
            }.collect { (videoPair, hideComments) ->
                if (videoPair == null) {
                    commentsJob?.cancel()
                    currentCommentsVideoUrl = null
                    _commentsState.value = CommentsUiState()
                    return@collect
                }
                val (videoId, videoUrl) = videoPair
                if (hideComments) {
                    commentsJob?.cancel()
                    return@collect
                }
                if (videoId != _commentsState.value.videoId) {
                    currentCommentsVideoUrl = videoUrl
                    loadComments(videoId = videoId, videoUrl = videoUrl)
                }
            }
        }
    }

    fun loadComments(
        videoId: String? = playerState.value.currentVideo?.id,
        videoUrl: String? = playerState.value.currentVideo?.url
    ) {
        if (videoId.isNullOrBlank() || videoUrl.isNullOrBlank()) return
        if (appSettings.value.hideComments) return

        commentsJob?.cancel()
        currentCommentsVideoUrl = videoUrl
        _commentsState.value = CommentsUiState(
            videoId = videoId,
            isLoading = true
        )

        commentsJob = viewModelScope.launch {
            val result = videoRepository.getComments(videoUrl = videoUrl, pageToken = null)
            result.fold(
                onSuccess = { page ->
                    _commentsState.update { state ->
                        if (state.videoId != videoId) state
                        else state.copy(
                            comments = page.items,
                            totalCount = page.totalCount,
                            nextPageToken = page.nextPageToken,
                            isLoading = false,
                            errorMessage = null
                        )
                    }
                },
                onFailure = { error ->
                    _commentsState.update { state ->
                        if (state.videoId != videoId) state
                        else state.copy(
                            isLoading = false,
                            errorMessage = error.localizedMessage
                        )
                    }
                }
            )
        }
    }

    fun loadMoreComments() {
        val state = _commentsState.value
        val videoUrl = currentCommentsVideoUrl ?: playerState.value.currentVideo?.url ?: return
        val nextToken = state.nextPageToken ?: return
        if (state.isLoading || state.isLoadingMore) return

        val targetVideoId = state.videoId
        _commentsState.update { it.copy(isLoadingMore = true) }

        viewModelScope.launch {
            val result = videoRepository.getComments(videoUrl = videoUrl, pageToken = nextToken)
            result.fold(
                onSuccess = { page ->
                    _commentsState.update { current ->
                        if (current.videoId != targetVideoId) current
                        else current.copy(
                            comments = (current.comments + page.items).distinctBy { it.id },
                            totalCount = if (page.totalCount >= 0L) page.totalCount else current.totalCount,
                            nextPageToken = page.nextPageToken,
                            isLoadingMore = false,
                            errorMessage = null
                        )
                    }
                },
                onFailure = {
                    _commentsState.update { current ->
                        if (current.videoId != targetVideoId) current
                        else current.copy(isLoadingMore = false)
                    }
                }
            )
        }
    }

    fun toggleReplies(comment: CommentItem) {
        val existing = _commentsState.value.repliesByCommentId[comment.id]
        if (existing != null) {
            if (existing.isExpanded) {
                _commentsState.update { state ->
                    state.copy(
                        repliesByCommentId = state.repliesByCommentId + (
                            comment.id to existing.copy(isExpanded = false)
                        )
                    )
                }
                return
            }
            if (existing.items.isNotEmpty() || existing.isLoading) {
                _commentsState.update { state ->
                    state.copy(
                        repliesByCommentId = state.repliesByCommentId + (
                            comment.id to existing.copy(isExpanded = true)
                        )
                    )
                }
                return
            }
        }

        val token = comment.repliesPageToken ?: return
        val videoUrl = currentCommentsVideoUrl ?: playerState.value.currentVideo?.url ?: return
        val targetVideoId = _commentsState.value.videoId

        _commentsState.update { state ->
            state.copy(
                repliesByCommentId = state.repliesByCommentId + (
                    comment.id to CommentRepliesState(isExpanded = true, isLoading = true)
                )
            )
        }

        viewModelScope.launch {
            val result = videoRepository.getCommentReplies(
                videoUrl = videoUrl,
                repliesPageToken = token
            )
            result.fold(
                onSuccess = { page ->
                    _commentsState.update { state ->
                        if (state.videoId != targetVideoId) state
                        else state.copy(
                            repliesByCommentId = state.repliesByCommentId + (
                                comment.id to CommentRepliesState(
                                    isExpanded = true,
                                    isLoading = false,
                                    items = page.items,
                                    nextPageToken = page.nextPageToken,
                                    errorMessage = null
                                )
                            )
                        )
                    }
                },
                onFailure = { error ->
                    _commentsState.update { state ->
                        if (state.videoId != targetVideoId) state
                        else state.copy(
                            repliesByCommentId = state.repliesByCommentId + (
                                comment.id to CommentRepliesState(
                                    isExpanded = true,
                                    isLoading = false,
                                    errorMessage = error.localizedMessage
                                )
                            )
                        )
                    }
                }
            )
        }
    }

    // Player controls delegation
    fun togglePlayPause() = playerManager.togglePlayPause()
    fun seekTo(positionMs: Long) = playerManager.seekTo(positionMs)
    fun seekBy(deltaMs: Long) = playerManager.seekBy(deltaMs)
    fun setPlaybackSpeed(speed: Float) = playerManager.setPlaybackSpeed(speed)
    fun selectQuality(source: StreamSource) = playerManager.selectQuality(source)
    fun selectAudioTrack(option: AudioTrackOption) = playerManager.selectAudioTrack(option)
    fun selectSubtitle(track: SubtitleTrack?) = playerManager.selectSubtitle(track)
    fun toggleBackgroundAudioMode() = playerManager.toggleBackgroundAudioMode()
    fun expand() = playerManager.expand()
    fun minimize() = playerManager.minimize()
    fun enterFullscreen() = playerManager.enterFullscreen()
    fun exitFullscreen() = playerManager.exitFullscreen()
    fun close() = playerManager.close()
    fun retryCurrentVideo() = playerManager.retryCurrentVideo()
    fun playVideo(video: VideoItem) = playerManager.playVideo(video, startExpanded = true)

    // Library actions
    fun toggleLike() {
        val video = playerState.value.currentVideo ?: return
        val nextReaction = if (reaction.value == VideoReaction.LIKE) {
            VideoReaction.NONE
        } else {
            VideoReaction.LIKE
        }
        viewModelScope.launch {
            libraryRepository.setReaction(video, nextReaction)
            authRepository.syncReaction(video.id, nextReaction)
        }
    }

    fun toggleDislike() {
        val video = playerState.value.currentVideo ?: return
        val nextReaction = if (reaction.value == VideoReaction.DISLIKE) {
            VideoReaction.NONE
        } else {
            VideoReaction.DISLIKE
        }
        viewModelScope.launch {
            libraryRepository.setReaction(video, nextReaction)
            authRepository.syncReaction(video.id, nextReaction)
        }
    }

    fun toggleSubscribe() {
        val state = playerState.value
        val video = state.currentVideo ?: return
        val details = state.details
        if (video.channelUrl.isBlank()) return

        val wasSubscribed = isSubscribed.value
        viewModelScope.launch {
            if (wasSubscribed) {
                libraryRepository.unsubscribe(video.channelUrl)
            } else {
                val summary = ChannelSummary(
                    id = details?.channelUrl ?: video.channelUrl,
                    url = video.channelUrl,
                    name = details?.channelName?.ifBlank { video.channelName } ?: video.channelName,
                    avatarUrl = details?.channelAvatarUrl ?: video.channelAvatarUrl,
                    subscriberCount = details?.channelSubscriberCount ?: -1L
                )
                libraryRepository.subscribe(summary)
            }
            authRepository.syncSubscribe(
                channelIdOrUrl = details?.channelUrl ?: video.channelUrl,
                subscribe = !wasSubscribed
            )
        }
    }

    fun toggleWatchLater(
        video: VideoItem? = playerState.value.currentVideo,
        onResult: (added: Boolean) -> Unit = {}
    ) {
        val target = video ?: return
        viewModelScope.launch {
            val added = libraryRepository.toggleWatchLater(target)
            onResult(added)
        }
    }

    fun addVideoToPlaylist(playlistId: String, video: VideoItem? = playerState.value.currentVideo) {
        val target = video ?: return
        viewModelScope.launch {
            libraryRepository.addVideoToPlaylist(playlistId, target)
        }
    }

    fun removeVideoFromPlaylist(playlistId: String, videoId: String) {
        viewModelScope.launch {
            libraryRepository.removeVideoFromPlaylist(playlistId, videoId)
        }
    }

    fun createPlaylist(title: String, addVideo: VideoItem? = playerState.value.currentVideo) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val created = libraryRepository.createPlaylist(trimmed)
            if (addVideo != null) {
                libraryRepository.addVideoToPlaylist(created.id, addVideo)
            }
        }
    }

    fun observeIsInWatchLater(videoId: String): Flow<Boolean> =
        libraryRepository.observeIsInWatchLater(videoId)

    fun observeVideoPlaylistIds(videoId: String): Flow<Set<String>> =
        libraryRepository.observeVideoPlaylistIds(videoId)
}
