package xyz.draumaz.tabletka.features.journal

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalResources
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
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.domain.TimelineCurveMode
import xyz.draumaz.tabletka.engine.PhaseWindow
import xyz.draumaz.tabletka.engine.SessionProjection
import java.time.ZoneId
import kotlin.math.roundToInt

private class SessionPlot(
    val ticks: List<SessionTick>,
    val notes: List<Long>,
    val markers: List<Pair<Long, Color>>,
)

@Composable
internal fun sessionClock(endMs: Long, phases: List<PhaseWindow>): Long {
    val clock = remember(endMs, phases) {
        flow {
            while (true) {
                val time = System.currentTimeMillis()
                emit(time)
                if (time >= endMs) break
                delay(nextClockDelayMs(time, phases))
            }
        }
    }
    return clock.collectAsStateWithLifecycle(initialValue = System.currentTimeMillis()).value
}

@Composable
private fun rememberSessionPlot(
    session: Session, chart: SessionChart, nowMs: Long, phases: List<PhaseWindow> = emptyList(),
): SessionPlot {
    val (endMs, curves) = chart
    val zone = ZoneId.systemDefault()
    val ticks = remember(session, endMs, nowMs, zone, phases, chart.showSeconds) {
        sessionTicks(session, endMs, nowMs, zone, phases, chart.showSeconds)
            .sortedBy { it.kind != TickKind.START && it.kind != TickKind.END }
    }
    val notes = remember(session.notes) { session.notes.map { it.timestampMs } }
    val fallback = MaterialTheme.colorScheme.onSurfaceVariant
    val markers = remember(session.doses, curves, fallback) {
        session.doses.map { it.timestampMs to (chart.curveFor(it)?.line?.color ?: fallback) }
    }

    return remember(ticks, notes, markers) { SessionPlot(ticks, notes, markers) }
}

/** The whole preview belongs to the card's open-session action. Scrubbing lives in detail. */
@Composable
internal fun ActiveSessionChart(
    session: Session, projection: SessionProjection, preferred: TimelineCurveMode, nowMs: Long, activeDoseId: String,
) {
    val mode = projection.initialMode(preferred, nowMs)
    val chart = rememberSessionChart(projection, mode, onHero = true)
    if (chart.curves.isEmpty()) return
    val start = session.startDateMs
    val end = maxOf(chart.endMs, nowMs)
    val zone = ZoneId.systemDefault()
    val startLabel = sessionTimeLabel(start, start, zone)
    val endLabel = sessionTimeLabel(end, start, zone)
    val res = LocalResources.current
    val now = res.getString(R.string.now)
    val ticks = remember(session, end, nowMs, zone, now) {
        sessionTicks(session, end, nowMs, zone).map { if (it.kind == TickKind.NOW) it.copy(text = now) else it }
            .sortedBy { it.kind != TickKind.START && it.kind != TickKind.END && it.kind != TickKind.NOW }
    }
    val ink = LocalContentColor.current
    val background = MaterialTheme.colorScheme.primaryContainer
    val preview = remember(session, projection, chart, activeDoseId, ink, background) {
        ActiveChart(session, projection, chart, activeDoseId, ink, background)
    }
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {
        contentDescription = res.getString(R.string.chart_overview, res.getString(mode.labelRes), startLabel, endLabel)
        preview.track?.let { track ->
            stateDescription = res.getString(R.string.chart_phases, track.line.label) + ", " + track.phases.joinToString { window ->
                "${res.getString(window.phase.labelRes)} ${sessionTimeLabel(window.startMs, start, zone, projection.showSeconds)}"
            }
        }
    }) {
        Canvas(Modifier.fillMaxWidth().height(104.dp)) { preview.draw(this, nowMs) }
        TimeLabels(ticks, start, end, focused = null, ink = ink)
    }
}

internal fun SessionChart.phaseTracks(): List<PhaseTrack> = curves.flatMap { curve ->
    curve.doses.filter { it.phases.isNotEmpty() }.map { PhaseTrack(it, curve.line) }
}.sortedByDescending { it.entry.timestampMs }

/** Keep historical rows compact. Only the running row needs a live guide and phase markers. */
@Composable
internal fun SessionRowChart(projection: SessionProjection, activeDoseId: String?, nowMs: Long) {
    val running = activeDoseId != null
    val chart = rememberSessionChart(
        projection, compact = !running, extended = running && nowMs > projection.effectEndMs,
    )
    if (chart.curves.isEmpty()) return
    val start = projection.startMs
    val end = if (running) maxOf(chart.endMs, nowMs) else chart.endMs
    val tracks = remember(chart, running) { if (running) chart.phaseTracks() else emptyList() }
    val track = tracks.firstOrNull { it.entry.id == activeDoseId }
    val doseMarkers = remember(tracks) { tracks.map { it.entry.timestampMs to it.line.color } }
    val res = LocalResources.current
    val current = track?.at(nowMs)
    Box(Modifier.fillMaxWidth().height(if (running) 90.dp else 54.dp)) {
        MultiCurveChart(
            series = chart.series,
            startMs = start,
            endMs = end,
            nowMs = if (running) nowMs else null,
            doseMarkers = doseMarkers,
            modifier = Modifier.matchParentSize(),
        )
        if (track != null) {
            PhaseMarkers(track, start, end, current, Modifier.matchParentSize().semantics {
                contentDescription = res.getString(R.string.chart_phases, track.line.label)
                if (current != null) stateDescription = res.getString(current.phase.labelRes)
            }, markerSize = 16.dp)
        }
    }
}

