package xyz.draumaz.tabletka.features.journal

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.design.ChartSeries
import xyz.draumaz.tabletka.design.chartX
import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.domain.SessionNote
import xyz.draumaz.tabletka.engine.BodyLevelSeries
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class SessionTimeAxisTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val start = Instant.parse("2025-06-12T02:10:00Z").toEpochMilli()
    private val end = start + 8 * hour
    private val session = Session(
        "example", start, start + 4 * hour,
        doses = listOf(
            DoseEntry(substance = "First", amount = 1.0, timestampMs = start),
            DoseEntry(substance = "Second", amount = 1.0, timestampMs = start + 3 * hour, endTimeMs = start + 4 * hour),
        ),
        notes = listOf(SessionNote(sessionId = "example", timestampMs = start + 2 * hour)),
    )

    @Test fun axisSharesExactDoseNoteAndNowPositionsWithThePlot() {
        val ticks = sessionTicks(session, end, start + 6 * hour, ZoneOffset.UTC)
        val milestones = ticks.filterNot { it.kind == TickKind.CLOCK }.sortedBy { it.timeMs }
        assertEquals(listOf("02:10", "04:10", "05:10", "06:10", "08:10", "10:10"), milestones.map { it.text })
        assertEquals(TickKind.DOSE_END, milestones[3].kind)
        assertEquals(listOf(0f, 80f, 120f, 160f, 240f, 320f), milestones.map { chartX(it.timeMs, start, end, 320f) })
        val offsets = timeLabelOffsets(ticks, List(ticks.size) { 32 }, start, end, 320, 6)
        assertEquals(0, offsets[ticks.indexOf(milestones.first())])
        assertEquals(288, offsets[ticks.indexOf(milestones.last())])
        assertEquals(104, offsets[ticks.indexOf(milestones[2])])
    }

    @Test fun sameMinuteAppearsOnceAndOutOfRangeEventsStayOffTheAxis() {
        val notes = listOf(start - 1, start + 3 * hour + 1000, end + 1).map {
            SessionNote(sessionId = "example", timestampMs = it)
        }
        val ticks = sessionTicks(session.copy(notes = notes), end, end + hour, ZoneOffset.UTC)
        assertEquals(TickKind.DOSE, ticks.single { it.text == "05:10" }.kind)
        assertFalse(ticks.any { it.kind == TickKind.NOW || it.kind == TickKind.NOTE })
        assertTrue(sessionTicks(session, start, end, ZoneOffset.UTC).isEmpty())
    }

    @Test fun narrowLayoutsDoNotClipOrOverlapAndLoggedTimesWinOverClockGuides() {
        val ticks = sessionTicks(session, end, start + 4 * hour + minute, ZoneOffset.UTC)
        for (width in listOf(0, 24, 145, 235, 320, 540, 1140)) {
            val sizes = ticks.map { if (it.kind == TickKind.START) 42 else 50 }
            val offsets = timeLabelOffsets(ticks, sizes, start, end, width, 8)
            val byX = offsets.entries.sortedBy { it.value }
            assertTrue(byX.all { (index, x) -> x >= 0 && x + sizes[index] <= width })
            assertTrue(byX.zipWithNext().all { (a, b) -> a.value + sizes[a.key] + 8 <= b.value })
            if (width >= 145) {
                val labels = offsets.keys.map { ticks[it].text }
                assertTrue(labels.containsAll(listOf("02:10", "06:10")))
                assertFalse("06:11" in labels)
            } else assertTrue(offsets.isEmpty())
        }
    }

    @Test fun overnightLabelsUseLocalDaysAndSkipNonexistentClockTimes() {
        val zone = ZoneId.of("America/Los_Angeles")
        val night = Instant.parse("2026-03-08T07:30:00Z").toEpochMilli()
        val ticks = sessionTicks(Session("night", night, night), night + 6 * hour, night + 3 * hour, zone)
        assertEquals("23:30", ticks.single { it.kind == TickKind.START }.text)
        assertEquals("03:30 +1", ticks.single { it.kind == TickKind.NOW }.text)
        assertEquals("06:30 +1", ticks.single { it.kind == TickKind.END }.text)
        assertFalse(ticks.any { it.text.startsWith("02:") })
        assertEquals("01:45 +1", sessionTimeLabel(night + 135 * minute, night, zone))
        assertEquals("03:00 +1", sessionTimeLabel(night + 150 * minute, night, zone))
    }

    @Test fun scrubCoordinatesRoundTripAndClampBeyondBothEdges() {
        for (time in listOf(start, start + 3 * hour, start + 253 * minute, end)) {
            val x = chartX(time, start, end, 902f)
            assertEquals(time.toDouble(), sessionTimeAt(x, 902f, start, end).toDouble(), 2.0)
        }
        assertEquals(start, sessionTimeAt(-50f, 902f, start, end))
        assertEquals(end, sessionTimeAt(1024f, 902f, start, end))
        assertEquals(start, sessionTimeAt(40f, 0f, start, end))
        assertEquals(start, sessionTimeAt(40f, 200f, start, start))
    }

    @Test fun scrubInterpolatesAcrossIrregularSamplesWithoutExtrapolation() {
        val points = listOf(start to 0.0, start + 5 * minute to 1.0, end to 0.25)
        assertEquals(0.0, levelAt(points, start)!!, 0.0)
        assertEquals(0.6, levelAt(points, start + 3 * minute)!!, 1e-9)
        assertEquals(1.0, levelAt(points, start + 5 * minute)!!, 0.0)
        assertEquals(0.25, levelAt(points, end)!!, 0.0)
        assertNull(levelAt(points, end + 1))
        assertNull(levelAt(points, start - 1))
        assertNull(levelAt(emptyList(), start))
    }

    @Test fun sameCursorPositionReportsCurvePercentageOrEstimatedAmountInItsOwnUnit() {
        val amounts = BodyLevelSeries("Example", "mL", listOf(start to 8.0, end to 0.0), 8.0)
        val line = ChartSeries(amounts.substance, Color.Red, amounts.normalizedPoints)
        val time = start + 5 * hour
        val effect = SessionCurve(line).readAt(time)!!
        val amount = SessionCurve(line, amounts).readAt(time)!!
        assertEquals(0.375, amount.level, 1e-9)
        assertEquals(effect.level, amount.level, 0.0)
        assertEquals("38% of peak", effect.value)
        assertEquals("3 mL", amount.value)
        assertNull(SessionCurve(line).readAt(end + 1))
    }

    @Test fun ticksOnlyOnMilestoneCrossingsInBothDirections() {
        val ticks = sessionTicks(session, end, start + 6 * hour, ZoneOffset.UTC)
        val tracker = MilestoneTracker(ticks, start)
        assertFalse(tracker.moveTo(start + 115 * minute, 100)) // Passed a clock guide only.
        assertTrue(tracker.moveTo(start + 2 * hour, 180)) // Land exactly on a note.
        assertFalse(tracker.moveTo(start + 2 * hour, 240))
        assertFalse(tracker.moveTo(start + 150 * minute, 320))
        assertTrue(tracker.moveTo(start + 190 * minute, 400)) // Crossed a dose between events.
        assertFalse(tracker.moveTo(start + 179 * minute, 411)) // Coalesce jitter.
        assertTrue(tracker.moveTo(start + 4 * hour, 540))
        assertTrue(tracker.moveTo(start + 7 * hour, 610)) // Now.
        assertTrue(tracker.moveTo(end, 700))
        assertTrue(tracker.moveTo(start + 5 * hour, 850)) // Back across now.
        assertTrue(tracker.moveTo(start, 1000)) // Fast sweep across several markers.
        assertFalse(tracker.moveTo(start + minute, 1120))
    }

    @Test fun tappingACrowdedMilestoneMakesItsTimestampVisibleWithoutMovingItsTick() {
        val note = SessionNote(sessionId = "example", timestampMs = start + 6 * minute)
        val ticks = sessionTicks(session.copy(notes = listOf(note)), end, end + hour, ZoneOffset.UTC)
        fun visible(row: List<SessionTick>): List<SessionTick> =
            timeLabelOffsets(row, List(row.size) { 42 }, start, end, 320, 8).keys.map(row::get)
        val hit = nearestMilestone(ticks, start, end, 320f, 4f, 24f)!!
        assertEquals(note.timestampMs, hit.timeMs)
        assertFalse(hit in visible(ticks))
        assertTrue(hit in visible(listOf(hit) + (ticks - hit)))
        assertEquals(4f, chartX(hit.timeMs, start, end, 320f))
        assertNull(nearestMilestone(ticks, start, end, 320f, 250f, 24f))
    }
}
