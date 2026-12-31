package xyz.draumaz.tabletka.engine

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.domain.CypRole
import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.SubstanceCategory

class InteractionAndToleranceTest {
    private val db = InteractionDatabase(
        rules = listOf(
            InteractionRule("empathogen", "maoi", InteractionSeverity.DANGEROUS, "Severe serotonin toxicity"),
            InteractionRule("empathogen", "ssri", InteractionSeverity.CAUTION, "Blunts subjective effect"),
            InteractionRule("alcohol", "benzodiazepine", InteractionSeverity.UNSAFE, "Additive CNS depression", escalate = "alcohol_benzo"),
        ),
        overrides = listOf(
            PairOverride("caffeine", "l-theanine", "suppress", "Benign"),
            PairOverride("cocaine", "alcohol", "unsafe", "Cocaethylene formation", metabolite = "Cocaethylene"),
        ),
        substanceClasses = mapOf(
            "mdma" to setOf("empathogen"),
            "phenelzine" to setOf("maoi"),
            "sertraline" to setOf("ssri"),
            "alcohol" to setOf("alcohol"),
            "alprazolam" to setOf("benzodiazepine"),
            "caffeine" to setOf("stimulant"),
            "l-theanine" to setOf("supplement"),
            "cocaine" to setOf("stimulant"),
        ),
        categoryClasses = emptyMap(),
        cypRoles = listOf(
            CypRole("fluoxetine", "CYP2D6", "inhibitor", "strong", washoutHours = 168.0),
            CypRole("codeine", "CYP2D6", "substrate", "sensitive", fm = 0.15, isProdrugActivation = true),
        ),
    )

    @Test fun evidenceRankedInteractionPrecedence() {
        val maoiMdma = InteractionEngine.evaluatePairs(listOf("MDMA" to SubstanceCategory.EMPATHOGEN, "Phenelzine" to SubstanceCategory.MAOI), db)
        assertEquals(InteractionSeverity.DANGEROUS, maoiMdma.first().severity)

        val ssriMdma = InteractionEngine.evaluatePairs(listOf("MDMA" to SubstanceCategory.EMPATHOGEN, "Sertraline" to SubstanceCategory.SSRI), db)
        assertEquals(InteractionSeverity.CAUTION, ssriMdma.first().severity)

        val cokeAlc = InteractionEngine.evaluatePairs(listOf("Cocaine" to SubstanceCategory.STIMULANT, "Alcohol" to SubstanceCategory.DEPRESSANT), db)
        assertEquals("Cocaethylene", cokeAlc.first().metabolite)

        val suppressed = InteractionEngine.evaluatePairs(listOf("Caffeine" to SubstanceCategory.STIMULANT, "L-Theanine" to SubstanceCategory.SUPPLEMENT), db)
        assertTrue(suppressed.isEmpty())
    }

    @Test fun cypProdrugInhibitionDetectedAsEfficacyLoss() {
        val res = InteractionEngine.evaluatePairs(listOf("Fluoxetine" to SubstanceCategory.SSRI, "Codeine" to SubstanceCategory.OPIOID), db)
        val pk = res.firstOrNull { it.kind == "pk" }
        assertNotNull(pk)
        assertTrue(pk!!.isEfficacyLoss)
        assertEquals("CYP2D6", pk.pathway)
    }

    @Test fun alcoholBenzoEscalatesAtHighOverlapAndDose() {
        val res = InteractionEngine.evaluatePairs(
            listOf("Alcohol" to SubstanceCategory.DEPRESSANT, "Alprazolam" to SubstanceCategory.BENZODIAZEPINE),
            db,
            overlapFactorFor = { _, _ -> 0.8 to 0.9 },
            concurrent = true,
        )
        assertEquals(InteractionSeverity.DANGEROUS, res.first().severity)
    }

    @Test fun sessionClusteringEnforces24HourHardCapAndBackgroundMedRules() {
        val t0 = 1_700_000_000_000L
        val entries = listOf(
            DoseEntry(substance = "Caffeine", amount = 100.0, timestampMs = t0),
            DoseEntry(substance = "Caffeine", amount = 100.0, timestampMs = t0 + 2L * 3_600_000L),
            DoseEntry(substance = "Caffeine", amount = 100.0, timestampMs = t0 + 25L * 3_600_000L),
            DoseEntry(substance = "Sertraline", amount = 50.0, timestampMs = t0 + 1L * 3_600_000L, isBackgroundMed = true),
        )
        val sessions = SessionClustering.cluster(entries, { 240.0 })
        assertEquals(2, sessions.size)
        assertTrue(sessions.any { it.doses.size == 3 })
    }

    @Test fun toleranceReplayComputesPositiveShiftAndRecovery() {
        val now = 1_700_000_000_000L
        val doses = List(5) { i ->
            DoseEntry(substance = "Caffeine", amount = 200.0, timestampMs = now - (i + 1) * 86_400_000L)
        }
        val snaps = ToleranceEngine.replay(
            doses, now,
            { SubstanceCategory.STIMULANT },
            { 150.0 },
            { 300.0 },
        )
        assertTrue(snaps.isNotEmpty())
        val caf = snaps.first()
        assertTrue(caf.shift > 1.05)
        assertTrue(caf.shiftLow <= caf.shift && caf.shift <= caf.shiftHigh)
        val proj = ToleranceEngine.projectRecovery(caf, now, horizonDays = 14)
        assertTrue(proj.last().shift < proj.first().shift)
    }
}
