package com.cleantube.app.navigation

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.cleantube.app.R
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.feature.account.YouTubeLoginScreen
import com.cleantube.app.feature.channel.ChannelScreen
import com.cleantube.app.feature.home.HomeScreen
import com.cleantube.app.feature.search.SearchScreen
import com.cleantube.app.feature.settings.SettingsScreen
import com.cleantube.app.feature.subscriptions.SubscriptionsScreen
import com.cleantube.app.feature.you.HistoryScreen
import com.cleantube.app.feature.you.PlaylistDetailScreen
import com.cleantube.app.feature.you.YouScreen

val CLEAN_TUBE_BOTTOM_BAR_HEIGHT = 56.dp

object CleanTubeRoutes {
    const val HOME = "home"
    const val SUBSCRIPTIONS = "subscriptions"
    const val YOU = "you"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val HISTORY = "history"
    const val LOGIN = "login"

    const val ARG_PLAYLIST_ID = "playlistId"
    const val PLAYLIST = "playlist/{$ARG_PLAYLIST_ID}"

    const val ARG_CHANNEL_URL = "url"
    const val CHANNEL = "channel?$ARG_CHANNEL_URL={$ARG_CHANNEL_URL}"

    val TOP_LEVEL_ROUTES = setOf(HOME, SUBSCRIPTIONS, YOU)

    fun playlistRoute(playlistId: String): String =
        "playlist/${Uri.encode(playlistId)}"

    fun channelRoute(channelUrl: String): String =
        "channel?$ARG_CHANNEL_URL=${Uri.encode(channelUrl)}"
}

private data class BottomNavItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

// STRICTLY 3 items: Início, Inscrições, Você (NO Shorts tab, NO + upload button)
private val BOTTOM_NAV_ITEMS = listOf(
    BottomNavItem(
        route = CleanTubeRoutes.HOME,
        labelRes = R.string.nav_home,
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home
    ),
    BottomNavItem(
        route = CleanTubeRoutes.SUBSCRIPTIONS,
        labelRes = R.string.nav_subscriptions,
        selectedIcon = Icons.Filled.Subscriptions,
        unselectedIcon = Icons.Outlined.Subscriptions
    ),
    BottomNavItem(
        route = CleanTubeRoutes.YOU,
        labelRes = R.string.nav_you,
        selectedIcon = Icons.Filled.AccountCircle,
        unselectedIcon = Icons.Outlined.AccountCircle
    )
)

@Composable
fun CleanTubeBottomBar(
    currentRoute: String?,
    onNavigateToRoute: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = CleanTubeThemeTokens.colors

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HorizontalDivider(
            color = colors.subtleDivider,
            thickness = 0.5.dp
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(CLEAN_TUBE_BOTTOM_BAR_HEIGHT),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            BOTTOM_NAV_ITEMS.forEach { item ->
                val isSelected = currentRoute == item.route
                val tint = if (isSelected) colors.textPrimary else colors.textSecondary
                val label = stringResource(item.labelRes)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onNavigateToRoute(item.route) }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                        contentDescription = label,
                        tint = tint,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = tint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun CleanTubeNavHost(
    navController: NavHostController,
    bottomContentPadding: Dp,
    modifier: Modifier = Modifier
) {
    val navigateToChannel: (String) -> Unit = { channelUrl ->
        if (channelUrl.isNotBlank()) {
            navController.navigate(CleanTubeRoutes.channelRoute(channelUrl)) {
                launchSingleTop = true
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = CleanTubeRoutes.HOME,
        modifier = modifier
    ) {
        composable(route = CleanTubeRoutes.HOME) {
            HomeScreen(
                onSearchClick = {
                    navController.navigate(CleanTubeRoutes.SEARCH) {
                        launchSingleTop = true
                    }
                },
                onChannelClick = navigateToChannel,
                bottomContentPadding = bottomContentPadding
            )
        }

        composable(route = CleanTubeRoutes.SUBSCRIPTIONS) {
            SubscriptionsScreen(
                onSearchClick = {
                    navController.navigate(CleanTubeRoutes.SEARCH) {
                        launchSingleTop = true
                    }
                },
                onChannelClick = navigateToChannel,
                bottomContentPadding = bottomContentPadding
            )
        }

        composable(route = CleanTubeRoutes.YOU) {
            YouScreen(
                onSettingsClick = {
                    navController.navigate(CleanTubeRoutes.SETTINGS) {
                        launchSingleTop = true
                    }
                },
                onHistoryClick = {
                    navController.navigate(CleanTubeRoutes.HISTORY) {
                        launchSingleTop = true
                    }
                },
                onPlaylistClick = { playlistId ->
                    navController.navigate(CleanTubeRoutes.playlistRoute(playlistId)) {
                        launchSingleTop = true
                    }
                },
                onChannelClick = navigateToChannel,
                onLoginClick = {
                    navController.navigate(CleanTubeRoutes.LOGIN) {
                        launchSingleTop = true
                    }
                },
                bottomContentPadding = bottomContentPadding
            )
        }

        composable(route = CleanTubeRoutes.SEARCH) {
            SearchScreen(
                onBackClick = { navController.popBackStack() },
                onChannelClick = navigateToChannel,
                bottomContentPadding = bottomContentPadding
            )
        }

        composable(route = CleanTubeRoutes.SETTINGS) {
            SettingsScreen(
                onBackClick = { navController.popBackStack() },
                onLoginClick = {
                    navController.navigate(CleanTubeRoutes.LOGIN) {
                        launchSingleTop = true
                    }
                },
                bottomContentPadding = bottomContentPadding
            )
        }

        composable(route = CleanTubeRoutes.LOGIN) {
            YouTubeLoginScreen(
                onBackClick = { navController.popBackStack() },
                onLoginSuccess = { navController.popBackStack() }
            )
        }

        composable(route = CleanTubeRoutes.HISTORY) {
            HistoryScreen(
                onBackClick = { navController.popBackStack() },
                onChannelClick = navigateToChannel,
                bottomContentPadding = bottomContentPadding
            )
        }

        composable(
            route = CleanTubeRoutes.PLAYLIST,
            arguments = listOf(
                navArgument(CleanTubeRoutes.ARG_PLAYLIST_ID) {
                    type = NavType.StringType
                }
            )
        ) { backStackEntry ->
            val rawId = backStackEntry.arguments?.getString(CleanTubeRoutes.ARG_PLAYLIST_ID).orEmpty()
            val playlistId = Uri.decode(rawId)
            PlaylistDetailScreen(
                playlistId = playlistId,
                onBackClick = { navController.popBackStack() },
                onChannelClick = navigateToChannel,
                bottomContentPadding = bottomContentPadding
            )
        }

        composable(
            route = CleanTubeRoutes.CHANNEL,
            arguments = listOf(
                navArgument(CleanTubeRoutes.ARG_CHANNEL_URL) {
                    type = NavType.StringType
                    defaultValue = ""
                }
            )
        ) { backStackEntry ->
            val rawUrl = backStackEntry.arguments?.getString(CleanTubeRoutes.ARG_CHANNEL_URL).orEmpty()
            val channelUrl = Uri.decode(rawUrl)
            ChannelScreen(
                channelUrl = channelUrl,
                onBackClick = { navController.popBackStack() },
                onChannelClick = navigateToChannel,
                bottomContentPadding = bottomContentPadding
            )
        }
    }
}

fun NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}
