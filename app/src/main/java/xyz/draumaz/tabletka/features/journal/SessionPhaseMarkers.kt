package xyz.draumaz.tabletka.features.journal

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.BlurCircular
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.SouthEast
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.design.ChartSeries
import xyz.draumaz.tabletka.design.CurvePadding
import xyz.draumaz.tabletka.design.cardAction
import xyz.draumaz.tabletka.design.chartX
import xyz.draumaz.tabletka.design.curveY
import xyz.draumaz.tabletka.design.labelRes
import xyz.draumaz.tabletka.domain.DosePhase
import xyz.draumaz.tabletka.engine.DoseProjection
import xyz.draumaz.tabletka.engine.PhaseWindow
import xyz.draumaz.tabletka.engine.phaseAt
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

internal val TimelineHeight = 170.dp
private val MarkerSize = 18.dp

internal class PhaseTrack(dose: DoseProjection, val line: ChartSeries) {
    val entry = dose.entry
    val phases = dose.phases
    fun at(timeMs: Long) = phases.phaseAt(timeMs)

    fun anchors(startMs: Long, endMs: Long, width: Float, height: Float, pad: Float) =
        phases.map { phase ->
            val level = levelAt(line.points, phase.startMs) ?: 0.0
            Offset(chartX(phase.startMs, startMs, endMs, width), curveY(level, height, pad))
        }

    /** Hit-test the actual symbols before falling back to the nearest time on the x-axis. */
    fun hit(position: Offset, startMs: Long, endMs: Long, width: Float, density: Density): Long? = with(density) {
        val height = TimelineHeight.roundToPx().toFloat()
        val points = anchors(startMs, endMs, width, height, CurvePadding.toPx())
        val symbols = markerCenters(points, MarkerSize.toPx(), height)
        val index = symbols.indices.minByOrNull { (position - symbols[it]).getDistanceSquared() }
        index?.takeIf { (position - symbols[it]).getDistance() <= 14.dp.toPx() }?.let { phases[it].startMs }
    }
}

internal fun markerCenters(
    anchors: List<Offset>, diameter: Float, height: Float, reserved: List<Offset> = emptyList(),
): List<Offset> = buildList {
    for (point in anchors) {
        val nearby = (this + reserved).filter { abs(point.x - it.x) < diameter }
        val levels = listOf(point.y) + nearby.flatMap { listOf(it.y - diameter, it.y + diameter) }
        val y = levels.filter { y ->
            y in 0f..height && nearby.none { abs(it.y - y) < diameter - 0.01f }
        }.minByOrNull { abs(it - point.y) }
        add(Offset(point.x, y ?: point.y))
    }
}

internal val DosePhase.icon: ImageVector
    get() = when (this) {
        DosePhase.ONSET -> Icons.Rounded.Adjust
        DosePhase.COME_UP -> Icons.Rounded.NorthEast
        DosePhase.PEAK -> Icons.Rounded.Landscape
        DosePhase.OFFSET -> Icons.Rounded.SouthEast
        DosePhase.AFTERGLOW -> Icons.Rounded.BlurCircular
        DosePhase.ENDED -> error("Ended has no phase marker")
    }

