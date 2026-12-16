package com.youssef.fbviewer

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** The same palette as the rest of his apps: a quiet page, one red accent, one green. */
val Accent = Color(0xFFFA2D48)
val Good = Color(0xFF34C759)

val PlexArabic = FontFamily(
    Font(R.font.plex_regular, FontWeight.Normal),
    Font(R.font.plex_medium, FontWeight.Medium),
    Font(R.font.plex_semibold, FontWeight.SemiBold)
)

private val Light = lightColorScheme(
    primary = Accent,
    background = Color(0xFFF2F2F7),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF000000),
    onSurface = Color(0xFF000000)
)

private val Dark = darkColorScheme(
    primary = Accent,
    background = Color(0xFF000000),
    surface = Color(0xFF1C1C1E),
    onBackground = Color(0xFFFFFFFF),
    onSurface = Color(0xFFFFFFFF)
)

private val Types = Typography(
    displayLarge = TextStyle(fontFamily = PlexArabic, fontSize = 34.sp, fontWeight = FontWeight.SemiBold, lineHeight = 42.sp),
    headlineSmall = TextStyle(fontFamily = PlexArabic, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontFamily = PlexArabic, fontSize = 17.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontFamily = PlexArabic, fontSize = 17.sp),
    bodyMedium = TextStyle(fontFamily = PlexArabic, fontSize = 15.sp, lineHeight = 23.sp),
    bodySmall = TextStyle(fontFamily = PlexArabic, fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontFamily = PlexArabic, fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontFamily = PlexArabic, fontSize = 14.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontFamily = PlexArabic, fontSize = 11.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun FbTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = Types,
        content = content
    )
}
