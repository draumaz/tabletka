package xyz.draumaz.tabletka.features.journal

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.engine.BodyLevelSeries
import xyz.draumaz.tabletka.engine.bodyLoadQuantity
import java.time.ZoneId
import kotlin.math.roundToInt

internal data class SessionCurve(val line: ChartSeries, val body: BodyLevelSeries? = null)

@Composable
internal fun SessionTimelineChart(
    session: Session,
    curves: List<SessionCurve>,
    endMs: Long,
    cursor: SessionCursor,
    onSelect: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val series = remember(curves) { curves.map { it.line } }
    val startMs = session.startDateMs
    val clock = remember(endMs) {
        flow {
            while (true) {
                val time = System.currentTimeMillis()
                emit(time)
                if (time > endMs) break
                delay(60_000L - time % 60_000L)
            }
        }
    }
    val nowMs by clock.collectAsStateWithLifecycle(initialValue = System.currentTimeMillis())
    val zone = ZoneId.systemDefault()
    val ticks = remember(session, endMs, nowMs, zone) { sessionTicks(session, endMs, nowMs, zone) }
    val notes = remember(session.notes) { session.notes.map { it.timestampMs } }
    val fallback = MaterialTheme.colorScheme.onSurfaceVariant
    val markers = remember(session.doses, curves, fallback) {
        val byName = curves.groupBy { it.line.label }
        session.doses.map { dose ->
            val options = byName[dose.substance].orEmpty()
            val curve = if (options.size <= 1) options.singleOrNull() else {
                val unit = dose.bodyLoadQuantity().first
                options.firstOrNull { it.body?.unit == unit }
            }
            dose.timestampMs to (curve?.line?.color ?: fallback)
        }
    }

    val timeMs = cursor.timeMs
    val focused = ticks.firstOrNull { it.timeMs == timeMs && it.kind != TickKind.CLOCK }
    val priority = remember(ticks, focused) { if (focused == null) ticks else listOf(focused) + (ticks - focused) }
    val label = cursor.label
    val readings = if (timeMs == null) emptyList() else curves.mapNotNull { it.readAt(timeMs) }
    val colors = MaterialTheme.colorScheme
    val tap = rememberKeyTap()

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.scrubTimeline(ticks, startMs, endMs, timeMs, onSelect)) {
            Box(Modifier.fillMaxWidth().height(170.dp).semantics {
                contentDescription = "Session timeline"
                if (label != null) {
                    stateDescription = listOfNotNull(focused?.kind?.description, label).joinToString(" ") +
                        readings.joinToString(separator = "") { ", ${it.line.label} ${it.value}" } +
                        cursor.reading?.let {
                            ". Modeled mood ${it.mood}, focus ${it.focus}, body ${it.body}, heart rate shift ${it.hrShift}"
                        }.orEmpty()
                }
                // Keep the individual milestones accessible even if they share a pixel.
                val next = ticks.asSequence()
                    .filter { it.kind != TickKind.CLOCK && (timeMs == null || it.timeMs > timeMs) }
                    .minByOrNull { it.timeMs }
                onClick(if (next == null) "Clear marker" else "Next marker") {
                    tap()
                    onSelect(next?.timeMs)
                    true
                }
                progressBarRangeInfo = ProgressBarRangeInfo(chartX(timeMs ?: startMs, startMs, endMs, 1f), 0f..1f)
                setProgress { fraction ->
                    onSelect(sessionTimeAt(fraction, 1f, startMs, endMs))
                    true
                }
            }) {
                Crossfade(series, Modifier.graphicsLayer(), animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                    label = "timeline model") { lines ->
                    MultiCurveChart(
                        series = lines,
                        startMs = startMs,
                        endMs = endMs,
                        nowMs = nowMs,
                        noteMarkersMs = notes,
                        doseMarkers = markers,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // Draw only the moving guide and dots when scrubbing across a static plot.
                if (timeMs != null) {
                    Canvas(Modifier.matchParentSize()) {
                        val x = chartX(timeMs, startMs, endMs, size.width)
                        drawLine(colors.primary, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                        for (reading in readings) {
                            val center = Offset(x, curveY(reading.level, size.height, CurvePadding.toPx()))
                            drawCircle(colors.surfaceContainer, 6.dp.toPx(), center)
                            drawCircle(reading.line.color, 4.dp.toPx(), center)
                        }
                    }
                }
            }
            TimeLabels(priority, startMs, endMs, focused)
        }
        SessionReadout(curves, label, readings) { onSelect(null) }
    }
}

@Composable
private fun TimeLabels(ticks: List<SessionTick>, startMs: Long, endMs: Long, focused: SessionTick?) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            for (tick in ticks) {
                val color = when {
                    tick == focused || tick.kind == TickKind.NOW -> colors.primary
                    tick.kind == TickKind.NOTE -> colors.tertiary
                    tick.kind in TickKind.START..TickKind.DOSE_END -> colors.onSurface
                    else -> colors.onSurfaceVariant
                }
                val label = buildAnnotatedString {
                    append(tick.text)
                    val suffix = tick.text.indexOf(" +")
                    if (suffix >= 0) {
                        addStyle(SpanStyle(fontSize = 0.75.em, baselineShift = BaselineShift.Superscript), suffix, length)
                    }
                }
                Text(label, style = style, color = color, maxLines = 1, softWrap = false)
            }
            for (tick in ticks) {
                val color = if (tick == focused || tick.kind == TickKind.NOW) colors.primary else colors.outline
                Spacer(Modifier.size(1.dp, 4.dp).background(color))
            }
        },
    ) { measurables, constraints ->
        val labels = measurables.take(ticks.size).map { it.measure(Constraints()) }
        val marks = measurables.drop(ticks.size).map { it.measure(Constraints()) }
        val offsets = timeLabelOffsets(
            ticks, labels.map { it.width }, startMs, endMs, constraints.maxWidth, 8.dp.roundToPx(),
        )
        val top = 6.dp.roundToPx()
        val baseline = labels.maxOfOrNull { it[FirstBaseline] } ?: 0
        val descent = labels.maxOfOrNull { it.height - it[FirstBaseline] } ?: 0
        layout(constraints.maxWidth, top + baseline + descent) {
            // Physical coordinates follow the canvas even with an RTL system locale.
            ticks.forEachIndexed { i, tick ->
                if (tick.kind == TickKind.CLOCK && i !in offsets) return@forEachIndexed
                val x = chartX(tick.timeMs, startMs, endMs, constraints.maxWidth.toFloat())
                marks[i].place(x.roundToInt() - marks[i].width / 2, 0)
                offsets[i]?.let { left -> labels[i].place(left, top + baseline - labels[i][FirstBaseline]) }
            }
        }
    }
}
