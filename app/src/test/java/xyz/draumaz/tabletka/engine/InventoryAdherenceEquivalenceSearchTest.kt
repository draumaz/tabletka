package xyz.draumaz.tabletka.engine

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.domain.*
import java.util.Calendar
import java.util.TimeZone

class InventoryAdherenceEquivalenceSearchTest {
    @Test fun inventoryPureLedgerReplayAndUnitStrengthConversion() {
        val t0 = 1_700_000_000_000L
        val item = InventoryItem(
            substance = "Methylphenidate",
            unit = "tabs",
            trackingStartMs = t0,
            unitStrengthMg = 10.0,
            lowStockThreshold = 25.0,
            baselineQuantity = 30.0,
            restocks = listOf(ManualStockEvent(kind = StockEventKind.INITIAL, amount = 30.0, dateMs = t0, setsBaseline = true)),
        )
        val doses = List(6) { i ->
            DoseEntry(substance = "Methylphenidate", amount = 20.0, unit = "mg", timestampMs = t0 + (i + 1) * 86_400_000L)
        }
        val state = InventoryEngine.replay(item, doses, listOf(item), nowMs = t0 + 7 * 86_400_000L)
        // 6 doses x (20 mg / 10 mg/tab) = 12 tabs consumed -> 18 left
        assertEquals(18.0, state.currentQuantity, 1e-6)
        assertEquals(StockStatus.LOW, state.status)
        assertNotNull(state.estimatedDaysLeft)
    }

    @Test fun adherenceSummarizesDayAndSplitAtNoon() {
        val tz = TimeZone.getTimeZone("UTC")
        val cal = Calendar.getInstance(tz).apply { set(2026, Calendar.DECEMBER, 1, 4, 0, 0); set(Calendar.MILLISECOND, 0) }
        val dayStart = cal.timeInMillis
        val medAm = DailyDoseItem(substance = "Sertraline", amount = 50.0, reminderTimesMinutes = listOf(480), startDateMs = dayStart)
        val medPm = DailyDoseItem(substance = "Melatonin", amount = 1.0, reminderTimesMinutes = listOf(1320), startDateMs = dayStart)
        val doseAm = DoseEntry(substance = "Sertraline", amount = 50.0, timestampMs = dayStart + 4L * 3_600_000L)
        val summary = AdherenceEngine.summarizeDay(
            listOf(medAm, medPm), listOf(doseAm), dayStart, dayStart + 20L * 3_600_000L,
            boundaryHour = 4, splitAtNoon = true, timeZone = tz,
        )
        assertEquals(DayAdherenceState.PARTIAL, summary.state)
        assertEquals(DayAdherenceState.COMPLETE, summary.morningState)
        assertEquals(DayAdherenceState.MISSED, summary.eveningState)
    }

    @Test fun benzoOpioidEquivalenceAndSolutionMath() {
        val alp = BenzoEquivalent("Alprazolam", "alprazolam", 0.5, null, "6-12", null, true, "Ashton")
        assertEquals(20.0, EquivalenceEngine.toDiazepamMg(1.0, alp), 1e-6)

        val oxy = OpioidMmeEntry("Oxycodone", "oxycodone", 1.5, OpioidConvertibility.LINEAR, "CDC 2022")
        val lin = EquivalenceEngine.toOralMme(10.0, oxy) as EquivalenceEngine.OpioidConversion.Linear
        assertEquals(15.0, lin.mme, 1e-6)

        val meth = OpioidMmeEntry("Methadone", "methadone", null, OpioidConvertibility.NONLINEAR, "Non-linear")
        assertTrue(EquivalenceEngine.toOralMme(10.0, meth) is EquivalenceEngine.OpioidConversion.Refused)

        val conc = SolutionMath.concentrationMgPerMl(100.0, 50.0)
        assertEquals(2.0, conc, 1e-6)
        assertEquals(0.5, SolutionMath.doseVolumeMl(1.0, conc), 1e-6)
    }

    @Test fun searchCascadeAndFuzzyMatch() {
        val list = listOf(
            SubstanceSummary(1, "alprazolam", "Alprazolam", "Alprazolam", "alprazolam", "P1", SubstanceCategory.BENZODIAZEPINE, null, "dual_use", "rx", true, false, null, RouteOfAdministration.ORAL, 90.0, listOf("Xanax")),
            SubstanceSummary(2, "caffeine", "Caffeine", "Caffeine", "caffeine", "P2", SubstanceCategory.STIMULANT, null, "otc", "otc", false, false, null, RouteOfAdministration.ORAL, 100.0, listOf("Coffee")),
        )
        assertEquals("Alprazolam", SearchEngine.search("xanax", list).first().displayName)
        assertEquals("Caffeine", SearchEngine.search("cafiene", list).first().displayName) // fuzzy Levenshtein <= 2
        assertEquals(listOf("Alprazolam"), SearchEngine.search("", list, LibraryMode.MEDICAL).map { it.displayName })
    }
}
