package xyz.draumaz.tabletka.engine

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.DosePhase
import xyz.draumaz.tabletka.domain.DurationProfile
import xyz.draumaz.tabletka.domain.DurationRange
import xyz.draumaz.tabletka.domain.PhaseResolver
import xyz.draumaz.tabletka.domain.RouteOfAdministration
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.domain.SubstanceCategory
import xyz.draumaz.tabletka.domain.TimelineCurveMode
import kotlin.math.ceil

class SessionProjectionTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val start = 1_799_998_812_345L
    private val first = DoseEntry(substance = "Earlier", timestampMs = start, amount = 40.0)
    private val later = DoseEntry(substance = "Later", timestampMs = start + 3 * hour, amount = 20.0)

    private val profile = DurationProfile(
        onset = DurationRange(5.0, 10.0), comeup = DurationRange(10.0, 20.0),
        peak = DurationRange(30.0, 60.0), offset = DurationRange(20.0, 40.0),
        afterglow = DurationRange(80.0, 100.0),
    )

    private fun profiled(doses: List<DoseEntry>, profiles: Map<String, DurationProfile>) = SessionProjection(
        Session(startDateMs = start, lastDoseDateMs = doses.maxOf { it.effectiveEndMs }, doses = doses),
        { SubstanceCategory.STIMULANT }, { 300.0 }, profiles,
    )

    @Test fun fivePhaseStartsUseTheSameProfileAsTheCurveAndIncludeTheAftereffectsWindow() {
        val p = profiled(listOf(first), mapOf(first.id to profile))
        val line = p.series.single()
        val dose = line.doses.single()
        val bounds = profile.phaseBoundaries
        assertEquals(listOf("Onset", "Come-up", "Peak", "Offset", "Aftereffects"), dose.phases.map { it.phase.label })
        assertEquals(listOf(0.0, 7.5, 22.5, 67.5, 97.5), dose.phases.map { (it.startMs - start) / 60_000.0 })
        for (phase in dose.phases) {
            assertEquals(phase.phase, PhaseResolver.phaseAt((phase.startMs - start) / 60_000.0, bounds))
        }
        assertEquals(TimelineCurveEngine.shapeParams(profile, line.category), dose.input.shape)
        assertEquals(start + (187.5 * minute).toLong(), p.effectEndMs)
        assertEquals(p.effectEndMs, dose.phases.last().endMs)
        for (steps in listOf(64, 160)) {
            val times = p.effectPoints(line, steps).map { it.timestampMs }
            assertTrue(times.containsAll(dose.phases.map { it.startMs }))
            assertTrue(times.zipWithNext().all { (a, b) -> a < b })
        }
    }

    @Test fun repeatedIntakesShareALineButKeepTheirOwnRouteTimings() {
        val repeat = first.copy(id = "repeat", timestampMs = start + hour, route = RouteOfAdministration.INHALATION)
        val other = profile.copy(onset = DurationRange(0.25, 0.25), afterglow = null)
        val p = profiled(listOf(first, repeat), mapOf(first.id to profile, repeat.id to other))
        val doses = p.series.single().doses
        assertEquals(2, doses.size)
        assertNotEquals(doses.first().input.shape, doses.last().input.shape)
        assertEquals(repeat.timestampMs, doses.last().phases.first().startMs)
        assertEquals(repeat.timestampMs + 15_000L, doses.last().phases[1].startMs)
        assertEquals(DosePhase.OFFSET, doses.last().phases.last().phase)
        assertEquals(doses.maxOf { it.effectEndMs }, p.effectEndMs)
    }

    @Test fun activeRowsUseTheirLatestEligibleIntakeEvenAcrossSessionsAndStopAtTheFinalBoundary() {
        val recent = first.copy(id = "repeat", timestampMs = start + hour, sessionId = "now",
            route = RouteOfAdministration.INHALATION)
        val earlier = first.copy(id = "other", substance = "Other", sessionId = "earlier")
        val entries = listOf(
            recent.copy(id = "local", timestampMs = start + 70 * minute, route = RouteOfAdministration.TOPICAL),
            recent.copy(id = "unknown", timestampMs = start + 74 * minute, isUnknownDose = true),
            recent.copy(id = "future", timestampMs = start + 100 * minute),
            recent, first, earlier,
        )
        val active = BodyLevelsEngine.activeNow(entries, start + 75 * minute, 70.0,
            { SubstanceCategory.STIMULANT }, { 300.0 })
        assertEquals(setOf(recent, earlier), active.map { it.lastDose }.toSet())
        assertEquals(recent, BodyLevelsEngine.latestActiveDose(active))
        val profiles = mapOf(recent.id to profile.copy(onset = DurationRange(0.25, 0.25)))
        val lines = profiled(entries, profiles).series.flatMap { it.doses }
        for (row in active) {
            val dose = row.lastDose
            val windows = DoseProjection(dose, profiles[dose.id], 300.0, SubstanceCategory.STIMULANT).phases
            assertEquals(lines.single { it.entry.id == dose.id }.phases, windows)
            assertNull(windows.phaseAt(dose.timestampMs - 1))
            for (window in windows) {
                assertEquals(window, windows.phaseAt(window.startMs))
                assertEquals(window, windows.phaseAt(window.endMs - 1))
            }
            assertNull(windows.phaseAt(windows.last().endMs))
        }
    }

    @Test fun noAftereffectsAreInventedForAnIncompleteOrAbsentProfile() {
        val onlyTotal = DurationProfile(total = DurationRange(70.0, 90.0))
        for (profiles in listOf(emptyMap(), mapOf(first.id to onlyTotal), mapOf(first.id to DurationProfile()))) {
            val phases = profiled(listOf(first), profiles).series.single().doses.single().phases
            assertEquals(listOf(DosePhase.ONSET, DosePhase.COME_UP, DosePhase.PEAK, DosePhase.OFFSET),
                phases.map { it.phase })
            assertTrue(phases.all { it.startMs < it.endMs })
            assertTrue(phases.zipWithNext().all { (a, b) -> a.endMs == b.startMs })
        }
    }

    @Test fun aSpreadOutIntakeUsesTheLastPartForTheFadeAndCapsAnUnusuallyLongTail() {
        val spread = first.copy(endTimeMs = start + hour)
        val long = profile.copy(afterglow = DurationRange(3_000.0, 7_000.0))
        val p = profiled(listOf(spread), mapOf(first.id to long))
        val phases = p.series.single().doses.single().phases
        assertEquals(start, phases.first().startMs)
        assertEquals(start + hour / 2 + (22.5 * minute).toLong(), phases[2].startMs)
        assertEquals(spread.effectiveEndMs + (97.5 * minute).toLong(), phases.last().startMs)
        assertEquals(spread.effectiveEndMs + 48 * hour, p.effectEndMs)
        assertEquals(p.effectEndMs, phases.last().endMs)
    }

    private fun plot(vararg doses: DoseEntry) = SessionProjection(
        Session(startDateMs = start, lastDoseDateMs = doses.maxOf { it.effectiveEndMs }, doses = doses.toList()),
        categoryFor = { SubstanceCategory.STIMULANT },
        halfLifeFor = { when (it) {
            first.substance -> 540.0
            later.substance -> 90.0
            else -> null
        } },
    )

    @Test fun earlierLongerLineSetsTheEndForTheWholeSession() {
        val p = plot(first, later)
        assertTrue(p.effectEndMs > later.timestampMs + 6 * hour)
        assertEquals(plot(first).effectEndMs, p.effectEndMs)
        assertEquals(plot(later, first).effectEndMs, p.effectEndMs)
        assertEquals(plot(first).amountEndMs, p.amountEndMs)
        for (line in p.series) {
            for (steps in listOf(64, 160)) {
                val points = p.effectPoints(line, steps)
                assertEquals(start, points.first().timestampMs)
                assertEquals(p.effectEndMs, points.last().timestampMs)
                assertTrue(points.last().value < 0.1)
                assertTrue(points.any { it.timestampMs == line.inputs.first().startMs })
            }
        }
    }

    @Test fun aLaterIntakeExtendsTheCurveFromTheEndOfConsumption() {
        val repeat = first.copy(timestampMs = start + 4 * hour, endTimeMs = start + 5 * hour + 17 * minute)
        val p = plot(first, repeat)
        val extent = TimelineCurveEngine.curveExtentMinutes(p.series.single().inputs.last().shape)
        assertEquals(repeat.effectiveEndMs + ceil(extent * minute).toLong(), p.effectEndMs)
        assertEquals(plot(first).effectEndMs + (repeat.effectiveEndMs - start), p.effectEndMs)
    }

    @Test fun shortCurveKeepsItsCrestOnAMultiDayAxisEvenInTheSmallPreview() {
        val p = SessionProjection(
            Session(startDateMs = start, lastDoseDateMs = later.timestampMs, doses = listOf(first, later)),
            categoryFor = { SubstanceCategory.STIMULANT },
            halfLifeFor = { if (it == first.substance) 1440.0 else 4.0 },
        )
        val brief = p.series.single { it.name == later.substance }
        val points = p.effectPoints(brief, 64)
        assertTrue(p.effectEndMs >= start + 24 * hour)
        assertTrue(points.all { it.timestampMs > later.timestampMs || it.value == 0.0 })
        assertEquals(1.0, points.maxOf { it.value }, 1e-6)
        assertEquals(p.effectEndMs, points.last().timestampMs)
    }

    @Test fun shortEffectsAreNotPaddedToAnArbitraryNumberOfHours() {
        val p = plot(later.copy(timestampMs = start))
        assertTrue(p.effectEndMs in (start + minute)..(start + 6 * hour))
        assertTrue(p.amountEndMs > p.effectEndMs)
    }

    @Test fun amountModeFollowsTheActiveThresholdAndCoversLaterReadingsInEitherMode() {
        val p = plot(first)
        val last = p.amountSeries().single().normalizedPoints.last()
        assertEquals(p.amountEndMs, last.first)
        assertEquals(BodyLevelsEngine.ACTIVE_FLOOR, last.second, 1e-6)
        assertEquals(TimelineCurveMode.EFFECT, p.initialMode(TimelineCurveMode.EFFECT, p.effectEndMs))
        assertEquals(TimelineCurveMode.BODY_AMOUNT, p.initialMode(TimelineCurveMode.EFFECT, p.effectEndMs + minute))
        assertEquals(TimelineCurveMode.BODY_AMOUNT, p.initialMode(TimelineCurveMode.BODY_AMOUNT, start))
        assertEquals(TimelineCurveMode.EFFECT, p.initialMode(TimelineCurveMode.EFFECT, p.amountEndMs + minute))
        val extended = p.effectPoints(p.series.single(), 160, p.amountEndMs)
        assertEquals(last.first, extended.last().timestampMs)
    }

    @Test fun unmodeledAmountsDoNotAddAnEmptyTail() {
        for (d in listOf(first.copy(isUnknownDose = true), first.copy(route = RouteOfAdministration.TOPICAL),
            first.copy(substance = "Unknown"))) {
            val p = plot(d)
            assertTrue(p.effectEndMs > start)
            assertEquals(p.effectEndMs, p.amountEndMs)
            assertTrue(p.amountSeries().isEmpty())
        }
    }
}
