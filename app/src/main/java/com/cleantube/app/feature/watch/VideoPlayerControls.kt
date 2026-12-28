package com.cleantube.app.feature.watch

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cleantube.app.R
import com.cleantube.app.core.model.AudioTrackOption
import com.cleantube.app.core.model.StreamSource
import com.cleantube.app.core.model.SubtitleTrack
import com.cleantube.app.core.player.PlayerMode
import com.cleantube.app.core.player.PlayerUiState
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.core.theme.YtBrandRed
import com.cleantube.app.core.theme.YtWhite
import com.cleantube.app.core.ui.FormatUtils
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

private enum class SeekFeedbackSide {
    NONE,
    LEFT,
    RIGHT
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoPlayerControls(
    exoPlayer: ExoPlayer,
    playerState: PlayerUiState,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onMinimize: () -> Unit,
    onEnterFullscreen: () -> Unit,
    onExitFullscreen: () -> Unit,
    onSelectQuality: (StreamSource) -> Unit,
    onSelectAudioTrack: (AudioTrackOption) -> Unit = {},
    onSelectSubtitle: (SubtitleTrack?) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onToggleBackgroundAudio: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isPip = playerState.mode == PlayerMode.PIP
    val isFullscreen = playerState.mode == PlayerMode.FULLSCREEN
    val isLive = playerState.details?.isLive == true || playerState.currentVideo?.isLive == true
    val currentIsLive by rememberUpdatedState(isLive)
    val currentOnSeekBy by rememberUpdatedState(onSeekBy)

    var controlsVisible by remember { mutableStateOf(true) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekFraction by remember { mutableFloatStateOf(0f) }

    var seekFeedbackSide by remember { mutableStateOf(SeekFeedbackSide.NONE) }
    var seekFeedbackTrigger by remember { mutableIntStateOf(0) }

    var showSettingsSheet by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showAudioTrackSheet by remember { mutableStateOf(false) }
    var showSubtitlesSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }

    val anySheetOpen = showSettingsSheet || showQualitySheet || showAudioTrackSheet || showSubtitlesSheet || showSpeedSheet

    // Auto-hide controls while playing
    LaunchedEffect(
        controlsVisible,
        playerState.isPlaying,
        isSeeking,
        anySheetOpen,
        playerState.playbackError,
        playerState.errorMessage,
        isPip
    ) {
        if (isPip) {
            controlsVisible = false
            return@LaunchedEffect
        }
        val hasError = !playerState.playbackError.isNullOrBlank() || !playerState.errorMessage.isNullOrBlank()
        if (controlsVisible && playerState.isPlaying && !isSeeking && !anySheetOpen && !hasError) {
            delay(3_500L)
            controlsVisible = false
        }
    }

    // Clear double-tap seek feedback badge after short animation
    LaunchedEffect(seekFeedbackTrigger) {
        if (seekFeedbackSide != SeekFeedbackSide.NONE) {
            delay(650L)
            seekFeedbackSide = SeekFeedbackSide.NONE
        }
    }

    Box(
        modifier = modifier
            .background(Color.Black)
    ) {
        // Media3 PlayerView surface (TextureView for smooth Compose overlay & drag gestures)
        AndroidView(
            factory = { context ->
                (LayoutInflater.from(context).inflate(
                    R.layout.view_clean_tube_player,
                    null,
                    false
                ) as PlayerView).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    player = exoPlayer
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
                view.keepScreenOn = playerState.isPlaying
                view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            },
            onRelease = { view ->
                view.player = null
            },
            modifier = Modifier.fillMaxSize()
        )

        // Background audio-only visual overlay (keeps context clear when video track is off)
        if (playerState.isBackgroundAudioMode && !isPip) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                val thumbnailUrl = playerState.currentVideo?.thumbnailUrl.orEmpty()
                if (thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalPlatformContext.current)
                            .data(thumbnailUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = 0.28f,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (!controlsVisible) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Headphones,
                            contentDescription = null,
                            tint = YtWhite,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = stringResource(R.string.watch_background_active),
                            style = MaterialTheme.typography.labelLarge,
                            color = YtWhite,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // Everything below is hidden in Picture-in-Picture mode
        if (!isPip) {
            // Tap & Double-tap gesture layer
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                controlsVisible = !controlsVisible
                            },
                            onDoubleTap = { offset ->
                                if (!currentIsLive) {
                                    if (offset.x < size.width / 2f) {
                                        currentOnSeekBy(-10_000L)
                                        seekFeedbackSide = SeekFeedbackSide.LEFT
                                    } else {
                                        currentOnSeekBy(10_000L)
                                        seekFeedbackSide = SeekFeedbackSide.RIGHT
                                    }
                                    seekFeedbackTrigger++
                                }
                            }
                        )
                    }
            )

