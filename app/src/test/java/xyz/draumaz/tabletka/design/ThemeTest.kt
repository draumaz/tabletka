package xyz.draumaz.tabletka.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.domain.SubstanceCategory
import xyz.draumaz.tabletka.engine.SubstanceColorEngine
import xyz.draumaz.tabletka.features.journal.activeChartColor

class ThemeTest {
    @Test fun actionAndReadingPairsAreLegible() {
        for (dark in listOf(true, false)) for (palette in Palette.entries) {
            // Wallpaper here exercises the fallback, since JVM tests have no system palette.
            with(brandScheme(palette, dark)) {
                val roles = listOf(
                    primary to onPrimary, secondary to onSecondary, tertiary to onTertiary,
                    primaryContainer to onPrimaryContainer, secondaryContainer to onSecondaryContainer,
                    tertiaryContainer to onTertiaryContainer, surface to onSurface,
                    surfaceContainer to onSurfaceVariant, surfaceContainerHigh to onSurfaceVariant,
                    surface to primary, surfaceContainer to primary,
                )
                for ((bg, fg) in roles) {
                    val a = bg.luminance()
                    val b = fg.luminance()
                    val ratio = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
                    assertTrue("$palette dark=$dark $bg / $fg = $ratio", ratio >= 4.5f)
                }
            }
        }
    }

    @Test fun rotatedPastelsKeepTheirInk() {
        val a = brandScheme(Palette.Lilac, false)
        val b = brandScheme(Palette.Mint, true)
        assertEquals(a.secondaryContainer, b.primaryContainer)
        assertEquals(a.onSecondaryContainer, b.onPrimaryContainer)
    }

    @Test fun activeChartLinesRemainLegibleOnEveryCardColor() {
        for (dark in listOf(true, false)) for (palette in Palette.entries) {
            val scheme = brandScheme(palette, dark)
            val bg = scheme.primaryContainer.luminance()
            for (category in SubstanceCategory.entries) {
                val ink = Color(SubstanceColorEngine.argbFor(category.name, category))
                val fg = scheme.activeChartColor(ink).luminance()
                val contrast = (maxOf(bg, fg) + 0.05f) / (minOf(bg, fg) + 0.05f)
                assertTrue("$palette dark=$dark $category = $contrast", contrast >= 3f)
            }
        }
    }
}
