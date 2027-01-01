package xyz.draumaz.tabletka.features.journal

import xyz.draumaz.tabletka.design.chartX
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.engine.PhaseWindow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Priority order for labels that compete for the same space. */
internal enum class TickKind(val priority: Int, val description: String) {
    START(0, "Session start"), DOSE(1, "Dose"), DOSE_END(1, "Dose end"), NOW(2, "Now"),
    NOTE(3, "Note"), END(4, "Chart end"), PHASE(5, "Effect phase"), CLOCK(6, "Time"),
}

internal data class SessionTick(val timeMs: Long, val kind: TickKind, val text: String)

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")
private val secondsFormat = DateTimeFormatter.ofPattern("HH:mm:ss")

internal fun sessionTimeLabel(timeMs: Long, startMs: Long, zone: ZoneId, showSeconds: Boolean = false): String {
    val time = Instant.ofEpochMilli(timeMs).atZone(zone)
    val firstDay = Instant.ofEpochMilli(startMs).atZone(zone).toLocalDate()
    val days = time.toLocalDate().toEpochDay() - firstDay.toEpochDay()
    val format = if (showSeconds) secondsFormat else clockFormat
    return format.format(time) + if (days > 0) " +$days" else ""
}

internal fun sessionTicks(
    session: Session, endMs: Long, nowMs: Long, zone: ZoneId,
    phases: List<PhaseWindow> = emptyList(),
    showSeconds: Boolean = false,
): List<SessionTick> {
    val startMs = session.startDateMs
    if (endMs <= startMs) return emptyList()
    val start = Instant.ofEpochMilli(startMs).atZone(zone)
    val ticks = mutableListOf<SessionTick>()
    fun mark(ms: Long, kind: TickKind) {
        if (ms !in startMs..endMs) return
        ticks += SessionTick(ms, kind, sessionTimeLabel(ms, startMs, zone, showSeconds))
    }

    mark(startMs, TickKind.START)
    for (dose in session.doses) {
        mark(dose.timestampMs, TickKind.DOSE)
        if (dose.effectiveEndMs > dose.timestampMs) mark(dose.effectiveEndMs, TickKind.DOSE_END)
    }
    mark(nowMs, TickKind.NOW)
    for (note in session.notes) mark(note.timestampMs, TickKind.NOTE)
    mark(endMs, TickKind.END)
    for (phase in phases) mark(phase.startMs, TickKind.PHASE)

    // Fill long stretches without logged events with local clock times. Walk real
    // hours so the axis also follows short and long nights at a DST transition.
    val step = when ((endMs - startMs) / 3_600_000L) {
        in 0L..10L -> 2
        in 11L..16L -> 3
        in 17L..24L -> 4
        else -> 6
    }
    // Avoid generating an unbounded number of guides for an unusually long imported entry.
    if (endMs - startMs <= 48L * 3_600_000L) {
        var hour = start.truncatedTo(ChronoUnit.HOURS).plusHours(1)
        while (hour.toInstant().toEpochMilli() < endMs) {
            if (hour.hour % step == 0) mark(hour.toInstant().toEpochMilli(), TickKind.CLOCK)
            hour = hour.plusHours(1)
        }
    }
    // A short phase can begin seconds after a dose. Keep both instants for gestures
    // and accessibility, even when a dose or note takes priority at the phase start.
    val phaseStarts = phases.mapTo(mutableSetOf()) { it.startMs }
    val minutes = mutableSetOf<Long>()
    return ticks.sortedWith(compareBy<SessionTick> { it.kind.priority }.thenByDescending { it.timeMs })
        .distinctBy { it.timeMs }
        .filter { minutes.add(Math.floorDiv(it.timeMs, 60_000L)) || it.timeMs in phaseStarts }
}

/** Inverse of chartX. Keep following a drag even when it leaves the plot. */
internal fun sessionTimeAt(x: Float, width: Float, startMs: Long, endMs: Long): Long {
    if (width <= 0f || !x.isFinite() || endMs <= startMs) return startMs
    return startMs + ((x.toDouble() / width).coerceIn(0.0, 1.0) * (endMs - startMs)).roundToLong()
}

/** Wake at a phase boundary even when a short phase fits entirely inside one clock minute. */
internal fun nextClockDelayMs(nowMs: Long, phases: List<PhaseWindow>): Long {
    var delay = 60_000L - nowMs % 60_000L
    for (phase in phases) {
        if (phase.startMs > nowMs) delay = minOf(delay, phase.startMs - nowMs)
        if (phase.endMs > nowMs) delay = minOf(delay, phase.endMs - nowMs)
    }
    return delay
}

