package com.cleantube.app.feature.watch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cleantube.app.R
import com.cleantube.app.core.model.CommentItem
import com.cleantube.app.core.model.VideoDetails
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.model.VideoReaction
import com.cleantube.app.core.player.PlayerMode
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.core.ui.ActionPill
import com.cleantube.app.core.ui.ChannelAvatar
import com.cleantube.app.core.ui.FormatUtils
import com.cleantube.app.core.ui.LikeDislikePill
import com.cleantube.app.core.ui.SaveToPlaylistDialog
import com.cleantube.app.core.ui.VideoCard
import com.cleantube.app.core.ui.VideoOptionsBottomSheet

@Composable
fun WatchScreen(
    viewModel: WatchViewModel,
    onChannelClick: (String) -> Unit,
    onEnterPip: () -> Unit,
    onShowMessage: (String) -> Unit,
    onVerticalDragDelta: (Float) -> Unit = {},
    onVerticalDragEnd: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    val reaction by viewModel.reaction.collectAsStateWithLifecycle()
    val isSubscribed by viewModel.isSubscribed.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val selectedPlaylistIds by viewModel.selectedVideoPlaylistIds.collectAsStateWithLifecycle()
    val commentsState by viewModel.commentsState.collectAsStateWithLifecycle()

    val video = playerState.currentVideo ?: return
    val details = playerState.details
    val colors = CleanTubeThemeTokens.colors
    val context = LocalContext.current

    // Fullscreen or PiP mode: render pure VideoPlayerControls filling the entire screen
    if (playerState.mode == PlayerMode.FULLSCREEN || playerState.mode == PlayerMode.PIP) {
        VideoPlayerControls(
            exoPlayer = viewModel.exoPlayer,
            playerState = playerState,
            onTogglePlayPause = viewModel::togglePlayPause,
            onSeekTo = viewModel::seekTo,
            onSeekBy = viewModel::seekBy,
            onMinimize = viewModel::minimize,
            onEnterFullscreen = viewModel::enterFullscreen,
            onExitFullscreen = viewModel::exitFullscreen,
            onSelectQuality = viewModel::selectQuality,
            onSelectAudioTrack = viewModel::selectAudioTrack,
            onSelectSubtitle = viewModel::selectSubtitle,
            onSelectSpeed = viewModel::setPlaybackSpeed,
            onToggleBackgroundAudio = viewModel::toggleBackgroundAudioMode,
            onRetry = viewModel::retryCurrentVideo,
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black)
        )
        return
    }

    var showDescriptionSheet by remember { mutableStateOf(false) }
    var showCommentsSheet by remember { mutableStateOf(false) }
    var saveDialogTargetVideo by remember { mutableStateOf<VideoItem?>(null) }
    var optionsTargetVideo by remember { mutableStateOf<VideoItem?>(null) }

    val savedToWatchLaterMsg = stringResource(R.string.saved_to_watch_later)
    val removedFromWatchLaterMsg = stringResource(R.string.removed_from_watch_later)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .navigationBarsPadding()
    ) {
        // Black strip behind status bar icons so sticky player sits cleanly below status bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black)
                .windowInsetsPadding(WindowInsets.statusBars)
        )

        // Top sticky 16:9 video player with vertical swipe-down gesture to shrink to MiniPlayer
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black)
                .pointerInput(video.id) {
                    detectVerticalDragGestures(
                        onDragCancel = { onVerticalDragEnd() },
                        onDragEnd = { onVerticalDragEnd() },
                        onVerticalDrag = { _, dragAmount ->
                            onVerticalDragDelta(dragAmount)
                        }
                    )
                }
        ) {
            VideoPlayerControls(
                exoPlayer = viewModel.exoPlayer,
                playerState = playerState,
                onTogglePlayPause = viewModel::togglePlayPause,
                onSeekTo = viewModel::seekTo,
                onSeekBy = viewModel::seekBy,
                onMinimize = viewModel::minimize,
                onEnterFullscreen = viewModel::enterFullscreen,
                onExitFullscreen = viewModel::exitFullscreen,
                onSelectQuality = viewModel::selectQuality,
                onSelectAudioTrack = viewModel::selectAudioTrack,
                onSelectSubtitle = viewModel::selectSubtitle,
                onSelectSpeed = viewModel::setPlaybackSpeed,
                onToggleBackgroundAudio = viewModel::toggleBackgroundAudioMode,
                onRetry = viewModel::retryCurrentVideo,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Scrollable video info, action pills, comments preview & related videos
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // Video title & metadata line
            item(key = "watch_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = details != null) { showDescriptionSheet = true }
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = details?.title?.ifBlank { video.title } ?: video.title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 24.sp
                        ),
                        color = colors.textPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    val metaParts = buildList {
                        val views = details?.viewCount ?: video.viewCount
                        val isLive = details?.isLive == true || video.isLive
                        if (views >= 0L) {
                            val formatted = FormatUtils.formatViewCount(views)
                            add(
                                if (isLive) "$formatted assistindo"
                                else "$formatted ${stringResource(R.string.watch_views_suffix)}"
                            )
                        }
                        val date = details?.uploadDateText ?: video.uploadDateText
                        if (!date.isNullOrBlank()) {
                            add(date)
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (details != null) {
                            Text(
                                text = stringResource(R.string.watch_more),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = colors.textPrimary
                            )
                        }
                    }
                }
            }

            // Channel row + Subscribe pill
            item(key = "watch_channel_row") {
                val channelName = details?.channelName?.ifBlank { video.channelName } ?: video.channelName
                val channelUrl = details?.channelUrl?.ifBlank { video.channelUrl } ?: video.channelUrl
                val avatarUrl = details?.channelAvatarUrl ?: video.channelAvatarUrl
                val subscriberCount = details?.channelSubscriberCount ?: -1L

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = channelUrl.isNotBlank()) {
                                viewModel.minimize()
                                onChannelClick(channelUrl)
                            }
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChannelAvatar(
                            avatarUrl = avatarUrl,
                            name = channelName,
                            size = 36.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = channelName,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (subscriberCount >= 0L) {
                                Text(
                                    text = FormatUtils.formatSubscriberCount(subscriberCount),
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                    color = colors.textSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // Subscribe / Subscribed pill button
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(if (isSubscribed) colors.pillBackground else colors.chipSelected)
                            .clickable(enabled = channelUrl.isNotBlank()) {
                                viewModel.toggleSubscribe()
                            }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(
                                if (isSubscribed) R.string.subscribed else R.string.subscribe
                            ),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = if (isSubscribed) colors.textPrimary else colors.chipSelectedText,
                            maxLines = 1
                        )
                    }
                }
            }

            // Horizontal action pills (STRICTLY NO Remix / Create / Clip / Shorts pills)
            item(key = "watch_action_pills") {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "pill_like_dislike") {
                        LikeDislikePill(
                            isLiked = reaction == VideoReaction.LIKE,
                            isDisliked = reaction == VideoReaction.DISLIKE,
                            onLikeClick = viewModel::toggleLike,
                            onDislikeClick = viewModel::toggleDislike
                        )
                    }

                    item(key = "pill_share") {
                        ActionPill(
                            icon = Icons.Outlined.Share,
                            label = stringResource(R.string.watch_share),
                            onClick = {
                                FormatUtils.shareVideo(
                                    context = context,
                                    title = video.title,
                                    url = video.url
                                )
                            }
                        )
                    }

                    item(key = "pill_save") {
                        ActionPill(
                            icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
                            label = stringResource(R.string.watch_save),
                            isSelected = selectedPlaylistIds.isNotEmpty(),
                            onClick = { saveDialogTargetVideo = video }
                        )
                    }

                    item(key = "pill_background") {
                        ActionPill(
                            icon = Icons.Outlined.Headphones,
                            label = stringResource(R.string.watch_background),
                            isSelected = playerState.isBackgroundAudioMode,
                            onClick = viewModel::toggleBackgroundAudioMode
                        )
                    }

                    item(key = "pill_pip") {
                        ActionPill(
                            icon = Icons.Outlined.PictureInPictureAlt,
                            label = stringResource(R.string.watch_pip),
                            onClick = onEnterPip
                        )
                    }
                }
            }

            // Compact Comments preview card (hidden when hideComments == true)
            if (!appSettings.hideComments) {
                item(key = "watch_comments_card") {
                    CommentsPreviewCard(
                        commentsState = commentsState,
                        onClick = { showCommentsSheet = true },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }

            // Related Videos list (hidden when hideRecommendations == true)
            val relatedVideos = details?.relatedVideos.orEmpty()
            if (!appSettings.hideRecommendations && relatedVideos.isNotEmpty()) {
                item(key = "watch_related_header") {
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = colors.subtleDivider, thickness = 0.5.dp)
                    Text(
                        text = stringResource(R.string.watch_related),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = colors.textPrimary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                    )
                }

                items(
                    items = relatedVideos,
                    key = { "related_${it.id}" }
                ) { related ->
                    VideoCard(
                        video = related,
                        onClick = { viewModel.playVideo(related) },
                        onChannelClick = {
                            if (related.channelUrl.isNotBlank()) {
                                viewModel.minimize()
                                onChannelClick(related.channelUrl)
                            }
                        },
                        onMoreClick = { optionsTargetVideo = related }
                    )
                }
            }

        }
    }

    // Description & Chapters Bottom Sheet
    if (showDescriptionSheet && details != null) {
        DescriptionChaptersSheet(
            details = details,
            onChapterClick = { startMs -> viewModel.seekTo(startMs) },
            onDismiss = { showDescriptionSheet = false }
        )
    }

    // Comments Bottom Sheet
    if (showCommentsSheet) {
        CommentsBottomSheet(
            state = commentsState,
            onLoadMore = viewModel::loadMoreComments,
            onRetry = { viewModel.loadComments() },
            onToggleReplies = viewModel::toggleReplies,
            onDismiss = { showCommentsSheet = false }
        )
    }

    // Options sheet for related videos
    optionsTargetVideo?.let { target ->
        val isTargetInWatchLater by remember(target.id) {
            viewModel.observeIsInWatchLater(target.id)
        }.collectAsState(initial = false)

        VideoOptionsBottomSheet(
            video = target,
            isInWatchLater = isTargetInWatchLater,
            onDismiss = { optionsTargetVideo = null },
            onSaveToPlaylist = { saveDialogTargetVideo = target },
            onToggleWatchLater = {
                viewModel.toggleWatchLater(target) { added ->
                    onShowMessage(if (added) savedToWatchLaterMsg else removedFromWatchLaterMsg)
                }
            },
            onShare = {
                FormatUtils.shareVideo(context, target.title, target.url)
            },
            onGoToChannel = {
                if (target.channelUrl.isNotBlank()) {
                    viewModel.minimize()
                    onChannelClick(target.channelUrl)
                }
            }
        )
    }

    // Save to playlist dialog (shared for main video and related videos)
    saveDialogTargetVideo?.let { target ->
        val targetPlaylistIds by remember(target.id) {
            viewModel.observeVideoPlaylistIds(target.id)
        }.collectAsState(initial = emptySet())

        SaveToPlaylistDialog(
            playlists = playlists,
            selectedPlaylistIds = targetPlaylistIds,
            onTogglePlaylist = { playlistId, currentlySelected ->
                if (currentlySelected) {
                    viewModel.removeVideoFromPlaylist(playlistId, target.id)
                } else {
                    viewModel.addVideoToPlaylist(playlistId, target)
                }
            },
            onCreatePlaylist = { title ->
                viewModel.createPlaylist(title, target)
            },
            onDismiss = { saveDialogTargetVideo = null }
        )
    }
}

@Composable
private fun CommentsPreviewCard(
    commentsState: CommentsUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = CleanTubeThemeTokens.colors
    val featuredComment: CommentItem? = commentsState.comments.firstOrNull()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(R.string.watch_comments),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = colors.textPrimary
            )
            if (commentsState.totalCount >= 0L) {
                Text(
                    text = FormatUtils.formatViewCount(commentsState.totalCount),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = colors.textSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        when {
            featuredComment != null -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ChannelAvatar(
                        avatarUrl = featuredComment.authorAvatarUrl,
                        name = featuredComment.authorName,
                        size = 24.dp
                    )
                    Text(
                        text = featuredComment.text,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp
                        ),
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            commentsState.isLoading -> {
                Text(
                    text = stringResource(R.string.loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            else -> {
                Text(
                    text = stringResource(R.string.watch_comments_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }
    }
}
