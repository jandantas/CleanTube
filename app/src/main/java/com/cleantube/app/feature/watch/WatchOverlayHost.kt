package com.cleantube.app.feature.watch

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cleantube.app.core.player.PlayerMode
import kotlin.math.roundToInt

@Composable
fun WatchOverlayHost(
    miniPlayerBottomOffset: Dp,
    onChannelClick: (String) -> Unit,
    onEnterPip: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WatchViewModel = hiltViewModel()
) {
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val density = LocalDensity.current

    val activeMode = playerState.mode.takeIf { playerState.currentVideo != null } ?: PlayerMode.HIDDEN

    // Intercept system back button when player is Fullscreen or Expanded
    BackHandler(enabled = activeMode == PlayerMode.FULLSCREEN) {
        viewModel.exitFullscreen()
    }
    BackHandler(enabled = activeMode == PlayerMode.EXPANDED) {
        viewModel.minimize()
    }

    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    val animatedDragOffsetPx by animateFloatAsState(
        targetValue = dragOffsetPx,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "watchExpandDragOffset"
    )
    val minimizeThresholdPx = with(density) { 140.dp.toPx() }

    val isFullWatchVisible = activeMode == PlayerMode.EXPANDED ||
        activeMode == PlayerMode.FULLSCREEN ||
        activeMode == PlayerMode.PIP

    Box(modifier = modifier.fillMaxSize()) {
        // MiniPlayer bar docked above bottom navigation bar
        AnimatedVisibility(
            visible = activeMode == PlayerMode.MINI,
            enter = slideInVertically(tween(220)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = miniPlayerBottomOffset)
        ) {
            MiniPlayerBar(
                playerState = playerState,
                onExpand = {
                    dragOffsetPx = 0f
                    viewModel.expand()
                },
                onTogglePlayPause = viewModel::togglePlayPause,
                onClose = {
                    dragOffsetPx = 0f
                    viewModel.close()
                }
            )
        }

        // Expanded / Fullscreen / PiP rendered in a single PlayerView slot so modes switch cleanly
        // without two AndroidView PlayerViews competing for the same ExoPlayer surface.
        if (isFullWatchVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .offset {
                        val y = if (activeMode == PlayerMode.EXPANDED) {
                            animatedDragOffsetPx.roundToInt()
                        } else {
                            0
                        }
                        IntOffset(0, y)
                    }
            ) {
                WatchScreen(
                    viewModel = viewModel,
                    onChannelClick = onChannelClick,
                    onEnterPip = onEnterPip,
                    onShowMessage = onShowMessage,
                    onVerticalDragDelta = { delta ->
                        val next = (dragOffsetPx + delta).coerceAtLeast(0f)
                        dragOffsetPx = next
                    },
                    onVerticalDragEnd = {
                        if (dragOffsetPx > minimizeThresholdPx) {
                            dragOffsetPx = 0f
                            viewModel.minimize()
                        } else {
                            dragOffsetPx = 0f
                        }
                    }
                )
            }
        }
    }
}
