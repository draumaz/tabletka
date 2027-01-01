package xyz.draumaz.tabletka.features.journal

import xyz.draumaz.tabletka.design.chartX
import xyz.draumaz.tabletka.domain.Session
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/** Priority order for labels that compete for the same space. */
internal enum class TickKind(val priority: Int, val description: String) {
    START(0, "Session start"), DOSE(1, "Dose"), DOSE_END(1, "Dose end"), NOW(2, "Now"),
    NOTE(3, "Note"), END(4, "Chart end"), CLOCK(5, "Time"),
}

internal data class SessionTick(val timeMs: Long, val kind: TickKind, val text: String)

internal fun sessionTicks(
    session: Session, endMs: Long, nowMs: Long, zone: ZoneId,
): List<SessionTick> {
    val startMs = session.startDateMs
    if (endMs <= startMs) return emptyList()
    val start = Instant.ofEpochMilli(startMs).atZone(zone)
    val clock = DateTimeFormatter.ofPattern("HH:mm")
    val ticks = mutableListOf<SessionTick>()
    fun mark(ms: Long, kind: TickKind) {
        if (ms !in startMs..endMs) return
        val time = Instant.ofEpochMilli(ms).atZone(zone)
        val days = time.toLocalDate().toEpochDay() - start.toLocalDate().toEpochDay()
        val suffix = if (days > 0) " +$days" else ""
        ticks += SessionTick(ms, kind, clock.format(time) + suffix)
    }

    mark(startMs, TickKind.START)
    for (dose in session.doses) {
        mark(dose.timestampMs, TickKind.DOSE)
        if (dose.effectiveEndMs > dose.timestampMs) mark(dose.effectiveEndMs, TickKind.DOSE_END)
    }
    mark(nowMs, TickKind.NOW)
    for (note in session.notes) mark(note.timestampMs, TickKind.NOTE)
    mark(endMs, TickKind.END)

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
    return ticks.sortedWith(compareBy<SessionTick> { it.kind.priority }.thenByDescending { it.timeMs })
        .distinctBy { Math.floorDiv(it.timeMs, 60_000L) }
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
