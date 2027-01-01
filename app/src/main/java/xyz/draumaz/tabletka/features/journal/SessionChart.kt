package xyz.draumaz.tabletka.features.journal

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import xyz.draumaz.tabletka.design.ChartSeries
import xyz.draumaz.tabletka.domain.DurationProfile
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.domain.SubstanceCategory
import xyz.draumaz.tabletka.domain.TimelineCurveMode
import xyz.draumaz.tabletka.engine.BodyLevelSeries
import xyz.draumaz.tabletka.engine.DoseProjection
import xyz.draumaz.tabletka.engine.SessionProjection
import xyz.draumaz.tabletka.engine.SubstanceColorEngine

internal data class SessionCurve(
    val line: ChartSeries,
    val body: BodyLevelSeries? = null,
    val doses: List<DoseProjection> = emptyList(),
)
internal data class SessionChart(val endMs: Long, val curves: List<SessionCurve>, val showSeconds: Boolean) {
    val series = curves.map { it.line }
}

// The active card has a tinted background. Keep the legend and its curves at 3:1 or better.
internal fun ColorScheme.activeChartColor(original: Color): Color {
    val bg = primaryContainer.luminance()
    var ink = original
    for (step in 1..10) {
        val fg = ink.luminance()
        if ((maxOf(bg, fg) + 0.05f) / (minOf(bg, fg) + 0.05f) >= 3f) return ink
        ink = lerp(original, onPrimaryContainer, step / 10f)
    }
    return onPrimaryContainer
}

@Composable
internal fun rememberSessionProjection(
    session: Session,
    categoryFor: (String) -> SubstanceCategory,
    halfLifeFor: (String) -> Double?,
    effectProfiles: Map<String, DurationProfile>,
): SessionProjection = remember(session.id, session.doses, session.startDateMs, session.lastDoseDateMs, effectProfiles) {
    SessionProjection(session, categoryFor, halfLifeFor, effectProfiles)
}

@Composable
internal fun rememberSessionChart(
    projection: SessionProjection,
    mode: TimelineCurveMode = TimelineCurveMode.EFFECT,
    extended: Boolean = false,
    compact: Boolean = false,
    onHero: Boolean = false,
): SessionChart {
    val colors = MaterialTheme.colorScheme
    return remember(projection, mode, extended, compact, onHero, colors) {
        buildSessionChart(projection, colors, mode, extended, compact, onHero)
    }
}

internal fun buildSessionChart(
    projection: SessionProjection,
    colors: ColorScheme,
    mode: TimelineCurveMode,
    extended: Boolean = false,
    compact: Boolean = false,
    onHero: Boolean = false,
): SessionChart {
    val endMs = if (mode == TimelineCurveMode.BODY_AMOUNT || extended) projection.amountEndMs else projection.effectEndMs
    val inks = projection.series.associate { line ->
        val ink = Color(SubstanceColorEngine.argbFor(line.name, line.category))
        line.name to if (onHero) colors.activeChartColor(ink) else ink
    }
    val curves = if (mode == TimelineCurveMode.BODY_AMOUNT) {
        val samples = projection.amountSeries()
        val units = samples.groupBy({ it.substance }, { it.unit })
        val variants = listOf(colors.primary, colors.secondary, colors.tertiary)
        samples.map { sample ->
            val name = sample.substance
            val index = units.getValue(name).indexOf(sample.unit)
            val ink = if (index == 0) inks.getValue(name) else variants[(index - 1) % variants.size]
            SessionCurve(ChartSeries(name, ink, sample.normalizedPoints), sample)
        }
    } else {
        val lines = if (compact) projection.series.take(3) else projection.series
        lines.map { line ->
            val samples = projection.effectPoints(line, steps = if (compact) 64 else 160, endMs = endMs)
            val points = samples.map { it.timestampMs to it.value }
            SessionCurve(ChartSeries(line.name, inks.getValue(line.name), points), doses = line.doses)
        }
    }
    return SessionChart(endMs, curves, showSeconds = !onHero && !compact && projection.showSeconds)
}
