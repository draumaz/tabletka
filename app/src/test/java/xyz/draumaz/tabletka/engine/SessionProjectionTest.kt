package xyz.draumaz.tabletka.engine

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.domain.DoseEntry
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
