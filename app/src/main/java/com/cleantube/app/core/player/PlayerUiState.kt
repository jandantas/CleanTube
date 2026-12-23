package com.cleantube.app.core.player

import androidx.compose.runtime.Immutable
import com.cleantube.app.core.model.AudioTrackOption
import com.cleantube.app.core.model.StreamSource
import com.cleantube.app.core.model.SubtitleTrack
import com.cleantube.app.core.model.VideoDetails
import com.cleantube.app.core.model.VideoItem

enum class PlayerMode {
    HIDDEN,
    MINI,
    EXPANDED,
    FULLSCREEN,
    PIP
}

@Immutable
data class PlayerUiState(
    val mode: PlayerMode = PlayerMode.HIDDEN,
    val currentVideo: VideoItem? = null,
    val details: VideoDetails? = null,
    val isLoadingDetails: Boolean = false,
    val errorMessage: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val availableQualities: List<StreamSource> = emptyList(),
    val selectedQuality: StreamSource? = null,
    val availableAudioTracks: List<AudioTrackOption> = emptyList(),
    val selectedAudioTrack: AudioTrackOption? = null,
    val availableSubtitles: List<SubtitleTrack> = emptyList(),
    val selectedSubtitle: SubtitleTrack? = null,
    val isBackgroundAudioMode: Boolean = false,
    val isEnded: Boolean = false,
    val playbackError: String? = null
) {
    val progress: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val bufferedProgress: Float
        get() = if (durationMs > 0L) (bufferedPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val isVisible: Boolean
        get() = mode != PlayerMode.HIDDEN && currentVideo != null
}
