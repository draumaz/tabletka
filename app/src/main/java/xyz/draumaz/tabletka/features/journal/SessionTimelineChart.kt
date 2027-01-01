package xyz.draumaz.tabletka.features.journal

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import xyz.draumaz.tabletka.design.ChartSeries
import xyz.draumaz.tabletka.design.MultiCurveChart
import xyz.draumaz.tabletka.design.chartX
import xyz.draumaz.tabletka.design.rememberKeyTap
import xyz.draumaz.tabletka.domain.Session
import java.time.ZoneId
import kotlin.math.roundToInt

@Composable
internal fun SessionTimelineChart(session: Session, series: List<ChartSeries>, endMs: Long) {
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
    val markers = remember(session.doses, series, fallback) {
        val colors = series.associate { it.label to it.color }
        session.doses.map { it.timestampMs to (colors[it.substance] ?: fallback) }
    }

    var focus by remember(session) { mutableStateOf<SessionTick?>(null) }
    val focused = focus?.takeIf { it in ticks }
    val priority = if (focused == null) ticks else listOf(focused) + (ticks - focused)
    val accent = MaterialTheme.colorScheme.primary
    val tap = rememberKeyTap()
    Column(Modifier.pointerInput(ticks, tap) {
        detectTapGestures { position ->
            val hit = nearestMilestone(ticks, startMs, endMs, size.width.toFloat(), position.x, 24.dp.toPx())
            if (hit != null || focus != null) tap()
            focus = if (hit == focus) null else hit
        }
    }) {
        // TalkBack can step through even the markers that are too close to tap separately.
        val next = ticks.asSequence()
            .filter { it.kind != TickKind.CLOCK && (focused == null || it.timeMs > focused.timeMs) }
            .minByOrNull { it.timeMs }
        Crossfade(
            series,
            modifier = Modifier.semantics {
                contentDescription = "Session timeline"
                if (focused != null) stateDescription = "${focused.kind.description} at ${focused.text}"
                onClick(if (next == null) "Clear marker" else "Next marker") {
                    tap()
                    focus = next
                    true
                }
            },
            animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
            label = "timeline model",
        ) { curves ->
            MultiCurveChart(
                series = curves,
                startMs = startMs,
                endMs = endMs,
                nowMs = nowMs,
                noteMarkersMs = notes,
                doseMarkers = markers,
                modifier = Modifier.fillMaxWidth().height(170.dp).drawWithContent {
                    drawContent()
                    if (focused != null) {
                        val x = chartX(focused.timeMs, startMs, endMs, size.width)
                        drawLine(accent, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                    }
                },
            )
        }
        TimeLabels(priority, startMs, endMs, focused)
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