/** Snap only to the selected intake's phase starts, even when a dose or note shares the tick. */
internal class PhaseSnapper(
    phases: List<PhaseWindow>,
    private val startMs: Long,
    private val endMs: Long,
    private val width: Float,
    private val radius: Float,
) {
    private val anchors = phases.filter { it.startMs in startMs..endMs }
        .map { it.startMs to chartX(it.startMs, startMs, endMs, width) }
    private var heldMs: Long? = null

    fun timeAt(x: Float): Long {
        // A little extra travel to release prevents jitter. A closer marker always wins.
        val nearest = if (x > 0f && x < width) anchors.minByOrNull { abs(it.second - x) } else null
        heldMs = nearest?.takeIf { (time, position) ->
            val reach = if (time == heldMs) radius * 1.5f else radius
            abs(position - x) <= reach
        }?.first
        return heldMs ?: sessionTimeAt(x, width, startMs, endMs)
    }
}

/** Use the actual line segments, including irregular samples on either side of a dose. */
internal fun levelAt(points: List<Pair<Long, Double>>, timeMs: Long): Double? {
    if (points.isEmpty() || timeMs !in points.first().first..points.last().first) return null
    val index = points.binarySearch { it.first.compareTo(timeMs) }
    if (index >= 0) return points[index].second
    val next = -index - 1
    val (leftMs, left) = points[next - 1]
    val (rightMs, right) = points[next]
    val fraction = (timeMs - leftMs).toDouble() / (rightMs - leftMs)
    return left + (right - left) * fraction
}

/** One gesture owns a fixed set of milestones, even if the live clock rolls over. */
internal class MilestoneTracker(ticks: List<SessionTick>, downMs: Long) {
    private val milestones = ticks.filter { it.kind != TickKind.CLOCK }.map { it.timeMs }
    private var previousMs = downMs
    private var lastTickUptime: Long? = null

    fun moveTo(timeMs: Long, uptimeMs: Long): Boolean {
        val from = previousMs
        previousMs = timeMs
        // Include arrival, exclude departure. Coalesce clusters and slight finger jitter.
        val last = lastTickUptime
        if (from == timeMs || (last != null && uptimeMs - last < 40L)) return false
        val crossed = milestones.any { (from < it && it <= timeMs) || (from > it && it >= timeMs) }
        if (crossed) lastTickUptime = uptimeMs
        return crossed
    }
}

/** A tap near a clustered marker can reveal a time that didn't fit on the axis. */
internal fun nearestMilestone(
    ticks: List<SessionTick>, startMs: Long, endMs: Long, width: Float, x: Float, radius: Float,
): SessionTick? {
    fun distance(tick: SessionTick) = abs(chartX(tick.timeMs, startMs, endMs, width) - x)
    return ticks.asSequence().filter { it.kind != TickKind.CLOCK }
        .minByOrNull(::distance)?.takeIf { distance(it) <= radius }
}

/** Pixel offsets for a single row of measured labels. Only the text moves at the
 * edges. The actual dose, note and current-time markers stay at their exact times. */
internal fun timeLabelOffsets(
    ticks: List<SessionTick>, widths: List<Int>, startMs: Long, endMs: Long, width: Int, gap: Int,
): Map<Int, Int> {
    val placed = mutableMapOf<Int, Int>()
    if (endMs <= startMs || width <= 0) return placed
    ticks.forEachIndexed { index, tick ->
        val labelWidth = widths[index]
        if (labelWidth > width) return@forEachIndexed
        val x = chartX(tick.timeMs, startMs, endMs, width.toFloat())
        val ideal = (x - labelWidth / 2).roundToInt().coerceIn(0, width - labelWidth)
        val slack = if (tick.kind == TickKind.CLOCK) 0 else labelWidth / 3
        var minLeft = maxOf(0, ideal - slack)
        var maxLeft = minOf(width - labelWidth, ideal + slack)
        for ((i, other) in placed) {
            if (ticks[i].timeMs < tick.timeMs) minLeft = maxOf(minLeft, other + widths[i] + gap)
            else maxLeft = minOf(maxLeft, other - labelWidth - gap)
        }
        if (minLeft <= maxLeft) placed[index] = ideal.coerceIn(minLeft, maxLeft)
    }
    return placed
}
