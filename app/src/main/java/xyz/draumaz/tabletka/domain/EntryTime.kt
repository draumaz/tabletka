package xyz.draumaz.tabletka.domain

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Shortcuts follow the Save tap. A picked minute stays fixed while the draft is open. */
sealed interface EntryTime {
    data class Relative(val minutesAgo: Int) : EntryTime
    data class Exact(val timestampMs: Long) : EntryTime

    fun resolve(nowMs: Long): Long = when (this) {
        is Relative -> nowMs - minutesAgo * 60_000L
        is Exact -> timestampMs
    }
}

// Material's date picker represents calendar days at UTC midnight, independent of the device zone.
fun LocalDate.pickerMillis(): Long = atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()

/** A skipped local minute has no match. A repeated minute has two, in chronological order. */
fun LocalDate.entryInstants(hour: Int, minute: Int, zone: ZoneId): List<Long> {
    val local = atTime(hour, minute)
    return zone.rules.getValidOffsets(local).map { local.toInstant(it).toEpochMilli() }
}

fun DoseEntry.movedTo(startMs: Long): DoseEntry =
    copy(timestampMs = startMs, endTimeMs = endTimeMs?.let { startMs + (it - timestampMs) })
