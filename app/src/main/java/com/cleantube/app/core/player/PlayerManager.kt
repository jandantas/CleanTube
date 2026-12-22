package com.cleantube.app.core.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.cleantube.app.core.domain.LibraryRepository
import com.cleantube.app.core.domain.PreferencesRepository
import com.cleantube.app.core.domain.VideoRepository
import com.cleantube.app.core.model.AppSettings
import com.cleantube.app.core.model.StreamSource
import com.cleantube.app.core.model.SubtitleTrack
import com.cleantube.app.core.model.VideoDetails
import com.cleantube.app.core.model.VideoItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@OptIn(UnstableApi::class)
@Singleton
class PlayerManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val videoRepository: VideoRepository,
    private val libraryRepository: LibraryRepository,
    private val preferencesRepository: PreferencesRepository,
    private val okHttpClient: OkHttpClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var cachedSettings: AppSettings = AppSettings()
    private var loadJob: Job? = null
    private var pollingJob: Job? = null
    private var autoplayJob: Job? = null
    private var lastSavedAtMs: Long = 0L
    private var previousModeBeforeFullscreen: PlayerMode = PlayerMode.EXPANDED
    private var previousModeBeforePip: PlayerMode = PlayerMode.EXPANDED

    private val dataSourceFactory by lazy {
        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent(DEFAULT_USER_AGENT)
        DefaultDataSource.Factory(context, httpFactory)
    }

    private var _exoPlayer: ExoPlayer? = null
    val exoPlayer: ExoPlayer
        get() = _exoPlayer ?: createExoPlayer().also { _exoPlayer = it }

    private var mediaControllerFuture: ListenableFuture<MediaController>? = null

    init {
        scope.launch {
            preferencesRepository.settings.collect { settings ->
                cachedSettings = settings
            }
        }
    }

    private fun createExoPlayer(): ExoPlayer {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                addListener(playerListener)
            }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { state ->
                state.copy(
                    isPlaying = isPlaying,
                    isEnded = if (isPlaying) false else state.isEnded
                )
            }
            if (isPlaying) {
                ensureMediaSessionBound()
                startPolling()
            } else {
                updatePlaybackPositions()
                stopPolling()
                saveCurrentWatchProgress()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _uiState.update { it.copy(isBuffering = true, isEnded = false) }
                }

                Player.STATE_READY -> {
                    val duration = exoPlayer.duration.takeIf { it > 0L && it != C.TIME_UNSET }
                        ?: ((_uiState.value.details?.durationSeconds ?: _uiState.value.currentVideo?.durationSeconds ?: 0L) * 1000L)
                    _uiState.update {
                        it.copy(
                            isBuffering = false,
                            durationMs = duration,
                            playbackError = null
                        )
                    }
                    updatePlaybackPositions()
                }

                Player.STATE_ENDED -> {
                    _uiState.update {
                        it.copy(
                            isBuffering = false,
                            isPlaying = false,
                            isEnded = true,
                            positionMs = it.durationMs.takeIf { d -> d > 0L } ?: it.positionMs
                        )
                    }
                    stopPolling()
                    saveCurrentWatchProgress(forceEnded = true)
                    handleAutoplayIfEnabled()
                }

                Player.STATE_IDLE -> {
                    _uiState.update { it.copy(isBuffering = false) }
                    stopPolling()
                }
            }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            _uiState.update { it.copy(playbackSpeed = playbackParameters.speed) }
        }

        override fun onPlayerError(error: PlaybackException) {
            stopPolling()
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    playbackError = error.localizedMessage ?: "Erro ao reproduzir este vídeo."
                )
            }
        }
    }

    fun playVideo(
        video: VideoItem,
        startExpanded: Boolean = true,
        preserveMode: Boolean = false
    ) {
        val currentState = _uiState.value
        val previousVideo = currentState.currentVideo
        if (previousVideo != null && previousVideo.id != video.id) {
            saveCurrentWatchProgress()
        }

        loadJob?.cancel()
        autoplayJob?.cancel()

        val targetMode = when {
            preserveMode && currentState.mode != PlayerMode.HIDDEN -> currentState.mode
            startExpanded -> PlayerMode.EXPANDED
            else -> PlayerMode.MINI
        }

        // Stop any previous stream cleanly before loading the new video.
        if (previousVideo?.id != video.id) {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        }

        _uiState.value = PlayerUiState(
            mode = targetMode,
            currentVideo = video,
            details = null,
            isLoadingDetails = true,
            errorMessage = null,
            isPlaying = false,
            isBuffering = true,
            positionMs = 0L,
            durationMs = video.durationSeconds * 1000L,
            bufferedPositionMs = 0L,
            playbackSpeed = currentState.playbackSpeed,
            isBackgroundAudioMode = currentState.isBackgroundAudioMode,
            isEnded = false,
            playbackError = null
        )

        loadJob = scope.launch {
            val normalizedUrl = normalizeWatchUrl(video.url)
            val result = videoRepository.getVideoDetails(normalizedUrl)
            result.fold(
                onSuccess = { details ->
                    val mergedVideo = details.toVideoItem().copy(
                        channelAvatarUrl = details.channelAvatarUrl ?: video.channelAvatarUrl,
                        thumbnailUrl = details.thumbnailUrl.ifBlank { video.thumbnailUrl },
                        title = details.title.ifBlank { video.title },
                        channelName = details.channelName.ifBlank { video.channelName }
                    )

                    val qualities = buildAvailableQualities(details)
                    val defaultQuality = pickDefaultQuality(qualities, cachedSettings.defaultQualityHeight)

                    val durationMs = if (details.isLive) 0L else details.durationSeconds * 1000L
                    val savedPositionMs = if (!details.isLive) {
                        libraryRepository.getSavedPositionMs(details.id)
                    } else {
                        0L
                    }
                    val resumePositionMs = if (durationMs > 0L &&
                        savedPositionMs > MIN_RESUME_POSITION_MS &&
                        savedPositionMs < (durationMs * MAX_RESUME_RATIO).toLong()
                    ) {
                        savedPositionMs
                    } else {
                        0L
                    }

                    _uiState.update { state ->
                        state.copy(
                            currentVideo = mergedVideo,
                            details = details,
                            isLoadingDetails = false,
                            errorMessage = null,
                            availableQualities = qualities,
                            selectedQuality = defaultQuality,
                            availableSubtitles = details.subtitles,
                            selectedSubtitle = null,
                            durationMs = durationMs,
                            positionMs = resumePositionMs,
                            isEnded = false,
                            playbackError = null
                        )
                    }

                    prepareAndPlay(
                        details = details,
                        video = mergedVideo,
                        selectedQuality = defaultQuality,
                        selectedSubtitle = null,
                        backgroundAudioOnly = _uiState.value.isBackgroundAudioMode,
                        startPositionMs = resumePositionMs,
                        playWhenReady = true
                    )
                },
                onFailure = { error ->
                    _uiState.update { state ->
                        state.copy(
                            isLoadingDetails = false,
                            isBuffering = false,
                            errorMessage = error.localizedMessage
                                ?: "Não foi possível carregar os detalhes deste vídeo."
                        )
                    }
                }
            )
        }
    }

    fun playVideoByUrl(url: String, startExpanded: Boolean = true) {
        val normalizedUrl = normalizeWatchUrl(url)
        val videoId = extractVideoId(normalizedUrl) ?: normalizedUrl.hashCode().toString()
        val placeholder = VideoItem(
            id = videoId,
            url = normalizedUrl,
            title = "Carregando vídeo…",
            channelName = "",
            channelUrl = "",
            thumbnailUrl = if (extractVideoId(normalizedUrl) != null) {
                "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            } else {
                ""
            }
        )
        playVideo(placeholder, startExpanded = startExpanded)
    }

    fun togglePlayPause() {
        val player = exoPlayer
        if (_uiState.value.isEnded) {
            player.seekTo(0L)
            player.play()
            return
        }
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE && _uiState.value.details != null) {
                retryCurrentVideo()
            } else {
                startPlaybackService()
                player.play()
            }
        }
    }

    fun play() {
        startPlaybackService()
        exoPlayer.play()
    }

    fun pause() {
        exoPlayer.pause()
    }

    fun seekTo(ms: Long) {
        val state = _uiState.value
        val maxDuration = state.durationMs
        val target = if (maxDuration > 0L) ms.coerceIn(0L, maxDuration) else ms.coerceAtLeast(0L)
        exoPlayer.seekTo(target)
        _uiState.update { it.copy(positionMs = target, isEnded = false) }
    }

    fun seekBy(deltaMs: Long) {
        val current = exoPlayer.currentPosition.coerceAtLeast(0L)
        seekTo(current + deltaMs)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        exoPlayer.setPlaybackParameters(PlaybackParameters(clamped))
        _uiState.update { it.copy(playbackSpeed = clamped) }
    }

    fun selectQuality(source: StreamSource) {
        val state = _uiState.value
        val details = state.details ?: return
        val video = state.currentVideo ?: return

        val currentPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
        val shouldPlay = exoPlayer.playWhenReady && !state.isEnded

        _uiState.update {
            it.copy(
                selectedQuality = source,
                isBackgroundAudioMode = false,
                playbackError = null
            )
        }

        prepareAndPlay(
            details = details,
            video = video,
            selectedQuality = source,
            selectedSubtitle = state.selectedSubtitle,
            backgroundAudioOnly = false,
            startPositionMs = currentPosition,
            playWhenReady = shouldPlay
        )
    }

    fun selectSubtitle(track: SubtitleTrack?) {
        val state = _uiState.value
        val details = state.details ?: return
        val video = state.currentVideo ?: return

        val currentPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
        val shouldPlay = exoPlayer.playWhenReady && !state.isEnded

        _uiState.update { it.copy(selectedSubtitle = track) }

        val textDisabled = track == null
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, textDisabled)
            .apply {
                if (track != null) {
                    setPreferredTextLanguage(track.languageTag)
                }
            }
            .build()

        prepareAndPlay(
            details = details,
            video = video,
            selectedQuality = state.selectedQuality,
            selectedSubtitle = track,
            backgroundAudioOnly = state.isBackgroundAudioMode,
            startPositionMs = currentPosition,
            playWhenReady = shouldPlay
        )
    }

    fun toggleBackgroundAudioMode() {
        val state = _uiState.value
        val enableAudioOnly = !state.isBackgroundAudioMode
        _uiState.update { it.copy(isBackgroundAudioMode = enableAudioOnly) }

        val details = state.details ?: return
        val video = state.currentVideo ?: return
        if (details.audioStreams.isEmpty()) return

        val currentPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
        val shouldPlay = exoPlayer.playWhenReady && !state.isEnded

        prepareAndPlay(
            details = details,
            video = video,
            selectedQuality = state.selectedQuality,
            selectedSubtitle = state.selectedSubtitle,
            backgroundAudioOnly = enableAudioOnly,
            startPositionMs = currentPosition,
            playWhenReady = shouldPlay
        )
    }

    fun setMode(mode: PlayerMode) {
        val current = _uiState.value.mode
        if (mode == PlayerMode.FULLSCREEN && current != PlayerMode.FULLSCREEN && current != PlayerMode.PIP) {
            previousModeBeforeFullscreen = if (current == PlayerMode.HIDDEN) PlayerMode.EXPANDED else current
        }
        if (mode == PlayerMode.PIP && current != PlayerMode.PIP) {
            previousModeBeforePip = if (current == PlayerMode.HIDDEN) PlayerMode.EXPANDED else current
        }
        _uiState.update { it.copy(mode = mode) }
    }

    fun expand() {
        if (_uiState.value.currentVideo != null) {
            setMode(PlayerMode.EXPANDED)
        }
    }

    fun minimize() {
        if (_uiState.value.currentVideo != null) {
            setMode(PlayerMode.MINI)
        }
    }

    fun enterFullscreen() {
        if (_uiState.value.currentVideo != null) {
            setMode(PlayerMode.FULLSCREEN)
        }
    }

    fun exitFullscreen() {
        if (_uiState.value.mode == PlayerMode.FULLSCREEN) {
            setMode(previousModeBeforeFullscreen.takeIf { it != PlayerMode.HIDDEN } ?: PlayerMode.EXPANDED)
        }
    }

    fun enterPip() {
        if (_uiState.value.currentVideo != null) {
            setMode(PlayerMode.PIP)
        }
    }

    fun exitPip() {
        if (_uiState.value.mode == PlayerMode.PIP) {
            setMode(previousModeBeforePip.takeIf { it != PlayerMode.HIDDEN } ?: PlayerMode.EXPANDED)
        }
    }

    fun close() {
        loadJob?.cancel()
        autoplayJob?.cancel()
        stopPolling()
        saveCurrentWatchProgress()

        _exoPlayer?.let { player ->
            player.stop()
            player.clearMediaItems()
        }

        _uiState.value = PlayerUiState(
            mode = PlayerMode.HIDDEN,
            playbackSpeed = _uiState.value.playbackSpeed
        )
    }

    fun retryCurrentVideo() {
        val state = _uiState.value
        val video = state.currentVideo ?: return
        val details = state.details
        if (details == null) {
            playVideo(video, preserveMode = true)
        } else {
            val resumePos = exoPlayer.currentPosition.takeIf { it > 0L } ?: state.positionMs
            _uiState.update { it.copy(playbackError = null, isBuffering = true, isEnded = false) }
            prepareAndPlay(
                details = details,
                video = video,
                selectedQuality = state.selectedQuality,
                selectedSubtitle = state.selectedSubtitle,
                backgroundAudioOnly = state.isBackgroundAudioMode,
                startPositionMs = resumePos,
                playWhenReady = true
            )
        }
    }

    fun buildMediaMetadata(video: VideoItem): MediaMetadata {
        val artworkUri = video.thumbnailUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
        return MediaMetadata.Builder()
            .setTitle(video.title)
            .setArtist(video.channelName)
            .setDisplayTitle(video.title)
            .setSubtitle(video.channelName)
            .apply {
                if (artworkUri != null) {
                    setArtworkUri(artworkUri)
                }
            }
            .build()
    }

    private fun prepareAndPlay(
        details: VideoDetails,
        video: VideoItem,
        selectedQuality: StreamSource?,
        selectedSubtitle: SubtitleTrack?,
        backgroundAudioOnly: Boolean,
        startPositionMs: Long,
        playWhenReady: Boolean
    ) {
        val mediaSource = buildMediaSource(
            details = details,
            video = video,
            selectedQuality = selectedQuality,
            selectedSubtitle = selectedSubtitle,
            backgroundAudioOnly = backgroundAudioOnly
        )

        if (mediaSource == null) {
            _uiState.update {
                it.copy(
                    isBuffering = false,
                    playbackError = "Nenhum stream compatível encontrado para este vídeo."
                )
            }
            return
        }

        val player = exoPlayer
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, selectedSubtitle == null)
            .apply {
                if (selectedSubtitle != null) {
                    setPreferredTextLanguage(selectedSubtitle.languageTag)
                }
            }
            .build()

        player.setMediaSource(mediaSource, startPositionMs.coerceAtLeast(0L))
        player.setPlaybackParameters(PlaybackParameters(_uiState.value.playbackSpeed))
        player.playWhenReady = playWhenReady
        player.prepare()

        startPlaybackService()
    }

    private fun buildMediaSource(
        details: VideoDetails,
        video: VideoItem,
        selectedQuality: StreamSource?,
        selectedSubtitle: SubtitleTrack?,
        backgroundAudioOnly: Boolean
    ): MediaSource? {
        val metadata = buildMediaMetadata(video)
        val bestAudio = selectBestAudioStream(details.audioStreams)

        val subtitleConfig = selectedSubtitle?.let { track ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(track.url))
                .setMimeType(normalizeSubtitleMimeType(track.mimeType, track.url))
                .setLanguage(track.languageTag)
                .setLabel(track.displayName)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
        }

        // 1. Audio-only mode
        if (backgroundAudioOnly && bestAudio != null) {
            val audioItem = MediaItem.Builder()
                .setMediaId(details.id)
                .setUri(bestAudio.url)
                .setMediaMetadata(metadata)
                .build()
            return ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(audioItem)
        }

        // 2. Live or HLS stream
        if ((details.isLive || selectedQuality == null) && !details.hlsUrl.isNullOrBlank()) {
            val hlsItem = MediaItem.Builder()
                .setMediaId(details.id)
                .setUri(details.hlsUrl)
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .setMediaMetadata(metadata)
                .apply {
                    if (subtitleConfig != null) {
                        setSubtitleConfigurations(listOf(subtitleConfig))
                    }
                }
                .build()
            return HlsMediaSource.Factory(dataSourceFactory).createMediaSource(hlsItem)
        }

        // 3. Selected video-only HD stream merged with best audio (+ optional subtitle)
        if (selectedQuality != null && selectedQuality.isVideoOnly && bestAudio != null) {
            val videoItem = MediaItem.Builder()
                .setMediaId(details.id)
                .setUri(selectedQuality.url)
                .setMediaMetadata(metadata)
                .build()
            val audioItem = MediaItem.Builder()
                .setUri(bestAudio.url)
                .build()

            val videoSource = ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(videoItem)
            val audioSource = ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(audioItem)

            return if (subtitleConfig != null) {
                val subtitleSource = SingleSampleMediaSource.Factory(dataSourceFactory)
                    .createMediaSource(subtitleConfig, C.TIME_UNSET)
                MergingMediaSource(videoSource, audioSource, subtitleSource)
            } else {
                MergingMediaSource(videoSource, audioSource)
            }
        }

        // 4. Progressive stream (video + audio muxed)
        val progressiveStream = selectedQuality?.takeIf { !it.isVideoOnly && !it.isAudioOnly }
            ?: details.progressiveVideoStreams.maxByOrNull { it.height }
        if (progressiveStream != null) {
            val progressiveItem = MediaItem.Builder()
                .setMediaId(details.id)
                .setUri(progressiveStream.url)
                .setMediaMetadata(metadata)
                .apply {
                    if (subtitleConfig != null) {
                        setSubtitleConfigurations(listOf(subtitleConfig))
                    }
                }
                .build()
            return DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(progressiveItem)
        }

        // 5. Fallback to DASH MPD
        if (!details.dashMpdUrl.isNullOrBlank()) {
            val dashItem = MediaItem.Builder()
                .setMediaId(details.id)
                .setUri(details.dashMpdUrl)
                .setMimeType(MimeTypes.APPLICATION_MPD)
                .setMediaMetadata(metadata)
                .apply {
                    if (subtitleConfig != null) {
                        setSubtitleConfigurations(listOf(subtitleConfig))
                    }
                }
                .build()
            return DashMediaSource.Factory(dataSourceFactory).createMediaSource(dashItem)
        }

        // 6. Fallback to HLS
        if (!details.hlsUrl.isNullOrBlank()) {
            val hlsItem = MediaItem.Builder()
                .setMediaId(details.id)
                .setUri(details.hlsUrl)
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .setMediaMetadata(metadata)
                .apply {
                    if (subtitleConfig != null) {
                        setSubtitleConfigurations(listOf(subtitleConfig))
                    }
                }
                .build()
            return HlsMediaSource.Factory(dataSourceFactory).createMediaSource(hlsItem)
        }

        // 7. Last resort: audio stream
        if (bestAudio != null) {
            val audioItem = MediaItem.Builder()
                .setMediaId(details.id)
                .setUri(bestAudio.url)
                .setMediaMetadata(metadata)
                .build()
            return ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(audioItem)
        }

        return null
    }

    private fun buildAvailableQualities(details: VideoDetails): List<StreamSource> {
        val canMergeAudio = details.audioStreams.isNotEmpty()
        val byHeight = linkedMapOf<Int, StreamSource>()

        val candidates = buildList {
            if (canMergeAudio) addAll(details.videoOnlyStreams)
            addAll(details.progressiveVideoStreams)
        }

        for (source in candidates) {
            if (source.height <= 0) continue
            val existing = byHeight[source.height]
            if (existing == null) {
                byHeight[source.height] = source
            } else {
                // Prefer progressive at <= 360p for faster startup, video-only at higher res when bitrate/fps is better
                val preferNew = when {
                    source.height > 720 && source.isVideoOnly && !existing.isVideoOnly -> true
                    source.isVideoOnly == existing.isVideoOnly && source.bitrate > existing.bitrate -> true
                    source.isVideoOnly == existing.isVideoOnly && source.fps > existing.fps -> true
                    else -> false
                }
                if (preferNew) {
                    byHeight[source.height] = source
                }
            }
        }

        return byHeight.values.sortedByDescending { it.height }
    }

    private fun pickDefaultQuality(qualities: List<StreamSource>, preferredHeight: Int): StreamSource? {
        if (qualities.isEmpty()) return null
        val exactOrLower = qualities.filter { it.height <= preferredHeight }.maxByOrNull { it.height }
        return exactOrLower ?: qualities.minByOrNull { abs(it.height - preferredHeight) }
    }

    private fun selectBestAudioStream(audioStreams: List<StreamSource>): StreamSource? {
        if (audioStreams.isEmpty()) return null
        val m4aStreams = audioStreams.filter {
            it.mimeType.contains("mp4", ignoreCase = true) ||
                it.formatName.contains("m4a", ignoreCase = true)
        }
        return (if (m4aStreams.isNotEmpty()) m4aStreams else audioStreams)
            .maxByOrNull { it.bitrate }
    }

    private fun startPolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch {
            while (isActive) {
                updatePlaybackPositions()
                val now = System.currentTimeMillis()
                if (now - lastSavedAtMs >= WATCH_PROGRESS_SAVE_INTERVAL_MS) {
                    saveCurrentWatchProgress()
                }
                delay(POSITION_POLL_INTERVAL_MS)
            }
        }
    }

    private fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    private fun updatePlaybackPositions() {
        val player = _exoPlayer ?: return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val buffered = player.bufferedPosition.coerceAtLeast(0L)
        val duration = player.duration.takeIf { it > 0L && it != C.TIME_UNSET }
            ?: _uiState.value.durationMs

        _uiState.update { state ->
            state.copy(
                positionMs = pos,
                bufferedPositionMs = buffered,
                durationMs = duration
            )
        }
    }

    private fun saveCurrentWatchProgress(forceEnded: Boolean = false) {
        val state = _uiState.value
        val video = state.currentVideo ?: return
        if (state.details?.isLive == true || video.isLive) return
        if (video.title == "Carregando vídeo…" && state.details == null) return

        val durationMs = state.durationMs
        val positionMs = if (forceEnded && durationMs > 0L) durationMs else {
            _exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: state.positionMs
        }
        if (positionMs < MIN_HISTORY_SAVE_MS && !forceEnded) return

        lastSavedAtMs = System.currentTimeMillis()
        scope.launch(Dispatchers.IO) {
            runCatching {
                libraryRepository.upsertWatchHistory(
                    video = video,
                    positionMs = positionMs,
                    durationMs = durationMs
                )
            }
        }
    }

    private fun handleAutoplayIfEnabled() {
        if (!cachedSettings.autoplayEnabled) return
        val state = _uiState.value
        val nextVideo = state.details?.relatedVideos?.firstOrNull() ?: return
        autoplayJob?.cancel()
        autoplayJob = scope.launch {
            delay(AUTOPLAY_DELAY_MS)
            val currentMode = _uiState.value.mode
            if (currentMode != PlayerMode.HIDDEN && _uiState.value.isEnded) {
                playVideo(nextVideo, preserveMode = true)
            }
        }
    }

    private fun startPlaybackService() {
        ensureMediaSessionBound()
    }

    private fun ensureMediaSessionBound() {
        if (mediaControllerFuture != null) return
        runCatching {
            val sessionToken = SessionToken(
                context,
                ComponentName(context, PlaybackService::class.java)
            )
            val future = MediaController.Builder(context, sessionToken).buildAsync()
            mediaControllerFuture = future
            future.addListener(
                {
                    if (runCatching { future.get() }.isFailure) {
                        mediaControllerFuture = null
                    }
                },
                ContextCompat.getMainExecutor(context)
            )
        }
    }

    private fun normalizeSubtitleMimeType(rawMime: String, url: String): String {
        val lowerMime = rawMime.lowercase()
        val lowerUrl = url.lowercase()
        return when {
            lowerMime.contains("vtt") || lowerUrl.contains("fmt=vtt") || lowerUrl.endsWith(".vtt") ->
                MimeTypes.TEXT_VTT
            lowerMime.contains("ttml") || lowerMime.contains("xml") || lowerUrl.contains("fmt=ttml") ->
                MimeTypes.APPLICATION_TTML
            lowerMime.contains("srt") || lowerMime.contains("subrip") || lowerUrl.endsWith(".srt") ->
                MimeTypes.APPLICATION_SUBRIP
            lowerMime.contains("ssa") || lowerMime.contains("ass") ->
                MimeTypes.TEXT_SSA
            lowerMime.startsWith("text/") || lowerMime.startsWith("application/") ->
                rawMime
            else -> MimeTypes.TEXT_VTT
        }
    }

    private fun normalizeWatchUrl(url: String): String {
        val id = extractVideoId(url)
        return if (id != null && (url.contains("/shorts/") || url.contains("youtu.be/") || url.contains("/live/"))) {
            "https://www.youtube.com/watch?v=$id"
        } else {
            url
        }
    }

    private fun extractVideoId(url: String): String? {
        return runCatching {
            val uri = Uri.parse(url)
            val host = uri.host?.lowercase().orEmpty()
            val pathSegments = uri.pathSegments
            when {
                host.contains("youtu.be") -> pathSegments.firstOrNull()
                pathSegments.size >= 2 && (pathSegments[0] == "shorts" || pathSegments[0] == "live" || pathSegments[0] == "embed") ->
                    pathSegments[1]
                else -> uri.getQueryParameter("v")
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    companion object {
        private const val POSITION_POLL_INTERVAL_MS = 500L
        private const val WATCH_PROGRESS_SAVE_INTERVAL_MS = 10_000L
        private const val MIN_RESUME_POSITION_MS = 5_000L
        private const val MIN_HISTORY_SAVE_MS = 2_000L
        private const val MAX_RESUME_RATIO = 0.95
        private const val AUTOPLAY_DELAY_MS = 1_200L
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }
}
