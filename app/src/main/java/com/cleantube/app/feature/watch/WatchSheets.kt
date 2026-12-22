package com.cleantube.app.feature.watch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cleantube.app.R
import com.cleantube.app.core.model.CommentItem
import com.cleantube.app.core.model.VideoChapter
import com.cleantube.app.core.model.VideoDetails
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.core.theme.YtBrandRed
import com.cleantube.app.core.theme.YtWhite
import com.cleantube.app.core.ui.ChannelAvatar
import com.cleantube.app.core.ui.ErrorStateView
import com.cleantube.app.core.ui.FormatUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DescriptionChaptersSheet(
    details: VideoDetails,
    onChapterClick: (Long) -> Unit,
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
                .fillMaxHeight(0.72f)
        ) {
            // Sheet header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.watch_description),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close),
                        tint = colors.textPrimary
                    )
                }
            }

            HorizontalDivider(color = colors.subtleDivider)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text(
                    text = details.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = colors.textPrimary
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Compact stats bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceElevated)
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    if (details.viewCount >= 0L) {
                        StatItem(
                            value = FormatUtils.formatViewCount(details.viewCount),
                            label = if (details.isLive) "assistindo" else stringResource(R.string.watch_views_suffix)
                        )
                    }
                    if (!details.uploadDateText.isNullOrBlank()) {
                        StatItem(
                            value = details.uploadDateText,
                            label = if (details.isLive) stringResource(R.string.live_badge) else "Publicado"
                        )
                    }
                    if (details.durationSeconds > 0L && !details.isLive) {
                        StatItem(
                            value = FormatUtils.formatDuration(details.durationSeconds),
                            label = "Duração"
                        )
                    }
                }

                // Chapters section
                if (details.chapters.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = stringResource(R.string.watch_chapters),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(end = 8.dp)
                    ) {
                        items(
                            items = details.chapters,
                            key = { "${it.startTimeSeconds}_${it.title}" }
                        ) { chapter ->
                            ChapterCard(
                                chapter = chapter,
                                fallbackThumbnailUrl = details.thumbnailUrl,
                                onClick = {
                                    onChapterClick(chapter.startTimeSeconds * 1000L)
                                    onDismiss()
                                }
                            )
                        }
                    }
                }

                // Full description
                if (details.description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(18.dp))
                    HorizontalDivider(color = colors.subtleDivider)
                    Spacer(modifier = Modifier.height(14.dp))
                    SelectionContainer {
                        Text(
                            text = details.description,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                lineHeight = 20.sp
                            ),
                            color = colors.textPrimary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun StatItem(
    value: String,
    label: String
) {
    val colors = CleanTubeThemeTokens.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
            maxLines = 1
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun ChapterCard(
    chapter: VideoChapter,
    fallbackThumbnailUrl: String,
    onClick: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val thumbUrl = chapter.thumbnailUrl?.takeIf { it.isNotBlank() } ?: fallbackThumbnailUrl

    Column(
        modifier = Modifier
            .width(136.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceElevated)
            .clickable(onClick = onClick)
            .padding(bottom = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(colors.surface)
        ) {
            if (thumbUrl.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalPlatformContext.current)
                        .data(thumbUrl)
                        .crossfade(true)
                        .build(),
                    contentDescription = chapter.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.durationBadgeBg)
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    text = FormatUtils.formatDuration(chapter.startTimeSeconds),
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                    color = YtWhite
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = chapter.title,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.Medium,
                lineHeight = 16.sp
            ),
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsBottomSheet(
    state: CommentsUiState,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onToggleReplies: (CommentItem) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = CleanTubeThemeTokens.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    val shouldLoadMore by remember {
        derivedStateOf {
            val totalItems = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            totalItems > 0 && lastVisible >= totalItems - 3
        }
    }

    LaunchedEffect(shouldLoadMore, state.nextPageToken, state.isLoadingMore) {
        if (shouldLoadMore && state.nextPageToken != null && !state.isLoadingMore && !state.isLoading) {
            onLoadMore()
        }
    }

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
                .fillMaxHeight(0.75f)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.watch_comments),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.textPrimary
                    )
                    if (state.totalCount >= 0L) {
                        Text(
                            text = FormatUtils.formatViewCount(state.totalCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close),
                        tint = colors.textPrimary
                    )
                }
            }

            HorizontalDivider(color = colors.subtleDivider)

            when {
                state.isLoading && state.comments.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = colors.textPrimary, strokeWidth = 2.5.dp)
                    }
                }

                !state.errorMessage.isNullOrBlank() && state.comments.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        ErrorStateView(
                            message = state.errorMessage,
                            onRetry = onRetry
                        )
                    }
                }

                state.comments.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.watch_comments_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        items(items = state.comments, key = { it.id }) { comment ->
                            val repliesState = state.repliesByCommentId[comment.id]
                            CommentItemRow(
                                comment = comment,
                                repliesState = repliesState,
                                onToggleReplies = { onToggleReplies(comment) }
                            )
                            HorizontalDivider(
                                color = colors.subtleDivider.copy(alpha = 0.6f),
                                thickness = 0.5.dp
                            )
                        }

                        if (state.isLoadingMore) {
                            item(key = "comments_loading_more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        color = colors.textPrimary,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        } else if (state.nextPageToken != null) {
                            item(key = "comments_load_more_btn") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    TextButton(onClick = onLoadMore) {
                                        Text(
                                            text = stringResource(R.string.watch_load_more),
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
    }
}

@Composable
private fun CommentItemRow(
    comment: CommentItem,
    repliesState: CommentRepliesState?,
    onToggleReplies: () -> Unit,
    isReply: Boolean = false
) {
    val colors = CleanTubeThemeTokens.colors
    val avatarSize = if (isReply) 24.dp else 32.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (isReply) 48.dp else 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = 10.dp
            ),
        verticalAlignment = Alignment.Top
    ) {
        ChannelAvatar(
            avatarUrl = comment.authorAvatarUrl,
            name = comment.authorName,
            size = avatarSize
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            if (comment.isPinned) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(bottom = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PushPin,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "Fixado",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = if (comment.isUploader) {
                        Modifier
                            .clip(CircleShape)
                            .background(colors.chipSelected)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    } else {
                        Modifier
                    }
                ) {
                    Text(
                        text = comment.authorName,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (comment.isUploader) FontWeight.SemiBold else FontWeight.Medium,
                            fontSize = 12.sp
                        ),
                        color = if (comment.isUploader) colors.chipSelectedText else colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!comment.uploadDateText.isNullOrBlank()) {
                    Text(
                        text = "· ${comment.uploadDateText}",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = colors.textSecondary,
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = comment.text,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                ),
                color = colors.textPrimary
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ThumbUp,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    if (comment.likeCount > 0L) {
                        Text(
                            text = FormatUtils.formatViewCount(comment.likeCount),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = colors.textSecondary
                        )
                    }
                }

                if (comment.isHearted) {
                    Icon(
                        imageVector = Icons.Outlined.Favorite,
                        contentDescription = null,
                        tint = YtBrandRed,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            val hasReplies = !isReply && (comment.replyCount > 0 || !comment.repliesPageToken.isNullOrBlank())
            if (hasReplies) {
                val expanded = repliesState?.isExpanded == true
                val label = if (expanded) {
                    stringResource(R.string.watch_replies_hide)
                } else if (comment.replyCount > 0) {
                    "${stringResource(R.string.watch_replies_show)} (${comment.replyCount})"
                } else {
                    stringResource(R.string.watch_replies_show)
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp
                    ),
                    color = colors.textPrimary.copy(alpha = 0.85f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onToggleReplies)
                        .padding(vertical = 4.dp, horizontal = 2.dp)
                )

                if (expanded) {
                    when {
                        repliesState.isLoading -> {
                            CircularProgressIndicator(
                                color = colors.textSecondary,
                                strokeWidth = 2.dp,
                                modifier = Modifier
                                    .padding(vertical = 8.dp)
                                    .size(18.dp)
                            )
                        }
                        repliesState.items.isNotEmpty() -> {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                repliesState.items.forEach { reply ->
                                    CommentItemRow(
                                        comment = reply,
                                        repliesState = null,
                                        onToggleReplies = {},
                                        isReply = true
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