            // Double-tap ripple feedback arcs (-10s / +10s)
            DoubleTapSeekFeedback(
                side = seekFeedbackSide,
                modifier = Modifier.fillMaxSize()
            )

            // Center buffering spinner even when controls are auto-hidden
            val hasError = !playerState.playbackError.isNullOrBlank() || !playerState.errorMessage.isNullOrBlank()
            if (!controlsVisible && playerState.isBuffering && !hasError) {
                CircularProgressIndicator(
                    color = YtWhite,
                    strokeWidth = 3.dp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(40.dp)
                )
            }

            // Custom Controls Overlay
            AnimatedVisibility(
                visible = controlsVisible || hasError,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.65f),
                                    Color.Black.copy(alpha = 0.25f),
                                    Color.Black.copy(alpha = 0.25f),
                                    Color.Black.copy(alpha = 0.72f)
                                )
                            )
                        )
                ) {
                    // Top bar inside player
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                if (isFullscreen) onExitFullscreen() else onMinimize()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.cd_back),
                                tint = YtWhite,
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        if (isFullscreen) {
                            Text(
                                text = playerState.currentVideo?.title.orEmpty(),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                color = YtWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp)
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }

                        if (playerState.isBackgroundAudioMode) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(YtWhite.copy(alpha = 0.22f))
                                    .clickable { onToggleBackgroundAudio() }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Headphones,
                                        contentDescription = stringResource(R.string.watch_background),
                                        tint = YtWhite,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Áudio",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = YtWhite
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                        }

                        // Subtitles (CC) button
                        IconButton(
                            onClick = { showSubtitlesSheet = true }
                        ) {
                            Icon(
                                imageVector = if (playerState.selectedSubtitle != null) {
                                    Icons.Filled.ClosedCaption
                                } else {
                                    Icons.Outlined.ClosedCaption
                                },
                                contentDescription = stringResource(R.string.watch_subtitles),
                                tint = if (playerState.selectedSubtitle != null) YtWhite else YtWhite.copy(alpha = 0.85f),
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        // Settings gear button (opens Quality, CC, Speed, Background Audio sheet)
                        IconButton(
                            onClick = { showSettingsSheet = true }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = stringResource(R.string.cd_settings),
                                tint = YtWhite,
                                modifier = Modifier.size(23.dp)
                            )
                        }
                    }

                    // Center controls: Error / Buffering / Play-Pause
                    Box(
                        modifier = Modifier.align(Alignment.Center),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            hasError -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(horizontal = 24.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = YtWhite,
                                        modifier = Modifier.size(34.dp)
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = playerState.playbackError
                                            ?: playerState.errorMessage
                                            ?: stringResource(R.string.error_generic),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = YtWhite,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Button(
                                        onClick = onRetry,
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = YtWhite,
                                            contentColor = Color.Black
                                        )
                                    ) {
                                        Text(
                                            text = stringResource(R.string.retry),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                }
                            }

                            playerState.isBuffering -> {
                                CircularProgressIndicator(
                                    color = YtWhite,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(44.dp)
                                )
                            }

                            else -> {
                                Box(
                                    modifier = Modifier
                                        .size(58.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.52f))
                                        .clickable { onTogglePlayPause() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    val icon = when {
                                        playerState.isEnded -> Icons.Rounded.Replay
                                        playerState.isPlaying -> Icons.Rounded.Pause
                                        else -> Icons.Rounded.PlayArrow
                                    }
                                    val contentDesc = stringResource(
                                        if (playerState.isPlaying) R.string.watch_pause else R.string.watch_play
                                    )
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = contentDesc,
                                        tint = YtWhite,
                                        modifier = Modifier.size(36.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Bottom bar: timestamps / live badge + fullscreen button + custom red seekbar
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        val displayPositionMs = if (isSeeking) {
                            (seekFraction * playerState.durationMs).toLong()
                        } else {
                            playerState.positionMs
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            if (isLive) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(start = 4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(YtBrandRed)
                                    )
                                    Text(
                                        text = stringResource(R.string.live_badge),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        ),
                                        color = YtWhite
                                    )
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 4.dp)
                                ) {
                                    Text(
                                        text = FormatUtils.formatDuration(displayPositionMs / 1000L),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        color = YtWhite
                                    )
                                    Text(
                                        text = " / ${FormatUtils.formatDuration(playerState.durationMs / 1000L)}",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 12.sp
                                        ),
                                        color = YtWhite.copy(alpha = 0.75f)
                                    )
                                }
                            }

                            IconButton(
                                onClick = {
                                    if (isFullscreen) onExitFullscreen() else onEnterFullscreen()
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = if (isFullscreen) {
                                        Icons.Rounded.FullscreenExit
                                    } else {
                                        Icons.Rounded.Fullscreen
                                    },
                                    contentDescription = stringResource(
                                        if (isFullscreen) R.string.watch_exit_fullscreen
                                        else R.string.watch_fullscreen
                                    ),
                                    tint = YtWhite,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }

                        if (!isLive) {
                            val currentValue = if (isSeeking) seekFraction else playerState.progress
                            val previewTimeText = FormatUtils.formatDuration(displayPositionMs / 1000L)

                            PlayerSeekBar(
                                value = currentValue,
                                bufferedFraction = playerState.bufferedProgress,
                                isSeeking = isSeeking,
                                previewLabel = previewTimeText,
                                onValueChange = { fraction ->
                                    isSeeking = true
                                    seekFraction = fraction.coerceIn(0f, 1f)
                                },
                                onValueChangeFinished = {
                                    val targetMs = (seekFraction * playerState.durationMs).toLong()
                                    onSeekTo(targetMs)
                                    isSeeking = false
                                }
                            )
                        } else {
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                }
            }
        }
    }

    // Player Settings Quick Sheet
    if (showSettingsSheet) {
        PlayerSettingsQuickSheet(
            currentQualityLabel = playerState.selectedQuality?.qualityLabel
                ?: stringResource(R.string.watch_auto),
            currentAudioTrackLabel = if (playerState.availableAudioTracks.size > 1) {
                playerState.selectedAudioTrack?.displayName ?: stringResource(R.string.watch_audio_original)
            } else {
                null
            },
            currentSubtitleLabel = playerState.selectedSubtitle?.displayName
                ?: stringResource(R.string.watch_subtitles_off),
            currentSpeed = playerState.playbackSpeed,
            isBackgroundAudioMode = playerState.isBackgroundAudioMode,
            onDismiss = { showSettingsSheet = false },
            onOpenQuality = {
                showSettingsSheet = false
                showQualitySheet = true
            },
            onOpenAudioTrack = {
                showSettingsSheet = false
                showAudioTrackSheet = true
            },
            onOpenSubtitles = {
                showSettingsSheet = false
                showSubtitlesSheet = true
            },
            onOpenSpeed = {
                showSettingsSheet = false
                showSpeedSheet = true
            },
            onToggleBackgroundAudio = {
                showSettingsSheet = false
                onToggleBackgroundAudio()
            }
        )
    }

    if (showQualitySheet) {
        QualityBottomSheet(
            qualities = playerState.availableQualities,
            selectedQuality = playerState.selectedQuality,
            onSelect = { source ->
                onSelectQuality(source)
                showQualitySheet = false
            },
            onDismiss = { showQualitySheet = false }
        )
    }

    if (showAudioTrackSheet) {
        AudioTrackBottomSheet(
            tracks = playerState.availableAudioTracks,
            selectedTrack = playerState.selectedAudioTrack,
            onSelect = { track ->
                onSelectAudioTrack(track)
                showAudioTrackSheet = false
            },
            onDismiss = { showAudioTrackSheet = false }
        )
    }

    if (showSubtitlesSheet) {
        SubtitlesBottomSheet(
            subtitles = playerState.availableSubtitles,
            selectedSubtitle = playerState.selectedSubtitle,
            onSelect = { track ->
                onSelectSubtitle(track)
                showSubtitlesSheet = false
            },
            onDismiss = { showSubtitlesSheet = false }
        )
    }

    if (showSpeedSheet) {
        SpeedBottomSheet(
            currentSpeed = playerState.playbackSpeed,
            onSelect = { speed ->
                onSelectSpeed(speed)
                showSpeedSheet = false
            },
            onDismiss = { showSpeedSheet = false }
        )
    }
}

