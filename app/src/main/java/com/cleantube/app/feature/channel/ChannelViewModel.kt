package com.cleantube.app.feature.channel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleantube.app.core.domain.AuthRepository
import com.cleantube.app.core.domain.ChannelRepository
import com.cleantube.app.core.domain.LibraryRepository
import com.cleantube.app.core.model.ChannelDetails
import com.cleantube.app.core.model.ChannelTabType
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.player.PlayerManager
import dagger.hilt.android.lifecycle.HiltViewModel
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class ChannelTabContentState(
    val items: List<Any> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasLoaded: Boolean = false,
    val nextPageToken: String? = null,
    val errorMessage: String? = null
)

@Immutable
data class ChannelUiState(
    val channelUrl: String = "",
    val channelDetails: ChannelDetails? = null,
    val availableTabs: List<ChannelTabType> = ALLOWED_TABS,
    val selectedTab: ChannelTabType = ChannelTabType.HOME,
    val isLoadingDetails: Boolean = false,
    val detailsError: String? = null,
    val isSubscribed: Boolean = false,
    val tabStates: Map<ChannelTabType, ChannelTabContentState> = emptyMap()
) {
    val currentTabState: ChannelTabContentState
        get() = tabStates[selectedTab] ?: ChannelTabContentState()

    companion object {
        // STRICTLY NO SHORTS TAB
        val ALLOWED_TABS: List<ChannelTabType> = listOf(
            ChannelTabType.HOME,
            ChannelTabType.VIDEOS,
            ChannelTabType.LIVESTREAMS,
            ChannelTabType.PLAYLISTS
        )
    }
}

