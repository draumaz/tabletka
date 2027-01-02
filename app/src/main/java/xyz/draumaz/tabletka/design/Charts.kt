package xyz.draumaz.tabletka.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.domain.DoseLevel
import xyz.draumaz.tabletka.domain.DoseRange
import xyz.draumaz.tabletka.domain.DurationProfile
import xyz.draumaz.tabletka.domain.doseFormatted
import xyz.draumaz.tabletka.engine.DayAdherenceState
import xyz.draumaz.tabletka.engine.DayAdherenceSummary
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.WeekFields

data class ChartSeries(
    val label: String,
    val color: Color,
    val points: List<Pair<Long, Double>>, // (timestampMs, normalized 0..1)
)

internal val CurvePadding = 6.dp

internal fun curveY(level: Double, height: Float, pad: Float): Float =
    pad + (height - 2 * pad).coerceAtLeast(1f) * (1f - level.toFloat().coerceIn(0f, 1f))

@Composable
fun MultiCurveChart(
    series: List<ChartSeries>,
    modifier: Modifier = Modifier,
    startMs: Long = series.flatMap { it.points }.minOfOrNull { it.first } ?: 0L,
    endMs: Long = series.flatMap { it.points }.maxOfOrNull { it.first } ?: 1L,
    nowMs: Long? = null,
    noteMarkersMs: List<Long> = emptyList(),
    showFill: Boolean = true,
    doseMarkers: List<Pair<Long, Color>> = emptyList(),
    guideColor: Color? = null,
) {
    val gridColor = guideColor?.copy(alpha = 0.12f) ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val nowColor = (guideColor ?: MaterialTheme.colorScheme.onSurface).copy(alpha = 0.55f)
    val noteColor = guideColor ?: MaterialTheme.colorScheme.tertiary
    Canvas(modifier) {
        drawMultiCurveChart(series, startMs, endMs, nowMs, noteMarkersMs, showFill, doseMarkers, gridColor, nowColor, noteColor)
    }
}

