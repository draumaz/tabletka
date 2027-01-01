package xyz.draumaz.tabletka.features.journal

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.design.ChartSeries
import xyz.draumaz.tabletka.design.chartX
import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.DosePhase
import xyz.draumaz.tabletka.domain.DurationProfile
import xyz.draumaz.tabletka.domain.DurationRange
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.domain.SessionNote
import xyz.draumaz.tabletka.domain.SubstanceCategory
import xyz.draumaz.tabletka.engine.BodyLevelSeries
import xyz.draumaz.tabletka.engine.PhaseWindow
import xyz.draumaz.tabletka.engine.SessionProjection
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

    @Test fun phaseSnapsUseExactStartsAndTickOnceOnApproachFromEitherDirection() {
        // At this width, 1 pixel corresponds to 1 minute. The peak coincides with a note.
        val peak = start + 2 * hour
        val phases = listOf(
            PhaseWindow(DosePhase.ONSET, start, start + 20 * minute),
            PhaseWindow(DosePhase.COME_UP, start + 20 * minute, peak),
            PhaseWindow(DosePhase.PEAK, peak, end),
        )
        val ticks = sessionTicks(session, end, start + 6 * hour, ZoneOffset.UTC, phases)
        assertEquals(TickKind.NOTE, ticks.single { it.timeMs == peak }.kind)
        val snap = PhaseSnapper(phases, start, end, 480f, 8f)
        val haptics = MilestoneTracker(ticks, start + hour)
        assertEquals(peak, snap.timeAt(114f))
        assertTrue(haptics.moveTo(snap.timeAt(114f), 100))
        assertEquals(peak, snap.timeAt(110f)) // Small reversal stays on the mark.
        assertFalse(haptics.moveTo(snap.timeAt(130f), 200))
        assertEquals(start + 133 * minute, snap.timeAt(133f))
        assertFalse(haptics.moveTo(snap.timeAt(133f), 300))
        assertEquals(start + 130 * minute, snap.timeAt(130f))
        assertTrue(haptics.moveTo(snap.timeAt(127f), 400))
        assertEquals(peak, snap.timeAt(127f))
        assertEquals(start + 20 * minute, snap.timeAt(25f))
        assertEquals(start, snap.timeAt(6f))
        assertEquals(start, snap.timeAt(-2f))
        assertEquals(end, snap.timeAt(510f))
    }

    @Test fun nearestPhaseWinsInClustersWhileOtherDosesAndAmountModeStayFree() {
        val phases = listOf(
            PhaseWindow(DosePhase.ONSET, start + 5 * minute, start + 7 * minute),
            PhaseWindow(DosePhase.COME_UP, start + 7 * minute, start + 8 * minute),
            PhaseWindow(DosePhase.PEAK, start + 8 * minute, end - minute),
            PhaseWindow(DosePhase.OFFSET, end - minute, end),
        )
        val snap = PhaseSnapper(phases, start, end, 480f, 8f)
        assertEquals(start, snap.timeAt(0f))
        assertEquals(phases[0].startMs, snap.timeAt(5.5f))
        assertEquals(phases[1].startMs, snap.timeAt(7.1f))
        assertEquals(phases[2].startMs, snap.timeAt(7.9f))
        assertEquals(phases[1].startMs, snap.timeAt(6.5f))
        assertEquals(start + 178 * minute, snap.timeAt(178f)) // Close to another intake.
        assertEquals(end - minute, snap.timeAt(477f))
        assertEquals(end, snap.timeAt(480f))
        val free = PhaseSnapper(emptyList(), start, end, 480f, 8f)
        assertEquals(start + 6 * minute, free.timeAt(6f))
        assertEquals(end - 3 * minute, free.timeAt(477f))
    }

    @Test fun onsetOfAnotherDoseWithinTheFirstMinuteStillHasItsOwnHapticTick() {
        val second = session.doses.last().copy(timestampMs = start + 30_000)
        val phases = listOf(PhaseWindow(DosePhase.ONSET, second.timestampMs, start + minute))
        val ticks = sessionTicks(session.copy(doses = listOf(session.doses.first(), second)),
            end, end + hour, ZoneOffset.UTC, phases)
        assertEquals(TickKind.DOSE, ticks.single { it.timeMs == second.timestampMs }.kind)
        val snap = PhaseSnapper(phases, start, end, 480f, 8f)
        val tracker = MilestoneTracker(ticks, start + minute)
        assertTrue(tracker.moveTo(snap.timeAt(5f), 200))
        assertFalse(tracker.moveTo(snap.timeAt(3f), 300))
    }

    @Test fun clockWakesAtNextMinuteOrNearestPhaseBoundaryAcrossSubstances() {
        val phases = listOf(
            PhaseWindow(DosePhase.PEAK, start, start + hour),
            PhaseWindow(DosePhase.ONSET, start + 12_345, start + 18_900),
            PhaseWindow(DosePhase.COME_UP, start + 18_900, start + 19_100),
        )
        assertEquals(12_345L, nextClockDelayMs(start, phases))
        assertEquals(6_555L, nextClockDelayMs(start + 12_345, phases))
        assertEquals(200L, nextClockDelayMs(start + 18_900, phases))
        assertEquals(40_900L, nextClockDelayMs(start + 19_100, phases))
        assertEquals(minute, nextClockDelayMs(start + hour, phases))
        assertEquals(1L, nextClockDelayMs(start - 1, emptyList()))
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

    @Test fun phaseTransitionsRemainReachableWithinTheSameMinuteAndShareCoincidentTicks() {
        val phases = listOf(
            PhaseWindow(DosePhase.ONSET, start, start + 15_000),
            PhaseWindow(DosePhase.COME_UP, start + 15_000, start + 30_000),
            PhaseWindow(DosePhase.PEAK, start + 30_000, start + 2 * hour),
            PhaseWindow(DosePhase.OFFSET, start + 2 * hour, start + 5 * hour),
            PhaseWindow(DosePhase.AFTERGLOW, start + 5 * hour, end),
        )
        val ticks = sessionTicks(session, end, end + hour, ZoneOffset.UTC, phases)
        assertEquals(TickKind.START, ticks.single { it.timeMs == start }.kind)
        assertEquals(TickKind.NOTE, ticks.single { it.timeMs == start + 2 * hour }.kind)
        assertEquals(3, ticks.count { it.kind == TickKind.PHASE })
        for (phase in phases) {
            val x = chartX(phase.startMs, start, end, 320f)
            assertEquals(phase.startMs, nearestMilestone(ticks, start, end, 320f, x, 24f)?.timeMs)
        }
        val tracker = MilestoneTracker(ticks, start)
        assertTrue(tracker.moveTo(start + 15_000, 100))
        assertFalse(tracker.moveTo(start + 17_000, 160))
        assertTrue(tracker.moveTo(start + 31_000, 220))
        assertTrue(tracker.moveTo(start + 29_000, 305))
    }

    @Test fun crowdedPhaseSymbolsKeepTheirHorizontalPositionAndMakeRoomVertically() {
        for ((height, diameter) in listOf(170f to 18f, 90f to 16f)) {
            for (y in listOf(6f, height / 2, height - 6f)) {
                val points = List(5) { i -> Offset(1.5f * i, y) }
                val markers = markerCenters(points, diameter, height)
                assertEquals(points.map { it.x }, markers.map { it.x })
                assertTrue(markers.all { it.y in 0f..height })
                assertTrue(markers.map { it.y }.sorted().zipWithNext().all { (a, b) -> b - a >= diameter })
            }
        }
        val spaced = listOf(Offset(0f, 3f), Offset(130f, 4f), Offset(150f, 155f))
        assertEquals(spaced, markerCenters(spaced, 18f, 170f))
    }

    @Test fun activeMarkersClearTheLiveDotsWithoutMovingToOtherTimes() {
        val now = listOf(Offset(50f, 34f), Offset(50f, 70f))
        val anchors = listOf(Offset(49f, 35f), Offset(52f, 72f), Offset(85f, 70f))
        val symbols = markerCenters(anchors, 16f, 104f, reserved = now)
        assertEquals(anchors.map { it.x }, symbols.map { it.x })
        assertEquals(anchors.last(), symbols.last())
        assertTrue(symbols.all { marker -> now.none { (marker - it).getDistance() < 16f } })
    }

    @Test fun activeMarkersUseTheSelectedIntakesUnitAndPhaseTimesEvenInAmountMode() {
        val first = session.doses.first().copy(unit = "mg")
        val later = first.copy(id = "latest", unit = "mL", timestampMs = start + hour)
        val projection = SessionProjection(session.copy(doses = listOf(first, later)),
            { SubstanceCategory.STIMULANT }, { 120.0 })
        val chart = SessionChart(end, listOf("mg", "mL").map { unit ->
            val sample = BodyLevelSeries(first.substance, unit, listOf(start to 0.0, end to 2.0), 2.0)
            SessionCurve(ChartSeries(first.substance, Color.Red, sample.normalizedPoints), sample)
        }, false)
        val latest = requireNotNull(chart.activeTrack(projection, later.id))
        assertSame(chart.curves.last().line, latest.line)
        assertSame(chart.curves.first().line, chart.activeTrack(projection, first.id)?.line)
        assertEquals(later.timestampMs, latest.phases.first().startMs)
        assertNull(chart.activeTrack(projection, "absent"))
        assertNull(chart.copy(curves = chart.curves.take(1)).activeTrack(projection, later.id))
    }

    @Test fun previewAndDetailCanFindTheLatestDoseBeyondTheThirdCurveAndAmongRepeats() {
        val entries = List(4) { index ->
            DoseEntry(substance = "Line $index", amount = 1.0, timestampMs = start + index * minute)
        }
        val repeat = entries.last().copy(id = "latest", timestampMs = start + hour)
        val projection = SessionProjection(
            session.copy(doses = entries + repeat), { SubstanceCategory.STIMULANT }, { 120.0 },
        )
        val curves = projection.series.map {
            SessionCurve(ChartSeries(it.name, Color.Red, listOf(start to 0.0, end to 0.0)), doses = it.doses)
        }
        val tracks = SessionChart(end, curves, false).phaseTracks()
        assertEquals(5, tracks.size)
        assertEquals(repeat, tracks.first().entry)
        assertSame(curves.last().line, tracks.first().line)
        val earlier = tracks.single { it.entry.id == entries.last().id }
        assertSame(earlier.line, tracks.first().line)
        assertNotEquals(earlier.phases.first().startMs, tracks.first().phases.first().startMs)
        assertTrue(SessionChart(end, curves.map { it.copy(doses = emptyList()) }, false).phaseTracks().isEmpty())
    }

    @Test fun nearbyIconsCanBeSelectedAtTheSameXAndHaveDistinctTimeLabels() {
        val entry = session.doses.first()
        val brief = DurationRange(0.25, 0.25)
        val profile = DurationProfile(brief, brief, DurationRange(5.0, 5.0), DurationRange(20.0, 20.0))
        val projection = SessionProjection(session, { SubstanceCategory.STIMULANT }, { 120.0 },
            mapOf(entry.id to profile))
        assertTrue(projection.showSeconds)
        val line = ChartSeries("First", Color.Red, listOf(start to 0.0, end to 0.0))
        val track = PhaseTrack(projection.series.first().doses.single(), line)
        val centers = markerCenters(track.anchors(start, end, 320f, 170f, 6f), 18f, 170f)
        assertEquals(start, track.hit(Offset(0f, centers[0].y), start, end, 320f, Density(1f)))
        assertEquals(start + 15_000L, track.hit(Offset(0f, centers[1].y), start, end, 320f, Density(1f)))
        assertNull(track.hit(Offset(10f, 10f), start, end, 320f, Density(1f)))
        assertEquals(DosePhase.COME_UP, track.at(start + 15_000L)?.phase)
        assertNull(track.at(track.phases.last().endMs))
        assertEquals("02:10:15", sessionTimeLabel(start + 15_000L, start, ZoneOffset.UTC, projection.showSeconds))
        val ticks = sessionTicks(session, end, end + hour, ZoneOffset.UTC, track.phases, projection.showSeconds)
        assertEquals("02:10:30", ticks.single { it.timeMs == start + 30_000L }.text)
    }
}
