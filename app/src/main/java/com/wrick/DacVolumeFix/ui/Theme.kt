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

// MIUIX / HyperOS-inspired Dark Color Scheme (True OLED Black + Elevated Card Surfaces)
private val MiuixDarkColorScheme = darkColorScheme(
    primary = Color(0xFF3399FF),          // Mi Blue (Dark)
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF132A45),
    onPrimaryContainer = Color(0xFF99CCFF),
    secondary = Color(0xFF30C46E),        // HyperOS Emerald Green (Unlocked)
    onSecondary = Color(0xFF00210D),
    secondaryContainer = Color(0xFF122C1D),
    onSecondaryContainer = Color(0xFF8BE8AF),
    tertiary = Color(0xFFFF9F0A),         // HyperOS Amber (Applying / Pending)
    onTertiary = Color(0xFF2B1700),
    tertiaryContainer = Color(0xFF33220A),
    onTertiaryContainer = Color(0xFFFFCC80),
    background = Color(0xFF000000),       // Pure OLED Black Canvas
    onBackground = Color(0xFFF2F2F7),
    surface = Color(0xFF171719),          // MIUIX Grouped Card Surface
    onSurface = Color(0xFFF2F2F7),
    surfaceVariant = Color(0xFF222226),   // Elevated Pill / Slider Track
    onSurfaceVariant = Color(0xFF98989F),
    surfaceTint = Color(0xFF3399FF),
    outline = Color(0xFF3A3A3F),
    outlineVariant = Color(0xFF28282D),   // Subtle Hairline Divider
    error = Color(0xFFFF5C5C),
    errorContainer = Color(0xFF38181A),
    onError = Color(0xFFFFFFFF),
    onErrorContainer = Color(0xFFFFB3B3)
)

// MIUIX / HyperOS-inspired Light Color Scheme (Clean Neutral Canvas + Crisp White Cards)
private val MiuixLightColorScheme = lightColorScheme(
    primary = Color(0xFF0D84FF),          // Mi Blue (Light)
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE8F3FF),
    onPrimaryContainer = Color(0xFF004080),
    secondary = Color(0xFF1EA855),        // HyperOS Green (Unlocked)
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6F7ED),
    onSecondaryContainer = Color(0xFF0A4D24),
    tertiary = Color(0xFFE68600),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFF3E0),
    onTertiaryContainer = Color(0xFF5C3500),
    background = Color(0xFFF7F7F7),       // MIUIX Light Gray Canvas
    onBackground = Color(0xFF1A1A1A),
    surface = Color(0xFFFFFFFF),          // Pure White Grouped Card
    onSurface = Color(0xFF1A1A1A),
    surfaceVariant = Color(0xFFF0F0F5),   // Pill / Slider Track
    onSurfaceVariant = Color(0xFF66666E),
    surfaceTint = Color(0xFF0D84FF),
    outline = Color(0xFFC7C7CC),
    outlineVariant = Color(0xFFE8E8EE),   // Subtle Hairline Divider
    error = Color(0xFFE53935),
    errorContainer = Color(0xFFFFEBEE),
    onError = Color(0xFFFFFFFF),
    onErrorContainer = Color(0xFF7F0000)
)

val AppTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp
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
    val colorScheme = if (darkTheme) MiuixDarkColorScheme else MiuixLightColorScheme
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