/** Shared by the Compose charts and the home widget's bitmap. */
internal fun DrawScope.drawMultiCurveChart(
    series: List<ChartSeries>, startMs: Long, endMs: Long, nowMs: Long?,
    noteMarkersMs: List<Long>, showFill: Boolean, doseMarkers: List<Pair<Long, Color>>,
    gridColor: Color, nowColor: Color, noteColor: Color,
) {
    val w = size.width
    val h = size.height
    val padY = CurvePadding.toPx()
    val usableH = (h - padY * 2).coerceAtLeast(1f)
    fun xAt(timeMs: Long) = chartX(timeMs, startMs, endMs, w)

    // Horizontal guide lines
    for (frac in listOf(0.25f, 0.5f, 0.75f)) {
        val gy = padY + usableH * (1f - frac)
        drawLine(gridColor, Offset(0f, gy), Offset(w, gy), strokeWidth = 1.dp.toPx())
    }

    for (s in series) {
        if (s.points.size < 2) continue
        val linePath = Path()
        val fillPath = Path()
        var firstX = 0f
        var lastX = 0f
        s.points.forEachIndexed { i, (ts, v) ->
            val x = xAt(ts)
            val y = curveY(v, h, padY)
            if (i == 0) {
                firstX = x
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h - padY)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            lastX = x
        }
        if (showFill) {
            fillPath.lineTo(lastX, h - padY)
            fillPath.close()
            drawPath(
                fillPath,
                Brush.verticalGradient(listOf(s.color.copy(alpha = 0.24f), s.color.copy(alpha = 0.0f))),
            )
        }
        drawPath(
            linePath,
            s.color,
            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        // Session curves share a sampling start even when the doses were hours apart.
        if (doseMarkers.isEmpty()) {
            drawCircle(s.color, radius = 3.dp.toPx(), center = Offset(firstX, curveY(s.points.first().second, h, padY)))
        }
    }

    for ((time, color) in doseMarkers) {
        if (time in startMs..endMs) {
            drawCircle(color, radius = 3.dp.toPx(), center = Offset(xAt(time), h - padY))
        }
    }

    // Note markers
    for (nm in noteMarkersMs) {
        if (nm in startMs..endMs) {
            val nx = xAt(nm)
            drawLine(noteColor.copy(alpha = 0.6f), Offset(nx, padY), Offset(nx, h - padY), strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            drawCircle(noteColor, radius = 3.5.dp.toPx(), center = Offset(nx, padY + 4.dp.toPx()))
        }
    }

    // Now vertical line
    if (nowMs != null && nowMs in startMs..endMs) {
        val nx = xAt(nowMs)
        drawLine(nowColor, Offset(nx, 0f), Offset(nx, h), strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
    }
}

@Composable
fun BandAreaChart(
    points: List<Triple<Long, Double, Pair<Double, Double>>>, // (ts, median, (p10, p90))
    minVal: Double,
    maxVal: Double,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    Canvas(modifier) {
        if (points.size < 2) return@Canvas
        val w = size.width
        val h = size.height
        val pad = 6.dp.toPx()
        val usableH = (h - pad * 2).coerceAtLeast(1f)
        val t0 = points.first().first
        val span = (points.last().first - t0).coerceAtLeast(1L).toFloat()
        val vSpan = (maxVal - minVal).coerceAtLeast(0.01)

        fun mapY(v: Double): Float = pad + usableH * (1f - ((v - minVal) / vSpan).toFloat().coerceIn(0f, 1f))
        fun mapX(t: Long): Float = ((t - t0).toFloat() / span) * w

        // Zero baseline if in range
        if (0.0 in minVal..maxVal) {
            val zy = mapY(0.0)
            drawLine(grid, Offset(0f, zy), Offset(w, zy), strokeWidth = 1.dp.toPx())
        }

        val bandPath = Path()
        points.forEachIndexed { i, (ts, _, band) ->
            val x = mapX(ts); val yHi = mapY(band.second)
            if (i == 0) bandPath.moveTo(x, yHi) else bandPath.lineTo(x, yHi)
        }
        for (i in points.lastIndex downTo 0) {
            bandPath.lineTo(mapX(points[i].first), mapY(points[i].third.first))
        }
        bandPath.close()
        drawPath(bandPath, color.copy(alpha = 0.18f))

        val line = Path()
        points.forEachIndexed { i, (ts, med, _) ->
            val x = mapX(ts); val y = mapY(med)
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        drawPath(line, color, style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun DoseLadderBar(
    range: DoseRange,
    modifier: Modifier = Modifier,
    activeAmount: Double? = null,
    activeUnit: String = range.unit,
) {
    val activeLevel = activeAmount?.let { range.classify(it, activeUnit) }
    val tiers = listOf(
        Triple(DoseLevel.THRESHOLD, range.threshold?.doseFormatted()?.let { "${it}+" }, Color(0xFF81C784)),
        Triple(DoseLevel.LIGHT, fmtPair(range.lightMin, range.lightMax), Color(0xFF4FC3F7)),
        Triple(DoseLevel.COMMON, fmtPair(range.commonMin, range.commonMax), Color(0xFF9575CD)),
        Triple(DoseLevel.STRONG, fmtPair(range.strongMin, range.strongMax), Color(0xFFFFB74D)),
        Triple(DoseLevel.HEAVY, range.heavy?.doseFormatted()?.let { "${it}+" }, Color(0xFFE57373)),
    )
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(12.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            tiers.forEach { (lvl, txt, col) ->
                val active = activeLevel == lvl
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (txt != null) col.copy(alpha = if (active || activeLevel == null) 1f else 0.35f) else MaterialTheme.colorScheme.surfaceContainerHighest)
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            tiers.forEach { (lvl, txt, _) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(lvl.labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (activeLevel == lvl) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Text(
                        txt ?: "—",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = if (activeLevel == lvl) FontWeight.Bold else FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
        Text(
            stringResource(R.string.range_source, range.unit, range.sourceSlug),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun fmtPair(lo: Double?, hi: Double?): String? = when {
    lo != null && hi != null && lo != hi -> "${lo.doseFormatted()}–${hi.doseFormatted()}"
    lo != null -> lo.doseFormatted()
    hi != null -> hi.doseFormatted()
    else -> null
}

@Composable
fun PhaseDurationBar(profile: DurationProfile, modifier: Modifier = Modifier) {
    val segs = listOf(
        Triple(stringResource(R.string.phase_onset), profile.onset?.midpoint ?: 0.0, Color(0xFF90CAF9)),
        Triple(stringResource(R.string.phase_come_up), profile.comeup?.midpoint ?: 0.0, Color(0xFF4DD0E1)),
        Triple(stringResource(R.string.phase_peak), profile.peak?.midpoint ?: 0.0, Color(0xFFBA68C8)),
        Triple(stringResource(R.string.phase_offset), profile.offset?.midpoint ?: 0.0, Color(0xFFFFB74D)),
        Triple(stringResource(R.string.phase_after_short), profile.afterglow?.midpoint ?: 0.0, Color(0xFFB0BEC5)),
    ).filter { it.second > 0.0 }
    if (segs.isEmpty()) return
    val total = segs.sumOf { it.second }.coerceAtLeast(1.0)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(12.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            segs.forEach { (_, mins, col) ->
                Box(
                    Modifier.weight((mins / total).toFloat().coerceAtLeast(0.06f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(6.dp))
                        .background(col)
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            segs.forEach { (label, mins, _) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    Text(formatDurationShort(mins), style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun formatDurationShort(minutes: Double): String = when {
    minutes >= 1440 -> stringResource(R.string.short_days, (minutes / 1440.0).doseFormatted())
    minutes >= 60 -> stringResource(R.string.short_hours, (minutes / 60.0).doseFormatted())
    else -> stringResource(R.string.short_minutes, minutes.toInt())
}

@Composable
fun BarSeriesChart(
    bars: List<Pair<String, Float>>,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val maxVal = bars.maxOfOrNull { it.second }?.coerceAtLeast(1f) ?: 1f
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val heights = bars.map { (_, value) ->
        animateFloatAsState((value / maxVal).coerceIn(0f, 1f),
            MaterialTheme.motionScheme.defaultSpatialSpec(), label = "bar height")
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            if (bars.isEmpty()) return@Canvas
            val gap = 4.dp.toPx()
            val barW = ((size.width - gap * (bars.size - 1)) / bars.size).coerceAtLeast(2f)
            bars.forEachIndexed { idx, (_, v) ->
                val frac = heights[idx].value.coerceIn(0f, 1f)
                val bh = (size.height * frac).coerceAtLeast(if (v > 0f) 4.dp.toPx() else 2.dp.toPx())
                drawRoundRect(
                    color = if (v > 0f) color else muted.copy(alpha = 0.16f),
                    topLeft = Offset(idx * (barW + gap), size.height - bh),
                    size = Size(barW, bh),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                )
            }
        }
        if (bars.size <= 12) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                bars.forEach { (lbl, _) ->
                    Text(lbl, style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun AdherenceMonthGrid(
    days: List<DayAdherenceSummary>,
    selectedDayMs: Long?,
    onSelectDay: (DayAdherenceSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    fun fillFor(st: DayAdherenceState): Color = when (st) {
        DayAdherenceState.COMPLETE -> colors.primary
        DayAdherenceState.PARTIAL -> colors.tertiaryContainer
        DayAdherenceState.MISSED -> colors.errorContainer
        DayAdherenceState.FUTURE -> colors.surfaceContainerHigh
        DayAdherenceState.NONE -> colors.surfaceContainer
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val locale = LocalLocale.current.platformLocale
        val startDay = WeekFields.of(locale).firstDayOfWeek
        val headers = remember(locale) {
            List(7) { startDay.plus(it.toLong()).getDisplayName(TextStyle.NARROW_STANDALONE, locale) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            headers.forEach { h ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(h, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
        }
        if (days.isEmpty()) return@Column
        val leadingBlanks = remember(days.first().dayStartMs, startDay) {
            val first = Instant.ofEpochMilli(days.first().dayStartMs).atZone(ZoneId.systemDefault()).dayOfWeek
            (first.value - startDay.value + 7) % 7
        }
        val cells: List<DayAdherenceSummary?> = List(leadingBlanks) { null } + days
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in 0 until 7) {
                    val d = week.getOrNull(i)
                    if (d == null) {
                        Spacer(Modifier.weight(1f).aspectRatio(1f))
                    } else {
                        val num = remember(d.dayStartMs) {
                            Instant.ofEpochMilli(d.dayStartMs).atZone(ZoneId.systemDefault()).dayOfMonth
                        }
                        val isSelected = selectedDayMs == d.dayStartMs
                        val corner by animateDpAsState(if (isSelected) 36.dp else 12.dp,
                            MaterialTheme.motionScheme.fastSpatialSpec(), label = "day selection")
                        val shape = RoundedCornerShape(corner)
                        val textInk = when (d.state) {
                            DayAdherenceState.COMPLETE -> colors.onPrimary
                            DayAdherenceState.PARTIAL -> colors.onTertiaryContainer
                            DayAdherenceState.MISSED -> colors.onErrorContainer
                            else -> colors.onSurface
                        }
                        val ink = if (d.state == DayAdherenceState.NONE || d.state == DayAdherenceState.FUTURE)
                            colors.primary else textInk
                        val outline by animateColorAsState(
                            ink.copy(alpha = if (isSelected) 1f else 0f),
                            MaterialTheme.motionScheme.fastEffectsSpec(), label = "day outline",
                        )
                        Box(
                            Modifier.weight(1f).aspectRatio(1f)
                                .clip(shape)
                                .background(fillFor(d.state))
                                .border(2.dp, outline, shape)
                                .semantics { selected = isSelected }
                                .cardAction(pressedScale = 0.9f) { onSelectDay(d) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (d.morningState != null && d.eveningState != null) {
                                Row(Modifier.fillMaxSize()) {
                                    Box(Modifier.weight(1f).fillMaxHeight().background(fillFor(d.morningState)))
                                    Box(Modifier.weight(1f).fillMaxHeight().background(fillFor(d.eveningState)))
                                }
                            }
                            Text(
                                num.toString(),
                                style = MaterialTheme.typography.labelMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                                color = if (d.morningState != null) colors.onSurface else textInk,
                            )
                        }
                    }
                }
            }
        }
    }
}
