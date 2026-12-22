package com.cleantube.app.feature.you

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cleantube.app.R
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.core.ui.EmptyStateView
import com.cleantube.app.core.ui.FormatUtils
import com.cleantube.app.core.ui.RelatedVideoCard
import com.cleantube.app.core.ui.SaveToPlaylistDialog
import com.cleantube.app.core.ui.VideoOptionsBottomSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    onBackClick: () -> Unit,
    onChannelClick: (String) -> Unit,
    bottomContentPadding: Dp = 0.dp,
    viewModel: YouViewModel = hiltViewModel()
) {
    val colors = CleanTubeThemeTokens.colors
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val watchHistory by viewModel.watchHistory.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var selectedVideoForOptions by remember { mutableStateOf<VideoItem?>(null) }
    var selectedVideoForPlaylistDialog by remember { mutableStateOf<VideoItem?>(null) }

    LaunchedEffect(statusMessage) {
        val message = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearStatusMessage()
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
                    navigationIconContentColor = colors.textPrimary,
                    actionIconContentColor = colors.textPrimary
                ),
                title = {
                    Text(
                        text = stringResource(R.string.you_history),
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                actions = {
                    if (watchHistory.isNotEmpty()) {
                        IconButton(onClick = { showClearConfirmDialog = true }) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteSweep,
                                contentDescription = stringResource(R.string.you_clear_history)
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (watchHistory.isEmpty()) {
            EmptyStateView(
                icon = Icons.Outlined.History,
                title = stringResource(R.string.you_history),
                subtitle = stringResource(R.string.you_history_empty),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(bottom = bottomContentPadding)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(top = 4.dp, bottom = bottomContentPadding + 20.dp)
            ) {
                items(
                    items = watchHistory,
                    key = { it.id }
                ) { video ->
                    RelatedVideoCard(
                        video = video,
                        onClick = { viewModel.playVideo(video) },
                        onMoreClick = { selectedVideoForOptions = video }
                    )
                }
            }
        }
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            containerColor = colors.sheetSurface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = {
                Text(
                    text = stringResource(R.string.you_clear_history),
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.you_clear_history_confirm),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearHistory()
                        showClearConfirmDialog = false
                    }
                ) {
                    Text(
                        text = stringResource(R.string.delete),
                        color = colors.brandRed,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text(
                        text = stringResource(R.string.cancel),
                        color = colors.textSecondary
                    )
                }
            }
        )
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
                if (video.channelUrl.isNotBlank()) {
                    onChannelClick(video.channelUrl)
                }
            },
            onRemoveFromHistory = { viewModel.removeFromHistory(video.id) }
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
                    viewModel.removeFromPlaylist(playlistId, video.id)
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
