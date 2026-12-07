package com.kkabi.comicviewer.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.kkabi.comicviewer.ui.theme.ErrorDark
import com.kkabi.comicviewer.ui.theme.ErrorLight
import com.kkabi.comicviewer.ui.theme.White

/** 앱 테마 선택. 시스템 설정을 따르거나 라이트/다크로 고정한다. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

private val DarkScheme = darkColorScheme(
    primary = Coral400,
    onPrimary = White,
    primaryContainer = Ink700,
    onPrimaryContainer = Coral300,
    secondary = Amber300,
    onSecondary = Ink950,
    secondaryContainer = Ink700,
    onSecondaryContainer = Amber300,
    tertiary = Teal300,
    onTertiary = Ink950,
    background = Ink950,
    onBackground = Ink100,
    surface = Ink900,
    onSurface = Ink100,
    surfaceVariant = Ink800,
    onSurfaceVariant = Ink200,
    surfaceContainer = Ink850,
    surfaceContainerHigh = Ink800,
    outline = Ink600,
    outlineVariant = Ink700,
    error = ErrorDark,
    onError = White
)

private val LightScheme = lightColorScheme(
    primary = Coral700,
    onPrimary = White,
    primaryContainer = Paper200,
    onPrimaryContainer = PaperInk,
    secondary = Coral500,
    onSecondary = White,
    secondaryContainer = Paper200,
    onSecondaryContainer = PaperInk,
    tertiary = PaperInkSoft,
    onTertiary = White,
    background = Paper50,
    onBackground = PaperInk,
    surface = White,
    onSurface = PaperInk,
    surfaceVariant = Paper100,
    onSurfaceVariant = PaperInkSoft,
    surfaceContainer = Paper100,
    surfaceContainerHigh = Paper200,
    outline = Paper300,
    outlineVariant = Paper200,
    error = ErrorLight,
    onError = White
)

/** 만화 뷰어 글꼴. 제목은 조금 두껍고 자간을 좁게 해 만화 표지 느낌을 낸다. */
private val ComicTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

/**
 * 앱 전체 테마. [themeMode]에 따라 색을 고르고, 상태바 아이콘 밝기도 함께 맞춘다.
 * 뷰어 화면은 이 테마 위에서 어두운 배경을 따로 깔아 몰입감을 준다.
 */
@Composable
fun ComicViewerTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        typography = ComicTypography,
        content = content
    )
}
