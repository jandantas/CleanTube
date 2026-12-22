package com.cleantube.app.feature.watch

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cleantube.app.R
import com.cleantube.app.core.player.PlayerUiState
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.core.theme.YtBrandRed
import com.cleantube.app.core.theme.YtWhite
import kotlin.math.roundToInt

val MINI_PLAYER_HEIGHT = 60.dp

@Composable
fun MiniPlayerBar(
    playerState: PlayerUiState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val video = playerState.currentVideo ?: return
    val colors = CleanTubeThemeTokens.colors
    val density = LocalDensity.current

    var rawDragOffsetY by remember { mutableFloatStateOf(0f) }
    val animatedOffsetY by animateFloatAsState(
        targetValue = rawDragOffsetY,
        label = "miniPlayerDragOffset"
    )
    val dismissThresholdPx = with(density) { 42.dp.toPx() }
    val expandThresholdPx = with(density) { -38.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(MINI_PLAYER_HEIGHT)
            .offset { IntOffset(0, animatedOffsetY.roundToInt()) }
            .background(colors.surface)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragCancel = { rawDragOffsetY = 0f },
                    onDragEnd = {
                        when {
                            rawDragOffsetY > dismissThresholdPx -> {
                                rawDragOffsetY = 0f
                                onClose()
                            }
                            rawDragOffsetY < expandThresholdPx -> {
                                rawDragOffsetY = 0f
                                onExpand()
                            }
                            else -> rawDragOffsetY = 0f
                        }
                    },
                    onVerticalDrag = { _, dragAmount ->
                        rawDragOffsetY = (rawDragOffsetY + dragAmount).coerceIn(-120f, 160f)
                    }
                )
            }
            .clickable(onClick = onExpand)
    ) {
        // Subtle top hairline divider
        HorizontalDivider(
            color = colors.subtleDivider,
            thickness = 0.5.dp,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left 16:9 thumbnail (106dp x 60dp)
            Box(
                modifier = Modifier
                    .width(106.dp)
                    .fillMaxHeight()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (video.thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalPlatformContext.current)
                            .data(video.thumbnailUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = video.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (playerState.isBuffering) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = YtWhite,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else if (!playerState.isPlaying && !playerState.isEnded) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.25f))
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Title & channel name
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (video.channelName.isNotBlank()) {
                    Text(
                        text = video.channelName,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Play / Pause button
            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier.size(44.dp)
            ) {
                val icon = when {
                    playerState.isEnded -> Icons.Rounded.Replay
                    playerState.isPlaying -> Icons.Rounded.Pause
                    else -> Icons.Rounded.PlayArrow
                }
                val desc = stringResource(
                    if (playerState.isPlaying) R.string.watch_pause else R.string.watch_play
                )
                Icon(
                    imageVector = icon,
                    contentDescription = desc,
                    tint = colors.textPrimary,
                    modifier = Modifier.size(26.dp)
                )
            }

            // Close button
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .padding(end = 2.dp)
                    .size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Thin 2dp #FF0033 progress bar along the bottom edge
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(2.dp)
                .background(colors.textSecondary.copy(alpha = 0.25f))
        ) {
            val fraction = playerState.progress.coerceIn(0f, 1f)
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(2.dp)
                        .background(YtBrandRed)
                )
            }
        }
    }
}
