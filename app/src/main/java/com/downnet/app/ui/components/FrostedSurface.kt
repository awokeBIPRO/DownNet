package com.downnet.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials

/**
 * Downsampled frosted glass surface (0.33f scale = ~9x less GPU pixel fill cost at 120Hz),
 * with automatic high-contrast solid fallback when reduceBlur is enabled.
 */
@OptIn(ExperimentalHazeMaterialsApi::class, ExperimentalHazeApi::class)
@Composable
fun Modifier.frostedGlass(
    hazeState: HazeState?,
    shape: Shape,
    reduceBlur: Boolean = false,
    tintAlpha: Float = 0.82f,
    borderColor: Color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
): Modifier {
    val fallbackColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (reduceBlur) 0.96f else tintAlpha)
    val base = this
        .clip(shape)
        .border(0.75.dp, borderColor, shape)

    return if (hazeState != null && !reduceBlur) {
        base.hazeEffect(state = hazeState, style = HazeMaterials.regular()) {
            inputScale = HazeInputScale.Fixed(0.33f)
        }
    } else {
        base.background(fallbackColor, shape)
    }
}
