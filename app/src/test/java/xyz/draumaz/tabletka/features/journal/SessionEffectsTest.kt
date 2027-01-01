package xyz.draumaz.tabletka.features.journal

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.EffectEngine
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.roundToInt

class SessionEffectsTest {
    private val minute = 60_000L
    private val start = 1_785_000_023_456L
    private val end = start + 8 * 60 * minute
    private val dose = DoseEntry(substance = "Caffeine", amount = 80.0, timestampMs = start)
    private val input = EffectEngine.buildDrugInput(
        dose.substance, SubstanceCategory.STIMULANT, start, dose.amount, 300.0, 75.0, 0.75, null,
    )

    private fun effects(
        doses: List<DoseEntry> = listOf(dose),
        customUnits: List<CustomUnitPreset> = emptyList(),
    ) = SessionEffects(
        Session(startDateMs = start, lastDoseDateMs = start, doses = doses), end, 70.0, customUnits,
        categoryFor = { SubstanceCategory.STIMULANT }, halfLifeFor = { 300.0 },
    )

    private fun SessionEffects.read(timeMs: Long?) = cursorAt(timeMs, ZoneOffset.UTC).reading

    @Test fun allFourReadingsFollowOneInstantAndClearRestoresSessionExtremes() {
        val effects = effects()
        val samples = EffectEngine.simulate(listOf(input), start, end)
        val body = samples.maxBy { it.bodyPct }
        val peaks = EffectReading(
            samples.maxBy { abs(it.mood) }.moodWord, samples.maxBy { abs(it.focus) }.focusWord,
            "${body.bodyWord} (${body.bodyPct.toInt()}%)", "+${samples.maxOf { it.deltaHr }.roundToInt()} bpm",
        )
        assertEquals(peaks, effects.read(null))
        assertEquals(EffectReading("Baseline", "Baseline", "Calm (0%)", "0 bpm"), effects.read(start))
        for (point in samples.drop(1)) {
            val expected = EffectReading(
                point.moodWord, point.focusWord, "${point.bodyWord} (${point.bodyPct.toInt()}%)",
                "+${point.deltaHr.roundToInt()} bpm",
            )
            assertEquals(expected, effects.read(point.timestampMs))
        }
        assertNotEquals(effects.read(start + minute), effects.read(start + 12 * minute))
        assertEquals(peaks, effects.read(null))
    }

    @Test fun timestampAndReadingStayTogetherAcrossMidnightAndOnClear() {
        val effects = effects()
        val later = effects.cursorAt(end, ZoneOffset.UTC)
        assertEquals(end, later.timeMs)
        assertEquals("01:20 +1", later.label)
        assertNotNull(later.reading)
        val cleared = effects.cursorAt(null, ZoneOffset.UTC)
        assertNull(cleared.timeMs)
        assertNull(cleared.label)
        assertNotNull(cleared.reading)
        assertEquals(later, effects.cursorAt(end, ZoneOffset.UTC))
    }

    @Test fun unknownLocalOrNonMassDosesCannotCreateSpuriousEffectReadings() {
        val excluded = listOf(
            dose.copy(isUnknownDose = true), dose.copy(unit = "mL"), dose.copy(unit = "tabs"),
            dose.copy(route = RouteOfAdministration.TOPICAL),
        )
        val noInputs = effects(excluded)
        assertNull(noInputs.read(null))
        assertNull(noInputs.read(start + minute))
        val mixed = effects(excluded + dose)
        assertEquals(excluded.size, mixed.excludedCount)
        assertEquals(effects().read(start + 45 * minute), mixed.read(start + 45 * minute))
    }

    @Test fun usesCustomUnitConversionsAtTheCursorAndInTheOverview() {
        val unit = CustomUnitPreset(substanceName = dose.substance, label = "piece", amountPerUnit = 40.0)
        val custom = effects(listOf(dose.copy(unit = "piece", amount = 2.0)), listOf(unit))
        assertEquals(0, custom.excludedCount)
        assertEquals(effects().read(null), custom.read(null))
        assertEquals(effects().read(start + 56 * minute), custom.read(start + 56 * minute))
    }
}
