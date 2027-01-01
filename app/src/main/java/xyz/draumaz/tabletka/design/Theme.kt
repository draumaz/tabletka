package xyz.draumaz.tabletka.design

import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.R

enum class Palette(@StringRes val label: Int) {
    Lilac(R.string.lilac), Mint(R.string.mint), Peach(R.string.peach), Wallpaper(R.string.wallpaper)
}

enum class Mode(@StringRes val label: Int) {
    System(R.string.system), Light(R.string.light), Dark(R.string.dark)
}

@Immutable
data class Preferences(
    val mode: Mode = Mode.System,
    val palette: Palette = Palette.Lilac,
    val ambient: Boolean = true,
    val haptics: Boolean = true,
)

internal val LocalHapticsEnabled = staticCompositionLocalOf { true }
val LocalAmbientMotion = staticCompositionLocalOf { true }

private val quiet = object : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
}

private data class Accent(val strong: Color, val pastel: Color, val ink: Color)

private val lilac = Accent(Color(0xFF6840AD), Color(0xFFCEB7FF), Color(0xFF281447))
private val mint = Accent(Color(0xFF006B58), Color(0xFF80EBD3), Color(0xFF003C32))
private val peach = Accent(Color(0xFF994221), Color(0xFFFFC59E), Color(0xFF4C1D0C))

// Rotate the three accents as complete pairs. The hero keeps its saturated pastel even at night.
internal fun brandScheme(palette: Palette, dark: Boolean): ColorScheme {
    val (a, b, c) = when (palette) {
        Palette.Mint -> Triple(mint, peach, lilac)
        Palette.Peach -> Triple(peach, lilac, mint)
        else -> Triple(lilac, mint, peach)
    }
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val primary = if (dark) a.pastel else a.strong
    fun neutral(level: Int) = a.strong.copy(alpha = if (dark) 0.09f else 0.045f)
        .compositeOver(Color(level, level, level))
    val surface = neutral(if (dark) 17 else 253)
    val foreground = if (dark) Color(0xFFF8F3FC) else Color(0xFF211C29)
    return base.copy(
        primary = primary, onPrimary = if (dark) a.ink else Color.White,
        primaryContainer = a.pastel, onPrimaryContainer = a.ink,
        secondary = if (dark) b.pastel else b.strong, onSecondary = if (dark) b.ink else Color.White,
        secondaryContainer = b.pastel, onSecondaryContainer = b.ink,
        tertiary = if (dark) c.pastel else c.strong, onTertiary = if (dark) c.ink else Color.White,
        tertiaryContainer = c.pastel, onTertiaryContainer = c.ink,
        background = surface, onBackground = foreground,
        surface = surface, onSurface = foreground, surfaceTint = primary,
        surfaceContainerLowest = neutral(if (dark) 10 else 255),
        surfaceContainerLow = neutral(if (dark) 26 else 249),
        surfaceContainer = neutral(if (dark) 34 else 243),
        surfaceContainerHigh = neutral(if (dark) 47 else 235),
        surfaceContainerHighest = neutral(if (dark) 57 else 225),
        inversePrimary = if (dark) a.strong else a.pastel,
    )
}

@Composable
fun paletteScheme(palette: Palette, dark: Boolean): ColorScheme {
    val context = LocalContext.current
    return remember(context, palette, dark) { paletteScheme(context, palette, dark) }
}

internal fun paletteScheme(context: Context, palette: Palette, dark: Boolean): ColorScheme =
    if (palette == Palette.Wallpaper && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else brandScheme(palette, dark)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun DraumazTheme(preferences: Preferences = Preferences(), content: @Composable () -> Unit) {
    val dark = when (preferences.mode) {
        Mode.System -> isSystemInDarkTheme()
        Mode.Light -> false
        Mode.Dark -> true
    }
    CompositionLocalProvider(
        LocalHapticsEnabled provides preferences.haptics,
        LocalAmbientMotion provides preferences.ambient,
        LocalHapticFeedback provides if (preferences.haptics) LocalHapticFeedback.current else quiet,
    ) {
        MaterialExpressiveTheme(
            colorScheme = paletteScheme(preferences.palette, dark),
            typography = DraumazType,
            shapes = shapes,
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    }
}
