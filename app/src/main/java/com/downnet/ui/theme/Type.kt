package com.downnet.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.downnet.R

/**
 * Manrope (SIL OFL 1.1, bundled as one variable font): geometric, compact
 * and very legible at small sizes — it carries the whole type scale.
 */
@OptIn(ExperimentalTextApi::class)
private fun manrope(weight: Int) = Font(
    resId = R.font.manrope_variable,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Manrope = FontFamily(
    manrope(400),
    manrope(500),
    manrope(600),
    manrope(700),
    manrope(800),
)

private val base = Typography()

private fun TextStyle.m(weight: Int, letterSpacing: Float? = null) = copy(
    fontFamily = Manrope,
    fontWeight = FontWeight(weight),
    letterSpacing = letterSpacing?.em ?: this.letterSpacing,
)

val DownNetTypography = Typography(
    displayLarge = base.displayLarge.m(800, -0.02f),
    displayMedium = base.displayMedium.m(800, -0.02f),
    displaySmall = base.displaySmall.m(800, -0.015f),
    headlineLarge = base.headlineLarge.m(800, -0.01f),
    headlineMedium = base.headlineMedium.m(700, -0.01f),
    headlineSmall = base.headlineSmall.m(700),
    titleLarge = base.titleLarge.m(700),
    titleMedium = base.titleMedium.m(700, 0f),
    titleSmall = base.titleSmall.m(700, 0f),
    bodyLarge = base.bodyLarge.m(500),
    bodyMedium = base.bodyMedium.m(500),
    bodySmall = base.bodySmall.m(500),
    labelLarge = base.labelLarge.m(700, 0.01f),
    labelMedium = base.labelMedium.m(700, 0.02f),
    labelSmall = base.labelSmall.m(700, 0.03f).copy(fontSize = 11.sp),
)
