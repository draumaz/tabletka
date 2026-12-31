package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.DailyDoseItem
import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.MedFrequency
import java.util.Calendar
import java.util.TimeZone

enum class DayAdherenceState { FUTURE, NONE, COMPLETE, PARTIAL, MISSED }

data class SlotStatus(
    val item: DailyDoseItem,
    val slotMinutes: Int,
    val takenEntryId: String?,
) {
    val isTaken: Boolean get() = takenEntryId != null
}

data class DayAdherenceSummary(
    val dayStartMs: Long,
    val state: DayAdherenceState,
    val morningState: DayAdherenceState?,
    val eveningState: DayAdherenceState?,
    val dueCount: Int,
    val takenCount: Int,
    val slots: List<SlotStatus>,
)

object AdherenceEngine {
    const val NOON_MINUTES = 720

    /** Returns the epoch ms of the start of the journal day containing [timestampMs]. */
    fun journalDayStartMs(timestampMs: Long, boundaryHour: Int = 4, timeZone: TimeZone = TimeZone.getDefault()): Long {
        val cal = Calendar.getInstance(timeZone)
        cal.timeInMillis = timestampMs
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.set(Calendar.HOUR_OF_DAY, boundaryHour.coerceIn(0, 12))
        if (hour < boundaryHour) cal.add(Calendar.DAY_OF_YEAR, -1)
        return cal.timeInMillis
    }

    private fun daysBetween(aMs: Long, bMs: Long, timeZone: TimeZone): Int {
        val ca = Calendar.getInstance(timeZone).apply {
            timeInMillis = aMs
            set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val cb = Calendar.getInstance(timeZone).apply {
            timeInMillis = bMs
            set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        return ((cb.timeInMillis - ca.timeInMillis) / 86_400_000L).toInt()
    }

    fun isDue(item: DailyDoseItem, dayStartMs: Long, timeZone: TimeZone = TimeZone.getDefault()): Boolean {
        if (item.isAsNeeded) return false
        if (item.startDateMs > 0L && dayStartMs + 86_400_000L <= item.startDateMs) return false
        val startDay = if (item.startDateMs > 0L) journalDayStartMs(item.startDateMs, 0, timeZone) else dayStartMs
        val deltaDays = daysBetween(startDay, dayStartMs, timeZone)
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = dayStartMs + 12L * 3_600_000L }
        return when (item.frequency) {
            MedFrequency.DAILY -> true
            MedFrequency.EVERY_OTHER_DAY -> deltaDays >= 0 && deltaDays % 2 == 0
            MedFrequency.WEEKLY -> deltaDays >= 0 && deltaDays % 7 == 0
            MedFrequency.BIWEEKLY -> deltaDays >= 0 && deltaDays % 14 == 0
            MedFrequency.EVERY_N_DAYS -> {
                val n = item.frequencyIntervalDays.coerceIn(2, 90)
                deltaDays >= 0 && deltaDays % n == 0
            }
            MedFrequency.SPECIFIC_DAYS -> {
                val dow = cal.get(Calendar.DAY_OF_WEEK) // 1=Sun..7=Sat
                item.frequencyDays.isEmpty() || dow in item.frequencyDays
            }
            MedFrequency.MONTHLY -> {
                val startCal = Calendar.getInstance(timeZone).apply { timeInMillis = startDay + 12L * 3_600_000L }
                val targetDom = startCal.get(Calendar.DAY_OF_MONTH)
                val maxDom = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                val dom = cal.get(Calendar.DAY_OF_MONTH)
                dom == minOf(targetDom, maxDom)
            }
        }
    }

    private fun wrappedMinutes(tsMs: Long, boundaryHour: Int, timeZone: TimeZone): Int {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = tsMs }
        val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return if (cal.get(Calendar.HOUR_OF_DAY) < boundaryHour) mins + 1440 else mins
    }

