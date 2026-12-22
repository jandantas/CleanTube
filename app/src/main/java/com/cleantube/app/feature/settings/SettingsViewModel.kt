package com.cleantube.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleantube.app.core.domain.AuthRepository
import com.cleantube.app.core.domain.LibraryRepository
import com.cleantube.app.core.domain.PreferencesRepository
import com.cleantube.app.core.model.AppSettings
import com.cleantube.app.core.model.ShortsDeepLinkBehavior
import com.cleantube.app.core.model.ThemeMode
import com.cleantube.app.core.model.YouTubeAccount
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val libraryRepository: LibraryRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    val account: StateFlow<YouTubeAccount> = authRepository.account
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = YouTubeAccount()
        )

    val settings: StateFlow<AppSettings> = preferencesRepository.settings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppSettings()
        )

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun showStatusMessage(message: String) {
        _statusMessage.value = message
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
        }
    }

    fun setDefaultQualityHeight(height: Int) {
        viewModelScope.launch {
            preferencesRepository.setDefaultQualityHeight(height)
        }
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAutoplayEnabled(enabled)
        }
    }

    fun setStrictShortDurationFilterEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setStrictShortDurationFilterEnabled(enabled)
        }
    }

    fun setShortsDeepLinkBehavior(behavior: ShortsDeepLinkBehavior) {
        viewModelScope.launch {
            preferencesRepository.setShortsDeepLinkBehavior(behavior)
        }
    }

    fun setHideComments(hidden: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setHideComments(hidden)
        }
    }

    fun setHideRecommendations(hidden: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setHideRecommendations(hidden)
        }
    }

    suspend fun exportBackupJson(): Result<String> =
        libraryRepository.exportBackupJson()

    suspend fun importBackupJson(json: String): Result<Unit> =
        libraryRepository.importBackupJson(json)

    suspend fun importTakeoutSubscriptions(content: String, fileName: String? = null): Result<Int> =
        libraryRepository.importTakeoutSubscriptions(content, fileName)

    suspend fun syncAccountSubscriptions(): Result<Int> =
        authRepository.syncAccountSubscriptions()

    fun signOut(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            authRepository.signOut()
            onDone()
        }
    }
}
