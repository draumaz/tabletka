package xyz.draumaz.tabletka.engine

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.domain.SubstanceCategory

class SessionTimelineTest {
    private val minute = 60_000L
    private val start = 1_785_000_023_456L
    private val end = start + 8 * 60 * minute
    private val first = EffectEngine.buildDrugInput(
        "Caffeine", SubstanceCategory.STIMULANT, start, 80.0, 300.0, 75.0, 0.75, null,
    )
    private val later = first.copy(timestampMs = start + 173 * minute, amountMg = 30.0)

    @Test fun matchesExistingSimulationAtEveryCheckpointWithProfileWeight() {
        val doses = listOf(first, later)
        val timeline = EffectEngine.SessionTimeline(doses, start, end, 93.5)
        val original = EffectEngine.simulate(doses, start, end, 93.5)
        assertEquals(original, timeline.samples)
        for (point in original) assertEquals(point, timeline.at(point.timestampMs))
    }

    @Test fun partialStepUsesExactTimeAndEarlierHistoryInEitherDirection() {
        val timeline = EffectEngine.SessionTimeline(listOf(first), start, end)
        val firstStep = timeline.at(start + 7 * minute)
        assertEquals(EffectEngine.simulate(listOf(first), start, end, stepMinutes = 7.0)[1], firstStep)
        val cursor = start + 83 * minute + 417
        val forward = timeline.at(cursor)
        assertEquals(cursor, forward.timestampMs)
        assertNotEquals(timeline.at(cursor + minute).deltaHr, forward.deltaHr, 1e-6)
        timeline.at(end - minute)
        timeline.at(start + minute)
        assertEquals(forward, timeline.at(cursor))
        assertEquals(firstStep, timeline.at(firstStep.timestampMs))
    }

    @Test fun aLaterDoseBetweenCheckpointsDoesNotLeakIntoEarlierReadings() {
        val withLater = EffectEngine.SessionTimeline(listOf(first, later), start, end)
        val onlyFirst = EffectEngine.SessionTimeline(listOf(first), start, end)
        val t = later.timestampMs
        for (time in listOf(t - minute, t - 1, t)) {
            assertEquals(onlyFirst.at(time), withLater.at(time))
        }
        val after = t + 3 * minute
        assertTrue(withLater.at(after).bodyPct > onlyFirst.at(after).bodyPct)
        assertEquals(onlyFirst.at(t), withLater.at(t))
    }

    @Test fun includesPartialTailAndClampsBothChartEdges() {
        val finish = end + 13 * minute
        val timeline = EffectEngine.SessionTimeline(listOf(first), start, finish)
        assertEquals(start, timeline.at(start - 1).timestampMs)
        assertEquals(finish, timeline.samples.last().timestampMs)
        assertEquals(timeline.samples.last(), timeline.at(finish + 1))
        val longer = EffectEngine.SessionTimeline(listOf(first), start, end + 30 * minute)
        assertEquals(longer.at(finish), timeline.at(finish))
        assertNotEquals(timeline.at(end).bodyPct, timeline.at(finish).bodyPct, 1e-6)
    }

    @Test fun longSessionsCoverTheWholeGraphWithoutUnboundedHistory() {
        val finish = start + 20 * 24 * 60 * minute + 73
        val timeline = EffectEngine.SessionTimeline(listOf(first), start, finish)
        assertTrue(timeline.samples.size <= 601)
        assertEquals(finish, timeline.samples.last().timestampMs)
        assertEquals(finish - 1, timeline.at(finish - 1).timestampMs)
    }
}