/** Icons sit on the selected curve. Keep the time coordinate fixed if two starts are close. */
@Composable
internal fun PhaseMarkers(
    track: PhaseTrack,
    startMs: Long,
    endMs: Long,
    active: PhaseWindow?,
    modifier: Modifier = Modifier,
    markerSize: Dp = MarkerSize,
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier, contentAlignment = AbsoluteAlignment.TopLeft) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val density = LocalDensity.current
        val diameter = with(density) { markerSize.toPx() }
        val pad = with(density) { CurvePadding.toPx() }
        val anchors = remember(track, startMs, endMs, width, height, pad) {
            track.anchors(startMs, endMs, width, height, pad)
        }
        val positions = remember(anchors, diameter, height) { markerCenters(anchors, diameter, height) }
        Canvas(Modifier.matchParentSize()) {
            for ((i, point) in anchors.withIndex()) {
                if (positions[i] == point) continue
                drawLine(colors.primary, point, positions[i], strokeWidth = 1.dp.toPx())
                drawCircle(colors.primary, 2.5.dp.toPx(), point)
            }
        }
        track.phases.forEachIndexed { index, phase ->
            val point = positions[index]
            val current = phase == active
            Icon(
                phase.phase.icon, null,
                Modifier.absoluteOffset {
                    IntOffset((point.x - diameter / 2).roundToInt(), (point.y - diameter / 2).roundToInt())
                }.size(markerSize).background(colors.surfaceContainer, CircleShape).padding(1.dp)
                    .background(colors.primary, CircleShape).padding(1.dp)
                    .background(if (current) colors.primary else colors.surfaceContainer, CircleShape),
                tint = if (current) colors.onPrimary else colors.primary,
            )
        }
    }
}

/** The time buttons remain available when a phase is too short to hit precisely on the line. */
@Composable
internal fun PhaseControls(
    tracks: List<PhaseTrack>,
    track: PhaseTrack,
    active: PhaseWindow?,
    startMs: Long,
    showSeconds: Boolean,
    onChoose: (String) -> Unit,
    onJump: (Long) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val zone = ZoneId.systemDefault()
    val digits = type.labelSmall.copy(fontFeatureSettings = "tnum")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (tracks.size == 1) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(track.line.color, CircleShape))
                    Text(track.line.label, Modifier.padding(start = 5.dp), style = type.labelMediumEmphasized)
                }
                Text(stringResource(R.string.estimated_phases), style = type.labelSmall, color = colors.onSurfaceVariant)
            }
        } else {
            Text(stringResource(R.string.estimated_phases), style = type.labelMediumEmphasized)
            val list = rememberLazyListState(initialFirstVisibleItemIndex = tracks.indexOf(track))
            LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(tracks, key = { it.entry.id }) { option ->
                    val chosen = track == option
                    Row(
                        Modifier.clip(RoundedCornerShape(16.dp))
                            .background(if (chosen) colors.primaryContainer else colors.surfaceContainerHigh)
                            .semantics { selected = chosen }
                            .cardAction { onChoose(option.entry.id) }
                            .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.size(8.dp).background(option.line.color, CircleShape))
                        val ink = if (chosen) colors.onPrimaryContainer else colors.onSurface
                        Text(option.line.label, style = type.labelMediumEmphasized, color = ink)
                        Text(sessionTimeLabel(option.entry.timestampMs, startMs, zone, showSeconds), style = digits, color = ink)
                    }
                }
            }
        }

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale
            val columns = when {
                maxWidth >= 570.dp * scale -> 5
                maxWidth >= 290.dp * scale && track.phases.size == 5 -> 3
                maxWidth >= 210.dp * scale -> 2
                else -> 1
            }
            FlowRow(
                Modifier.fillMaxWidth(), maxItemsInEachRow = columns,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (window in track.phases) {
                    val selectedPhase = window == active
                    val fill by animateColorAsState(
                        if (selectedPhase) colors.primary else colors.surfaceContainerHigh,
                        MaterialTheme.motionScheme.fastEffectsSpec(), label = "phase highlight",
                    )
                    val ink = if (selectedPhase) colors.onPrimary else colors.onSurface
                    val time = sessionTimeLabel(window.startMs, startMs, zone, showSeconds)
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(15.dp)).background(fill)
                            .semantics { selected = selectedPhase }
                            .cardAction { onJump(window.startMs) }
                            .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(window.phase.icon, null, Modifier.size(15.dp), tint = ink)
                            Text(stringResource(window.phase.labelRes), style = type.labelSmallEmphasized, color = ink)
                        }
                        Text(time, style = digits, color = if (selectedPhase) ink else colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