@HiltViewModel
class ChannelViewModel @Inject constructor(
    private val channelRepository: ChannelRepository,
    private val libraryRepository: LibraryRepository,
    private val authRepository: AuthRepository,
    private val playerManager: PlayerManager,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChannelUiState())
    val uiState: StateFlow<ChannelUiState> = _uiState.asStateFlow()

    val playlists: StateFlow<List<PlaylistSummary>> = libraryRepository.observePlaylists()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private var detailsJob: Job? = null
    private var subscriptionJob: Job? = null
    private val tabJobs = mutableMapOf<ChannelTabType, Job>()

    init {
        savedStateHandle.get<String>("channelUrl")?.takeIf { it.isNotBlank() }?.let { rawUrl ->
            loadChannel(rawUrl)
        }
    }

    fun showStatusMessage(message: String) {
        _statusMessage.value = message
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun loadChannel(url: String, forceRefresh: Boolean = false) {
        val decodedUrl = decodeChannelUrl(url)
        if (decodedUrl.isBlank()) return
        if (!forceRefresh && _uiState.value.channelUrl == decodedUrl &&
            (_uiState.value.channelDetails != null || _uiState.value.isLoadingDetails)
        ) {
            return
        }

        detailsJob?.cancel()
        subscriptionJob?.cancel()
        tabJobs.values.forEach { it.cancel() }
        tabJobs.clear()

        _uiState.value = ChannelUiState(
            channelUrl = decodedUrl,
            isLoadingDetails = true,
            selectedTab = ChannelTabType.HOME,
            tabStates = mapOf(
                ChannelTabType.HOME to ChannelTabContentState(isLoading = true)
            )
        )

        observeSubscriptionStatus(decodedUrl)

        detailsJob = viewModelScope.launch {
            val result = channelRepository.getChannelDetails(decodedUrl)
            result.fold(
                onSuccess = { details ->
                    // Strictly allow only HOME, VIDEOS, LIVESTREAMS, PLAYLISTS (no Shorts)
                    val safeTabs = details.availableTabs
                        .filter { it in ChannelUiState.ALLOWED_TABS }
                        .distinct()
                        .ifEmpty { ChannelUiState.ALLOWED_TABS }

                    val initialTab = if (_uiState.value.selectedTab in safeTabs) {
                        _uiState.value.selectedTab
                    } else {
                        safeTabs.first()
                    }

                    // If canonical URL differs from nav arg, re-observe subscription state
                    if (details.url.isNotBlank() && details.url != decodedUrl) {
                        observeSubscriptionStatus(details.url)
                    }

                    _uiState.update { state ->
                        state.copy(
                            channelUrl = details.url.ifBlank { decodedUrl },
                            channelDetails = details,
                            availableTabs = safeTabs,
                            selectedTab = initialTab,
                            isLoadingDetails = false,
                            detailsError = null
                        )
                    }

                    loadTabContent(tab = initialTab, forceRefresh = true)
                },
                onFailure = { error ->
                    _uiState.update { state ->
                        state.copy(
                            isLoadingDetails = false,
                            detailsError = error.localizedMessage.orEmpty(),
                            tabStates = state.tabStates + (
                                ChannelTabType.HOME to ChannelTabContentState(isLoading = false)
                                )
                        )
                    }
                }
            )
        }
    }

    private fun observeSubscriptionStatus(channelUrl: String) {
        subscriptionJob?.cancel()
        subscriptionJob = viewModelScope.launch {
            libraryRepository.observeIsSubscribed(channelUrl).collect { subscribed ->
                _uiState.update { it.copy(isSubscribed = subscribed) }
            }
        }
    }

    fun selectTab(tab: ChannelTabType) {
        if (tab !in ChannelUiState.ALLOWED_TABS) return
        _uiState.update { it.copy(selectedTab = tab) }
        val tabState = _uiState.value.tabStates[tab]
        if (tabState == null || (!tabState.hasLoaded && !tabState.isLoading)) {
            loadTabContent(tab = tab, forceRefresh = false)
        }
    }

    fun retryCurrentTab() {
        val state = _uiState.value
        if (state.channelDetails == null) {
            loadChannel(state.channelUrl, forceRefresh = true)
        } else {
            loadTabContent(tab = state.selectedTab, forceRefresh = true)
        }
    }

    fun loadMoreCurrentTab() {
        val state = _uiState.value
        val tab = state.selectedTab
        val tabState = state.tabStates[tab] ?: return
        val nextToken = tabState.nextPageToken ?: return
        if (tabState.isLoading || tabState.isLoadingMore) return

        val channelUrl = state.channelDetails?.url?.ifBlank { state.channelUrl } ?: state.channelUrl
        if (channelUrl.isBlank()) return
        val tabToken = state.channelDetails?.tabTokens?.get(tab)

        _uiState.update { current ->
            current.copy(
                tabStates = current.tabStates + (
                    tab to tabState.copy(isLoadingMore = true, errorMessage = null)
                    )
            )
        }

        tabJobs[tab]?.cancel()
        tabJobs[tab] = viewModelScope.launch {
            val result = channelRepository.getChannelTabContent(
                channelUrl = channelUrl,
                tab = tab,
                tabToken = tabToken,
                pageToken = nextToken
            )
            result.fold(
                onSuccess = { paged ->
                    _uiState.update { current ->
                        val prev = current.tabStates[tab] ?: ChannelTabContentState()
                        val merged = mergeUniqueTabItems(prev.items, paged.items)
                        current.copy(
                            tabStates = current.tabStates + (
                                tab to prev.copy(
                                    items = merged,
                                    isLoadingMore = false,
                                    hasLoaded = true,
                                    nextPageToken = paged.nextPageToken,
                                    errorMessage = null
                                )
                                )
                        )
                    }
                },
                onFailure = {
                    _uiState.update { current ->
                        val prev = current.tabStates[tab] ?: ChannelTabContentState()
                        current.copy(
                            tabStates = current.tabStates + (
                                tab to prev.copy(isLoadingMore = false)
                                )
                        )
                    }
                }
            )
        }
    }

    private fun loadTabContent(tab: ChannelTabType, forceRefresh: Boolean) {
        val state = _uiState.value
        val channelUrl = state.channelDetails?.url?.ifBlank { state.channelUrl } ?: state.channelUrl
        if (channelUrl.isBlank()) return

        val existing = state.tabStates[tab]
        if (!forceRefresh && existing != null && (existing.hasLoaded || existing.isLoading)) {
            return
        }

        val tabToken = state.channelDetails?.tabTokens?.get(tab)
        _uiState.update { current ->
            current.copy(
                tabStates = current.tabStates + (
                    tab to ChannelTabContentState(
                        items = if (forceRefresh) emptyList() else existing?.items.orEmpty(),
                        isLoading = true,
                        errorMessage = null
                    )
                    )
            )
        }

        tabJobs[tab]?.cancel()
        tabJobs[tab] = viewModelScope.launch {
            val result = channelRepository.getChannelTabContent(
                channelUrl = channelUrl,
                tab = tab,
                tabToken = tabToken,
                pageToken = null
            )
            result.fold(
                onSuccess = { paged ->
                    _uiState.update { current ->
                        current.copy(
                            tabStates = current.tabStates + (
                                tab to ChannelTabContentState(
                                    items = paged.items,
                                    isLoading = false,
                                    isLoadingMore = false,
                                    hasLoaded = true,
                                    nextPageToken = paged.nextPageToken,
                                    errorMessage = null
                                )
                                )
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update { current ->
                        current.copy(
                            tabStates = current.tabStates + (
                                tab to ChannelTabContentState(
                                    items = emptyList(),
                                    isLoading = false,
                                    isLoadingMore = false,
                                    hasLoaded = false,
                                    nextPageToken = null,
                                    errorMessage = error.localizedMessage.orEmpty()
                                )
                                )
                        )
                    }
                }
            )
        }
    }

    fun toggleSubscribe() {
        val details = _uiState.value.channelDetails ?: return
        val currentlySubscribed = _uiState.value.isSubscribed
        viewModelScope.launch {
            if (currentlySubscribed) {
                libraryRepository.unsubscribe(details.url)
            } else {
                libraryRepository.subscribe(details.toSummary())
            }
            authRepository.syncSubscribe(
                channelIdOrUrl = details.id.ifBlank { details.url },
                subscribe = !currentlySubscribed
            )
        }
    }

    fun playVideo(video: VideoItem) {
        playerManager.playVideo(video, startExpanded = true)
    }

    fun toggleWatchLater(video: VideoItem, onResult: ((Boolean) -> Unit)? = null) {
        viewModelScope.launch {
            val added = libraryRepository.toggleWatchLater(video)
            onResult?.invoke(added)
        }
    }

    fun addVideoToPlaylist(playlistId: String, video: VideoItem) {
        viewModelScope.launch {
            libraryRepository.addVideoToPlaylist(playlistId, video)
        }
    }

    fun removeVideoFromPlaylist(playlistId: String, videoId: String) {
        viewModelScope.launch {
            libraryRepository.removeVideoFromPlaylist(playlistId, videoId)
        }
    }

    fun createPlaylist(title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            libraryRepository.createPlaylist(trimmed)
        }
    }

    fun observeIsInWatchLater(videoId: String): Flow<Boolean> =
        libraryRepository.observeIsInWatchLater(videoId)

    fun observeVideoPlaylistIds(videoId: String): Flow<Set<String>> =
        libraryRepository.observeVideoPlaylistIds(videoId)

    private fun mergeUniqueTabItems(existing: List<Any>, incoming: List<Any>): List<Any> {
        val seenKeys = existing.mapTo(mutableSetOf()) { tabItemKey(it) }
        val result = ArrayList<Any>(existing.size + incoming.size)
        result.addAll(existing)
        for (item in incoming) {
            val key = tabItemKey(item)
            if (seenKeys.add(key)) {
                result.add(item)
            }
        }
        return result
    }

    private fun tabItemKey(item: Any): String = when (item) {
        is VideoItem -> "v_${item.id}"
        is PlaylistSummary -> "p_${item.id}"
        else -> item.hashCode().toString()
    }

    private fun decodeChannelUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.contains("%3A", ignoreCase = true) ||
            trimmed.contains("%2F", ignoreCase = true)
        ) {
            runCatching {
                URLDecoder.decode(trimmed, StandardCharsets.UTF_8.name())
            }.getOrDefault(trimmed)
        } else {
            trimmed
        }
    }
}
