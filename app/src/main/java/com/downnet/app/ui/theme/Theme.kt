package com.downnet.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DownNetDarkScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = Color(0xFF002026),
    primaryContainer = DeepCyanContainer,
    onPrimaryContainer = Color(0xFFB5F5FF),
    secondary = NeonViolet,
    onSecondary = Color(0xFF190C36),
    secondaryContainer = DeepVioletContainer,
    onSecondaryContainer = Color(0xFFE5DCFF),
    tertiary = MintSuccess,
    error = CoralError,
    background = ObsidianBg,
    onBackground = Color(0xFFF2F5FA),
    surface = ObsidianSurface,
    onSurface = Color(0xFFF2F5FA),
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = Color(0xFF9AA3B8),
    surfaceContainer = ObsidianSurface,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = Color(0xFF232838),
    outline = ObsidianOutline,
    outlineVariant = Color(0xFF1E2332)
)

private val DownNetLightScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = Color(0xFF001F27),
    secondary = Color(0xFF5E43C6),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8DEFF),
    onSecondaryContainer = Color(0xFF1B094E),
    tertiary = Color(0xFF00875A),
    error = Color(0xFFD92D53),
    background = LightBg,
    onBackground = Color(0xFF11141C),
    surface = LightSurface,
    onSurface = Color(0xFF11141C),
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = Color(0xFF5A6378),
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightSurfaceHigh,
    outline = LightOutline,
    outlineVariant = Color(0xFFE3E8F2)
)

@Composable
fun DownNetTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    transparentSystemBars: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) {
                dynamicDarkColorScheme(context).copy(
                    background = ObsidianBg,
                    surface = ObsidianSurface
                )
            } else {
                dynamicLightColorScheme(context)
            }
        }
        darkTheme -> DownNetDarkScheme
        else -> DownNetLightScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode && !transparentSystemBars) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = DownNetTypography,
        content = content
    )
}
