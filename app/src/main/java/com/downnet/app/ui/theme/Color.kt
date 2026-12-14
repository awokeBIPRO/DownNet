package com.downnet.app.ui.theme

import androidx.compose.ui.graphics.Color
import com.downnet.app.data.model.Platform

val ObsidianBg = Color(0xFF07080C)
val ObsidianSurface = Color(0xFF10131B)
val ObsidianSurfaceHigh = Color(0xFF1A1E2A)
val ObsidianOutline = Color(0xFF2A3042)

val ElectricCyan = Color(0xFF00E5FF)
val DeepCyanContainer = Color(0xFF003640)
val NeonViolet = Color(0xFF9D7BFF)
val DeepVioletContainer = Color(0xFF281D4D)
val MintSuccess = Color(0xFF2CE59B)
val CoralError = Color(0xFFFF5C7A)

val LightBg = Color(0xFFF6F7FB)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceHigh = Color(0xFFECEFF6)
val LightOutline = Color(0xFFD5DCE8)
val LightPrimary = Color(0xFF00677D)
val LightPrimaryContainer = Color(0xFFB5ECFF)

fun platformAccent(platform: Platform): Color = when (platform) {
    Platform.YOUTUBE -> Color(0xFFFF3B4E)
    Platform.INSTAGRAM -> Color(0xFFE1306C)
    Platform.X -> Color(0xFFE7E9EA)
    Platform.TIKTOK -> Color(0xFF25F4EE)
    Platform.REDDIT -> Color(0xFFFF5700)
    Platform.FACEBOOK -> Color(0xFF1877F2)
    Platform.DIRECT -> ElectricCyan
    Platform.OTHER -> NeonViolet
}
