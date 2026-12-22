package com.cleantube.app.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cleantube.app.R
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.core.ui.EmptyStateView
import com.cleantube.app.core.ui.ErrorStateView
import com.cleantube.app.core.ui.RelatedVideoCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsSheet(
    notifications: List<VideoItem>,
    isLoading: Boolean,
    hasSubscriptions: Boolean,
    errorMessage: String? = null,
    onRetry: (() -> Unit)? = null,
    onVideoClick: (VideoItem) -> Unit,
    onVideoMoreClick: (VideoItem) -> Unit,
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
                .heightIn(min = 240.dp, max = 560.dp)
        ) {
            Text(
                text = stringResource(R.string.notifications_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )

            HorizontalDivider(color = colors.subtleDivider)

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = colors.textPrimary)
                    }
                }

                !hasSubscriptions -> {
                    EmptyStateView(
                        icon = Icons.Outlined.NotificationsNone,
                        title = stringResource(R.string.notifications_title),
                        subtitle = stringResource(R.string.notifications_empty_subs)
                    )
                }

                errorMessage != null && notifications.isEmpty() -> {
                    ErrorStateView(
                        message = errorMessage,
                        onRetry = { onRetry?.invoke() }
                    )
                }

                notifications.isEmpty() -> {
                    EmptyStateView(
                        icon = Icons.Outlined.NotificationsNone,
                        title = stringResource(R.string.notifications_title),
                        subtitle = stringResource(R.string.notifications_empty)
                    )
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)
                    ) {
                        items(
                            items = notifications,
                            key = { it.id }
                        ) { video ->
                            RelatedVideoCard(
                                video = video,
                                onClick = {
                                    onDismiss()
                                    onVideoClick(video)
                                },
                                onMoreClick = { onVideoMoreClick(video) }
                            )
                        }
                    }
                }
            }
        }
    }
}
