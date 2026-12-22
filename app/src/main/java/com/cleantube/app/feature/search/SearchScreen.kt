package com.cleantube.app.feature.search

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NorthWest
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import com.cleantube.app.core.model.ChannelSummary
import com.cleantube.app.core.model.DurationFilter
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.SearchFilter
import com.cleantube.app.core.model.SearchResultItem
import com.cleantube.app.core.model.SearchType
import com.cleantube.app.core.model.SortByFilter
import com.cleantube.app.core.model.UploadDateFilter
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.core.theme.YtWhite
import com.cleantube.app.core.ui.ChannelAvatar
import com.cleantube.app.core.ui.CleanTubeFilterChip
import com.cleantube.app.core.ui.EmptyStateView
import com.cleantube.app.core.ui.ErrorStateView
import com.cleantube.app.core.ui.FormatUtils
import com.cleantube.app.core.ui.SaveToPlaylistDialog
import com.cleantube.app.core.ui.VideoCard
import com.cleantube.app.core.ui.VideoOptionsBottomSheet
import com.cleantube.app.core.ui.VideoSkeleton

@Composable
fun SearchScreen(
    onBackClick: () -> Unit,
    onChannelClick: (String) -> Unit,
    bottomContentPadding: Dp = 0.dp,
    viewModel: SearchViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = CleanTubeThemeTokens.colors
    val context = LocalContext.current
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val resultsListState = rememberLazyListState()

    var showFiltersSheet by remember { mutableStateOf(false) }
    var showPlaylistDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!uiState.hasSubmitted) {
            runCatching { focusRequester.requestFocus() }
        }
        viewModel.toastMessageRes.collect { messageRes ->
            Toast.makeText(context, context.getString(messageRes), Toast.LENGTH_SHORT).show()
        }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val layoutInfo = resultsListState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            totalItems > 0 && lastVisible >= totalItems - 3
        }
    }

    LaunchedEffect(shouldLoadMore, uiState.results.size, uiState.nextPageToken) {
        if (shouldLoadMore &&
            !uiState.showSuggestions &&
            !uiState.isLoading &&
            !uiState.isLoadingMore &&
            !uiState.nextPageToken.isNullOrBlank()
        ) {
            viewModel.loadMore()
        }
    }

    fun submitQuery(queryText: String) {
        if (queryText.isBlank()) return
        keyboardController?.hide()
        focusManager.clearFocus()
        viewModel.executeSearch(queryText)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
    ) {
        // Top Search Bar with pill input + filter button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBackClick) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = colors.textPrimary
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(CircleShape)
                    .background(colors.pillBackground)
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (uiState.query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.search_placeholder),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = uiState.query,
                        onValueChange = { viewModel.onQueryChange(it) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 15.sp,
                            color = colors.textPrimary
                        ),
                        cursorBrush = SolidColor(colors.textPrimary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { submitQuery(uiState.query) }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    viewModel.onFocusSearchBar()
                                }
                            }
                    )
                }

                if (uiState.query.isNotEmpty()) {
                    IconButton(
                        onClick = { viewModel.clearQuery() },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.cd_clear),
                            tint = colors.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            val badgeCount = uiState.filter.activeFilterCount
            IconButton(
                onClick = {
                    keyboardController?.hide()
                    showFiltersSheet = true
                }
            ) {
                Box {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = stringResource(R.string.search_filters),
                        tint = colors.textPrimary
                    )
                    if (badgeCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 4.dp, y = (-4).dp)
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(colors.brandRed),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = badgeCount.toString(),
                                color = YtWhite,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Main Content
        when {
            uiState.showSuggestions && uiState.query.isBlank() -> {
                SearchHistoryList(
                    history = uiState.history,
                    bottomContentPadding = bottomContentPadding,
                    onItemClick = { submitQuery(it) },
                    onInsertClick = { viewModel.insertSuggestion(it) },
                    onRemoveItem = { viewModel.removeHistoryItem(it) },
                    onClearHistory = { viewModel.clearHistory() }
                )
            }

            uiState.showSuggestions && uiState.query.isNotBlank() -> {
                SuggestionsList(
                    suggestions = uiState.suggestions,
                    bottomContentPadding = bottomContentPadding,
                    onSuggestionClick = { submitQuery(it) },
                    onInsertClick = { viewModel.insertSuggestion(it) }
                )
            }

            uiState.isLoading && uiState.results.isEmpty() -> {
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

            uiState.errorMessage != null && uiState.results.isEmpty() -> {
                ErrorStateView(
                    message = uiState.errorMessage.orEmpty()
                        .ifBlank { stringResource(R.string.error_generic) },
                    onRetry = { viewModel.executeSearch() }
                )
            }

            uiState.hasSubmitted && uiState.results.isEmpty() -> {
                EmptyStateView(
                    icon = Icons.Outlined.SearchOff,
                    title = stringResource(R.string.search_empty_results)
                )
            }

            else -> {
                LazyColumn(
                    state = resultsListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = bottomContentPadding + 8.dp)
                ) {
                    items(
                        items = uiState.results,
                        key = { viewModel.resultKey(it) }
                    ) { result ->
                        when (result) {
                            is SearchResultItem.Video -> {
                                VideoCard(
                                    video = result.item,
                                    onClick = { viewModel.playVideo(result.item) },
                                    onChannelClick = {
                                        if (result.item.channelUrl.isNotBlank()) {
                                            onChannelClick(result.item.channelUrl)
                                        }
                                    },
                                    onMoreClick = { viewModel.selectVideoForOptions(result.item) }
                                )
                            }

                            is SearchResultItem.Channel -> {
                                val isSubscribed = result.item.url in uiState.subscribedChannelUrls
                                ChannelResultCard(
                                    channel = result.item,
                                    isSubscribed = isSubscribed,
                                    onClick = { onChannelClick(result.item.url) },
                                    onSubscribeClick = { viewModel.toggleSubscription(result.item) }
                                )
                            }

                            is SearchResultItem.Playlist -> {
                                PlaylistResultCard(
                                    playlist = result.item,
                                    onClick = {
                                        val channelUrl = result.item.channelUrl
                                        if (!channelUrl.isNullOrBlank()) {
                                            onChannelClick(channelUrl)
                                        }
                                    }
                                )
                            }
                        }
                    }

                    if (uiState.isLoadingMore) {
                        item(key = "search_loading_more") {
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

    if (showFiltersSheet) {
        SearchFiltersBottomSheet(
            currentFilter = uiState.filter,
            onApply = { newFilter ->
                showFiltersSheet = false
                focusManager.clearFocus()
                viewModel.applyFilter(newFilter)
            },
            onDismiss = { showFiltersSheet = false }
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
private fun SearchHistoryList(
    history: List<String>,
    bottomContentPadding: Dp,
    onItemClick: (String) -> Unit,
    onInsertClick: (String) -> Unit,
    onRemoveItem: (String) -> Unit,
    onClearHistory: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomContentPadding + 16.dp)
    ) {
        items(
            items = history,
            key = { it }
        ) { entry ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onItemClick(entry) }
                    .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.History,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(22.dp)
                )

                Spacer(modifier = Modifier.width(16.dp))

                Text(
                    text = entry,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = { onRemoveItem(entry) },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.cd_clear),
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(
                    onClick = { onInsertClick(entry) },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.NorthWest,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (history.isNotEmpty()) {
            item(key = "clear_history_btn") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    TextButton(onClick = onClearHistory) {
                        Text(
                            text = stringResource(R.string.search_clear_history),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionsList(
    suggestions: List<String>,
    bottomContentPadding: Dp,
    onSuggestionClick: (String) -> Unit,
    onInsertClick: (String) -> Unit
) {
    val colors = CleanTubeThemeTokens.colors

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomContentPadding + 16.dp)
    ) {
        items(
            items = suggestions,
            key = { it }
        ) { suggestion ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSuggestionClick(suggestion) }
                    .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(22.dp)
                )

                Spacer(modifier = Modifier.width(16.dp))

                Text(
                    text = suggestion,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = { onInsertClick(suggestion) },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.NorthWest,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelResultCard(
    channel: ChannelSummary,
    isSubscribed: Boolean,
    onClick: () -> Unit,
    onSubscribeClick: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val metaParts = buildList {
        val subs = FormatUtils.formatSubscriberCount(channel.subscriberCount)
        if (subs.isNotBlank()) add(subs)
        if (channel.videoCount >= 0L) {
            add(
                if (channel.videoCount == 1L) stringResource(R.string.you_video_count_one)
                else stringResource(R.string.you_video_count_many, channel.videoCount)
            )
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.width(84.dp),
            contentAlignment = Alignment.Center
        ) {
            ChannelAvatar(
                avatarUrl = channel.avatarUrl,
                name = channel.name,
                size = 64.dp
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = channel.name,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (metaParts.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(if (isSubscribed) colors.pillBackground else colors.chipSelected)
                    .clickable(onClick = onSubscribeClick)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(
                        if (isSubscribed) R.string.subscribed else R.string.subscribe
                    ),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isSubscribed) colors.textPrimary else colors.chipSelectedText,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun PlaylistResultCard(
    playlist: PlaylistSummary,
    onClick: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val countLabel = if (playlist.videoCount == 1L) {
        stringResource(R.string.you_video_count_one)
    } else {
        stringResource(R.string.you_video_count_many, playlist.videoCount)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .width(160.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surface)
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
            }

            if (playlist.videoCount > 0L) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(colors.durationBadgeBg)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.PlaylistPlay,
                        contentDescription = null,
                        tint = YtWhite,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = countLabel,
                        style = MaterialTheme.typography.labelMedium,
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
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 14.sp,
                    lineHeight = 19.sp
                ),
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(4.dp))

            val subtitle = buildList {
                if (!playlist.channelName.isNullOrBlank()) add(playlist.channelName)
                add(stringResource(R.string.you_playlists))
            }.joinToString(" · ")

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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SearchFiltersBottomSheet(
    currentFilter: SearchFilter,
    onApply: (SearchFilter) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember(currentFilter) { mutableStateOf(currentFilter) }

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
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.search_filters),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )

            HorizontalDivider(color = colors.subtleDivider)

            FilterSection(title = stringResource(R.string.search_filter_type)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SearchType.entries.forEach { type ->
                        CleanTubeFilterChip(
                            text = searchTypeLabel(type),
                            selected = draft.type == type,
                            onClick = { draft = draft.copy(type = type) }
                        )
                    }
                }
            }

            FilterSection(title = stringResource(R.string.search_filter_date)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    UploadDateFilter.entries.forEach { date ->
                        CleanTubeFilterChip(
                            text = uploadDateLabel(date),
                            selected = draft.uploadDate == date,
                            onClick = { draft = draft.copy(uploadDate = date) }
                        )
                    }
                }
            }

            FilterSection(title = stringResource(R.string.search_filter_duration)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DurationFilter.entries.forEach { duration ->
                        CleanTubeFilterChip(
                            text = durationLabel(duration),
                            selected = draft.duration == duration,
                            onClick = { draft = draft.copy(duration = duration) }
                        )
                    }
                }
            }

            FilterSection(title = stringResource(R.string.search_filter_sort)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SortByFilter.entries.forEach { sort ->
                        CleanTubeFilterChip(
                            text = sortByLabel(sort),
                            selected = draft.sortBy == sort,
                            onClick = { draft = draft.copy(sortBy = sort) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { draft = SearchFilter() },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = stringResource(R.string.search_clear_filters),
                        color = colors.textPrimary,
                        maxLines = 1
                    )
                }

                Button(
                    onClick = { onApply(draft) },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.chipSelected,
                        contentColor = colors.chipSelectedText
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = stringResource(R.string.search_apply_filters),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterSection(
    title: String,
    content: @Composable () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun searchTypeLabel(type: SearchType): String = when (type) {
    SearchType.ALL -> stringResource(R.string.search_type_all)
    SearchType.VIDEOS -> stringResource(R.string.search_type_videos)
    SearchType.CHANNELS -> stringResource(R.string.search_type_channels)
    SearchType.PLAYLISTS -> stringResource(R.string.search_type_playlists)
}

@Composable
private fun uploadDateLabel(date: UploadDateFilter): String = when (date) {
    UploadDateFilter.ANY -> stringResource(R.string.search_date_any)
    UploadDateFilter.LAST_HOUR -> stringResource(R.string.search_date_hour)
    UploadDateFilter.TODAY -> stringResource(R.string.search_date_today)
    UploadDateFilter.THIS_WEEK -> stringResource(R.string.search_date_week)
    UploadDateFilter.THIS_MONTH -> stringResource(R.string.search_date_month)
    UploadDateFilter.THIS_YEAR -> stringResource(R.string.search_date_year)
}

@Composable
private fun durationLabel(duration: DurationFilter): String = when (duration) {
    DurationFilter.ANY -> stringResource(R.string.search_duration_any)
    DurationFilter.MEDIUM -> stringResource(R.string.search_duration_medium)
    DurationFilter.LONG -> stringResource(R.string.search_duration_long)
}

@Composable
private fun sortByLabel(sortBy: SortByFilter): String = when (sortBy) {
    SortByFilter.RELEVANCE -> stringResource(R.string.search_sort_relevance)
    SortByFilter.UPLOAD_DATE -> stringResource(R.string.search_sort_date)
    SortByFilter.VIEW_COUNT -> stringResource(R.string.search_sort_views)
    SortByFilter.RATING -> stringResource(R.string.search_sort_rating)
}
