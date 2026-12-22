package com.cleantube.app.feature.subscriptions

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cleantube.app.R
import com.cleantube.app.core.model.ChannelSummary
import com.cleantube.app.core.model.SubscriptionFeedFilter
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.core.ui.ChannelAvatar
import com.cleantube.app.core.ui.CleanTubeTopBar
import com.cleantube.app.core.ui.EmptyStateView
import com.cleantube.app.core.ui.ErrorStateView
import com.cleantube.app.core.ui.FilterChipRow
import com.cleantube.app.core.ui.FormatUtils
import com.cleantube.app.core.ui.SaveToPlaylistDialog
import com.cleantube.app.core.ui.VideoCard
import com.cleantube.app.core.ui.VideoOptionsBottomSheet
import com.cleantube.app.core.ui.VideoSkeleton
import com.cleantube.app.feature.home.NotificationsSheet
import kotlin.math.roundToInt

private val UnreadDotBlueDark = Color(0xFF3EA6FF)
private val UnreadDotBlueLight = Color(0xFF065FD4)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(
    onSearchClick: () -> Unit,
    onChannelClick: (String) -> Unit,
    bottomContentPadding: Dp = 0.dp,
    viewModel: SubscriptionsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = CleanTubeThemeTokens.colors
    val context = LocalContext.current

    var showAllChannelsSheet by remember { mutableStateOf(false) }
    var showNotificationsSheet by remember { mutableStateOf(false) }
    var showPlaylistDialog by remember { mutableStateOf(false) }

    var headerHeightPx by remember { mutableIntStateOf(0) }
    var headerOffsetPx by remember { mutableFloatStateOf(0f) }

    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (headerHeightPx <= 0) return Offset.Zero
                val newOffset = (headerOffsetPx + available.y).coerceIn(-headerHeightPx.toFloat(), 0f)
                val consumed = newOffset - headerOffsetPx
                headerOffsetPx = newOffset
                return if (consumed != 0f) Offset(0f, consumed) else Offset.Zero
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.toastMessageRes.collect { messageRes ->
            Toast.makeText(context, context.getString(messageRes), Toast.LENGTH_SHORT).show()
        }
    }

    val hasUnread = uiState.subscriptions.any { it.hasNewVideos }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .nestedScroll(nestedScrollConnection)
    ) {
        // Collapsing CleanTubeTopBar matching Home
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minHeight = 0))
                    val visibleHeight = (placeable.height + headerOffsetPx.roundToInt())
                        .coerceIn(0, placeable.height)
                    layout(placeable.width, visibleHeight) {
                        placeable.placeRelative(0, headerOffsetPx.roundToInt())
                    }
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { size ->
                        if (size.height > 0) {
                            headerHeightPx = size.height
                            headerOffsetPx = headerOffsetPx.coerceIn(-size.height.toFloat(), 0f)
                        }
                    }
            ) {
                CleanTubeTopBar(
                    hasUnreadNotifications = hasUnread,
                    onNotificationsClick = { showNotificationsSheet = true },
                    onSearchClick = onSearchClick
                )
            }
        }

        if (uiState.subscriptions.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                EmptyStateView(
                    icon = Icons.Outlined.Subscriptions,
                    title = stringResource(R.string.subs_empty_title),
                    subtitle = stringResource(R.string.subs_empty_subtitle),
                    actionLabel = stringResource(R.string.subs_go_search),
                    onAction = onSearchClick
                )
            }
        } else {
            // Horizontal channel avatar carousel + trailing "Todos" button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 12.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    items(
                        items = uiState.subscriptions,
                        key = { it.url }
                    ) { channel ->
                        val isSelected = channel.url == uiState.selectedChannelUrl
                        ChannelCarouselItem(
                            channel = channel,
                            isSelected = isSelected,
                            onClick = { viewModel.selectChannel(channel.url) }
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .height(56.dp)
                        .clickable { showAllChannelsSheet = true }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.all),
                        style = MaterialTheme.typography.labelLarge.copy(
                            color = if (colors.isDark) UnreadDotBlueDark else UnreadDotBlueLight,
                            fontWeight = FontWeight.SemiBold
                        ),
                        maxLines = 1
                    )
                }
            }

            // Filter chip row
            FilterChipRow(
                items = SubscriptionFeedFilter.entries,
                selectedItem = uiState.selectedFilter,
                label = { filter -> subscriptionFilterLabel(filter) },
                onItemSelected = { viewModel.selectFilter(it) }
            )

            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = { viewModel.refresh() },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    uiState.isLoading && uiState.allVideos.isEmpty() -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 4.dp, bottom = bottomContentPadding),
                            userScrollEnabled = false
                        ) {
                            items(4) {
                                VideoSkeleton()
                            }
                        }
                    }

                    uiState.errorMessage != null && uiState.allVideos.isEmpty() -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = bottomContentPadding)
                        ) {
                            item {
                                ErrorStateView(
                                    message = uiState.errorMessage.orEmpty()
                                        .ifBlank { stringResource(R.string.error_generic) },
                                    onRetry = { viewModel.refresh() }
                                )
                            }
                        }
                    }

                    uiState.filteredVideos.isEmpty() -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = bottomContentPadding)
                        ) {
                            item {
                                EmptyStateView(
                                    icon = Icons.Outlined.Subscriptions,
                                    title = stringResource(R.string.subs_no_videos_filter)
                                )
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 4.dp, bottom = bottomContentPadding + 8.dp)
                        ) {
                            items(
                                items = uiState.filteredVideos,
                                key = { it.id }
                            ) { video ->
                                VideoCard(
                                    video = video,
                                    onClick = { viewModel.playVideo(video) },
                                    onChannelClick = {
                                        if (video.channelUrl.isNotBlank()) {
                                            onChannelClick(video.channelUrl)
                                        }
                                    },
                                    onMoreClick = { viewModel.selectVideoForOptions(video) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAllChannelsSheet) {
        AllChannelsSheet(
            channels = uiState.subscriptions,
            onChannelClick = { channelUrl ->
                showAllChannelsSheet = false
                onChannelClick(channelUrl)
            },
            onUnsubscribe = { channelUrl ->
                viewModel.unsubscribe(channelUrl)
            },
            onDismiss = { showAllChannelsSheet = false }
        )
    }

    if (showNotificationsSheet) {
        NotificationsSheet(
            notifications = uiState.allVideos.take(20),
            isLoading = uiState.isLoading,
            hasSubscriptions = uiState.subscriptions.isNotEmpty(),
            errorMessage = uiState.errorMessage,
            onRetry = { viewModel.refresh() },
            onVideoClick = { video -> viewModel.playVideo(video) },
            onVideoMoreClick = { video ->
                showNotificationsSheet = false
                viewModel.selectVideoForOptions(video)
            },
            onDismiss = { showNotificationsSheet = false }
        )
    }

    val optionsVideo = uiState.selectedVideoForOptions
    if (optionsVideo != null && !showPlaylistDialog) {
        VideoOptionsBottomSheet(
            video = optionsVideo,
            isInWatchLater = uiState.isInWatchLater,
            onDismiss = { viewModel.selectVideoForOptions(null) },
            onSaveToPlaylist = { showPlaylistDialog = true },
            onToggleWatchLater = { viewModel.toggleWatchLater(optionsVideo) },
            onShare = { FormatUtils.shareVideo(context, optionsVideo.title, optionsVideo.url) },
            onGoToChannel = {
                if (optionsVideo.channelUrl.isNotBlank()) {
                    onChannelClick(optionsVideo.channelUrl)
                }
            }
        )
    }

    if (optionsVideo != null && showPlaylistDialog) {
        SaveToPlaylistDialog(
            playlists = uiState.playlists,
            selectedPlaylistIds = uiState.selectedVideoPlaylistIds,
            onTogglePlaylist = { playlistId, currentlySelected ->
                viewModel.saveToPlaylist(playlistId, optionsVideo, currentlySelected)
            },
            onCreatePlaylist = { title ->
                viewModel.createPlaylist(title, addVideo = optionsVideo)
            },
            onDismiss = {
                showPlaylistDialog = false
                viewModel.selectVideoForOptions(null)
            }
        )
    }
}

@Composable
private fun ChannelCarouselItem(
    channel: ChannelSummary,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val dotColor = if (colors.isDark) UnreadDotBlueDark else UnreadDotBlueLight

    Column(
        modifier = Modifier
            .width(64.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.size(58.dp)) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .align(Alignment.Center)
                    .then(
                        if (isSelected) {
                            Modifier
                                .border(2.dp, colors.textPrimary, CircleShape)
                                .padding(3.dp)
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                ChannelAvatar(
                    avatarUrl = channel.avatarUrl,
                    name = channel.name,
                    size = if (isSelected) 48.dp else 56.dp
                )
            }

            if (channel.hasNewVideos) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .align(Alignment.BottomEnd)
                        .clip(CircleShape)
                        .background(colors.background)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = channel.name,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 11.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (isSelected) colors.textPrimary else colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllChannelsSheet(
    channels: List<ChannelSummary>,
    onChannelClick: (String) -> Unit,
    onUnsubscribe: (String) -> Unit,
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
                .heightIn(max = 560.dp)
        ) {
            Text(
                text = stringResource(R.string.subs_all_channels),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )

            HorizontalDivider(color = colors.subtleDivider)

            LazyColumn(
                contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)
            ) {
                items(
                    items = channels,
                    key = { it.url }
                ) { channel ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onChannelClick(channel.url) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChannelAvatar(
                            avatarUrl = channel.avatarUrl,
                            name = channel.name,
                            size = 44.dp
                        )

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = channel.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subText = FormatUtils.formatSubscriberCount(channel.subscriberCount)
                            if (subText.isNotBlank()) {
                                Text(
                                    text = subText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    maxLines = 1
                                )
                            }
                        }

                        TextButton(onClick = { onUnsubscribe(channel.url) }) {
                            Text(
                                text = stringResource(R.string.unsubscribe),
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun subscriptionFilterLabel(filter: SubscriptionFeedFilter): String = when (filter) {
    SubscriptionFeedFilter.ALL -> stringResource(R.string.subs_chip_all)
    SubscriptionFeedFilter.TODAY -> stringResource(R.string.subs_chip_today)
    SubscriptionFeedFilter.CONTINUE_WATCHING -> stringResource(R.string.subs_chip_continue)
    SubscriptionFeedFilter.UNWATCHED -> stringResource(R.string.subs_chip_unwatched)
    SubscriptionFeedFilter.LIVE -> stringResource(R.string.subs_chip_live)
}
