package com.cleantube.app.core.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// YouTube Official Dark Palette
val YtDarkBackground = Color(0xFF0F0F0F)
val YtDarkSurface = Color(0xFF212121)
val YtDarkSurfaceElevated = Color(0xFF272727)
val YtDarkTextPrimary = Color(0xFFF1F1F1)
val YtDarkTextSecondary = Color(0xFFAAAAAA)
val YtDarkChipUnselected = Color(0x1AFFFFFF) // ~10% white
val YtDarkChipSelected = Color(0xFFF1F1F1)
val YtDarkChipSelectedText = Color(0xFF0F0F0F)
val YtDarkSkeletonBase = Color(0xFF212121)
val YtDarkSkeletonHighlight = Color(0xFF333333)
val YtDarkDivider = Color(0xFF272727)

// YouTube Official Light Palette
val YtLightBackground = Color(0xFFFFFFFF)
val YtLightSurface = Color(0xFFF2F2F2)
val YtLightSurfaceElevated = Color(0xFFE5E5E5)
val YtLightTextPrimary = Color(0xFF0F0F0F)
val YtLightTextSecondary = Color(0xFF606060)
val YtLightChipUnselected = Color(0x14000000) // ~8% black
val YtLightChipSelected = Color(0xFF0F0F0F)
val YtLightChipSelectedText = Color(0xFFFFFFFF)
val YtLightSkeletonBase = Color(0xFFE8E8E8)
val YtLightSkeletonHighlight = Color(0xFFF5F5F5)
val YtLightDivider = Color(0xFFE5E5E5)

// Brand & Semantic Colors (strictly logo, player progress bar, and live badge)
val YtBrandRed = Color(0xFFFF0033)
val YtLiveBadgeRed = Color(0xFFFF0033)
val YtDurationBadgeBg = Color(0xCC000000)
val YtWhite = Color(0xFFFFFFFF)

@Immutable
data class CleanTubeColors(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val sheetSurface: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val chipUnselected: Color,
    val chipSelected: Color,
    val chipSelectedText: Color,
    val brandRed: Color,
    val liveBadgeRed: Color,
    val durationBadgeBg: Color,
    val skeletonBase: Color,
    val skeletonHighlight: Color,
    val subtleDivider: Color,
    val pillBackground: Color,
    val isDark: Boolean
)

val DarkCleanTubeColors = CleanTubeColors(
    background = YtDarkBackground,
    surface = YtDarkSurface,
    surfaceElevated = YtDarkSurfaceElevated,
    sheetSurface = YtDarkSurface,
    textPrimary = YtDarkTextPrimary,
    textSecondary = YtDarkTextSecondary,
    chipUnselected = YtDarkChipUnselected,
    chipSelected = YtDarkChipSelected,
    chipSelectedText = YtDarkChipSelectedText,
    brandRed = YtBrandRed,
    liveBadgeRed = YtLiveBadgeRed,
    durationBadgeBg = YtDurationBadgeBg,
    skeletonBase = YtDarkSkeletonBase,
    skeletonHighlight = YtDarkSkeletonHighlight,
    subtleDivider = YtDarkDivider,
    pillBackground = YtDarkChipUnselected,
    isDark = true
)

val LightCleanTubeColors = CleanTubeColors(
    background = YtLightBackground,
    surface = YtLightSurface,
    surfaceElevated = YtLightSurfaceElevated,
    sheetSurface = YtLightBackground,
    textPrimary = YtLightTextPrimary,
    textSecondary = YtLightTextSecondary,
    chipUnselected = YtLightChipUnselected,
    chipSelected = YtLightChipSelected,
    chipSelectedText = YtLightChipSelectedText,
    brandRed = YtBrandRed,
    liveBadgeRed = YtLiveBadgeRed,
    durationBadgeBg = YtDurationBadgeBg,
    skeletonBase = YtLightSkeletonBase,
    skeletonHighlight = YtLightSkeletonHighlight,
    subtleDivider = YtLightDivider,
    pillBackground = YtLightSurface,
    isDark = false
)

val LocalCleanTubeColors = staticCompositionLocalOf { DarkCleanTubeColors }
