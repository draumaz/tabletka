package xyz.draumaz.tabletka.domain

import org.junit.Assert.*
import org.junit.Test

class DoseQuantityAndPsidTest {
    @Test fun exactMassConversionsInMilligrams() {
        val grams = DoseQuantity.parse(0.08, "g")
        val mg = DoseQuantity.parse(80.0, "mg")
        val ug = DoseQuantity.parse(80_000.0, "µg")
        val greekMu = DoseQuantity.parse(80_000.0, "\u03bcg")
        val mcg = DoseQuantity.parse(80_000.0, "mcg")
        assertEquals(80.0, grams.toMilligrams()!!, 1e-6)
        assertEquals(80.0, mg.toMilligrams()!!, 1e-6)
        assertEquals(80.0, ug.toMilligrams()!!, 1e-6)
        assertEquals(80.0, greekMu.toMilligrams()!!, 1e-6)
        assertEquals(80.0, mcg.toMilligrams()!!, 1e-6)
        assertEquals(0.08, mg.convertTo("g")!!, 1e-6)
    }

    @Test fun qualifiedUnitsNeverCrossConvert() {
        val q = DoseQuantity.parse(10.0, "mg THC")
        assertTrue(q is DoseQuantity.Count)
        assertNull(q.convertTo("mg"))
        assertNull(q.toMilligrams())
        assertEquals("mg", DoseQuantity.basisMassUnit("mg THC"))
    }

    @Test fun alcoholDrinkAliasAndAbvMath() {
        val drink = DoseQuantity.parse(2.0, "drinks", "Alcohol")
        assertEquals(28_000.0, drink.toMilligrams()!!, 1e-3)
        val beerGrams = DoseQuantity.ethanolGrams(355.0, 5.0)
        assertEquals(14.0, beerGrams, 0.2)
    }

    @Test fun psidIso7064CheckCharacterAndUuidDeterminism() {
        val psid = Psid.generate("Caffeine")
        assertTrue(psid.startsWith("P1-"))
        assertTrue(Psid.isValid(psid))
        assertFalse(Psid.isValid(psid.dropLast(1) + if (psid.last() == '0') '1' else '0'))

        val u1 = Psid.deterministicUuid("MDMA")
        val u2 = Psid.deterministicUuid("mdma")
        assertEquals(u1, u2)
        assertEquals(4, u1.version())
    }

    @Test fun doseLadderClassificationAndXrExclusion() {
        val range = DoseRange(
            unit = "mg", threshold = 5.0,
            lightMin = 10.0, lightMax = 20.0,
            commonMin = 20.0, commonMax = 40.0,
            strongMin = 40.0, strongMax = 60.0,
            heavy = 60.0,
        )
        assertEquals(DoseLevel.SUB, range.classify(2.0, "mg"))
        assertEquals(DoseLevel.THRESHOLD, range.classify(5.0, "mg"))
        assertEquals(DoseLevel.LIGHT, range.classify(15.0, "mg"))
        assertEquals(DoseLevel.COMMON, range.classify(30.0, "mg"))
        assertEquals(DoseLevel.STRONG, range.classify(50.0, "mg"))
        assertEquals(DoseLevel.HEAVY, range.classify(65.0, "mg"))
        // XR formulation excluded from tier grading
        assertNull(range.classify(30.0, "mg", releaseForm = "XR"))
    }
}
