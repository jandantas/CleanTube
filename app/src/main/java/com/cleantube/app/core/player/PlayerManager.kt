package com.cleantube.app.core.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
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
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.DefaultDashChunkSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.cleantube.app.BuildConfig
import com.cleantube.app.core.domain.LibraryRepository
import com.cleantube.app.core.domain.PreferencesRepository
import com.cleantube.app.core.domain.VideoRepository
import com.cleantube.app.core.model.AppSettings
import com.cleantube.app.core.model.AudioTrackOption
import com.cleantube.app.core.model.StreamDelivery
import com.cleantube.app.core.model.StreamSource
import com.cleantube.app.core.model.SubtitleTrack
import com.cleantube.app.core.model.VideoDetails
import com.cleantube.app.core.model.VideoItem
import com.google.common.util.concurrent.ListenableFuture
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
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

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
    private var stallWatchdogJob: Job? = null
    private var lastSavedAtMs: Long = 0L
    private var previousModeBeforeFullscreen: PlayerMode = PlayerMode.EXPANDED
    private var previousModeBeforePip: PlayerMode = PlayerMode.EXPANDED
    private var fallbackCandidates: List<PlaybackCandidate> = emptyList()
    private var fallbackIndex: Int = 0
    private var lastPlayContextSubtitle: SubtitleTrack? = null
    private var lastPlayWhenReady: Boolean = true

    private val mediaCache: SimpleCache by lazy {
        val cacheDir = File(context.cacheDir, CACHE_FOLDER_NAME)
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
        val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)
        SimpleCache(cacheDir, evictor, StandaloneDatabaseProvider(context))
    }

    private fun wrapWithDiskCache(upstream: DataSource.Factory): DataSource.Factory {
        val cacheSinkFactory = CacheDataSink.Factory()
            .setCache(mediaCache)
            .setFragmentSize(CACHE_FRAGMENT_BYTES)
        return CacheDataSource.Factory()
            .setCache(mediaCache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheReadDataSourceFactory(FileDataSource.Factory())
            .setCacheWriteDataSinkFactory(cacheSinkFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    private val ytDashDataSourceFactory: DataSource.Factory by lazy {
        val httpFactory = YoutubeOkHttpDataSource.Factory(
            okHttpClient = okHttpClient,
            rangeParameterEnabled = true,
            rnParameterEnabled = true
        )
        wrapWithDiskCache(DefaultDataSource.Factory(context, httpFactory))
    }

    private val ytProgressiveDataSourceFactory: DataSource.Factory by lazy {
        val httpFactory = YoutubeOkHttpDataSource.Factory(
            okHttpClient = okHttpClient,
            rangeParameterEnabled = false,
            rnParameterEnabled = true
        )
        wrapWithDiskCache(DefaultDataSource.Factory(context, httpFactory))
    }

    private val ytHlsDataSourceFactory: DataSource.Factory by lazy {
        val httpFactory = YoutubeOkHttpDataSource.Factory(
            okHttpClient = okHttpClient,
            rangeParameterEnabled = false,
            rnParameterEnabled = false
        )
        DefaultDataSource.Factory(context, httpFactory)
    }

    private val subtitleDataSourceFactory: DataSource.Factory by lazy {
        val httpFactory = YoutubeOkHttpDataSource.Factory(
            okHttpClient = okHttpClient,
            rangeParameterEnabled = false,
            rnParameterEnabled = false
        )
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

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                MIN_BUFFER_MS,
                MAX_BUFFER_MS,
                BUFFER_FOR_PLAYBACK_MS,
                BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .setBackBuffer(BACK_BUFFER_DURATION_MS, /* retainBackBufferFromKeyframe = */ false)
            .build()

        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(ytProgressiveDataSourceFactory))
            .setLoadControl(loadControl)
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
                    startStallWatchdog()
                }

                Player.STATE_READY -> {
                    cancelStallWatchdog()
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
                    cancelStallWatchdog()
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
                    cancelStallWatchdog()
                    _uiState.update { it.copy(isBuffering = false) }
                    stopPolling()
                }
            }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            _uiState.update { it.copy(playbackSpeed = playbackParameters.speed) }
        }

        override fun onPlayerError(error: PlaybackException) {
            cancelStallWatchdog()
            stopPolling()
            if (BuildConfig.DEBUG) {
                Log.w(
                    TAG_PLAYER,
                    "onPlayerError idx=$fallbackIndex/${fallbackCandidates.size} code=${error.errorCodeName} msg=${error.message}"
                )
            }
            if (tryNextFallbackCandidate()) {
                return
            }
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
        cancelStallWatchdog()
        fallbackCandidates = emptyList()
        fallbackIndex = 0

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
            val result = fetchVideoDetailsWithRetry(normalizedUrl)
            result.fold(
                onSuccess = { details ->
                    val mergedVideo = details.toVideoItem().copy(
                        channelAvatarUrl = details.channelAvatarUrl ?: video.channelAvatarUrl,
                        thumbnailUrl = details.thumbnailUrl.ifBlank { video.thumbnailUrl },
                        title = details.title.ifBlank { video.title },
                        channelName = details.channelName.ifBlank { video.channelName }
                    )

                    val qualities = StreamSelector.buildAvailableQualities(details)
                    val defaultQuality = StreamSelector.pickDefaultQuality(
                        qualities,
                        cachedSettings.defaultQualityHeight
                    )
                    val audioTracks = StreamSelector.buildAudioTrackOptions(details.audioStreams)
                    val defaultAudioTrack = audioTracks.firstOrNull()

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

                    if (BuildConfig.DEBUG) {
                        Log.d(
                            TAG_PLAYER,
                            "loaded id=${details.id} audioTracks=${audioTracks.size} selectedAudio=${defaultAudioTrack?.displayName}(${defaultAudioTrack?.trackType}) quality=${defaultQuality?.qualityLabel}/${defaultQuality?.codec}/${defaultQuality?.delivery} prog=${details.progressiveVideoStreams.size} vo=${details.videoOnlyStreams.size} ao=${details.audioStreams.size} hls=${!details.hlsUrl.isNullOrBlank()} dash=${!details.dashMpdUrl.isNullOrBlank()}"
                        )
                    }

                    _uiState.update { state ->
                        state.copy(
                            currentVideo = mergedVideo,
                            details = details,
                            isLoadingDetails = false,
                            errorMessage = null,
                            availableQualities = qualities,
                            selectedQuality = defaultQuality,
                            availableAudioTracks = audioTracks,
                            selectedAudioTrack = defaultAudioTrack,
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
                        selectedAudioTrackId = defaultAudioTrack?.id,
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
            selectedAudioTrackId = state.selectedAudioTrack?.id,
            selectedSubtitle = state.selectedSubtitle,
            backgroundAudioOnly = false,
            startPositionMs = currentPosition,
            playWhenReady = shouldPlay
        )
    }

    fun selectAudioTrack(option: AudioTrackOption) {
        val state = _uiState.value
        val details = state.details ?: return
        val video = state.currentVideo ?: return

        val currentPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
        val shouldPlay = exoPlayer.playWhenReady && !state.isEnded

        _uiState.update {
            it.copy(
                selectedAudioTrack = option,
                playbackError = null
            )
        }

        prepareAndPlay(
            details = details,
            video = video,
            selectedQuality = state.selectedQuality,
            selectedAudioTrackId = option.id,
            selectedSubtitle = state.selectedSubtitle,
            backgroundAudioOnly = state.isBackgroundAudioMode,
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
            selectedAudioTrackId = state.selectedAudioTrack?.id,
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
            selectedAudioTrackId = state.selectedAudioTrack?.id,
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
        cancelStallWatchdog()
        fallbackCandidates = emptyList()
        fallbackIndex = 0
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
                selectedAudioTrackId = state.selectedAudioTrack?.id,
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

    private suspend fun fetchVideoDetailsWithRetry(normalizedUrl: String): Result<VideoDetails> {
        var lastError: Throwable? = null
        repeat(2) { attempt ->
            val res = runCatching {
                withTimeout(DETAILS_FETCH_TIMEOUT_MS) {
                    videoRepository.getVideoDetails(normalizedUrl).getOrThrow()
                }
            }
            if (res.isSuccess) return res
            lastError = res.exceptionOrNull()
            if (BuildConfig.DEBUG) {
                Log.w(TAG_PLAYER, "details fetch attempt=$attempt failed=${lastError?.message}")
            }
            if (attempt == 0) {
                delay(600L)
            }
        }
        return Result.failure(lastError ?: IllegalStateException("Falha ao carregar vídeo"))
    }

    private fun prepareAndPlay(
        details: VideoDetails,
        video: VideoItem,
        selectedQuality: StreamSource?,
        selectedAudioTrackId: String?,
        selectedSubtitle: SubtitleTrack?,
        backgroundAudioOnly: Boolean,
        startPositionMs: Long,
        playWhenReady: Boolean
    ) {
        lastPlayContextSubtitle = selectedSubtitle
        lastPlayWhenReady = playWhenReady
        fallbackCandidates = StreamSelector.buildFallbackPlan(
            details = details,
            selectedQuality = selectedQuality,
            selectedAudioTrackId = selectedAudioTrackId,
            backgroundAudioOnly = backgroundAudioOnly
        )
        fallbackIndex = 0

        if (fallbackCandidates.isEmpty()) {
            _uiState.update {
                it.copy(
                    isBuffering = false,
                    playbackError = "Nenhum stream compatível encontrado para este vídeo."
                )
            }
            return
        }

        playCandidateAt(
            index = 0,
            details = details,
            video = video,
            selectedSubtitle = selectedSubtitle,
            startPositionMs = startPositionMs,
            playWhenReady = playWhenReady
        )
    }

    private fun playCandidateAt(
        index: Int,
        details: VideoDetails,
        video: VideoItem,
        selectedSubtitle: SubtitleTrack?,
        startPositionMs: Long,
        playWhenReady: Boolean
    ) {
        val candidate = fallbackCandidates.getOrNull(index) ?: return
        fallbackIndex = index

        if (BuildConfig.DEBUG) {
            Log.d(TAG_PLAYER, "playing candidate[$index/${fallbackCandidates.size}] label=${candidate.label} pos=$startPositionMs")
        }

        val mediaSource = buildMediaSourceForCandidate(
            candidate = candidate,
            details = details,
            video = video,
            selectedSubtitle = selectedSubtitle
        )

        val player = exoPlayer
        val preferredAudioLocale = _uiState.value.selectedAudioTrack?.locale
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, selectedSubtitle == null)
            .setPreferredAudioRoleFlags(C.ROLE_FLAG_MAIN)
            .apply {
                if (selectedSubtitle != null) {
                    setPreferredTextLanguage(selectedSubtitle.languageTag)
                }
                if (!preferredAudioLocale.isNullOrBlank()) {
                    setPreferredAudioLanguage(preferredAudioLocale)
                }
            }
            .build()

        player.setMediaSource(mediaSource, startPositionMs.coerceAtLeast(0L))
        player.setPlaybackParameters(PlaybackParameters(_uiState.value.playbackSpeed))
        player.playWhenReady = playWhenReady
        player.prepare()

        startPlaybackService()
    }

    private fun tryNextFallbackCandidate(): Boolean {
        val state = _uiState.value
        val details = state.details ?: return false
        val video = state.currentVideo ?: return false
        val nextIndex = fallbackIndex + 1
        if (nextIndex >= fallbackCandidates.size) return false

        val resumePos = exoPlayer.currentPosition.coerceAtLeast(state.positionMs)
        _uiState.update { it.copy(isBuffering = true, playbackError = null) }
        playCandidateAt(
            index = nextIndex,
            details = details,
            video = video,
            selectedSubtitle = lastPlayContextSubtitle,
            startPositionMs = resumePos,
            playWhenReady = lastPlayWhenReady
        )
        return true
    }

    private fun startStallWatchdog() {
        cancelStallWatchdog()
        val initialPos = _exoPlayer?.currentPosition ?: 0L
        stallWatchdogJob = scope.launch {
            delay(BUFFER_STALL_TIMEOUT_MS)
            val player = _exoPlayer ?: return@launch
            val state = _uiState.value
            val stillStalled = state.mode != PlayerMode.HIDDEN &&
                player.playWhenReady &&
                player.playbackState == Player.STATE_BUFFERING &&
                player.currentPosition <= initialPos + 250L
            if (stillStalled) {
                if (BuildConfig.DEBUG) {
                    Log.w(TAG_PLAYER, "buffering stall detected at pos=$initialPos, trying next fallback")
                }
                tryNextFallbackCandidate()
            }
        }
    }

    private fun cancelStallWatchdog() {
        stallWatchdogJob?.cancel()
        stallWatchdogJob = null
    }

    private fun createSourceForStream(
        stream: StreamSource,
        mediaId: String?,
        metadata: MediaMetadata?,
        subtitleConfig: MediaItem.SubtitleConfiguration? = null
    ): MediaSource {
        val isHls = stream.delivery == StreamDelivery.HLS ||
            stream.url.contains(".m3u8", ignoreCase = true)
        val isDashUrl = stream.delivery == StreamDelivery.DASH ||
            stream.url.contains(".mpd", ignoreCase = true)
        val cacheKey = if (!mediaId.isNullOrBlank()) {
            "${mediaId}_${stream.qualityLabel}_${stream.codec.orEmpty()}_${stream.audioTrackId.orEmpty()}_${if (stream.isAudioOnly) "a" else "v"}"
        } else {
            null
        }

        val item = MediaItem.Builder()
            .apply {
                if (!mediaId.isNullOrBlank()) setMediaId(mediaId)
                if (metadata != null) setMediaMetadata(metadata)
                if (cacheKey != null) setCustomCacheKey(cacheKey)
                if (isHls) setMimeType(MimeTypes.APPLICATION_M3U8)
                if (isDashUrl && stream.dashManifestXml.isNullOrBlank()) setMimeType(MimeTypes.APPLICATION_MPD)
                if (subtitleConfig != null) setSubtitleConfigurations(listOf(subtitleConfig))
            }
            .setUri(stream.url)
            .build()

        // Prefer generated MPEG-DASH manifest (segment/range chunking prevents YouTube CDN throttling!)
        val manifestXml = stream.dashManifestXml
        if (!manifestXml.isNullOrBlank()) {
            val dashSource = runCatching {
                val parsedManifest = DashManifestParser().parse(
                    Uri.parse(stream.url),
                    ByteArrayInputStream(manifestXml.toByteArray(Charsets.UTF_8))
                )
                DashMediaSource.Factory(
                    DefaultDashChunkSource.Factory(ytDashDataSourceFactory),
                    ytDashDataSourceFactory
                ).createMediaSource(parsedManifest, item)
            }.onSuccess {
                if (BuildConfig.DEBUG) {
                    Log.d(TAG_PLAYER, "sourceType=DASH_MANIFEST isAudio=${stream.isAudioOnly} label=${stream.qualityLabel}")
                }
            }.onFailure { err ->
                if (BuildConfig.DEBUG) {
                    Log.w(TAG_PLAYER, "DASH manifest parse failed, falling back: ${err.message}")
                }
            }.getOrNull()
            if (dashSource != null) return dashSource
        }

        return when {
            isHls -> {
                if (BuildConfig.DEBUG) {
                    Log.d(TAG_PLAYER, "sourceType=HLS isAudio=${stream.isAudioOnly} label=${stream.qualityLabel}")
                }
                HlsMediaSource.Factory(ytHlsDataSourceFactory)
                    .setAllowChunklessPreparation(true)
                    .createMediaSource(item)
            }
            isDashUrl -> {
                if (BuildConfig.DEBUG) {
                    Log.d(TAG_PLAYER, "sourceType=DASH_URL isAudio=${stream.isAudioOnly} label=${stream.qualityLabel}")
                }
                DashMediaSource.Factory(
                    DefaultDashChunkSource.Factory(ytDashDataSourceFactory),
                    ytDashDataSourceFactory
                ).createMediaSource(item)
            }
            else -> {
                if (BuildConfig.DEBUG) {
                    Log.d(TAG_PLAYER, "sourceType=PROGRESSIVE isAudio=${stream.isAudioOnly} label=${stream.qualityLabel}")
                }
                ProgressiveMediaSource.Factory(ytProgressiveDataSourceFactory)
                    .setContinueLoadingCheckIntervalBytes(PROGRESSIVE_LOAD_INTERVAL_BYTES)
                    .createMediaSource(item)
            }
        }
    }

    private fun buildMediaSourceForCandidate(
        candidate: PlaybackCandidate,
        details: VideoDetails,
        video: VideoItem,
        selectedSubtitle: SubtitleTrack?
    ): MediaSource {
        val metadata = buildMediaMetadata(video)
        val subtitleConfig = selectedSubtitle?.let { track ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(track.url))
                .setMimeType(normalizeSubtitleMimeType(track.mimeType, track.url))
                .setLanguage(track.languageTag)
                .setLabel(track.displayName)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
        }

        return when (candidate) {
            is PlaybackCandidate.Merged -> {
                val videoSource = createSourceForStream(candidate.video, details.id, metadata)
                val audioSource = createSourceForStream(candidate.audio, details.id, null)
                if (subtitleConfig != null) {
                    val subtitleSource = SingleSampleMediaSource.Factory(subtitleDataSourceFactory)
                        .createMediaSource(subtitleConfig, C.TIME_UNSET)
                    MergingMediaSource(
                        /* adjustPeriodTimeOffsets = */ true,
                        videoSource,
                        audioSource,
                        subtitleSource
                    )
                } else {
                    MergingMediaSource(
                        /* adjustPeriodTimeOffsets = */ true,
                        videoSource,
                        audioSource
                    )
                }
            }

            is PlaybackCandidate.SingleStream -> {
                createSourceForStream(candidate.stream, details.id, metadata, subtitleConfig)
            }

            is PlaybackCandidate.HlsManifest -> {
                if (BuildConfig.DEBUG) {
                    Log.d(TAG_PLAYER, "sourceType=HLS_MANIFEST id=${details.id}")
                }
                val hlsItem = MediaItem.Builder()
                    .setMediaId(details.id)
                    .setUri(candidate.url)
                    .setMimeType(MimeTypes.APPLICATION_M3U8)
                    .setMediaMetadata(metadata)
                    .apply { if (subtitleConfig != null) setSubtitleConfigurations(listOf(subtitleConfig)) }
                    .build()
                HlsMediaSource.Factory(ytHlsDataSourceFactory)
                    .setAllowChunklessPreparation(true)
                    .createMediaSource(hlsItem)
            }

            is PlaybackCandidate.DashManifest -> {
                if (BuildConfig.DEBUG) {
                    Log.d(TAG_PLAYER, "sourceType=DASH_MANIFEST_URL id=${details.id}")
                }
                val dashItem = MediaItem.Builder()
                    .setMediaId(details.id)
                    .setUri(candidate.url)
                    .setMimeType(MimeTypes.APPLICATION_MPD)
                    .setMediaMetadata(metadata)
                    .apply { if (subtitleConfig != null) setSubtitleConfigurations(listOf(subtitleConfig)) }
                    .build()
                DashMediaSource.Factory(
                    DefaultDashChunkSource.Factory(ytDashDataSourceFactory),
                    ytDashDataSourceFactory
                ).createMediaSource(dashItem)
            }
        }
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
        private const val TAG_PLAYER = "CleanTubePlayer"
        private const val CACHE_FOLDER_NAME = "exoplayer_cache"
        private const val MAX_CACHE_BYTES = 64L * 1024L * 1024L
        private const val CACHE_FRAGMENT_BYTES = 2L * 1024L * 1024L
        private const val PROGRESSIVE_LOAD_INTERVAL_BYTES = 512 * 1024
        private const val MIN_BUFFER_MS = 25_000
        private const val MAX_BUFFER_MS = 60_000
        private const val BUFFER_FOR_PLAYBACK_MS = 1_500
        private const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 3_000
        private const val BACK_BUFFER_DURATION_MS = 15_000
        private const val POSITION_POLL_INTERVAL_MS = 500L
        private const val WATCH_PROGRESS_SAVE_INTERVAL_MS = 10_000L
        private const val DETAILS_FETCH_TIMEOUT_MS = 22_000L
        private const val BUFFER_STALL_TIMEOUT_MS = 12_000L
        private const val MIN_RESUME_POSITION_MS = 5_000L
        private const val MIN_HISTORY_SAVE_MS = 2_000L
        private const val MAX_RESUME_RATIO = 0.95
        private const val AUTOPLAY_DELAY_MS = 1_200L
    }
}