    private fun matches(entry: DoseEntry, item: DailyDoseItem): Boolean {
        if (entry.route != item.route) return false
        return entry.identityKey == item.identityKey ||
            entry.substance.equals(item.substance, ignoreCase = true)
    }

    /** Matches due slots for one journal day: exact `medSlotMinutes` claim first, then nearest open slot. */
    fun summarizeDay(
        items: List<DailyDoseItem>,
        entries: List<DoseEntry>,
        dayStartMs: Long,
        nowMs: Long,
        boundaryHour: Int = 4,
        splitAtNoon: Boolean = false,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): DayAdherenceSummary {
        val dayEndMs = dayStartMs + 86_400_000L
        val isFuture = dayStartMs > nowMs
        val dueItems = items.filter { isDue(it, dayStartMs, timeZone) }
        if (dueItems.isEmpty()) {
            return DayAdherenceSummary(dayStartMs, if (isFuture) DayAdherenceState.FUTURE else DayAdherenceState.NONE, null, null, 0, 0, emptyList())
        }
        val dayEntries = entries.filter { it.timestampMs in dayStartMs until dayEndMs }
        val usedEntryIds = mutableSetOf<String>()
        val resultSlots = mutableListOf<SlotStatus>()

        for (item in dueItems) {
            val times = item.reminderTimesMinutes.ifEmpty { listOf(480) }.sorted()
            val matching = dayEntries.filter { matches(it, item) && it.id !in usedEntryIds }
            val claimed = mutableMapOf<Int, String>()
            // Exact slot claims first
            for (slot in times) {
                val exact = matching.firstOrNull { it.medSlotMinutes == slot && it.id !in usedEntryIds }
                if (exact != null) {
                    claimed[slot] = exact.id
                    usedEntryIds.add(exact.id)
                }
            }
            // Nearest open slot for remaining doses
            val remaining = matching.filter { it.id !in usedEntryIds }.sortedBy { it.timestampMs }
            for (entry in remaining) {
                val eMin = wrappedMinutes(entry.timestampMs, boundaryHour, timeZone)
                val open = times.filter { it !in claimed }.minByOrNull { slot ->
                    val sWrapped = if (slot < boundaryHour * 60) slot + 1440 else slot
                    kotlin.math.abs(eMin - sWrapped)
                }
                if (open != null) {
                    claimed[open] = entry.id
                    usedEntryIds.add(entry.id)
                }
            }
            for (slot in times) {
                resultSlots.add(SlotStatus(item, slot, claimed[slot]))
            }
        }

        val taken = resultSlots.count { it.isTaken }
        val total = resultSlots.size
        val overall = when {
            isFuture -> DayAdherenceState.FUTURE
            total == 0 -> DayAdherenceState.NONE
            taken >= total -> DayAdherenceState.COMPLETE
            taken > 0 -> DayAdherenceState.PARTIAL
            else -> DayAdherenceState.MISSED
        }
        val (morning, evening) = if (splitAtNoon && total > 0) {
            val am = resultSlots.filter { it.slotMinutes < NOON_MINUTES }
            val pm = resultSlots.filter { it.slotMinutes >= NOON_MINUTES }
            if (am.isNotEmpty() && pm.isNotEmpty()) {
                fun st(list: List<SlotStatus>): DayAdherenceState {
                    val t = list.count { it.isTaken }
                    return when {
                        isFuture -> DayAdherenceState.FUTURE
                        t == list.size -> DayAdherenceState.COMPLETE
                        t > 0 -> DayAdherenceState.PARTIAL
                        else -> DayAdherenceState.MISSED
                    }
                }
                st(am) to st(pm)
            } else null to null
        } else null to null

        return DayAdherenceSummary(dayStartMs, overall, morning, evening, total, taken, resultSlots)
    }

    /** Formats minutes-from-midnight (e.g. 480 -> "08:00"). */
    fun formatMinutes(minutes: Int): String {
        val m = ((minutes % 1440) + 1440) % 1440
        return "%02d:%02d".format(m / 60, m % 60)
    }
}