@Composable
internal fun SessionTimelineChart(
    session: Session,
    chart: SessionChart,
    cursor: SessionCursor,
    onSelect: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val (endMs, curves) = chart
    val startMs = session.startDateMs
    val tracks = remember(curves) { chart.phaseTracks() }
    var chosenId by rememberSaveable(session.id) { mutableStateOf<String?>(null) }
    val track = tracks.firstOrNull { it.entry.id == chosenId } ?: tracks.firstOrNull()
    val nowMs = sessionClock(endMs, track?.phases.orEmpty())
    val plot = rememberSessionPlot(session, chart, nowMs, track?.phases.orEmpty())
    val ticks = plot.ticks
    val timeMs = cursor.timeMs
    val active = track?.at(timeMs ?: nowMs)
    val focused = ticks.firstOrNull { it.timeMs == timeMs && it.kind != TickKind.CLOCK }
    val priority = remember(ticks, focused, chart.showSeconds) {
        val ordered = if (focused == null) ticks else listOf(focused) + (ticks - focused)
        ordered.distinctBy { Math.floorDiv(it.timeMs, if (chart.showSeconds) 1_000L else 60_000L) }
    }
    val res = LocalResources.current
    val label = cursor.label
    val readings = if (timeMs == null) emptyList() else curves.mapNotNull { it.readAt(timeMs) { value -> res.getString(R.string.percent_peak, value) } }
    val colors = MaterialTheme.colorScheme
    val tap = rememberKeyTap()

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.scrubTimeline(ticks, startMs, endMs, timeMs, track, onSelect)) {
            Box(Modifier.fillMaxWidth().height(TimelineHeight).semantics {
                contentDescription = res.getString(R.string.chart_timeline)
                if (label != null) {
                    stateDescription = listOfNotNull(focused?.let { res.getString(it.kind.labelRes) }, label).joinToString(" ") +
                        active?.let { ", " + res.getString(R.string.chart_phase, track.line.label, res.getString(it.phase.labelRes)) }.orEmpty() +
                        readings.joinToString(separator = "") { ", ${it.line.label} ${it.value}" } +
                        cursor.reading?.let {
                            ". " + res.getString(R.string.chart_stats, it.mood, it.focus, it.body, it.hrShift)
                        }.orEmpty()
                }
                // Keep the individual milestones accessible even if they share a pixel.
                val next = ticks.asSequence()
                    .filter { it.kind != TickKind.CLOCK && (timeMs == null || it.timeMs > timeMs) }
                    .minByOrNull { it.timeMs }
                onClick(res.getString(if (next == null) R.string.clear_marker else R.string.next_marker)) {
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
                Crossfade(chart, Modifier.graphicsLayer(), animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                    label = "timeline model") { frame ->
                    MultiCurveChart(
                        series = frame.series,
                        startMs = startMs,
                        endMs = frame.endMs,
                        nowMs = nowMs,
                        noteMarkersMs = plot.notes,
                        doseMarkers = plot.markers,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // The guide runs behind the phase icons. At the exact transition the
                // icon itself marks the reading, so a second dot would cover its glyph.
                if (timeMs != null) {
                    Canvas(Modifier.matchParentSize()) {
                        val x = chartX(timeMs, startMs, endMs, size.width)
                        drawLine(colors.primary, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                    }
                }
                if (track != null) PhaseMarkers(track, startMs, endMs, active, Modifier.matchParentSize())
                if (timeMs != null) {
                    Canvas(Modifier.matchParentSize()) {
                        val x = chartX(timeMs, startMs, endMs, size.width)
                        for (reading in readings) {
                            if (timeMs == active?.startMs && reading.line === track.line) continue
                            readingDot(x, reading.level, reading.line.color, colors.surfaceContainer)
                        }
                    }
                }
            }
            TimeLabels(priority, startMs, endMs, focused)
        }
        if (track != null) {
            PhaseControls(tracks, track, active, startMs, chart.showSeconds,
                onChoose = { chosenId = it },
                onJump = { onSelect(if (timeMs == it) null else it) },
            )
        }
        if (track == null || label != null) {
            SessionReadout(curves, label, readings) { onSelect(null) }
        }
    }
}

private fun DrawScope.readingDot(x: Float, level: Double, color: Color, background: Color) {
    val center = Offset(x, curveY(level, size.height, CurvePadding.toPx()))
    drawCircle(background, 6.dp.toPx(), center)
    drawCircle(color, 4.dp.toPx(), center)
}

@Composable
private fun TimeLabels(
    ticks: List<SessionTick>, startMs: Long, endMs: Long, focused: SessionTick?, ink: Color? = null,
) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            for (tick in ticks) {
                val color = ink ?: when {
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
                val color = ink ?: if (tick == focused || tick.kind == TickKind.NOW) colors.primary else colors.outline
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
