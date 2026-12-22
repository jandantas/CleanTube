package com.cleantube.app.feature.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleantube.app.core.domain.AuthRepository
import com.cleantube.app.core.model.YouTubeAccount
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class YouTubeLoginUiState(
    val isSyncing: Boolean = false,
    val errorMessage: String? = null,
    val completedAccount: YouTubeAccount? = null
)

@HiltViewModel
class YouTubeLoginViewModel @Inject constructor(
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(YouTubeLoginUiState())
    val uiState: StateFlow<YouTubeLoginUiState> = _uiState.asStateFlow()

    private var hasHandledSession = false

    fun completeLogin(cookieHeader: String) {
        if (hasHandledSession || _uiState.value.isSyncing) return
        hasHandledSession = true
        _uiState.update { it.copy(isSyncing = true, errorMessage = null) }

        viewModelScope.launch {
            val result = authRepository.saveSessionAndFetchProfile(cookieHeader)
            result.fold(
                onSuccess = { account ->
                    _uiState.update {
                        it.copy(
                            isSyncing = false,
                            completedAccount = account,
                            errorMessage = null
                        )
                    }
                },
                onFailure = { error ->
                    hasHandledSession = false
                    _uiState.update {
                        it.copy(
                            isSyncing = false,
                            errorMessage = error.localizedMessage
                        )
                    }
                }
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}
