package com.cleantube.app.feature.subscriptions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleantube.app.R
import com.cleantube.app.core.auth.InnerTubeClient
import com.cleantube.app.core.domain.AuthRepository
import com.cleantube.app.core.domain.ChannelRepository
import com.cleantube.app.core.domain.LibraryRepository
import com.cleantube.app.core.domain.PreferencesRepository
import com.cleantube.app.core.model.ChannelSummary
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.SubscriptionFeedFilter
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.player.PlayerManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject

data class SubscriptionsUiState(
    val subscriptions: List<ChannelSummary> = emptyList(),
    val selectedChannelUrl: String? = null,
    val selectedFilter: SubscriptionFeedFilter = SubscriptionFeedFilter.ALL,
    val allVideos: List<VideoItem> = emptyList(),
    val filteredVideos: List<VideoItem> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val playlists: List<PlaylistSummary> = emptyList(),
    val selectedVideoForOptions: VideoItem? = null,
    val isInWatchLater: Boolean = false,
    val selectedVideoPlaylistIds: Set<String> = emptySet()
)

@HiltViewModel
class SubscriptionsViewModel @Inject constructor(
    private val channelRepository: ChannelRepository,
    private val libraryRepository: LibraryRepository,
    private val authRepository: AuthRepository,
    private val innerTubeClient: InnerTubeClient,
    private val preferencesRepository: PreferencesRepository,
    private val playerManager: PlayerManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(SubscriptionsUiState())
    val uiState: StateFlow<SubscriptionsUiState> = _uiState.asStateFlow()

    private val _toastMessageRes = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val toastMessageRes: SharedFlow<Int> = _toastMessageRes.asSharedFlow()

    private var watchProgressMap: Map<String, Pair<Float, Long>> = emptyMap()
    private var loadedSubscriptionUrls: Set<String> = emptySet()
    private var loadJob: Job? = null
    private var watchLaterObserverJob: Job? = null
    private var playlistIdsObserverJob: Job? = null

    init {
        observeLibrary()
    }

    private fun observeLibrary() {
        viewModelScope.launch {
            libraryRepository.observeSubscriptions().collect { subs ->
                val currentUrls = subs.map { it.url }.toSet()
                val currentSelected = _uiState.value.selectedChannelUrl
                val validSelected = if (currentSelected != null && currentSelected in currentUrls) {
                    currentSelected
                } else {
                    null
                }

                _uiState.update { state ->
                    val prunedVideos = if (currentUrls.isEmpty()) emptyList()
                    else state.allVideos.filter { video ->
                        video.channelUrl in currentUrls || currentUrls.any { video.channelUrl.startsWith(it) }
                    }

                    state.copy(
                        subscriptions = subs,
                        selectedChannelUrl = validSelected,
                        allVideos = prunedVideos,
                        filteredVideos = applyFilters(
                            videos = prunedVideos,
                            selectedChannelUrl = validSelected,
                            filter = state.selectedFilter
                        )
                    )
                }

                if (currentUrls.isEmpty()) {
                    loadedSubscriptionUrls = emptySet()
                    _uiState.update {
                        it.copy(
                            allVideos = emptyList(),
                            filteredVideos = emptyList(),
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = null
                        )
                    }
                } else if (currentUrls != loadedSubscriptionUrls) {
                    loadedSubscriptionUrls = currentUrls
                    loadFeed(subs = subs, isRefresh = false)
                }
            }
        }

        viewModelScope.launch {
            libraryRepository.observeWatchHistory().collect { history ->
                watchProgressMap = history.associate { video ->
                    video.id to (video.watchedProgress to video.savedPositionMs)
                }
                _uiState.update { state ->
                    val enriched = enrichWithProgress(state.allVideos, state.subscriptions)
                    state.copy(
                        allVideos = enriched,
                        filteredVideos = applyFilters(
                            videos = enriched,
                            selectedChannelUrl = state.selectedChannelUrl,
                            filter = state.selectedFilter
                        )
                    )
                }
            }
        }

        viewModelScope.launch {
            libraryRepository.observePlaylists().collect { playlists ->
                _uiState.update { it.copy(playlists = playlists) }
            }
        }
    }

    fun selectFilter(filter: SubscriptionFeedFilter) {
        _uiState.update { state ->
            state.copy(
                selectedFilter = filter,
                filteredVideos = applyFilters(
                    videos = state.allVideos,
                    selectedChannelUrl = state.selectedChannelUrl,
                    filter = filter
                )
            )
        }
    }

    fun selectChannel(channelUrl: String?) {
        _uiState.update { state ->
            val newSelection = if (channelUrl != null && channelUrl == state.selectedChannelUrl) {
                null
            } else {
                channelUrl
            }
            state.copy(
                selectedChannelUrl = newSelection,
                filteredVideos = applyFilters(
                    videos = state.allVideos,
                    selectedChannelUrl = newSelection,
                    filter = state.selectedFilter
                )
            )
        }
        if (channelUrl != null) {
            markChannelSeen(channelUrl)
        }
    }

    fun markChannelSeen(channelUrl: String) {
        viewModelScope.launch {
            libraryRepository.markChannelSeen(channelUrl, hasNewVideos = false)
        }
    }

    fun unsubscribe(channelUrl: String) {
        viewModelScope.launch {
            libraryRepository.unsubscribe(channelUrl)
            authRepository.syncSubscribe(channelUrl, subscribe = false)
        }
    }

    fun refresh() {
        val subs = _uiState.value.subscriptions
        viewModelScope.launch {
            if (authRepository.getCookieHeader() != null) {
                runCatching { authRepository.syncAccountSubscriptions() }
            }
            val latestSubs = libraryRepository.observeSubscriptions().first()
            if (latestSubs.isEmpty() && authRepository.getCookieHeader() == null) {
                _uiState.update { it.copy(isRefreshing = false) }
                return@launch
            }
            loadFeed(subs = latestSubs, isRefresh = true)
        }
    }

    private fun loadFeed(subs: List<ChannelSummary>, isRefresh: Boolean) {
        loadJob?.cancel()
        _uiState.update { state ->
            state.copy(
                isLoading = !isRefresh && state.allVideos.isEmpty(),
                isRefreshing = isRefresh,
                errorMessage = null
            )
        }

        loadJob = viewModelScope.launch {
            // Try personalized ad-free & Shorts-free InnerTube Subscriptions feed when signed in
            val cookie = authRepository.getCookieHeader()
            if (cookie != null) {
                val strictDuration = preferencesRepository.settings.first().strictShortDurationFilterEnabled
                val authFeed = innerTubeClient.fetchSubscriptionsFeed(
                    cookie = cookie,
                    continuation = null,
                    strictShortDurationEnabled = strictDuration
                ).getOrNull()
                if (authFeed != null && authFeed.items.isNotEmpty()) {
                    val enrichedAuth = enrichWithProgress(
                        authFeed.items.filterNot { it.isShortFormContent }.distinctBy { it.id },
                        subs
                    )
                    _uiState.update { state ->
                        state.copy(
                            allVideos = enrichedAuth,
                            filteredVideos = applyFilters(
                                videos = enrichedAuth,
                                selectedChannelUrl = state.selectedChannelUrl,
                                filter = state.selectedFilter
                            ),
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = null
                        )
                    }
                    return@launch
                }
            }

            val semaphore = Semaphore(MAX_CONCURRENT_CHANNELS)
            var failureCount = 0
            var lastError: String? = null

            val results = coroutineScope {
                subs.map { channel ->
                    async {
                        semaphore.withPermit {
                            val res = channelRepository.getChannelLatestVideos(
                                channelUrl = channel.url,
                                includeLives = true
                            )
                            channel to res
                        }
                    }
                }.awaitAll()
            }

            val collected = mutableListOf<VideoItem>()
            results.forEach { (channel, res) ->
                res.fold(
                    onSuccess = { items ->
                        items
                            .filterNot { it.isShortFormContent }
                            .map { video ->
                                video.copy(
                                    channelName = video.channelName.ifBlank { channel.name },
                                    channelUrl = video.channelUrl.ifBlank { channel.url },
                                    channelAvatarUrl = video.channelAvatarUrl ?: channel.avatarUrl
                                )
                            }
                            .let(collected::addAll)
                    },
                    onFailure = { error ->
                        failureCount++
                        lastError = error.localizedMessage
                    }
                )
            }

            val deduped = collected
                .distinctBy { it.id }
                .sortedWith(
                    compareByDescending<VideoItem> { it.isLive }
                        .thenByDescending { it.uploadedAtEpochMillis ?: Long.MIN_VALUE }
                )

            val enriched = enrichWithProgress(deduped, subs)

            _uiState.update { state ->
                val error = if (enriched.isEmpty() && failureCount == subs.size) lastError else null
                state.copy(
                    allVideos = enriched,
                    filteredVideos = applyFilters(
                        videos = enriched,
                        selectedChannelUrl = state.selectedChannelUrl,
                        filter = state.selectedFilter
                    ),
                    isLoading = false,
                    isRefreshing = false,
                    errorMessage = error
                )
            }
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

    private fun enrichWithProgress(
        videos: List<VideoItem>,
        subs: List<ChannelSummary>
    ): List<VideoItem> {
        val avatarByUrl = subs.associateBy({ it.url }, { it.avatarUrl })
        return videos.map { video ->
            val progress = watchProgressMap[video.id]
            video.copy(
                channelAvatarUrl = video.channelAvatarUrl ?: avatarByUrl[video.channelUrl],
                watchedProgress = progress?.first ?: video.watchedProgress,
                savedPositionMs = progress?.second ?: video.savedPositionMs
            )
        }
    }

    private fun applyFilters(
        videos: List<VideoItem>,
        selectedChannelUrl: String?,
        filter: SubscriptionFeedFilter
    ): List<VideoItem> {
        val byChannel = if (selectedChannelUrl.isNullOrBlank()) {
            videos
        } else {
            videos.filter { video ->
                video.channelUrl == selectedChannelUrl ||
                    video.channelUrl.startsWith(selectedChannelUrl)
            }
        }

        val now = System.currentTimeMillis()
        val oneDayMs = 24L * 60L * 60L * 1000L

        return when (filter) {
            SubscriptionFeedFilter.ALL -> byChannel
            SubscriptionFeedFilter.TODAY -> byChannel.filter { video ->
                val epoch = video.uploadedAtEpochMillis
                if (epoch != null && epoch > 0L) {
                    (now - epoch) <= oneDayMs
                } else {
                    val text = video.uploadDateText.orEmpty().lowercase()
                    text.contains("minuto") || text.contains("hora") ||
                        text.contains("segundo") || text.contains("hoje") ||
                        text.contains("agora") || text.contains("minute") ||
                        text.contains("hour") || text.contains("today") ||
                        video.isLive
                }
            }
            SubscriptionFeedFilter.CONTINUE_WATCHING -> byChannel.filter {
                it.watchedProgress > 0.02f && it.watchedProgress < 0.90f
            }
            SubscriptionFeedFilter.UNWATCHED -> byChannel.filter {
                it.watchedProgress <= 0.02f
            }
            SubscriptionFeedFilter.LIVE -> byChannel.filter { it.isLive }
        }
    }

    private companion object {
        const val MAX_CONCURRENT_CHANNELS = 4
    }
}
