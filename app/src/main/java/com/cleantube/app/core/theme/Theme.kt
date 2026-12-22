package com.cleantube.app.core.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.cleantube.app.core.model.ThemeMode

private val DarkMaterialColorScheme = darkColorScheme(
    primary = YtBrandRed,
    onPrimary = YtWhite,
    secondary = YtDarkTextPrimary,
    onSecondary = YtDarkBackground,
    background = YtDarkBackground,
    onBackground = YtDarkTextPrimary,
    surface = YtDarkSurface,
    onSurface = YtDarkTextPrimary,
    surfaceVariant = YtDarkSurfaceElevated,
    onSurfaceVariant = YtDarkTextSecondary,
    outline = YtDarkDivider
)

private val LightMaterialColorScheme = lightColorScheme(
    primary = YtBrandRed,
    onPrimary = YtWhite,
    secondary = YtLightTextPrimary,
    onSecondary = YtLightBackground,
    background = YtLightBackground,
    onBackground = YtLightTextPrimary,
    surface = YtLightSurface,
    onSurface = YtLightTextPrimary,
    surfaceVariant = YtLightSurfaceElevated,
    onSurfaceVariant = YtLightTextSecondary,
    outline = YtLightDivider
)

object CleanTubeThemeTokens {
    val colors: CleanTubeColors
        @Composable
        @ReadOnlyComposable
        get() = LocalCleanTubeColors.current
}

@Composable
fun CleanTubeTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (darkTheme) DarkMaterialColorScheme else LightMaterialColorScheme
    val cleanTubeColors = if (darkTheme) DarkCleanTubeColors else LightCleanTubeColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalCleanTubeColors provides cleanTubeColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CleanTubeTypography,
            content = content
        )
    }
}