@Composable
private fun DoubleTapSeekFeedback(
    side: SeekFeedbackSide,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier) {
        // Left half (-10s)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = side == SeekFeedbackSide.LEFT,
                enter = fadeIn() + scaleIn(initialScale = 0.85f),
                exit = fadeOut() + scaleOut(targetScale = 1.08f)
            ) {
                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Outlined.FastRewind,
                            contentDescription = null,
                            tint = YtWhite,
                            modifier = Modifier.size(26.dp)
                        )
                        Text(
                            text = "-10s",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = YtWhite
                        )
                    }
                }
            }
        }

        // Right half (+10s)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = side == SeekFeedbackSide.RIGHT,
                enter = fadeIn() + scaleIn(initialScale = 0.85f),
                exit = fadeOut() + scaleOut(targetScale = 1.08f)
            ) {
                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Outlined.FastForward,
                            contentDescription = null,
                            tint = YtWhite,
                            modifier = Modifier.size(26.dp)
                        )
                        Text(
                            text = "+10s",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = YtWhite
                        )
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerSeekBar(
    value: Float,
    bufferedFraction: Float,
    isSeeking: Boolean,
    previewLabel: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clampedValue = value.coerceIn(0f, 1f)
    val clampedBuffered = bufferedFraction.coerceIn(0f, 1f)
    val density = LocalDensity.current
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        val totalWidthPx = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
        val thumbPadPx = with(density) { 8.dp.toPx() }
        val usableWidthPx = (totalWidthPx - 2f * thumbPadPx).coerceAtLeast(1f)

        fun fractionFromX(x: Float): Float {
            return ((x - thumbPadPx) / usableWidthPx).coerceIn(0f, 1f)
        }

        // Floating drag time preview tooltip directly above the thumb
        if (isSeeking) {
            val thumbXPx = thumbPadPx + usableWidthPx * clampedValue
            val tooltipHalfWidthPx = with(density) { 26.dp.toPx() }
            val maxOffsetX = (totalWidthPx - tooltipHalfWidthPx * 2f).roundToInt().coerceAtLeast(0)
            val offsetX = (thumbXPx - tooltipHalfWidthPx).roundToInt().coerceIn(0, maxOffsetX)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset(offsetX, -with(density) { 26.dp.roundToPx() }) }
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.85f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = previewLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    ),
                    color = YtWhite
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(totalWidthPx) {
                    detectTapGestures { offset ->
                        currentOnValueChange(fractionFromX(offset.x))
                        currentOnValueChangeFinished()
                    }
                }
                .pointerInput(totalWidthPx) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            currentOnValueChange(fractionFromX(offset.x))
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            currentOnValueChange(fractionFromX(change.position.x))
                        },
                        onDragEnd = {
                            currentOnValueChangeFinished()
                        },
                        onDragCancel = {
                            currentOnValueChangeFinished()
                        }
                    )
                }
        ) {
            val startX = thumbPadPx
            val endX = (size.width - thumbPadPx).coerceAtLeast(startX)
            val usableW = (endX - startX).coerceAtLeast(1f)
            val centerY = size.height / 2f
            val trackStroke = 3.dp.toPx()
            val thumbXPx = startX + usableW * clampedValue
            val bufferedXPx = startX + usableW * clampedBuffered
            val thumbRadius = (if (isSeeking) 8.dp else 6.dp).toPx()

            // Background track
            drawLine(
                color = Color.White.copy(alpha = 0.30f),
                start = Offset(startX, centerY),
                end = Offset(endX, centerY),
                strokeWidth = trackStroke
            )

            // Buffered track
            if (clampedBuffered > 0f) {
                drawLine(
                    color = Color.White.copy(alpha = 0.55f),
                    start = Offset(startX, centerY),
                    end = Offset(bufferedXPx, centerY),
                    strokeWidth = trackStroke
                )
            }

            // Active red track (#FF0033) ending at exact thumb center
            if (clampedValue > 0f) {
                drawLine(
                    color = YtBrandRed,
                    start = Offset(startX, centerY),
                    end = Offset(thumbXPx, centerY),
                    strokeWidth = trackStroke
                )
            }

            // Red thumb aligned with progress tip
            drawCircle(
                color = YtBrandRed,
                radius = thumbRadius,
                center = Offset(thumbXPx, centerY)
            )
        }
    }
}

