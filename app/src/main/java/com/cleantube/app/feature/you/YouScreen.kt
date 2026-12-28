package com.cleantube.app.feature.you

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.SystemPlaylistIds
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.core.theme.YtWhite
import com.cleantube.app.core.ui.ActionPill
import com.cleantube.app.core.ui.CompactVideoCard
import com.cleantube.app.core.ui.FormatUtils
import com.cleantube.app.core.ui.SaveToPlaylistDialog
import com.cleantube.app.core.ui.VideoOptionsBottomSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouScreen(
    onSettingsClick: () -> Unit,
    onHistoryClick: () -> Unit,
    onPlaylistClick: (String) -> Unit,
    onChannelClick: (String) -> Unit,
    onLoginClick: () -> Unit = {},
    bottomContentPadding: Dp = 0.dp,
    viewModel: YouViewModel = hiltViewModel()
) {
    val colors = CleanTubeThemeTokens.colors
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val account by viewModel.account.collectAsStateWithLifecycle()
    val isSyncingAccount by viewModel.isSyncingAccount.collectAsStateWithLifecycle()
    val watchHistory by viewModel.watchHistory.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var showAllPlaylistsSheet by remember { mutableStateOf(false) }
    var showSignOutDialog by remember { mutableStateOf(false) }
    var selectedVideoForOptions by remember { mutableStateOf<VideoItem?>(null) }
    var selectedVideoForPlaylistDialog by remember { mutableStateOf<VideoItem?>(null) }

    LaunchedEffect(statusMessage) {
        val message = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearStatusMessage()
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val result = viewModel.exportBackupJson()
            result.fold(
                onSuccess = { json ->
                    val written = writeTextToUri(context, uri, json)
                    if (written) {
                        viewModel.showStatusMessage(context.getString(R.string.you_backup_exported))
                    } else {
                        viewModel.showStatusMessage(context.getString(R.string.you_import_error))
                    }
                },
                onFailure = {
                    viewModel.showStatusMessage(context.getString(R.string.you_import_error))
                }
            )
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val payload = readTextAndNameFromUri(context, uri)
            if (payload == null) {
                viewModel.showStatusMessage(context.getString(R.string.you_import_error))
                return@launch
            }
            val result = viewModel.importBackupJson(payload.first)
            result.fold(
                onSuccess = {
                    viewModel.showStatusMessage(context.getString(R.string.you_backup_imported))
                },
                onFailure = {
                    viewModel.showStatusMessage(context.getString(R.string.you_import_error))
                }
            )
        }
    }

    val importTakeoutLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val payload = readTextAndNameFromUri(context, uri)
            if (payload == null) {
                viewModel.showStatusMessage(context.getString(R.string.you_import_error))
                return@launch
            }
            val result = viewModel.importTakeoutSubscriptions(
                content = payload.first,
                fileName = payload.second
            )
            result.fold(
                onSuccess = { count ->
                    viewModel.showStatusMessage(
                        context.getString(R.string.you_takeout_imported, count)
                    )
                },
                onFailure = {
                    viewModel.showStatusMessage(context.getString(R.string.you_import_error))
                }
            )
        }
    }

    Scaffold(
        containerColor = colors.background,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = bottomContentPadding)
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(bottom = bottomContentPadding + 24.dp)
        ) {
            // Top bar with Settings gear icon on the right
            item(key = "top_bar") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onSettingsClick) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.cd_settings),
                            tint = colors.textPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            // Account / Local profile header
            item(key = "profile_header") {
                val fallbackName = if (account.isSignedIn) {
                    stringResource(R.string.auth_default_account_name)
                } else {
                    stringResource(R.string.you_local_profile)
                }
                val profileName = if (account.isSignedIn) {
                    account.displayName.ifBlank { fallbackName }
                } else {
                    fallbackName
                }
                val initial = profileName.firstOrNull()?.uppercaseChar()?.toString() ?: "C"

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (account.isSignedIn && !account.avatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalPlatformContext.current)
                                .data(account.avatarUrl)
                                .crossfade(true)
                                .build(),
                            contentDescription = profileName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(colors.surfaceElevated)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(colors.surfaceElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = initial,
                                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 26.sp),
                                color = colors.textPrimary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(16.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = profileName,
                            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        val hasSecondaryIdentity = !account.handle.isNullOrBlank() || !account.email.isNullOrBlank()
                        val subtitle = if (account.isSignedIn) {
                            account.handle ?: account.email
                        } else {
                            stringResource(R.string.you_local_profile_subtitle)
                        }
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (account.isSignedIn) {
                            if (hasSecondaryIdentity) {
                                Spacer(modifier = Modifier.height(4.dp))
                            } else {
                                Spacer(modifier = Modifier.height(2.dp))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.VerifiedUser,
                                    contentDescription = null,
                                    tint = colors.brandRed,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.auth_account_badge),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 11.sp
                                    ),
                                    color = colors.textSecondary
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!account.isSignedIn) {
                        item {
                            ActionPill(
                                icon = Icons.AutoMirrored.Outlined.Login,
                                label = stringResource(R.string.auth_login_button),
                                isSelected = true,
                                onClick = onLoginClick
                            )
                        }
                    } else {
                        item {
                            ActionPill(
                                icon = Icons.Outlined.Sync,
                                label = if (isSyncingAccount) {
                                    stringResource(R.string.auth_login_syncing)
                                } else {
                                    stringResource(R.string.auth_sync_subscriptions)
                                },
                                isSelected = false,
                                onClick = {
                                    viewModel.syncAccountSubscriptions { result ->
                                        result.fold(
                                            onSuccess = { count ->
                                                viewModel.showStatusMessage(
                                                    context.getString(R.string.auth_sync_success, count)
                                                )
                                            },
                                            onFailure = {
                                                viewModel.showStatusMessage(
                                                    context.getString(R.string.auth_sync_error)
                                                )
                                            }
                                        )
                                    }
                                }
                            )
                        }
                        item {
                            ActionPill(
                                icon = Icons.AutoMirrored.Outlined.Logout,
                                label = stringResource(R.string.auth_sign_out),
                                onClick = { showSignOutDialog = true }
                            )
                        }
                    }
                    item {
                        ActionPill(
                            icon = Icons.Outlined.Download,
                            label = stringResource(R.string.you_menu_export_backup),
                            onClick = { exportBackupLauncher.launch("cleantube_backup.json") }
                        )
                    }
                    item {
                        ActionPill(
                            icon = Icons.Outlined.Upload,
                            label = stringResource(R.string.you_menu_import_backup),
                            onClick = {
                                importBackupLauncher.launch(
                                    arrayOf("application/json", "text/*", "*/*")
                                )
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
            }

            // History Section
            item(key = "history_section") {
                SectionHeaderRow(
                    title = stringResource(R.string.you_history),
                    actionLabel = stringResource(R.string.see_all),
                    onActionClick = onHistoryClick
                )

                if (watchHistory.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.you_history_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(
                            items = watchHistory.take(15),
                            key = { "hist_${it.id}" }
                        ) { video ->
                            CompactVideoCard(
                                video = video,
                                onClick = { viewModel.playVideo(video) },
                                onMoreClick = { selectedVideoForOptions = video }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }

            // Playlists Section
            item(key = "playlists_section") {
                SectionHeaderRow(
                    title = stringResource(R.string.you_playlists),
                    actionLabel = stringResource(R.string.see_all),
                    onActionClick = { showAllPlaylistsSheet = true },
                    trailingIcon = {
                        IconButton(
                            onClick = { showCreatePlaylistDialog = true },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = stringResource(R.string.you_new_playlist),
                                tint = colors.textPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                )

                if (playlists.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.PlaylistPlay,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.you_playlist_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(
                            items = playlists,
                            key = { "pl_${it.id}" }
                        ) { playlist ->
                            PlaylistCarouselCard(
                                playlist = playlist,
                                onClick = { onPlaylistClick(playlist.id) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))
                HorizontalDivider(color = colors.subtleDivider)
                Spacer(modifier = Modifier.height(6.dp))
            }

            // Menu List Rows
            item(key = "menu_settings") {
                YouMenuRow(
                    icon = Icons.Outlined.Settings,
                    title = stringResource(R.string.you_menu_settings),
                    onClick = onSettingsClick
                )
            }

            item(key = "menu_anti_distraction") {
                YouMenuRow(
                    icon = Icons.Outlined.VisibilityOff,
                    title = stringResource(R.string.you_menu_anti_distraction),
                    onClick = onSettingsClick
                )
            }

            item(key = "menu_import_takeout") {
                YouMenuRow(
                    icon = Icons.Outlined.FileUpload,
                    title = stringResource(R.string.you_menu_import_takeout),
                    onClick = {
                        importTakeoutLauncher.launch(
                            arrayOf("text/*", "application/json", "text/csv", "*/*")
                        )
                    }
                )
            }
        }
    }

    // Create Playlist Dialog
    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            containerColor = colors.sheetSurface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text(stringResource(R.string.auth_sign_out_title)) },
            text = { Text(stringResource(R.string.auth_sign_out_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutDialog = false
                        viewModel.signOut {
                            viewModel.showStatusMessage(context.getString(R.string.auth_signed_out))
                        }
                    }
                ) {
                    Text(
                        text = stringResource(R.string.auth_sign_out),
                        color = colors.brandRed,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text(
                        text = stringResource(R.string.cancel),
                        color = colors.textSecondary
                    )
                }
            }
        )
    }

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onConfirm = { title ->
                viewModel.createPlaylist(title)
                showCreatePlaylistDialog = false
            },
            onDismiss = { showCreatePlaylistDialog = false }
        )
    }

    // All Playlists Bottom Sheet
    if (showAllPlaylistsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAllPlaylistsSheet = false },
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.you_playlists),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary
                    )
                    TextButton(
                        onClick = {
                            showAllPlaylistsSheet = false
                            showCreatePlaylistDialog = true
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            tint = colors.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.you_new_playlist),
                            color = colors.textPrimary
                        )
                    }
                }

                HorizontalDivider(color = colors.subtleDivider)

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(items = playlists, key = { "sheet_pl_${it.id}" }) { playlist ->
                        val countLabel = if (playlist.videoCount == 1L) {
                            stringResource(R.string.you_video_count_one)
                        } else {
                            stringResource(R.string.you_video_count_many, playlist.videoCount)
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showAllPlaylistsSheet = false
                                    onPlaylistClick(playlist.id)
                                }
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlaylistThumbnailBox(
                                playlist = playlist,
                                modifier = Modifier
                                    .width(88.dp)
                                    .aspectRatio(16f / 9f)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = playlist.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = countLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary
                                )
                            }
                            if (!playlist.isSystem) {
                                IconButton(
                                    onClick = { viewModel.deletePlaylist(playlist.id) }
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = stringResource(R.string.you_delete_playlist),
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Video Options Bottom Sheet (for history cards)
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

    // Save to Playlist Dialog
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

@Composable
private fun SectionHeaderRow(
    title: String,
    actionLabel: String,
    onActionClick: () -> Unit,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    val colors = CleanTubeThemeTokens.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (trailingIcon != null) {
            trailingIcon()
            Spacer(modifier = Modifier.width(4.dp))
        }

        OutlinedButton(
            onClick = onActionClick,
            shape = CircleShape,
            border = BorderStroke(1.dp, colors.subtleDivider),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
            modifier = Modifier.height(32.dp)
        ) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                color = colors.textPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PlaylistCarouselCard(
    playlist: PlaylistSummary,
    onClick: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val countLabel = if (playlist.videoCount == 1L) {
        stringResource(R.string.you_video_count_one)
    } else {
        stringResource(R.string.you_video_count_many, playlist.videoCount)
    }

    Column(
        modifier = Modifier
            .width(160.dp)
            .clickable(onClick = onClick)
    ) {
        PlaylistThumbnailBox(
            playlist = playlist,
            modifier = Modifier
                .width(160.dp)
                .aspectRatio(16f / 9f)
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = playlist.title,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                lineHeight = 17.sp
            ),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = countLabel,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
internal fun PlaylistThumbnailBox(
    playlist: PlaylistSummary,
    modifier: Modifier = Modifier
) {
    val colors = CleanTubeThemeTokens.colors
    val placeholderIcon = when (playlist.id) {
        SystemPlaylistIds.WATCH_LATER -> Icons.Outlined.WatchLater
        SystemPlaylistIds.LIKED_VIDEOS -> Icons.Outlined.ThumbUp
        else -> Icons.AutoMirrored.Outlined.PlaylistPlay
    }

    Box(
        modifier = modifier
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
                imageVector = placeholderIcon,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(32.dp)
            )
        }

        // Video count overlay badge in bottom-right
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

@Composable
private fun YouMenuRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.textPrimary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(18.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = colors.textSecondary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
internal fun CreatePlaylistDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.sheetSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textPrimary,
        title = {
            Text(
                text = stringResource(R.string.you_new_playlist),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = {
                    Text(text = stringResource(R.string.you_playlist_name_hint))
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        onConfirm(trimmed)
                    }
                },
                enabled = name.isNotBlank()
            ) {
                Text(
                    text = stringResource(R.string.create),
                    color = if (name.isNotBlank()) colors.textPrimary else colors.textSecondary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.cancel),
                    color = colors.textSecondary
                )
            }
        }
    )
}

private suspend fun writeTextToUri(context: Context, uri: Uri, content: String): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(content.toByteArray(Charsets.UTF_8))
                stream.flush()
                true
            } ?: false
        }.getOrDefault(false)
    }

private suspend fun readTextAndNameFromUri(context: Context, uri: Uri): Pair<String, String?>? =
    withContext(Dispatchers.IO) {
        runCatching {
            val fileName = context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() } ?: return@runCatching null
            text to fileName
        }.getOrNull()
    }
