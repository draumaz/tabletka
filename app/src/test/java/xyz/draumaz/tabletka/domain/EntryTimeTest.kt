package xyz.draumaz.tabletka.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class EntryTimeTest {
    private val pacific = ZoneId.of("America/Los_Angeles")
    private fun ms(value: String) = Instant.parse(value).toEpochMilli()

    @Test fun onlyShortcutsFollowSaveTime() {
        val picked = ms("2026-12-31T23:54:00Z")
        val save = ms("2027-01-01T00:03:19.123Z")
        assertEquals(save, EntryTime.Relative(0).resolve(save))
        assertEquals(ms("2026-12-31T23:33:19.123Z"), EntryTime.Relative(30).resolve(save))
        assertEquals(picked, EntryTime.Exact(picked).resolve(save))
    }

    @Test fun calendarDaysStayLocalOnBothSidesOfUtc() {
        val date = LocalDate.of(2026, 12, 31)
        assertEquals(ms("2026-12-31T00:00:00Z"), date.pickerMillis())
        assertEquals(listOf(ms("2026-12-30T18:18:00Z")), date.entryInstants(0, 3, ZoneId.of("Asia/Kathmandu")))
        assertEquals(listOf(ms("2027-01-01T07:58:00Z")), date.entryInstants(23, 58, pacific))
    }

    @Test fun springClockChangeRejectsTheSkippedMinute() {
        val date = LocalDate.of(2025, 3, 9)
        assertTrue(date.entryInstants(2, 30, pacific).isEmpty())
        assertEquals(listOf(ms("2025-03-09T10:00:00Z")), date.entryInstants(3, 0, pacific))
    }

    @Test fun autumnClockChangeOffersBothInstantsInOrder() {
        assertEquals(
            listOf(ms("2025-11-02T08:30:00Z"), ms("2025-11-02T09:30:00Z")),
            LocalDate.of(2025, 11, 2).entryInstants(1, 30, pacific),
        )
    }

    @Test fun editingATimestampPreservesTheRestOfTheEntryAndItsDuration() {
        val original = DoseEntry(substance = "Example", amount = 0.01234, timestampMs = 100_000L, notes = "a note")
        assertEquals(original.copy(timestampMs = 40_000L), original.movedTo(40_000L))
        val timed = original.copy(endTimeMs = 160_000L)
        assertEquals(timed.copy(timestampMs = 40_000L, endTimeMs = 100_000L), timed.movedTo(40_000L))
    }
}
