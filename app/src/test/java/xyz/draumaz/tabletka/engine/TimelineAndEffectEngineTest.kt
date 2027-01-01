package xyz.draumaz.tabletka.engine

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.domain.DurationProfile
import xyz.draumaz.tabletka.domain.DurationRange
import xyz.draumaz.tabletka.domain.SubstanceCategory

class TimelineAndEffectEngineTest {
    @Test fun effectCurveIncludesActualFirstIntakeBetweenRegularSamples() {
        val duration = DurationProfile(total = DurationRange(120.0, 150.0))
        val shape = TimelineCurveEngine.shapeParams(duration, SubstanceCategory.STIMULANT)
        val first = 13 * 60_000L
        val points = TimelineCurveEngine.sampleCombinedCurve(
            listOf(TimelineCurveEngine.DoseCurveInput(first, first, 0.7, shape)), 0L, 3_600_000L, steps = 5,
        )
        assertEquals(0.0, points.single { it.timestampMs == first }.value, 0.0)
        assertTrue(points.all { it.timestampMs >= first || it.value == 0.0 })
        assertTrue(points.any { it.timestampMs > first && it.value > 0 })
    }

    @Test fun hillRedoseEquivalenceAndShapeBounds() {
        // 4 x 20 mg == 1 x 80 mg
        val split = TimelineCurveEngine.hillSuperpose(0.25 + 0.25 + 0.25 + 0.25)
        val single = TimelineCurveEngine.hillSuperpose(1.0)
        assertEquals(single, split, 1e-9)

        val dur = DurationProfile(
            onset = DurationRange(15.0, 30.0),
            comeup = DurationRange(30.0, 45.0),
            peak = DurationRange(90.0, 120.0),
            offset = DurationRange(120.0, 180.0),
        )
        val params = TimelineCurveEngine.shapeParams(dur, SubstanceCategory.STIMULANT)
        assertTrue(TimelineCurveEngine.evaluateShape(0.0, params) == 0.0)
        assertTrue(TimelineCurveEngine.evaluateShape(params.crestTime, params) > 0.85)
    }

    @Test fun monotoneCubicInterpolationHitsEndpoints() {
        val pts = listOf(0.0 to 0.0, 30.0 to 0.4, 90.0 to 1.0, 180.0 to 0.2)
        assertEquals(0.0, TimelineCurveEngine.interpolateMonotoneCubic(pts, 0.0), 1e-6)
        assertEquals(1.0, TimelineCurveEngine.interpolateMonotoneCubic(pts, 90.0), 1e-6)
        val mid = TimelineCurveEngine.interpolateMonotoneCubic(pts, 60.0)
        assertTrue(mid in 0.4..1.0)
    }

    @Test fun effectEngineBandsOrderedAndRespiratorySynergyTriggers() {
        val t0 = 0L
        val opioid = EffectEngine.buildDrugInput("Morphine", SubstanceCategory.OPIOID, t0, 30.0, 180.0, 60.0, 0.30, 20.0)
        val benzo = EffectEngine.buildDrugInput("Alprazolam", SubstanceCategory.BENZODIAZEPINE, t0, 2.0, 672.0, 90.0, 0.90, 1.0)
        val pts = EffectEngine.simulate(listOf(opioid, benzo), t0, t0 + 8L * 3_600_000L, stepMinutes = 30.0)
        assertTrue(pts.any { it.isRespHazard })

        val bands = EffectEngine.simulateWithBands(listOf(opioid), t0, t0 + 6L * 3_600_000L, stepMinutes = 60.0)
        assertTrue(bands.isNotEmpty())
        for (b in bands) {
            assertTrue(b.moodP10 <= b.moodMedian + 1e-9 && b.moodMedian <= b.moodP90 + 1e-9)
            assertTrue(b.bodyP10 <= b.bodyMedian + 1e-9 && b.bodyMedian <= b.bodyP90 + 1e-9)
        }
    }

    @Test fun sleepHorizonDelaysWithEveningCaffeine() {
        val dayStart = 0L
        val base = EffectEngine.simulate(emptyList(), dayStart, dayStart + 36L * 3_600_000L, stepMinutes = 30.0)
        val caff = EffectEngine.buildDrugInput("Caffeine", SubstanceCategory.STIMULANT, 17L * 3_600_000L, 250.0, 300.0, 45.0, 0.99, 150.0)
        val withCaff = EffectEngine.simulate(listOf(caff), dayStart, dayStart + 36L * 3_600_000L, stepMinutes = 30.0)
        val onsetBase = EffectEngine.estimateSleepOnsetMs(base, 7.0, 23.0, dayStart)
        val onsetCaff = EffectEngine.estimateSleepOnsetMs(withCaff, 7.0, 23.0, dayStart)
        assertNotNull(onsetBase)
        assertTrue(onsetCaff == null || onsetCaff >= onsetBase!!)
    }
}
