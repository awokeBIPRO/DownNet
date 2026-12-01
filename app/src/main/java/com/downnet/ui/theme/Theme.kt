package com.downnet.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.downnet.core.settings.AppSettings
import com.downnet.core.settings.ThemeMode

val DownNetShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Resolves the user's theme choice against the system setting. */
@Composable
fun AppSettings.isDarkTheme(): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/**
 * Material You dynamic color on Android 12+ (unless switched off), brand
 * palettes otherwise; optional pure-black dark mode for OLED screens.
 */
@Composable
fun DownNetTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    pureBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = remember(darkTheme, dynamicColor, pureBlack) {
        val base = when {
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            darkTheme -> DarkColors
            else -> LightColors
        }
        if (darkTheme && pureBlack) base.toPureBlack() else base
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = DownNetTypography,
        shapes = DownNetShapes,
        content = content,
    )
}

/** Convenience overload driven straight by [AppSettings]. */
@Composable
fun DownNetTheme(settings: AppSettings, content: @Composable () -> Unit) {
    DownNetTheme(
        darkTheme = settings.isDarkTheme(),
        dynamicColor = settings.dynamicColor,
        pureBlack = settings.pureBlack,
        content = content,
    )
}
