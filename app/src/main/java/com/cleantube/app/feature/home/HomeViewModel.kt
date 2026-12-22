package com.cleantube.app.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleantube.app.R
import com.cleantube.app.core.domain.AuthRepository
import com.cleantube.app.core.domain.LibraryRepository
import com.cleantube.app.core.domain.VideoRepository
import com.cleantube.app.core.model.ChannelSummary
import com.cleantube.app.core.model.HomeCategory
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.player.PlayerManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val selectedCategory: HomeCategory = HomeCategory.ALL,
    val videos: List<VideoItem> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val nextPageToken: String? = null,
    val errorMessage: String? = null,
    val hasUnreadNotifications: Boolean = false,
    val hasSubscriptions: Boolean = false,
    val notifications: List<VideoItem> = emptyList(),
    val isLoadingNotifications: Boolean = false,
    val notificationsError: String? = null,
    val playlists: List<PlaylistSummary> = emptyList(),
    val selectedVideoForOptions: VideoItem? = null,
    val isInWatchLater: Boolean = false,
    val selectedVideoPlaylistIds: Set<String> = emptySet()
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val videoRepository: VideoRepository,
    private val libraryRepository: LibraryRepository,
    private val authRepository: AuthRepository,
    private val playerManager: PlayerManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState(isLoading = true))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _toastMessageRes = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val toastMessageRes: SharedFlow<Int> = _toastMessageRes.asSharedFlow()

    private val _refreshEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val refreshEvent: SharedFlow<Unit> = _refreshEvent.asSharedFlow()

    private var currentSubscriptions: List<ChannelSummary> = emptyList()
    private var watchProgressMap: Map<String, Pair<Float, Long>> = emptyMap()
    private val recentlyShownAllIds = LinkedHashSet<String>()

    private var feedJob: Job? = null
    private var loadMoreJob: Job? = null
    private var notificationsJob: Job? = null
    private var watchLaterObserverJob: Job? = null
    private var playlistIdsObserverJob: Job? = null

    init {
        observeLibraryData()
        viewModelScope.launch {
            val initialSubs = runCatching { libraryRepository.observeSubscriptions().first() }
                .getOrDefault(emptyList())
            currentSubscriptions = initialSubs
            _uiState.update {
                it.copy(
                    hasSubscriptions = initialSubs.isNotEmpty(),
                    hasUnreadNotifications = initialSubs.any { sub -> sub.hasNewVideos }
                )
            }
            loadFeed(category = HomeCategory.ALL, isRefresh = false)
        }
    }

    private fun observeLibraryData() {
        viewModelScope.launch {
            authRepository.account
                .map { it.isSignedIn }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    if (_uiState.value.selectedCategory == HomeCategory.ALL) {
                        loadFeed(category = HomeCategory.ALL, isRefresh = false)
                    }
                }
        }

        viewModelScope.launch {
            libraryRepository.observeSubscriptions().collect { subs ->
                currentSubscriptions = subs
                _uiState.update { state ->
                    state.copy(
                        hasSubscriptions = subs.isNotEmpty(),
                        hasUnreadNotifications = subs.any { it.hasNewVideos }
                    )
                }
            }
        }

        viewModelScope.launch {
            libraryRepository.observePlaylists().collect { playlists ->
                _uiState.update { it.copy(playlists = playlists) }
            }
        }

        viewModelScope.launch {
            libraryRepository.observeWatchHistory().collect { history ->
                watchProgressMap = history.associate { video ->
                    video.id to (video.watchedProgress to video.savedPositionMs)
                }
                _uiState.update { state ->
                    if (state.videos.isEmpty()) state
                    else state.copy(videos = enrichWithProgress(state.videos))
                }
            }
        }
    }

    fun selectCategory(category: HomeCategory) {
        if (category == _uiState.value.selectedCategory && _uiState.value.videos.isNotEmpty()) {
            return
        }
        _uiState.update {
            it.copy(
                selectedCategory = category,
                errorMessage = null,
                nextPageToken = null
            )
        }
        loadFeed(category = category, isRefresh = false)
    }

    fun refresh() {
        loadFeed(category = _uiState.value.selectedCategory, isRefresh = true)
    }

    fun retry() {
        loadFeed(category = _uiState.value.selectedCategory, isRefresh = false)
    }

    private fun loadFeed(category: HomeCategory, isRefresh: Boolean) {
        feedJob?.cancel()
        loadMoreJob?.cancel()

        _uiState.update { state ->
            state.copy(
                isLoading = !isRefresh,
                isRefreshing = isRefresh,
                isLoadingMore = false,
                errorMessage = null,
                videos = if (isRefresh) state.videos else emptyList(),
                nextPageToken = if (isRefresh) state.nextPageToken else null
            )
        }

        val subscribedUrls = currentSubscriptions.map { it.url }
        val excludedForRefresh = if (isRefresh && category == HomeCategory.ALL) {
            if (recentlyShownAllIds.size > MAX_RECENT_SHOWN_IDS) {
                recentlyShownAllIds.clear()
            }
            recentlyShownAllIds.toSet()
        } else {
            emptySet()
        }
        val contForRefresh = if (isRefresh && category == HomeCategory.ALL) {
            _uiState.value.nextPageToken
        } else {
            null
        }

        feedJob = viewModelScope.launch {
            val result = videoRepository.getHomeFeed(
                category = category,
                pageToken = null,
                subscribedChannelUrls = subscribedUrls,
                forceRefresh = isRefresh,
                excludeVideoIds = excludedForRefresh,
                refreshContinuationToken = contForRefresh
            )

            result.fold(
                onSuccess = { paged ->
                    val filtered = paged.items
                        .filterNot { it.isShortFormContent }
                        .distinctBy { it.id }
                    if (category == HomeCategory.ALL) {
                        recordRecentlyShown(filtered)
                    }
                    val enriched = enrichWithProgress(filtered)
                    _uiState.update { state ->
                        state.copy(
                            videos = enriched,
                            nextPageToken = paged.nextPageToken,
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = null
                        )
                    }
                    if (isRefresh) {
                        _refreshEvent.tryEmit(Unit)
                    }
                },
                onFailure = { error ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = error.localizedMessage
                        )
                    }
                }
            )
        }
    }

    fun loadMore() {
        val state = _uiState.value
        val token = state.nextPageToken
        if (state.isLoading || state.isRefreshing || state.isLoadingMore || token.isNullOrBlank()) {
            return
        }

        loadMoreJob?.cancel()
        _uiState.update { it.copy(isLoadingMore = true) }

        val category = state.selectedCategory
        val subscribedUrls = currentSubscriptions.map { it.url }

        loadMoreJob = viewModelScope.launch {
            val result = videoRepository.getHomeFeed(
                category = category,
                pageToken = token,
                subscribedChannelUrls = subscribedUrls
            )

            result.fold(
                onSuccess = { paged ->
                    val newItems = paged.items.filterNot { it.isShortFormContent }
                    if (category == HomeCategory.ALL) {
                        recordRecentlyShown(newItems)
                    }
                    _uiState.update { current ->
                        if (current.selectedCategory != category) {
                            current.copy(isLoadingMore = false)
                        } else {
                            val merged = (current.videos + enrichWithProgress(newItems))
                                .distinctBy { it.id }
                            current.copy(
                                videos = merged,
                                nextPageToken = paged.nextPageToken,
                                isLoadingMore = false
                            )
                        }
                    }
                },
                onFailure = {
                    _uiState.update { it.copy(isLoadingMore = false) }
                }
            )
        }
    }

    fun openNotificationsSheet() {
        val subs = currentSubscriptions
        if (subs.isEmpty()) {
            _uiState.update {
                it.copy(
                    hasSubscriptions = false,
                    notifications = emptyList(),
                    isLoadingNotifications = false,
                    notificationsError = null
                )
            }
            return
        }

        notificationsJob?.cancel()
        _uiState.update {
            it.copy(
                hasSubscriptions = true,
                isLoadingNotifications = true,
                notificationsError = null
            )
        }

        notificationsJob = viewModelScope.launch {
            val result = videoRepository.getNotificationVideos(subs.map { it.url })
            result.fold(
                onSuccess = { items ->
                    val cleaned = enrichWithProgress(
                        items.filterNot { it.isShortFormContent }.distinctBy { it.id }
                    )
                    _uiState.update {
                        it.copy(
                            notifications = cleaned,
                            isLoadingNotifications = false,
                            hasUnreadNotifications = false,
                            notificationsError = null
                        )
                    }
                    subs.filter { it.hasNewVideos }.forEach { channel ->
                        libraryRepository.markChannelSeen(channel.url, hasNewVideos = false)
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoadingNotifications = false,
                            notificationsError = error.localizedMessage
                        )
                    }
                }
            )
        }
    }

    fun playVideo(video: VideoItem) {
        playerManager.playVideo(video)
    }

    fun selectVideoForOptions(video: VideoItem?) {
        watchLaterObserverJob?.cancel()
        playlistIdsObserverJob?.cancel()

        if (video == null) {
            _uiState.update {
                it.copy(
                    selectedVideoForOptions = null,
                    isInWatchLater = false,
                    selectedVideoPlaylistIds = emptySet()
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                selectedVideoForOptions = video,
                isInWatchLater = false,
                selectedVideoPlaylistIds = emptySet()
            )
        }

        watchLaterObserverJob = viewModelScope.launch {
            libraryRepository.observeIsInWatchLater(video.id).collect { inWatchLater ->
                _uiState.update { it.copy(isInWatchLater = inWatchLater) }
            }
        }

        playlistIdsObserverJob = viewModelScope.launch {
            libraryRepository.observeVideoPlaylistIds(video.id).collect { ids ->
                _uiState.update { it.copy(selectedVideoPlaylistIds = ids) }
            }
        }
    }

    fun toggleWatchLater(video: VideoItem) {
        viewModelScope.launch {
            val added = libraryRepository.toggleWatchLater(video)
            _toastMessageRes.tryEmit(
                if (added) R.string.saved_to_watch_later else R.string.removed_from_watch_later
            )
        }
    }

    fun saveToPlaylist(playlistId: String, video: VideoItem, currentlySelected: Boolean) {
        viewModelScope.launch {
            if (currentlySelected) {
                libraryRepository.removeVideoFromPlaylist(playlistId, video.id)
            } else {
                libraryRepository.addVideoToPlaylist(playlistId, video)
                _toastMessageRes.tryEmit(R.string.saved_to_playlist)
            }
        }
    }

    fun createPlaylist(title: String, addVideo: VideoItem? = null) {
        viewModelScope.launch {
            val trimmed = title.trim()
            if (trimmed.isEmpty()) return@launch
            val created = libraryRepository.createPlaylist(trimmed)
            if (addVideo != null) {
                libraryRepository.addVideoToPlaylist(created.id, addVideo)
                _toastMessageRes.tryEmit(R.string.saved_to_playlist)
            }
        }
    }

    private fun enrichWithProgress(videos: List<VideoItem>): List<VideoItem> {
        if (watchProgressMap.isEmpty()) return videos
        return videos.map { video ->
            val progress = watchProgressMap[video.id]
            if (progress != null) {
                video.copy(
                    watchedProgress = progress.first,
                    savedPositionMs = progress.second
                )
            } else {
                video
            }
        }
    }

    private fun recordRecentlyShown(items: List<VideoItem>) {
        items.forEach { item ->
            recentlyShownAllIds.remove(item.id)
            recentlyShownAllIds.add(item.id)
        }
        while (recentlyShownAllIds.size > MAX_RECENT_SHOWN_IDS) {
            val iter = recentlyShownAllIds.iterator()
            if (iter.hasNext()) {
                iter.next()
                iter.remove()
            } else {
                break
            }
        }
    }

    private companion object {
        const val MAX_RECENT_SHOWN_IDS = 180
    }
}