@ExperimentalMaterial3Api
@Composable
private fun PlayerSettingsQuickSheet(
    currentQualityLabel: String,
    currentAudioTrackLabel: String?,
    currentSubtitleLabel: String,
    currentSpeed: Float,
    isBackgroundAudioMode: Boolean,
    onDismiss: () -> Unit,
    onOpenQuality: () -> Unit,
    onOpenAudioTrack: () -> Unit,
    onOpenSubtitles: () -> Unit,
    onOpenSpeed: () -> Unit,
    onToggleBackgroundAudio: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.sheetSurface,
        contentColor = colors.textPrimary,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        ) {
            SettingsQuickRow(
                icon = Icons.Outlined.HighQuality,
                title = stringResource(R.string.watch_quality),
                value = currentQualityLabel,
                onClick = onOpenQuality
            )
            if (currentAudioTrackLabel != null) {
                SettingsQuickRow(
                    icon = Icons.Outlined.RecordVoiceOver,
                    title = stringResource(R.string.watch_audio_track),
                    value = currentAudioTrackLabel,
                    onClick = onOpenAudioTrack
                )
            }
            SettingsQuickRow(
                icon = Icons.Outlined.ClosedCaption,
                title = stringResource(R.string.watch_subtitles),
                value = currentSubtitleLabel,
                onClick = onOpenSubtitles
            )
            SettingsQuickRow(
                icon = Icons.Outlined.Speed,
                title = stringResource(R.string.watch_speed),
                value = formatSpeedLabel(currentSpeed),
                onClick = onOpenSpeed
            )
            SettingsQuickRow(
                icon = Icons.Outlined.Headphones,
                title = stringResource(R.string.watch_background),
                value = if (isBackgroundAudioMode) "Ativado" else "Desativado",
                onClick = onToggleBackgroundAudio
            )
        }
    }
}

