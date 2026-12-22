package com.cleantube.app.feature.home

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cleantube.app.R
import com.cleantube.app.core.model.HomeCategory
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.core.ui.CleanTubeTopBar
import com.cleantube.app.core.ui.EmptyStateView
import com.cleantube.app.core.ui.ErrorStateView
import com.cleantube.app.core.ui.FilterChipRow
import com.cleantube.app.core.ui.FormatUtils
import com.cleantube.app.core.ui.SaveToPlaylistDialog
import com.cleantube.app.core.ui.VideoCard
import com.cleantube.app.core.ui.VideoOptionsBottomSheet
import com.cleantube.app.core.ui.VideoSkeleton
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onSearchClick: () -> Unit,
    onChannelClick: (String) -> Unit,
    bottomContentPadding: Dp = 0.dp,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = CleanTubeThemeTokens.colors
    val context = LocalContext.current
    val listState = rememberLazyListState()

    var showNotificationsSheet by remember { mutableStateOf(false) }
    var showPlaylistDialog by remember { mutableStateOf(false) }

    // Smooth collapsing header offset driven by nestedScroll
    var headerHeightPx by remember { mutableIntStateOf(0) }
    var headerOffsetPx by remember { mutableFloatStateOf(0f) }

    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (headerHeightPx <= 0) return Offset.Zero
                val delta = available.y
                val newOffset = (headerOffsetPx + delta).coerceIn(-headerHeightPx.toFloat(), 0f)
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

    LaunchedEffect(Unit) {
        viewModel.refreshEvent.collect {
            headerOffsetPx = 0f
            listState.scrollToItem(0)
        }
    }

    // Reset header position when switching categories
    LaunchedEffect(uiState.selectedCategory) {
        headerOffsetPx = 0f
        listState.scrollToItem(0)
    }

    // Infinite scroll trigger when near the bottom of the feed
    val shouldLoadMore by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            totalItems > 0 && lastVisible >= totalItems - 3
        }
    }

    LaunchedEffect(shouldLoadMore, uiState.videos.size, uiState.nextPageToken) {
        if (shouldLoadMore && !uiState.isLoading && !uiState.isLoadingMore && !uiState.nextPageToken.isNullOrBlank()) {
            viewModel.loadMore()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .nestedScroll(nestedScrollConnection)
    ) {
        // Collapsing CleanTubeTopBar + FilterChipRow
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.background)
                    .onSizeChanged { size ->
                        if (size.height > 0) {
                            headerHeightPx = size.height
                            headerOffsetPx = headerOffsetPx.coerceIn(-size.height.toFloat(), 0f)
                        }
                    }
            ) {
                CleanTubeTopBar(
                    hasUnreadNotifications = uiState.hasUnreadNotifications,
                    onNotificationsClick = {
                        viewModel.openNotificationsSheet()
                        showNotificationsSheet = true
                    },
                    onSearchClick = onSearchClick
                )

                FilterChipRow(
                    items = HomeCategory.entries,
                    selectedItem = uiState.selectedCategory,
                    label = { category -> categoryLabel(category) },
                    onItemSelected = { viewModel.selectCategory(it) }
                )
            }
        }

        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = { viewModel.refresh() },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            when {
                uiState.isLoading && uiState.videos.isEmpty() -> {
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

                uiState.errorMessage != null && uiState.videos.isEmpty() -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = bottomContentPadding)
                    ) {
                        item {
                            ErrorStateView(
                                message = uiState.errorMessage.orEmpty()
                                    .ifBlank { stringResource(R.string.error_generic) },
                                onRetry = { viewModel.retry() }
                            )
                        }
                    }
                }

                !uiState.isLoading && uiState.videos.isEmpty() -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = bottomContentPadding)
                    ) {
                        item {
                            EmptyStateView(
                                icon = Icons.Outlined.VideoLibrary,
                                title = stringResource(R.string.error_generic),
                                actionLabel = stringResource(R.string.retry),
                                onAction = { viewModel.retry() }
                            )
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = bottomContentPadding + 8.dp)
                    ) {
                        items(
                            items = uiState.videos,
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

                        if (uiState.isLoadingMore) {
                            item(key = "home_loading_more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 20.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(28.dp),
                                        strokeWidth = 2.5.dp,
                                        color = colors.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNotificationsSheet) {
        NotificationsSheet(
            notifications = uiState.notifications,
            isLoading = uiState.isLoadingNotifications,
            hasSubscriptions = uiState.hasSubscriptions,
            errorMessage = uiState.notificationsError,
            onRetry = { viewModel.openNotificationsSheet() },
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
private fun categoryLabel(category: HomeCategory): String = when (category) {
    HomeCategory.ALL -> stringResource(R.string.chip_all)
    HomeCategory.LIVE -> stringResource(R.string.chip_live)
    HomeCategory.MUSIC -> stringResource(R.string.chip_music)
    HomeCategory.TECH -> stringResource(R.string.chip_tech)
    HomeCategory.GAMING -> stringResource(R.string.chip_gaming)
    HomeCategory.PODCASTS -> stringResource(R.string.chip_podcasts)
    HomeCategory.RECENT -> stringResource(R.string.chip_recent)
}
