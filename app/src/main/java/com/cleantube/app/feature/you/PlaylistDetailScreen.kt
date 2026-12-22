package com.cleantube.app.feature.you

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
fun PlaylistDetailScreen(
    playlistId: String,
    onBackClick: () -> Unit,
    onChannelClick: (String) -> Unit,
    bottomContentPadding: Dp = 0.dp,
    viewModel: YouViewModel = hiltViewModel()
) {
    val colors = CleanTubeThemeTokens.colors
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val playlistWithVideos by remember(playlistId) {
        viewModel.observePlaylistWithVideos(playlistId)
    }.collectAsStateWithLifecycle(initialValue = null)
    val allPlaylists by viewModel.playlists.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    var showDeleteDialog by remember { mutableStateOf(false) }
    var selectedVideoForOptions by remember { mutableStateOf<VideoItem?>(null) }
    var selectedVideoForPlaylistDialog by remember { mutableStateOf<VideoItem?>(null) }

    LaunchedEffect(statusMessage) {
        val message = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearStatusMessage()
    }

    val playlist = playlistWithVideos?.playlist
    val videos = playlistWithVideos?.videos.orEmpty()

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
                        text = playlist?.title.orEmpty(),
                        style = MaterialTheme.typography.titleLarge,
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
                },
                actions = {
                    if (playlist != null && !playlist.isSystem) {
                        IconButton(onClick = { showDeleteDialog = true }) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = stringResource(R.string.you_delete_playlist)
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(bottom = bottomContentPadding + 24.dp)
        ) {
            if (playlist != null) {
                item(key = "header") {
                    val countLabel = if (videos.size == 1) {
                        stringResource(R.string.you_video_count_one)
                    } else {
                        stringResource(R.string.you_video_count_many, videos.size.toLong())
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = playlist.title,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = colors.textPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = countLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )

                        if (videos.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = { viewModel.playVideo(videos.first()) },
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.chipSelected,
                                        contentColor = colors.chipSelectedText
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.watch_play),
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = colors.subtleDivider)
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }

            if (videos.isEmpty()) {
                item(key = "empty") {
                    EmptyStateView(
                        icon = Icons.AutoMirrored.Outlined.PlaylistPlay,
                        title = stringResource(R.string.you_playlist_empty)
                    )
                }
            } else {
                items(
                    items = videos,
                    key = { "${playlistId}_${it.id}" }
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

    if (showDeleteDialog && playlist != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            containerColor = colors.sheetSurface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = {
                Text(
                    text = stringResource(R.string.you_delete_playlist),
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Text(
                    text = playlist.title,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deletePlaylist(playlist.id)
                        showDeleteDialog = false
                        onBackClick()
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
                TextButton(onClick = { showDeleteDialog = false }) {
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
            onRemoveFromPlaylist = { viewModel.removeFromPlaylist(playlistId, video.id) }
        )
    }

    selectedVideoForPlaylistDialog?.let { video ->
        val selectedIds by remember(video.id) {
            viewModel.observeVideoPlaylistIds(video.id)
        }.collectAsStateWithLifecycle(initialValue = emptySet())

        SaveToPlaylistDialog(
            playlists = allPlaylists,
            selectedPlaylistIds = selectedIds,
            onTogglePlaylist = { targetId, currentlySelected ->
                if (currentlySelected) {
                    viewModel.removeFromPlaylist(targetId, video.id)
                } else {
                    viewModel.addVideoToPlaylist(targetId, video)
                    viewModel.showStatusMessage(context.getString(R.string.saved_to_playlist))
                }
            },
            onCreatePlaylist = { title -> viewModel.createPlaylist(title) },
            onDismiss = { selectedVideoForPlaylistDialog = null }
        )
    }
}
