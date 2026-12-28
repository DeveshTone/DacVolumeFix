package com.wrick.DacVolumeFix.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

// Apple Human Interface Guidelines — Dark Mode (iOS System Colors)
private val AppleDarkColorScheme = darkColorScheme(
    primary = Color(0xFF0A84FF),          // systemBlue
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF0D2847),
    onPrimaryContainer = Color(0xFF64B5FF),
    secondary = Color(0xFF30D158),        // systemGreen
    onSecondary = Color(0xFF00210A),
    secondaryContainer = Color(0xFF0F2D18),
    onSecondaryContainer = Color(0xFF6EE78F),
    tertiary = Color(0xFFFF9F0A),         // systemOrange
    onTertiary = Color(0xFF2B1700),
    tertiaryContainer = Color(0xFF332106),
    onTertiaryContainer = Color(0xFFFFC266),
    background = Color(0xFF000000),       // systemGroupedBackground (dark)
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF1C1C1E),          // secondarySystemGroupedBackground
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF2C2C2E),   // tertiarySystemGroupedBackground
    onSurfaceVariant = Color(0xFF8E8E93), // secondaryLabel
    surfaceTint = Color(0xFF0A84FF),
    outline = Color(0xFF48484A),
    outlineVariant = Color(0xFF38383A),   // separator (dark)
    error = Color(0xFFFF453A),            // systemRed
    errorContainer = Color(0xFF3A1514),
    onError = Color(0xFFFFFFFF),
    onErrorContainer = Color(0xFFFF8A84)
)

// Apple Human Interface Guidelines — Light Mode (iOS System Colors)
private val AppleLightColorScheme = lightColorScheme(
    primary = Color(0xFF007AFF),          // systemBlue
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE5F1FF),
    onPrimaryContainer = Color(0xFF004999),
    secondary = Color(0xFF34C759),        // systemGreen
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8FAED),
    onSecondaryContainer = Color(0xFF116629),
    tertiary = Color(0xFFFF9500),         // systemOrange
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFF4E5),
    onTertiaryContainer = Color(0xFF804B00),
    background = Color(0xFFF2F2F7),       // systemGroupedBackground (light)
    onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF),          // secondarySystemGroupedBackground
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFE5E5EA),   // systemGray5
    onSurfaceVariant = Color(0xFF6C6C70), // secondaryLabel
    surfaceTint = Color(0xFF007AFF),
    outline = Color(0xFFC7C7CC),
    outlineVariant = Color(0xFFD1D1D6),   // separator (light)
    error = Color(0xFFFF3B30),            // systemRed
    errorContainer = Color(0xFFFFECEB),
    onError = Color(0xFFFFFFFF),
    onErrorContainer = Color(0xFF8F140E)
)

val AppTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.1).sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp
    )
)

@Composable
fun DacVolumeFixTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) AppleDarkColorScheme else AppleLightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content
    )
}
