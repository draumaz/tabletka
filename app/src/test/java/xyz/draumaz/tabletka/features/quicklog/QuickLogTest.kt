package xyz.draumaz.tabletka.features.quicklog

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.domain.*

class QuickLogTest {
    private val caffeine = SubstanceSummary(
        2, "caffeine", "Caffeine", "Caffeine", "caffeine", "P2", SubstanceCategory.STIMULANT,
        null, "dual_use", "otc", false, false, null, RouteOfAdministration.ORAL, 100.0, listOf("Coffee"),
    )
    private val products = List(7) { id ->
        CombinationProduct(id, "combo$id", "Combo $id", "Blend $id", "tab", RouteOfAdministration.ORAL,
            null, listOf("Example $id"), emptyList())
    }

    @Test fun keepTextDuringTypingWithoutReusingAnEarlierAmount() {
        val dose = StagedDose(substance = "Example")
        val cleared = dose.copy(amountText = "")
        assertNull(cleared.amount)
        assertFalse(cleared.validAmount)
        assertTrue(cleared.copy(isUnknown = true).validAmount)
        assertFalse(cleared.copy(isUnknown = true).copy(isUnknown = false).validAmount)
        val decimal = cleared.copy(amountText = "0.")
        assertEquals("0.", decimal.amountText)
        assertTrue(decimal.validAmount)
        val entered = decimal.copy(amountText = "0.050")
        assertEquals("0.050", entered.copy(notes = "test").amountText)
        assertEquals(0.05, entered.amount!!, 0.0)
    }

    @Test fun noGroupingOrRoundingInAnEditableAmount() {
        for (number in listOf(0.0, 0.0000001, 1.23456789, 1024.56, 1e10)) {
            assertEquals(number, parseDraftAmount(number.editableAmount())!!, 0.0)
        }
        assertEquals("1000", 1000.0.editableAmount())
        assertEquals("0.0000001", 1e-7.editableAmount())
        assertEquals(1.25, parseDraftAmount("1,25", decimal = ',')!!, 0.0)
        assertEquals(1.25, parseDraftAmount("1.25", decimal = ',')!!, 0.0)
        for (text in listOf(".", "-1", "1.2.3", "NaN", "1e6", "Infinity", "0x1", "4".repeat(320))) {
            assertNull(text, parseDraftAmount(text))
        }
    }

    @Test fun stepsUseTheLatestTypedValueAndKeepCleanDecimals() {
        val dose = StagedDose(substance = "Example", amountText = "0.20")
        assertEquals("0.3", dose.stepped(true).amountText)
        assertEquals("0", dose.stepped(false).stepped(false).stepped(false).amountText)
        assertNull(dose.copy(amountText = ".").stepped(true).amount)
    }

    @Test fun allItemsInOneSaveKeepTheChosenTimeAndOriginalIdentity() {
        val batch = listOf(
            StagedDose(substance = "Example", displayName = "My label", amountText = "0.050"),
            StagedDose(substance = "Another", amountText = "", isUnknown = true),
        )
        val entries = entriesForSave(batch, EntryTime.Exact(123_000L), 2_000_000L, "trial, second", null)!!
        assertEquals(listOf(123_000L, 123_000L), entries.map { it.timestampMs })
        assertEquals("Example", entries[0].substance)
        assertEquals("My label", entries[0].displayTitle)
        assertEquals(0.05, entries[0].amount, 0.0)
        assertTrue(entries[1].isUnknownDose)
        assertEquals(listOf("trial", "second"), entries[1].tags)
        val relative = entriesForSave(batch, EntryTime.Relative(30), 2_000_000L, "", null)!!
        assertEquals(listOf(200_000L, 200_000L), relative.map { it.timestampMs })
    }

    @Test fun incompleteAmountPreventsPartialBatchSave() {
        val batch = listOf(StagedDose(substance = "First"), StagedDose(substance = "Second", amountText = "."))
        assertNull(entriesForSave(batch, EntryTime.Relative(0), 2_000_000L, "", null))
    }

    @Test fun letterSearchKeepsAliasRankingAndRespectsLibraryMode() {
        val prefix = caffeine.copy(id = 3, displayName = "Coffee beans", isApprovedMedicine = true, aliases = emptyList())
        val items = listOf(prefix, caffeine)
        assertEquals(listOf(caffeine, prefix), quickMatches("COFFEE", items, LibraryMode.STANDARD, products).substances)
        assertEquals(listOf(prefix), quickMatches("coffee", items, LibraryMode.MEDICAL, products).substances)
        assertTrue(quickMatches("e", items, LibraryMode.STANDARD, products).combinations.isEmpty())
    }

    @Test fun routinesStayHiddenUntilTheirNameMatches() {
        val first = DailyDoseItem(substance = "Example A", amount = 1.0, routineName = "Morning")
        val second = DailyDoseItem(substance = "Example B", amount = 2.0, routineName = "Morning")
        val evening = DailyDoseItem(substance = "Example C", amount = 1.0, routineName = "Evening")
        fun search(term: String) = quickMatches(term, listOf(caffeine), LibraryMode.STANDARD, products,
            listOf(first, evening, second))
        assertEquals(QuickMatches(""), search("  "))
        assertEquals(listOf("Morning" to listOf(first, second)), search("MORN").routines)
        assertTrue(search("Caffeine").routines.isEmpty())
        assertEquals(listOf(caffeine), search("Caffeine").substances)
    }

    @Test fun shortListsAndNoMatchesUseTheCurrentTerm() {
        val items = List(15) { caffeine.copy(id = it.toLong()) }
        assertEquals(10, quickMatches("caf", items, LibraryMode.STANDARD, products).substances.size)
        assertEquals(products.take(5), quickMatches("EX", items, LibraryMode.STANDARD, products).combinations)
        assertEquals(QuickMatches("unlisted"), quickMatches("unlisted", items, LibraryMode.STANDARD, products))
        assertEquals(QuickMatches(""), quickMatches("  ", items, LibraryMode.STANDARD, products))
    }
}
