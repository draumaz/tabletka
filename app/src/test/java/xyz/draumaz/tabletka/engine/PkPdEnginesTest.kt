package xyz.draumaz.tabletka.engine

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.EsterPkProfile
import xyz.draumaz.tabletka.domain.ReleaseInput
import xyz.draumaz.tabletka.domain.ReleaseProfile
import xyz.draumaz.tabletka.domain.RouteOfAdministration
import xyz.draumaz.tabletka.domain.SubstanceCategory
import kotlin.math.abs

class PkPdEnginesTest {
    @Test fun bodyHistoryStepsAtEachIntakeAndPreservesCompatibleUnits() {
        val start = 1_800_000_000_000L
        val t = start + 23 * 60_000L
        val entry = DoseEntry("a", "Example", 1.0, "mg", timestampMs = start)
        val entries = listOf(
            entry,
            entry.copy(id = "b", amount = 0.001, unit = "g", timestampMs = t),
            entry.copy(id = "c", amount = 0.005, unit = "L", timestampMs = t),
            entry.copy(id = "d", amount = 1.0, unit = "mL", timestampMs = t),
            entry.copy(id = "e", amount = 2.0, unit = "capsule", timestampMs = t),
            entry.copy(id = "f", amount = 3.0, unit = "tabs", timestampMs = t),
            entry.copy(id = "g", amount = 5.0, unit = "mg", isUnknownDose = true),
        )
        val lines = BodyLevelsEngine.sampleHistory(entries, start, start + 6 * 3_600_000L,
            { SubstanceCategory.STIMULANT }, { 180.0 }, targetPoints = 12).associateBy { it.unit }
        assertEquals(setOf("mg", "mL", "caps", "tabs"), lines.keys)
        val mass = lines.getValue("mg").points.toMap()
        assertEquals(1.0, mass.getValue(start), 1e-9)
        assertEquals(1.0, mass.getValue(t) - mass.getValue(t - 1), 1e-6)
        assertEquals(6.0, lines.getValue("mL").peakAmount, 1e-9)
        assertEquals(2.0, lines.getValue("caps").peakAmount, 1e-9)
        assertEquals(3.0, lines.getValue("tabs").peakAmount, 1e-9)
        for (line in lines.values) {
            assertTrue(line.points.zipWithNext().all { (left, right) -> left.first < right.first })
            if (line.unit != "mg") assertEquals(0.0, line.points.toMap().getValue(t - 1), 0.0)
        }
    }

    @Test fun activeCardOpensTheLatestContributingSessionByDoseId() {
        val now = 1_800_000_000_000L
        val recent = DoseEntry("active", "Example", 1.0, timestampMs = now - 10 * 60_000L, sessionId = "current")
        val entries = listOf(
            recent.copy(id = "prior", substance = "Other", timestampMs = now - 90 * 60_000L, sessionId = "earlier"),
            recent.copy(id = "unknown", isUnknownDose = true, sessionId = "unmodeled"),
            recent,
            recent.copy(id = "future", timestampMs = now + 60_000L, sessionId = "future"),
        )
        val sessions = SessionClustering.cluster(entries, { 240.0 })
        val active = BodyLevelsEngine.activeNow(entries, now, 70.0, { SubstanceCategory.STIMULANT }, { 240.0 })
        assertEquals(2, active.size)
        assertEquals("current", BodyLevelsEngine.activeSessionId(active, sessions))
        assertEquals("current", BodyLevelsEngine.activeSessionId(active.reversed(), sessions))
        assertNull(BodyLevelsEngine.activeSessionId(emptyList(), sessions))
        assertNull(BodyLevelsEngine.activeSessionId(active, emptyList()))
    }

    @Test fun batemanLhopitalAndEstimateKaRoundTrip() {
        val ke = PkModel.eliminationRate(300.0)
        // L'Hôpital limit at ka == ke
        val lim = PkModel.concentration(100.0, ke, ke)
        val near = PkModel.concentration(100.0, ke, ke + 1e-6)
        assertEquals(lim, near, 1e-4)

        val targetTmax = 60.0
        val estKa = PkModel.estimateKa(targetTmax, ke)
        assertEquals(targetTmax, PkModel.tmax(ke, estKa), 0.5)
    }

    @Test fun fractionInBodyIsMonotonicAndBounded() {
        val ke = PkModel.eliminationRate(240.0)
        var prev = 1.0
        for (t in 0..1440 step 60) {
            val f = PkModel.fractionInBody(t.toDouble(), ke)
            assertTrue(f in 0.0..1.0)
            assertTrue(f <= prev + 1e-9)
            prev = f
        }
        assertTrue(prev < 0.03)
    }

    @Test fun zeroOrderAlcoholCourseSupportsSippingAndClearanceBand() {
        val ka = PkModel.estimateKa(45.0, 0.003)
        val vmax = PkModel.scaledVmaxMgPerMin(125.0, 70.0)
        val course = PkModel.ZeroOrderCourse(
            listOf(PkModel.ZeroOrderDose(0.0, 60.0, 28_000.0 * 0.85)),
            ka, vmax,
        )
        val peak = course.inBodyMg(60.0)
        assertTrue("Expected significant alcohol mass at 60m, got $peak", peak > 10_000.0)
        val clear = course.clearanceTimeMin()
        assertTrue(course.circulatingMg(clear + 5.0) < 5.0)
        val (fast, med, slow) = PkModel.alcoholClearanceBand(
            listOf(PkModel.ZeroOrderDose(0.0, 0.0, 28_000.0 * 0.85)), ka, vmax,
        )
        assertTrue("Expected fast ($fast) < med ($med) < slow ($slow)", fast < med && med < slow)
    }

    @Test fun depotEsterSuperpositionIncreasesOnRepeatDoses() {
        val ev = EsterPkProfile("ev", "estradiol", "Estradiol Valerate", RouteOfAdministration.INTRAMUSCULAR, "pg/mL", "pmol/L", 3.671, 593.0, 0.238, 0.562, 4.92, 5, "test")
        val single = PkModel.depotConcentration(5.0, 4.0, ev)
        val multi = PkModel.depotCourseConcentration(
            10 * 86_400_000L,
            listOf(Triple(0L, 4.0, ev), Triple(5 * 86_400_000L, 4.0, ev)),
        )
        assertTrue(single > 50.0)
        assertTrue(multi > single)
    }

    @Test fun erDoseKineticsFindsValidPeak() {
        val concerta = ReleaseProfile(
            "Concerta", "Methylphenidate", "XR", 210.0,
            listOf(ReleaseInput(0.22, 0.0, "first_order", 0.025), ReleaseInput(0.78, 60.0, "zero_order", 600.0)),
        )
        val (tPeak, vPeak) = DoseKinetics.peak(concerta)
        assertTrue(tPeak in 30.0..700.0)
        assertTrue(vPeak > 0.0)
        assertTrue(abs(DoseKinetics.normalizedLevel(tPeak, concerta) - 1.0) < 0.02)
    }

    @Test fun pdModelLeakyStepAndRecoveryBisection() {
        val s1 = PdModel.stepShift(0.0, 1440.0, 3.5 * 1440.0, 2.5, 1.0)
        assertTrue(s1 > 0.5)
        val decayMin = PdModel.shiftDecayMinutes(listOf(s1 to 3.5 * 1440.0), targetShift = 1.10)
        assertTrue(decayMin > 1440.0)
        assertEquals(1.0, PdModel.gaddumOccupancy(listOf(1.0, 0.2)), 1e-6)
    }
}
