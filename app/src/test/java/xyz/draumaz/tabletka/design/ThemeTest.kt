package xyz.draumaz.tabletka.design

import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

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
}
