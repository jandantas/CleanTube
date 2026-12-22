package com.cleantube.app.feature.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cleantube.app.R
import com.cleantube.app.core.model.ChannelDetails
import com.cleantube.app.core.model.ChannelTabType
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.core.theme.YtWhite
import com.cleantube.app.core.ui.ChannelAvatar
import com.cleantube.app.core.ui.EmptyStateView
import com.cleantube.app.core.ui.ErrorStateView
import com.cleantube.app.core.ui.FormatUtils
import com.cleantube.app.core.ui.SaveToPlaylistDialog
import com.cleantube.app.core.ui.VideoCard
import com.cleantube.app.core.ui.VideoOptionsBottomSheet
import com.cleantube.app.core.ui.VideoSkeleton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelScreen(
    channelUrl: String,
    onBackClick: () -> Unit,
    onChannelClick: (String) -> Unit,
    bottomContentPadding: Dp = 0.dp,
    viewModel: ChannelViewModel = hiltViewModel()
) {
    val colors = CleanTubeThemeTokens.colors
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    var descriptionExpanded by remember(channelUrl) { mutableStateOf(false) }
    var selectedVideoForOptions by remember { mutableStateOf<VideoItem?>(null) }
    var selectedVideoForPlaylistDialog by remember { mutableStateOf<VideoItem?>(null) }

    LaunchedEffect(channelUrl) {
        viewModel.loadChannel(channelUrl)
    }

    LaunchedEffect(statusMessage) {
        val message = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearStatusMessage()
    }

    val currentTabState = uiState.currentTabState
    val shouldLoadMore by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            totalItems > 0 && lastVisible >= totalItems - 3
        }
    }

    LaunchedEffect(shouldLoadMore, uiState.selectedTab, currentTabState.nextPageToken) {
        if (shouldLoadMore &&
            currentTabState.nextPageToken != null &&
            !currentTabState.isLoading &&
            !currentTabState.isLoadingMore
        ) {
            viewModel.loadMoreCurrentTab()
        }
    }

    Scaffold(
        containerColor = colors.background,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = bottomContentPadding)
            )
        },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                    titleContentColor = colors.textPrimary,
                    navigationIconContentColor = colors.textPrimary
                ),
                title = {
                    Text(
                        text = uiState.channelDetails?.name.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        when {
            uiState.isLoadingDetails && uiState.channelDetails == null -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(bottom = bottomContentPadding + 24.dp)
                ) {
                    item { ChannelHeaderSkeleton() }
                    items(3) { VideoSkeleton() }
                }
            }

            uiState.detailsError != null && uiState.channelDetails == null -> {
                ErrorStateView(
                    message = uiState.detailsError.orEmpty().ifBlank {
                        stringResource(R.string.error_generic)
                    },
                    onRetry = { viewModel.loadChannel(channelUrl, forceRefresh = true) },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(bottom = bottomContentPadding)
                )
            }

            else -> {
                val details = uiState.channelDetails
                // Defense-in-depth: strictly allow only HOME, VIDEOS, LIVESTREAMS, PLAYLISTS (no Shorts)
                val tabs = uiState.availableTabs.filter { it in ChannelUiState.ALLOWED_TABS }
                val selectedTabIndex = tabs.indexOf(uiState.selectedTab).coerceAtLeast(0)

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(bottom = bottomContentPadding + 24.dp)
                ) {
                    if (details != null) {
                        item(key = "channel_header") {
                            ChannelHeaderSection(
                                details = details,
                                isSubscribed = uiState.isSubscribed,
                                descriptionExpanded = descriptionExpanded,
                                onToggleDescription = { descriptionExpanded = !descriptionExpanded },
                                onToggleSubscribe = { viewModel.toggleSubscribe() }
                            )
                        }
                    }

                    // Tabs row: strictly Início, Vídeos, Ao vivo, Playlists (NO Shorts tab)
                    if (tabs.isNotEmpty()) {
                        item(key = "channel_tabs") {
                            PrimaryScrollableTabRow(
                                selectedTabIndex = selectedTabIndex,
                                containerColor = colors.background,
                                contentColor = colors.textPrimary,
                                edgePadding = 12.dp,
                                divider = { HorizontalDivider(color = colors.subtleDivider) },
                                indicator = {
                                    TabRowDefaults.PrimaryIndicator(
                                        modifier = Modifier.tabIndicatorOffset(
                                            selectedTabIndex = selectedTabIndex,
                                            matchContentSize = true
                                        ),
                                        color = colors.textPrimary,
                                        height = 2.dp
                                    )
                                }
                            ) {
                                tabs.forEach { tab ->
                                    val selected = tab == uiState.selectedTab
                                    Tab(
                                        selected = selected,
                                        onClick = { viewModel.selectTab(tab) },
                                        selectedContentColor = colors.textPrimary,
                                        unselectedContentColor = colors.textSecondary,
                                        text = {
                                            Text(
                                                text = stringResource(tab.labelResId()),
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontWeight = if (selected) {
                                                        FontWeight.SemiBold
                                                    } else {
                                                        FontWeight.Medium
                                                    }
                                                ),
                                                maxLines = 1
                                            )
                                        }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                    }

                    when {
                        currentTabState.isLoading -> {
                            items(3, key = { "skel_${uiState.selectedTab}_$it" }) {
                                VideoSkeleton()
                            }
                        }

                        currentTabState.errorMessage != null && currentTabState.items.isEmpty() -> {
                            item(key = "tab_error") {
                                ErrorStateView(
                                    message = currentTabState.errorMessage.ifBlank {
                                        stringResource(R.string.error_generic)
                                    },
                                    onRetry = { viewModel.retryCurrentTab() }
                                )
                            }
                        }

                        currentTabState.items.isEmpty() && currentTabState.hasLoaded -> {
                            item(key = "tab_empty") {
                                EmptyStateView(
                                    icon = Icons.Outlined.VideoLibrary,
                                    title = stringResource(R.string.channel_empty_tab)
                                )
                            }
                        }

                        else -> {
                            itemsIndexed(
                                items = currentTabState.items,
                                key = { index, item ->
                                    when (item) {
                                        is VideoItem -> "${uiState.selectedTab}_v_${item.id}_$index"
                                        is PlaylistSummary -> "${uiState.selectedTab}_p_${item.id}_$index"
                                        else -> "${uiState.selectedTab}_o_$index"
                                    }
                                }
                            ) { _, item ->
                                when (item) {
                                    is VideoItem -> {
                                        VideoCard(
                                            video = item,
                                            onClick = { viewModel.playVideo(item) },
                                            onChannelClick = {
                                                val targetUrl = item.channelUrl.ifBlank { channelUrl }
                                                if (targetUrl.isNotBlank() && targetUrl != details?.url) {
                                                    onChannelClick(targetUrl)
                                                }
                                            },
                                            onMoreClick = { selectedVideoForOptions = item }
                                        )
                                    }

                                    is PlaylistSummary -> {
                                        ChannelPlaylistRowCard(
                                            playlist = item,
                                            onClick = {
                                                item.remoteUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                                    FormatUtils.shareVideo(context, item.title, url)
                                                }
                                            }
                                        )
                                    }
                                }
                            }

                            if (currentTabState.isLoadingMore) {
                                item(key = "loading_more") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 20.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(28.dp),
                                            color = colors.textPrimary,
                                            strokeWidth = 2.5.dp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedVideoForOptions?.let { video ->
        val isInWatchLater by remember(video.id) {
            viewModel.observeIsInWatchLater(video.id)
        }.collectAsStateWithLifecycle(initialValue = false)

        VideoOptionsBottomSheet(
            video = video,
            isInWatchLater = isInWatchLater,
            onDismiss = { selectedVideoForOptions = null },
            onSaveToPlaylist = { selectedVideoForPlaylistDialog = video },
            onToggleWatchLater = {
                viewModel.toggleWatchLater(video) { added ->
                    val resId = if (added) {
                        R.string.saved_to_watch_later
                    } else {
                        R.string.removed_from_watch_later
                    }
                    viewModel.showStatusMessage(context.getString(resId))
                }
            },
            onShare = { FormatUtils.shareVideo(context, video.title, video.url) },
            onGoToChannel = {
                val targetUrl = video.channelUrl
                if (targetUrl.isNotBlank() && targetUrl != uiState.channelDetails?.url) {
                    onChannelClick(targetUrl)
                }
            }
        )
    }

    selectedVideoForPlaylistDialog?.let { video ->
        val selectedIds by remember(video.id) {
            viewModel.observeVideoPlaylistIds(video.id)
        }.collectAsStateWithLifecycle(initialValue = emptySet())

        SaveToPlaylistDialog(
            playlists = playlists,
            selectedPlaylistIds = selectedIds,
            onTogglePlaylist = { playlistId, currentlySelected ->
                if (currentlySelected) {
                    viewModel.removeVideoFromPlaylist(playlistId, video.id)
                } else {
                    viewModel.addVideoToPlaylist(playlistId, video)
                    viewModel.showStatusMessage(context.getString(R.string.saved_to_playlist))
                }
            },
            onCreatePlaylist = { title -> viewModel.createPlaylist(title) },
            onDismiss = { selectedVideoForPlaylistDialog = null }
        )
    }
}

@Composable
private fun ChannelHeaderSection(
    details: ChannelDetails,
    isSubscribed: Boolean,
    descriptionExpanded: Boolean,
    onToggleDescription: () -> Unit,
    onToggleSubscribe: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val metaParts = buildList {
        details.handle?.takeIf { it.isNotBlank() }?.let { handle ->
            add(if (handle.startsWith("@")) handle else "@$handle")
        }
        val subsText = FormatUtils.formatSubscriberCount(details.subscriberCount)
        if (subsText.isNotBlank()) {
            add(subsText)
        }
    }
    val metaLine = metaParts.joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        // Banner (120dp height, rounded 12dp)
        if (!details.bannerUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalPlatformContext.current)
                    .data(details.bannerUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = details.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surface)
            )
            Spacer(modifier = Modifier.height(14.dp))
        }

        // Avatar + Name + Handle · Subscribers
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChannelAvatar(
                avatarUrl = details.avatarUrl,
                name = details.name,
                size = 72.dp
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = details.name,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (metaLine.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Collapsible 2-line description
        if (details.description.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = details.description.trim(),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = colors.textSecondary,
                maxLines = if (descriptionExpanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleDescription)
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Full-width Subscribe / Subscribed pill button
        Button(
            onClick = onToggleSubscribe,
            shape = CircleShape,
            colors = if (isSubscribed) {
                ButtonDefaults.buttonColors(
                    containerColor = colors.pillBackground,
                    contentColor = colors.textPrimary
                )
            } else {
                ButtonDefaults.buttonColors(
                    containerColor = colors.chipSelected,
                    contentColor = colors.chipSelectedText
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
        ) {
            Text(
                text = stringResource(
                    if (isSubscribed) R.string.subscribed else R.string.subscribe
                ),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ChannelPlaylistRowCard(
    playlist: PlaylistSummary,
    onClick: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val countLabel = if (playlist.videoCount >= 0L) {
        if (playlist.videoCount == 1L) {
            stringResource(R.string.you_video_count_one)
        } else {
            stringResource(R.string.you_video_count_many, playlist.videoCount)
        }
    } else {
        ""
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .width(152.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            if (!playlist.thumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalPlatformContext.current)
                        .data(playlist.thumbnailUrl)
                        .crossfade(true)
                        .build(),
                    contentDescription = playlist.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.PlaylistPlay,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(32.dp)
                )
            }

            if (playlist.videoCount >= 0L) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(colors.durationBadgeBg)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.PlaylistPlay,
                        contentDescription = null,
                        tint = YtWhite,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = playlist.videoCount.toString(),
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                        color = YtWhite,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = buildList {
                playlist.channelName?.takeIf { it.isNotBlank() }?.let { add(it) }
                if (countLabel.isNotBlank()) add(countLabel)
            }.joinToString(" · ")
            if (subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ChannelHeaderSkeleton() {
    val brush = com.cleantube.app.core.ui.shimmerBrush()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(brush)
        )
        Spacer(modifier = Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(brush)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.6f)
                        .height(20.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(brush)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.45f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(brush)
                )
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(CircleShape)
                .background(brush)
        )
        Spacer(modifier = Modifier.height(16.dp))
    }
}

private fun ChannelTabType.labelResId(): Int = when (this) {
    ChannelTabType.HOME -> R.string.channel_tab_home
    ChannelTabType.VIDEOS -> R.string.channel_tab_videos
    ChannelTabType.LIVESTREAMS -> R.string.channel_tab_live
    ChannelTabType.PLAYLISTS -> R.string.channel_tab_playlists
}
