package xyz.draumaz.tabletka.features.journal

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.design.chartX
import xyz.draumaz.tabletka.design.rememberKeyTap
import kotlin.math.abs

@Composable
internal fun Modifier.scrubTimeline(
    ticks: List<SessionTick>,
    startMs: Long,
    endMs: Long,
    selectedMs: Long?,
    track: PhaseTrack?,
    onSelect: (Long?) -> Unit,
): Modifier {
    val tap = rememberKeyTap()
    val haptics = LocalHapticFeedback.current
    val latestTicks by rememberUpdatedState(ticks)
    val latestTrack by rememberUpdatedState(track)
    val selection by rememberUpdatedState(selectedMs)
    val select by rememberUpdatedState(onSelect)
    return pointerInput(startMs, endMs, tap, haptics) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val width = size.width.toFloat()
            val markers = latestTicks
            val phases = latestTrack
            val downMs = sessionTimeAt(down.position.x, width, startMs, endMs)
            val snapper = PhaseSnapper(phases?.phases.orEmpty(), startMs, endMs, width, 8.dp.toPx())
            val tracker = MilestoneTracker(markers, downMs)
            var dragging = false
            while (true) {
                val change = awaitPointerEvent().changes.singleOrNull() ?: break
                if (change.id != down.id || change.isConsumed) break
                val x = change.position.x
                if (!dragging) {
                    val delta = change.position - down.position
                    if (delta.getDistance() <= viewConfiguration.touchSlop) {
                        if (change.pressed) continue
                        // A tap can also target a stacked symbol or a non-phase milestone.
                        val hit = phases?.hit(change.position, startMs, endMs, width, this@pointerInput)
                            ?: nearestMilestone(markers, startMs, endMs, width, x, 24.dp.toPx())?.timeMs
                        val same = if (hit != null) hit == selection else {
                            selection?.let { abs(chartX(it, startMs, endMs, width) - x) < 8.dp.toPx() } == true
                        }
                        change.consume()
                        tap()
                        select(if (same) null else hit ?: downMs)
                        break
                    }
                    // Give the journal the whole gesture if the first movement is vertical.
                    if (abs(delta.y) >= abs(delta.x)) break
                    dragging = true
                }
                change.consume()
                val timeMs = snapper.timeAt(x)
                if (tracker.moveTo(timeMs, change.uptimeMillis)) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
                select(timeMs)
                if (!change.pressed) break
            }
        }
    }
}
