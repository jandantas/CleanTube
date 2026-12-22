package com.cleantube.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cleantube.app.R
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.core.theme.YtWhite

@Composable
fun VideoCard(
    video: VideoItem,
    onClick: () -> Unit,
    onChannelClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = CleanTubeThemeTokens.colors
    val relativeDate = FormatUtils.formatRelativeDate(
        epochMillis = video.uploadedAtEpochMillis,
        fallbackText = video.uploadDateText
    )
    val metadataText = FormatUtils.formatVideoMetadata(
        channelName = video.channelName,
        viewCount = video.viewCount,
        uploadDateText = relativeDate,
        isLive = video.isLive
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(bottom = 16.dp)
    ) {
        // Edge-to-edge 16:9 thumbnail (zero side rounding, matching YouTube Android)
        VideoThumbnailBox(
            thumbnailUrl = video.thumbnailUrl,
            contentDescription = video.title,
            durationSeconds = video.durationSeconds,
            isLive = video.isLive,
            watchedProgress = video.watchedProgress,
            cornerRadius = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
        )

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.Top
        ) {
            ChannelAvatar(
                avatarUrl = video.channelAvatarUrl,
                name = video.channelName,
                size = 36.dp,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .clickable(onClick = onChannelClick)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (metadataText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = metadataText,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onMoreClick,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = stringResource(R.string.cd_more_options),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun CompactVideoCard(
    video: VideoItem,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = CleanTubeThemeTokens.colors

    Column(
        modifier = modifier
            .width(160.dp)
            .clickable(onClick = onClick)
    ) {
        VideoThumbnailBox(
            thumbnailUrl = video.thumbnailUrl,
            contentDescription = video.title,
            durationSeconds = video.durationSeconds,
            isLive = video.isLive,
            watchedProgress = video.watchedProgress,
            cornerRadius = 8.dp,
            modifier = Modifier
                .width(160.dp)
                .aspectRatio(16f / 9f)
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp,
                        lineHeight = 17.sp
                    ),
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (video.channelName.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = video.channelName,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onMoreClick,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = stringResource(R.string.cd_more_options),
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun RelatedVideoCard(
    video: VideoItem,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = CleanTubeThemeTokens.colors
    val relativeDate = FormatUtils.formatRelativeDate(
        epochMillis = video.uploadedAtEpochMillis,
        fallbackText = video.uploadDateText
    )
    val metadataText = FormatUtils.formatVideoMetadata(
        channelName = video.channelName,
        viewCount = video.viewCount,
        uploadDateText = relativeDate,
        isLive = video.isLive
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        VideoThumbnailBox(
            thumbnailUrl = video.thumbnailUrl,
            contentDescription = video.title,
            durationSeconds = video.durationSeconds,
            isLive = video.isLive,
            watchedProgress = video.watchedProgress,
            cornerRadius = 8.dp,
            modifier = Modifier
                .width(144.dp)
                .aspectRatio(16f / 9f)
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 13.5.sp,
                    lineHeight = 18.sp
                ),
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (metadataText.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = metadataText,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        IconButton(
            onClick = onMoreClick,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(R.string.cd_more_options),
                tint = colors.textPrimary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun ChannelAvatar(
    avatarUrl: String?,
    name: String,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val colors = CleanTubeThemeTokens.colors
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val fontSize = (size.value * 0.42f).sp

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(colors.surfaceElevated),
        contentAlignment = Alignment.Center
    ) {
        if (!avatarUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalPlatformContext.current)
                    .data(avatarUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = initial,
                color = colors.textPrimary,
                fontSize = fontSize,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun VideoThumbnailBox(
    thumbnailUrl: String,
    contentDescription: String,
    durationSeconds: Long,
    isLive: Boolean,
    watchedProgress: Float,
    cornerRadius: Dp,
    modifier: Modifier = Modifier
) {
    val colors = CleanTubeThemeTokens.colors
    val brush = shimmerBrush()
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .clip(shape)
            .background(colors.surface)
    ) {
        // Shimmer background visible while thumbnail loads
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(brush)
        )

        if (thumbnailUrl.isNotBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalPlatformContext.current)
                    .data(thumbnailUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Duration or LIVE badge in bottom-right
        if (isLive) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 8.dp, bottom = if (watchedProgress > 0.02f) 9.dp else 8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.liveBadgeRed)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(YtWhite)
                )
                Text(
                    text = stringResource(R.string.live_badge),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = YtWhite,
                    maxLines = 1
                )
            }
        } else if (durationSeconds > 0L) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 8.dp, bottom = if (watchedProgress > 0.02f) 9.dp else 8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.durationBadgeBg)
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    text = FormatUtils.formatDuration(durationSeconds),
                    style = MaterialTheme.typography.labelMedium,
                    color = YtWhite,
                    maxLines = 1
                )
            }
        }

        // Red watched progress bar along the bottom edge
        if (watchedProgress > 0.02f) {
            val clampedProgress = watchedProgress.coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(colors.durationBadgeBg)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clampedProgress)
                        .height(2.5.dp)
                        .background(colors.brandRed)
                )
            }
        }
    }
}
