package com.cleantube.app

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.cleantube.app.core.domain.PreferencesRepository
import com.cleantube.app.core.extractor.DeepLinkParser
import com.cleantube.app.core.model.AppSettings
import com.cleantube.app.core.model.DeepLinkTarget
import com.cleantube.app.core.model.ShortsDeepLinkBehavior
import com.cleantube.app.core.player.PlayerManager
import com.cleantube.app.core.player.PlayerMode
import com.cleantube.app.core.theme.CleanTubeTheme
import com.cleantube.app.core.theme.CleanTubeThemeTokens
import com.cleantube.app.feature.watch.MINI_PLAYER_HEIGHT
import com.cleantube.app.feature.watch.WatchOverlayHost
import com.cleantube.app.navigation.CLEAN_TUBE_BOTTOM_BAR_HEIGHT
import com.cleantube.app.navigation.CleanTubeBottomBar
import com.cleantube.app.navigation.CleanTubeNavHost
import com.cleantube.app.navigation.CleanTubeRoutes
import com.cleantube.app.navigation.navigateTopLevel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var playerManager: PlayerManager

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    private val pendingShortDialogTarget = MutableStateFlow<DeepLinkTarget.Video?>(null)
    private val pendingChannelUrl = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private val pendingSnackbarMessageRes = MutableSharedFlow<Int>(extraBufferCapacity = 4)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* MediaSession notification visibility is handled gracefully if denied */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()

        if (savedInstanceState == null) {
            handleDeepLinkIntent(intent)
        }

        setContent {
            val settings by preferencesRepository.settings.collectAsStateWithLifecycle(
                initialValue = AppSettings()
            )
            val playerState by playerManager.uiState.collectAsStateWithLifecycle()
            val shortDialogTarget by pendingShortDialogTarget.collectAsStateWithLifecycle()

            val navController = rememberNavController()
            val snackbarHostState = remember { SnackbarHostState() }
            val coroutineScope = rememberCoroutineScope()

            val backStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = backStackEntry?.destination?.route

            val showBottomBar = currentRoute in CleanTubeRoutes.TOP_LEVEL_ROUTES &&
                (playerState.mode == PlayerMode.HIDDEN || playerState.mode == PlayerMode.MINI)

            val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val miniPlayerBottomOffset = if (showBottomBar) {
                CLEAN_TUBE_BOTTOM_BAR_HEIGHT + navBarBottomPadding
            } else {
                navBarBottomPadding
            }
            val listBottomContentPadding = when {
                playerState.mode == PlayerMode.MINI -> MINI_PLAYER_HEIGHT + 8.dp
                else -> 0.dp
            }

            // Apply orientation & immersive system bars for fullscreen mode
            LaunchedEffect(playerState.mode) {
                applyFullscreenWindowState(isFullscreen = playerState.mode == PlayerMode.FULLSCREEN)
            }

            // Handle deep link channel navigation
            LaunchedEffect(Unit) {
                pendingChannelUrl.collect { channelUrl ->
                    if (channelUrl.isNotBlank()) {
                        playerManager.minimize()
                        navController.navigate(CleanTubeRoutes.channelRoute(channelUrl)) {
                            launchSingleTop = true
                        }
                    }
                }
            }

            // Handle deep link snackbar notifications
            LaunchedEffect(Unit) {
                pendingSnackbarMessageRes.collect { resId ->
                    snackbarHostState.showSnackbar(getString(resId))
                }
            }

            CleanTubeTheme(themeMode = settings.themeMode) {
                val colors = CleanTubeThemeTokens.colors

                Box(modifier = Modifier.fillMaxSize()) {
                    Scaffold(
                        containerColor = colors.background,
                        snackbarHost = {
                            SnackbarHost(
                                hostState = snackbarHostState,
                                modifier = Modifier.padding(
                                    bottom = if (playerState.mode == PlayerMode.MINI) {
                                        MINI_PLAYER_HEIGHT
                                    } else {
                                        0.dp
                                    }
                                )
                            )
                        },
                        bottomBar = {
                            if (showBottomBar) {
                                CleanTubeBottomBar(
                                    currentRoute = currentRoute,
                                    onNavigateToRoute = { route ->
                                        navController.navigateTopLevel(route)
                                    }
                                )
                            }
                        }
                    ) { innerPadding ->
                        CleanTubeNavHost(
                            navController = navController,
                            bottomContentPadding = listBottomContentPadding,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = innerPadding.calculateBottomPadding())
                        )
                    }

                    // Persistent watch player overlay (Mini / Expanded / Fullscreen / PiP)
                    WatchOverlayHost(
                        miniPlayerBottomOffset = miniPlayerBottomOffset,
                        onChannelClick = { channelUrl ->
                            if (channelUrl.isNotBlank()) {
                                navController.navigate(CleanTubeRoutes.channelRoute(channelUrl)) {
                                    launchSingleTop = true
                                }
                            }
                        },
                        onEnterPip = { enterPipMode() },
                        onShowMessage = { message ->
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar(message)
                            }
                        }
                    )

                    // Confirmation dialog for /shorts/ external links when user chooses ASK_USER
                    shortDialogTarget?.let { target ->
                        AlertDialog(
                            onDismissRequest = { pendingShortDialogTarget.value = null },
                            containerColor = colors.sheetSurface,
                            titleContentColor = colors.textPrimary,
                            textContentColor = colors.textSecondary,
                            title = {
                                Text(
                                    text = stringResource(R.string.deeplink_short_title),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            },
                            text = {
                                Text(
                                    text = stringResource(R.string.deeplink_short_message),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        pendingShortDialogTarget.value = null
                                        playerManager.playVideoByUrl(target.url)
                                    }
                                ) {
                                    Text(
                                        text = stringResource(R.string.deeplink_open_normal),
                                        color = colors.textPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = {
                                        pendingShortDialogTarget.value = null
                                        pendingSnackbarMessageRes.tryEmit(R.string.deeplink_blocked_toast)
                                    }
                                ) {
                                    Text(
                                        text = stringResource(R.string.deeplink_block),
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val state = playerManager.uiState.value
        val shouldAutoPip = state.isPlaying &&
            !state.isBackgroundAudioMode &&
            (state.mode == PlayerMode.EXPANDED || state.mode == PlayerMode.FULLSCREEN)
        if (shouldAutoPip) {
            enterPipMode()
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            playerManager.enterPip()
        } else {
            playerManager.exitPip()
            // If the user dismissed the PiP window with X while in background, pause playback.
            if (lifecycle.currentState == Lifecycle.State.CREATED) {
                playerManager.pause()
            }
        }
    }

    private fun enterPipMode() {
        runCatching {
            val builder = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setSeamlessResizeEnabled(true)
            }
            enterPictureInPictureMode(builder.build())
        }
    }

    private fun applyFullscreenWindowState(isFullscreen: Boolean) {
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        if (isFullscreen) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val rawUrl = intent.dataString ?: return
        val target = DeepLinkParser.parse(rawUrl)

        when (target) {
            is DeepLinkTarget.Video -> {
                if (target.wasShortUrl) {
                    lifecycleScope.launch {
                        val behavior = preferencesRepository.settings.first().shortsDeepLinkBehavior
                        when (behavior) {
                            ShortsDeepLinkBehavior.OPEN_IN_NORMAL_PLAYER -> {
                                playerManager.playVideoByUrl(target.url)
                            }
                            ShortsDeepLinkBehavior.ASK_USER -> {
                                pendingShortDialogTarget.value = target
                            }
                            ShortsDeepLinkBehavior.BLOCK -> {
                                pendingSnackbarMessageRes.tryEmit(R.string.deeplink_blocked_toast)
                            }
                        }
                    }
                } else {
                    playerManager.playVideoByUrl(target.url)
                }
            }

            is DeepLinkTarget.Channel -> {
                pendingChannelUrl.tryEmit(target.url)
            }

            is DeepLinkTarget.Playlist -> {
                pendingSnackbarMessageRes.tryEmit(R.string.error_generic)
            }

            DeepLinkTarget.Unknown -> Unit
        }
    }
}
