package xyz.draumaz.tabletka.features.journal

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.design.CurvePadding
import xyz.draumaz.tabletka.design.chartX
import xyz.draumaz.tabletka.design.curveY
import xyz.draumaz.tabletka.design.drawMultiCurveChart
import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.engine.SessionProjection
import xyz.draumaz.tabletka.engine.bodyLoadQuantity

internal fun SessionChart.curveFor(dose: DoseEntry): SessionCurve? = curves.firstOrNull {
    it.line.label == dose.substance && (it.body == null || it.body.unit == dose.bodyLoadQuantity().first)
}

/** Amount graphs keep their own Y coordinates. The phase times still belong to the chosen intake. */
internal fun SessionChart.activeTrack(projection: SessionProjection, doseId: String): PhaseTrack? {
    val dose = projection.series.firstNotNullOfOrNull { line -> line.doses.find { it.entry.id == doseId } }
        ?: return null
    val curve = curveFor(dose.entry) ?: return null
    return PhaseTrack(dose, curve.line)
}

/** A single drawing for Active now in the app and on the launcher. */
internal class ActiveChart(
    session: Session,
    projection: SessionProjection,
    private val chart: SessionChart,
    doseId: String,
    private val ink: Color,
    private val background: Color,
) {
    val start = projection.startMs
    fun endAt(nowMs: Long) = maxOf(chart.endMs, nowMs)
    private val notes = session.notes.map { it.timestampMs }
    private val markers = session.doses.map { it.timestampMs to (chart.curveFor(it)?.line?.color ?: ink) }
    val track = chart.activeTrack(projection, doseId)
    // These Material icons consist of flat, filled paths in a 24-unit viewport.
    private val glyphs = track?.phases.orEmpty().map { window ->
        window.phase.icon.root.filterIsInstance<VectorPath>().map { it.pathData.toPath() }
    }

    fun draw(scope: DrawScope, nowMs: Long) = with(scope) {
        val end = endAt(nowMs)
        drawMultiCurveChart(chart.series, start, end, nowMs, notes, true, markers,
            ink.copy(alpha = 0.12f), ink.copy(alpha = 0.55f), ink)
        val pad = CurvePadding.toPx()
        val x = chartX(nowMs, start, end, size.width)
        val dots = chart.series.mapNotNull { line ->
            val value = levelAt(line.points, nowMs) ?: return@mapNotNull null
            Offset(x, curveY(value, size.height, pad)) to line.color
        }
        val diameter = minOf(16.dp.toPx(), size.height / glyphs.size.coerceAtLeast(1))
        val radius = diameter / 2f
        val anchors = if (diameter >= 8.dp.toPx()) track?.anchors(start, end, size.width, size.height, pad).orEmpty()
            else emptyList()
        val symbols = markerCenters(anchors, diameter, size.height, dots.map { it.first })
        symbols.forEachIndexed { index, center ->
            if (center != anchors[index]) {
                drawLine(ink, anchors[index], center, 1.dp.toPx())
                drawCircle(ink, 2.dp.toPx(), anchors[index])
            }
        }
        // Draw live readings above the leaders when two curves cross at a phase change.
        dots.forEach { (dot, color) ->
            drawCircle(background, 6.dp.toPx(), dot)
            drawCircle(color, 4.dp.toPx(), dot)
        }
        val phases = track ?: return@with
        val active = phases.at(nowMs)
        symbols.forEachIndexed { index, center ->
            val selected = active == phases.phases[index]
            drawCircle(background, radius, center)
            drawCircle(ink, radius * 0.91f, center)
            if (!selected) drawCircle(background, radius * 0.78f, center)
            val extent = diameter * 0.72f
            translate(center.x - extent / 2, center.y - extent / 2) {
                scale(extent / 24f, Offset.Zero) {
                    glyphs[index].forEach { drawPath(it, if (selected) background else ink) }
                }
            }
        }
    }
}