@Composable
private fun SettingsQuickRow(
    icon: ImageVector,
    title: String,
    value: String,
    onClick: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.textPrimary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
            color = colors.textPrimary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = colors.textSecondary
        )
    }
}

@ExperimentalMaterial3Api
@Composable
private fun AudioTrackBottomSheet(
    tracks: List<AudioTrackOption>,
    selectedTrack: AudioTrackOption?,
    onSelect: (AudioTrackOption) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.sheetSurface,
        contentColor = colors.textPrimary,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.watch_audio_track),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
            )
            HorizontalDivider(color = colors.subtleDivider, thickness = 0.5.dp)
            LazyColumn {
                items(tracks, key = { it.id }) { track ->
                    val isSelected = selectedTrack?.id == track.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(track) }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = track.displayName,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = colors.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@ExperimentalMaterial3Api
@Composable
fun QualityBottomSheet(
    qualities: List<StreamSource>,
    selectedQuality: StreamSource?,
    onSelect: (StreamSource) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.sheetSurface,
        contentColor = colors.textPrimary,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.watch_quality),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            HorizontalDivider(color = colors.subtleDivider)
            if (qualities.isEmpty()) {
                Text(
                    text = stringResource(R.string.watch_auto),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                )
            } else {
                LazyColumn {
                    items(items = qualities, key = { "${it.height}_${it.url}" }) { source ->
                        val isSelected = selectedQuality?.url == source.url
                        val fpsSuffix = if (source.fps > 30) " ${source.fps}fps" else ""
                        SelectableSheetRow(
                            label = "${source.qualityLabel}$fpsSuffix",
                            selected = isSelected,
                            onClick = { onSelect(source) }
                        )
                    }
                }
            }
        }
    }
}

@ExperimentalMaterial3Api
@Composable
fun SubtitlesBottomSheet(
    subtitles: List<SubtitleTrack>,
    selectedSubtitle: SubtitleTrack?,
    onSelect: (SubtitleTrack?) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.sheetSurface,
        contentColor = colors.textPrimary,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.watch_subtitles),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            HorizontalDivider(color = colors.subtleDivider)
            LazyColumn {
                item(key = "subtitles_off") {
                    SelectableSheetRow(
                        label = stringResource(R.string.watch_subtitles_off),
                        selected = selectedSubtitle == null,
                        onClick = { onSelect(null) }
                    )
                }
                items(items = subtitles, key = { "${it.languageTag}_${it.url}" }) { track ->
                    val label = if (track.isAutoGenerated) {
                        "${track.displayName} (gerada automaticamente)"
                    } else {
                        track.displayName
                    }
                    SelectableSheetRow(
                        label = label,
                        selected = selectedSubtitle?.url == track.url,
                        onClick = { onSelect(track) }
                    )
                }
            }
        }
    }
}

@ExperimentalMaterial3Api
@Composable
fun SpeedBottomSheet(
    currentSpeed: Float,
    onSelect: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.sheetSurface,
        contentColor = colors.textPrimary,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.watch_speed),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            HorizontalDivider(color = colors.subtleDivider)
            SPEED_OPTIONS.forEach { speed ->
                SelectableSheetRow(
                    label = formatSpeedLabel(speed),
                    selected = kotlin.math.abs(currentSpeed - speed) < 0.01f,
                    onClick = { onSelect(speed) }
                )
            }
        }
    }
}

@Composable
private fun SelectableSheetRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = null,
                tint = colors.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        } else {
            Spacer(modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun formatSpeedLabel(speed: Float): String {
    return if (kotlin.math.abs(speed - 1.0f) < 0.01f) {
        stringResource(R.string.watch_speed_normal)
    } else {
        "${speed.toString().removeSuffix(".0")}x"
    }
}
