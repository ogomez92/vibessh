package com.ogomez92.vibessh.ui.theme

import android.app.UiModeManager
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.ogomez92.vibessh.data.settings.ThemeMode

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFD54F),
    onPrimary = Color(0xFF261A00),
    primaryContainer = Color(0xFF5C4300),
    onPrimaryContainer = Color(0xFFFFE08A),
    secondary = Color(0xFF9CCBFF),
    onSecondary = Color(0xFF00325A),
    background = Color(0xFF121212),
    onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF121212),
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF2B2B2B),
    onSurfaceVariant = Color(0xFFD0D0D0),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF410002),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF6A4E00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE08A),
    onPrimaryContainer = Color(0xFF221B00),
    secondary = Color(0xFF00497D),
    onSecondary = Color.White,
    background = Color(0xFFFFFBF5),
    onBackground = Color(0xFF1C1B17),
    surface = Color(0xFFFFFBF5),
    onSurface = Color(0xFF1C1B17),
    surfaceVariant = Color(0xFFEDE6D9),
    onSurfaceVariant = Color(0xFF3A372F),
    error = Color(0xFFB3261E),
)

/** Pure black and white with saturated accents; every text pair exceeds WCAG AAA (7:1). */
private val HighContrastDarkColors = darkColorScheme(
    primary = Color(0xFFFFFF00),
    onPrimary = Color.Black,
    primaryContainer = Color(0xFFFFFF00),
    onPrimaryContainer = Color.Black,
    secondary = Color(0xFF00FFFF),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF00FFFF),
    onSecondaryContainer = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1A1A1A),
    onSurfaceVariant = Color.White,
    surfaceContainer = Color(0xFF0A0A0A),
    surfaceContainerHigh = Color(0xFF141414),
    surfaceContainerHighest = Color(0xFF1F1F1F),
    outline = Color.White,
    outlineVariant = Color(0xFFBFBFBF),
    error = Color(0xFFFF6E6E),
    onError = Color.Black,
)

private val HighContrastLightColors = lightColorScheme(
    primary = Color(0xFF00307A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF00307A),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF5A0060),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF5A0060),
    onSecondaryContainer = Color.White,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color.White,
    onSurface = Color.Black,
    surfaceVariant = Color(0xFFF0F0F0),
    onSurfaceVariant = Color.Black,
    surfaceContainer = Color(0xFFF7F7F7),
    surfaceContainerHigh = Color(0xFFF0F0F0),
    surfaceContainerHighest = Color(0xFFE8E8E8),
    outline = Color.Black,
    outlineVariant = Color(0xFF404040),
    error = Color(0xFF9C0000),
    onError = Color.White,
)

@Composable
fun VibeSshTheme(mode: ThemeMode, dynamicColor: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val dark = when (mode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light, ThemeMode.HighContrastLight -> false
        ThemeMode.Dark, ThemeMode.HighContrastDark -> true
    }
    val highContrast = mode == ThemeMode.HighContrastDark || mode == ThemeMode.HighContrastLight ||
        (mode == ThemeMode.System && systemPrefersHighContrast(context))
    val scheme: ColorScheme = when {
        highContrast -> if (dark) HighContrastDarkColors else HighContrastLightColors
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Android 14 added a system-wide contrast preference; honour it when following the system. */
private fun systemPrefersHighContrast(context: android.content.Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
    return context.getSystemService(UiModeManager::class.java).contrast >= HIGH_CONTRAST_THRESHOLD
}

private const val HIGH_CONTRAST_THRESHOLD = 0.5f
