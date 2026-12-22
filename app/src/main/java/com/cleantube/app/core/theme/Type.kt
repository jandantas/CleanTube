package com.cleantube.app.core.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val CleanTubeFontFamily = FontFamily.SansSerif

val CleanTubeTypography = Typography(
    // Player video title
    headlineSmall = TextStyle(
        fontFamily = CleanTubeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp
    ),
    // Section headers (Histórico, Playlists, Comentários)
    titleLarge = TextStyle(
        fontFamily = CleanTubeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    // App bar brand / screen title
    titleMedium = TextStyle(
        fontFamily = CleanTubeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    // Video card title (14.5sp Medium/SemiBold, up to 2 lines)
    titleSmall = TextStyle(
        fontFamily = CleanTubeFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.5.sp,
        lineHeight = 20.sp
    ),
    // Standard body copy (descriptions, comments)
    bodyMedium = TextStyle(
        fontFamily = CleanTubeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    // Video metadata (channel · views · date)
    bodySmall = TextStyle(
        fontFamily = CleanTubeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    // Chips and ActionPills
    labelLarge = TextStyle(
        fontFamily = CleanTubeFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    // Duration / Live badge
    labelMedium = TextStyle(
        fontFamily = CleanTubeFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 14.sp
    ),
    // Bottom Navigation Bar compact labels
    labelSmall = TextStyle(
        fontFamily = CleanTubeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 10.sp,
        lineHeight = 12.sp
    )
)
