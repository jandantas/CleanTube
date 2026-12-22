package com.cleantube.app.feature.you

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleantube.app.core.domain.AuthRepository
import com.cleantube.app.core.domain.LibraryRepository
import com.cleantube.app.core.model.ChannelSummary
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.PlaylistWithVideos
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.model.YouTubeAccount
import com.cleantube.app.core.player.PlayerManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class YouViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val authRepository: AuthRepository,
    private val playerManager: PlayerManager
) : ViewModel() {

    val account: StateFlow<YouTubeAccount> = authRepository.account
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = YouTubeAccount()
        )

    private val _isSyncingAccount = MutableStateFlow(false)
    val isSyncingAccount: StateFlow<Boolean> = _isSyncingAccount.asStateFlow()

    val watchHistory: StateFlow<List<VideoItem>> = libraryRepository.observeWatchHistory()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val playlists: StateFlow<List<PlaylistSummary>> = libraryRepository.observePlaylists()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val subscriptions: StateFlow<List<ChannelSummary>> = libraryRepository.observeSubscriptions()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun showStatusMessage(message: String) {
        _statusMessage.value = message
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun playVideo(video: VideoItem) {
        playerManager.playVideo(video, startExpanded = true)
    }

    fun createPlaylist(title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            libraryRepository.createPlaylist(trimmed)
        }
    }

    fun deletePlaylist(id: String) {
        viewModelScope.launch {
            libraryRepository.deletePlaylist(id)
        }
    }

    fun removeFromHistory(videoId: String) {
        viewModelScope.launch {
            libraryRepository.removeFromHistory(videoId)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            libraryRepository.clearWatchHistory()
        }
    }

    fun removeFromPlaylist(playlistId: String, videoId: String) {
        viewModelScope.launch {
            libraryRepository.removeVideoFromPlaylist(playlistId, videoId)
        }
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

    fun observePlaylistWithVideos(playlistId: String): Flow<PlaylistWithVideos?> =
        libraryRepository.observePlaylistWithVideos(playlistId)

    fun observeIsInWatchLater(videoId: String): Flow<Boolean> =
        libraryRepository.observeIsInWatchLater(videoId)

    fun observeVideoPlaylistIds(videoId: String): Flow<Set<String>> =
        libraryRepository.observeVideoPlaylistIds(videoId)

    suspend fun exportBackupJson(): Result<String> =
        libraryRepository.exportBackupJson()

    suspend fun importBackupJson(json: String): Result<Unit> =
        libraryRepository.importBackupJson(json)

    suspend fun importTakeoutSubscriptions(content: String, fileName: String? = null): Result<Int> =
        libraryRepository.importTakeoutSubscriptions(content, fileName)

    fun syncAccountSubscriptions(onResult: (Result<Int>) -> Unit = {}) {
        if (_isSyncingAccount.value) return
        _isSyncingAccount.value = true
        viewModelScope.launch {
            val result = authRepository.syncAccountSubscriptions()
            _isSyncingAccount.value = false
            onResult(result)
        }
    }

    fun signOut(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            authRepository.signOut()
            onDone()
        }
    }
}
