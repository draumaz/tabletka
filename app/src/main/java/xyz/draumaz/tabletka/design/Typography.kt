package xyz.draumaz.tabletka.design

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import xyz.draumaz.tabletka.R

// FontWeight alone never sets width or roundness. Map every requested weight to a real
// variable instance so inline bold spans and Material's emphasized styles stay in family.
private fun flex(width: Int, optical: Int, boost: Int) = FontFamily(
    (100..900 step 100).map { weight ->
        Font(
            R.font.google_sans_flex,
            weight = FontWeight(weight),
            variationSettings = FontVariation.Settings(
                FontVariation.Setting("wdth", width.toFloat()),
                FontVariation.Setting("ROND", 100f),
                FontVariation.Setting("opsz", optical.toFloat()),
                FontVariation.Setting("wght", (weight + boost).coerceAtMost(1000).toFloat()),
            ),
        )
    }
)

val DraumazType: Typography by lazy {
    val display = flex(118, 120, 120)
    val heading = flex(125, 32, 100)
    val text = flex(125, 16, 100)
    val base = Typography()
    fun TextStyle.wide(family: FontFamily, weight: Int) =
        copy(fontFamily = family, fontWeight = FontWeight(weight))
    fun TextStyle.big(weight: Int) = wide(display, weight).copy(letterSpacing = (-0.7).sp)
    with(base) {
        Typography(
            displayLarge = displayLarge.big(700),
            displayMedium = displayMedium.big(700),
            displaySmall = displaySmall.big(700),
            headlineLarge = headlineLarge.wide(heading, 700),
            headlineMedium = headlineMedium.wide(heading, 700),
            headlineSmall = headlineSmall.wide(heading, 700),
            titleLarge = titleLarge.wide(heading, 600),
            titleMedium = titleMedium.wide(text, 600),
            titleSmall = titleSmall.wide(text, 600),
            bodyLarge = bodyLarge.wide(text, 400),
            bodyMedium = bodyMedium.wide(text, 400),
            bodySmall = bodySmall.wide(text, 400),
            labelLarge = labelLarge.wide(text, 600),
            labelMedium = labelMedium.wide(text, 600),
            labelSmall = labelSmall.wide(text, 600),
            displayLargeEmphasized = displayLargeEmphasized.big(800),
            displayMediumEmphasized = displayMediumEmphasized.big(800),
            displaySmallEmphasized = displaySmallEmphasized.big(800),
            headlineLargeEmphasized = headlineLargeEmphasized.wide(heading, 800),
            headlineMediumEmphasized = headlineMediumEmphasized.wide(heading, 800),
            headlineSmallEmphasized = headlineSmallEmphasized.wide(heading, 800),
            titleLargeEmphasized = titleLargeEmphasized.wide(heading, 700),
            titleMediumEmphasized = titleMediumEmphasized.wide(text, 700),
            titleSmallEmphasized = titleSmallEmphasized.wide(text, 700),
            bodyLargeEmphasized = bodyLargeEmphasized.wide(text, 500),
            bodyMediumEmphasized = bodyMediumEmphasized.wide(text, 500),
            bodySmallEmphasized = bodySmallEmphasized.wide(text, 500),
            labelLargeEmphasized = labelLargeEmphasized.wide(text, 700),
            labelMediumEmphasized = labelMediumEmphasized.wide(text, 700),
            labelSmallEmphasized = labelSmallEmphasized.wide(text, 700),
        )
    }
}
