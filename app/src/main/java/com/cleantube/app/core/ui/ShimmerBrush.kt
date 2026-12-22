package com.cleantube.app.core.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import com.cleantube.app.core.theme.CleanTubeThemeTokens

@Composable
fun shimmerBrush(targetOffset: Float = 1200f): Brush {
    val colors = CleanTubeThemeTokens.colors
    val shimmerColors = listOf(
        colors.skeletonBase,
        colors.skeletonHighlight,
        colors.skeletonBase
    )

    val transition = rememberInfiniteTransition(label = "shimmerTransition")
    val translateAnimation = transition.animateFloat(
        initialValue = 0f,
        targetValue = targetOffset,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = 1150,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerOffset"
    )

    val offset = translateAnimation.value
    return Brush.linearGradient(
        colors = shimmerColors,
        start = Offset(x = offset - 350f, y = offset - 350f),
        end = Offset(x = offset, y = offset)
    )
}
