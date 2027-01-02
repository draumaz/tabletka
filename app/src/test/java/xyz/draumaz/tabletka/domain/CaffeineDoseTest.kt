package xyz.draumaz.tabletka.domain

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.features.quicklog.asNewDraft
import xyz.draumaz.tabletka.features.quicklog.recentDoses
import java.util.UUID

class CaffeineDoseTest {
    private val id = UUID.randomUUID().toString()
    private val time = 1_789_000_000_000L

    @Test fun keepsTheMealTimeAndProductWithoutConsumingInventory() {
        val entry = caffeineDose(id, "Cold brew", 87.5, time, true)!!
        assertEquals("Caffeine", entry.substance)
        assertEquals(87.5, entry.amount, 0.0)
        assertEquals("mg", entry.unit)
        assertEquals(RouteOfAdministration.ORAL, entry.route)
        assertEquals(time, entry.timestampMs)
        assertEquals("Cold brew", entry.productName)
        assertEquals(listOf("Sustenance"), entry.tags)
        assertTrue(entry.isApproximate)
        assertTrue(entry.isExcludedFromInventory)
    }

    @Test fun importedDrinksAreCaffeineInTheJournalAndQuickLog() {
        val dose = caffeineDose(id, "Example Citrus Drink", 120.0, time, false)!!
        assertEquals("Caffeine", dose.substance)
        assertEquals("Caffeine", dose.displayTitle)
        assertEquals("Example Citrus Drink", dose.productName)
        assertNull(dose.doseProduct)
        assertNull(dose.asNewDraft().productName)
        assertEquals("Caffeine", dose.asNewDraft().substance)
        val other = dose.copy(productName = "Espresso", timestampMs = time - 1000)
        assertEquals(listOf(dose), recentDoses(listOf(dose, other), time))
        assertEquals("Espresso", other.copy(tags = emptyList()).displayTitle)
        assertEquals("Espresso", other.copy(substance = "Other").displayTitle)
    }

    @Test fun repeatDeliveryUsesTheSameKeyButASecondFoodLogDoesNot() {
        val initial = caffeineDose(id, "Tea", 45.0, time, false)!!
        assertNotEquals(id, initial.id)
        assertEquals(initial.id, caffeineDose(id, "Tea", 50.0, time, true)!!.id)
        assertNotEquals(initial.id, caffeineDose(UUID.randomUUID().toString(), "Tea", 45.0, time, false)!!.id)
    }

    @Test fun rejectsInvalidRequests() {
        for (mg in listOf(0.0, -2.0, Double.NaN, Double.POSITIVE_INFINITY, 10001.0)) {
            assertNull(caffeineDose(id, "Tea", mg, time, true))
        }
        assertNull(caffeineDose(id, " ", 50.0, time, false))
        assertNull(caffeineDose(id, "a".repeat(121), 50.0, time, false))
        assertNull(caffeineDose("", "Tea", 50.0, time, false))
        assertNull(caffeineDose(id, "Tea", 50.0, 0, false))
    }
}
