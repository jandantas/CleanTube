package com.cleantube.app.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleantube.app.R
import com.cleantube.app.core.domain.AuthRepository
import com.cleantube.app.core.domain.LibraryRepository
import com.cleantube.app.core.domain.SearchRepository
import com.cleantube.app.core.model.ChannelSummary
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.SearchFilter
import com.cleantube.app.core.model.SearchResultItem
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.player.PlayerManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    val submittedQuery: String = "",
    val hasSubmitted: Boolean = false,
    val showSuggestions: Boolean = true,
    val filter: SearchFilter = SearchFilter(),
    val history: List<String> = emptyList(),
    val suggestions: List<String> = emptyList(),
    val results: List<SearchResultItem> = emptyList(),
    val subscribedChannelUrls: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val nextPageToken: String? = null,
    val errorMessage: String? = null,
    val playlists: List<PlaylistSummary> = emptyList(),
    val selectedVideoForOptions: VideoItem? = null,
    val isInWatchLater: Boolean = false,
    val selectedVideoPlaylistIds: Set<String> = emptySet()
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val searchRepository: SearchRepository,
    private val libraryRepository: LibraryRepository,
    private val authRepository: AuthRepository,
    private val playerManager: PlayerManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val _toastMessageRes = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val toastMessageRes: SharedFlow<Int> = _toastMessageRes.asSharedFlow()

    private var watchProgressMap: Map<String, Pair<Float, Long>> = emptyMap()
    private var suggestionsJob: Job? = null
    private var searchJob: Job? = null
    private var loadMoreJob: Job? = null
    private var watchLaterObserverJob: Job? = null
    private var playlistIdsObserverJob: Job? = null

    init {
        observeLibraryData()
    }

    private fun observeLibraryData() {
        viewModelScope.launch {
            libraryRepository.observeSearchHistory().collect { history ->
                _uiState.update { it.copy(history = history) }
            }
        }

        viewModelScope.launch {
            libraryRepository.observeSubscriptions().collect { subs ->
                _uiState.update { it.copy(subscribedChannelUrls = subs.map { sub -> sub.url }.toSet()) }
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
                    if (state.results.isEmpty()) state
                    else state.copy(results = enrichResults(state.results))
                }
            }
        }
    }

    fun onQueryChange(newQuery: String) {
        _uiState.update {
            it.copy(
                query = newQuery,
                showSuggestions = true
            )
        }
        fetchSuggestionsDebounced(newQuery)
    }

    fun onFocusSearchBar() {
        _uiState.update { it.copy(showSuggestions = true) }
        if (_uiState.value.query.isNotBlank() && _uiState.value.suggestions.isEmpty()) {
            fetchSuggestionsDebounced(_uiState.value.query)
        }
    }

    fun clearQuery() {
        suggestionsJob?.cancel()
        _uiState.update {
            it.copy(
                query = "",
                suggestions = emptyList(),
                showSuggestions = true
            )
        }
    }

    fun insertSuggestion(suggestion: String) {
        _uiState.update {
            it.copy(
                query = suggestion,
                showSuggestions = true
            )
        }
        fetchSuggestionsDebounced(suggestion)
    }

    private fun fetchSuggestionsDebounced(query: String) {
        suggestionsJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(suggestions = emptyList()) }
            return
        }

        suggestionsJob = viewModelScope.launch {
            delay(SUGGESTION_DEBOUNCE_MS)
            val result = searchRepository.getSuggestions(trimmed)
            result.onSuccess { items ->
                _uiState.update { state ->
                    if (state.query.trim() == trimmed) {
                        state.copy(suggestions = items)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun executeSearch(
        query: String = _uiState.value.query,
        filter: SearchFilter = _uiState.value.filter
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return

        suggestionsJob?.cancel()
        searchJob?.cancel()
        loadMoreJob?.cancel()

        _uiState.update {
            it.copy(
                query = trimmed,
                submittedQuery = trimmed,
                hasSubmitted = true,
                showSuggestions = false,
                filter = filter,
                isLoading = true,
                isLoadingMore = false,
                nextPageToken = null,
                errorMessage = null,
                results = emptyList()
            )
        }

        viewModelScope.launch {
            libraryRepository.addSearchQuery(trimmed)
        }

        searchJob = viewModelScope.launch {
            val result = searchRepository.search(
                query = trimmed,
                filter = filter,
                pageToken = null
            )

            result.fold(
                onSuccess = { paged ->
                    val filtered = paged.items.filterNot { item ->
                        item is SearchResultItem.Video && item.item.isShortFormContent
                    }
                    _uiState.update { state ->
                        state.copy(
                            results = enrichResults(filtered),
                            nextPageToken = paged.nextPageToken,
                            isLoading = false,
                            errorMessage = null
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            errorMessage = error.localizedMessage
                        )
                    }
                }
            )
        }
    }

    fun applyFilter(filter: SearchFilter) {
        _uiState.update { it.copy(filter = filter) }
        val activeQuery = _uiState.value.submittedQuery.ifBlank { _uiState.value.query }.trim()
        if (activeQuery.isNotEmpty()) {
            executeSearch(query = activeQuery, filter = filter)
        }
    }

    fun loadMore() {
        val state = _uiState.value
        val token = state.nextPageToken
        val activeQuery = state.submittedQuery
        if (state.isLoading || state.isLoadingMore || token.isNullOrBlank() || activeQuery.isBlank()) {
            return
        }

        loadMoreJob?.cancel()
        _uiState.update { it.copy(isLoadingMore = true) }

        val activeFilter = state.filter
        loadMoreJob = viewModelScope.launch {
            val result = searchRepository.search(
                query = activeQuery,
                filter = activeFilter,
                pageToken = token
            )

            result.fold(
                onSuccess = { paged ->
                    val filtered = paged.items.filterNot { item ->
                        item is SearchResultItem.Video && item.item.isShortFormContent
                    }
                    _uiState.update { current ->
                        if (current.submittedQuery != activeQuery || current.filter != activeFilter) {
                            current.copy(isLoadingMore = false)
                        } else {
                            val existingKeys = current.results.map(::resultKey).toMutableSet()
                            val uniqueNew = filtered.filter { existingKeys.add(resultKey(it)) }
                            current.copy(
                                results = current.results + enrichResults(uniqueNew),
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

    fun toggleSubscription(channel: ChannelSummary) {
        viewModelScope.launch {
            val isSubscribed = channel.url in _uiState.value.subscribedChannelUrls
            if (isSubscribed) {
                libraryRepository.unsubscribe(channel.url)
            } else {
                libraryRepository.subscribe(channel)
            }
            authRepository.syncSubscribe(
                channelIdOrUrl = channel.id.ifBlank { channel.url },
                subscribe = !isSubscribed
            )
        }
    }

    fun removeHistoryItem(query: String) {
        viewModelScope.launch {
            libraryRepository.removeSearchQuery(query)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            libraryRepository.clearSearchHistory()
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

    private fun enrichResults(results: List<SearchResultItem>): List<SearchResultItem> {
        if (watchProgressMap.isEmpty()) return results
        return results.map { item ->
            if (item is SearchResultItem.Video) {
                val progress = watchProgressMap[item.item.id]
                if (progress != null) {
                    SearchResultItem.Video(
                        item.item.copy(
                            watchedProgress = progress.first,
                            savedPositionMs = progress.second
                        )
                    )
                } else {
                    item
                }
            } else {
                item
            }
        }
    }

    internal fun resultKey(item: SearchResultItem): String = when (item) {
        is SearchResultItem.Video -> "v_${item.item.id}"
        is SearchResultItem.Channel -> "c_${item.item.url}"
        is SearchResultItem.Playlist -> "p_${item.item.id}_${item.item.remoteUrl.orEmpty()}"
    }

    private companion object {
        const val SUGGESTION_DEBOUNCE_MS = 250L
    }
}
