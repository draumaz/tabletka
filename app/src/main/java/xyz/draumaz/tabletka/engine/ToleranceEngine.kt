package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.DoseQuantity
import xyz.draumaz.tabletka.domain.SubstanceCategory
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

enum class ConfidenceTier(val uncertainty: Double, val label: String) {
    HIGH(0.15, "High"),
    MEDIUM(0.25, "Medium"),
    LOW(0.40, "Low"),
    UNVERIFIED(0.60, "Unverified"),
}

data class ReceptorClassSpec(
    val id: String,
    val displayName: String,
    val acuteMax: Double,
    val acuteTauHours: Double,
    val adaptMax: Double,
    val adaptTauDays: Double,
    val deepMax: Double = 0.0,
    val deepTauDays: Double = 180.0,
    val synthMax: Double = 0.0,
    val synthTauDays: Double = 14.0,
    val defaultVdLPerKg: Double = 3.5,
    val confidence: ConfidenceTier = ConfidenceTier.MEDIUM,
)

data class ToleranceContributor(
    val substance: String,
    val contribution: Double,
    val lastDoseMs: Long,
)

data class ToleranceSnapshot(
    val receptorClass: ReceptorClassSpec,
    val sAcute: Double,
    val sAdaptive: Double,
    val sDeep: Double,
    val sSynthesis: Double,
    val chronicExposure: Double,
    val shift: Double,
    val shiftLow: Double,
    val shiftHigh: Double,
    val recoveryHours: Double,
    val contributors: List<ToleranceContributor>,
) {
    /** Estimated fraction of baseline effect retained (0..1) = 1 / shift. */
    val sensitivityPct: Int get() = (100.0 / shift.coerceAtLeast(1.0)).toInt().coerceIn(5, 100)
    val tolerancePct: Int get() = (100 - sensitivityPct).coerceIn(0, 95)
}

data class ToleranceProjectionPoint(val timestampMs: Long, val shift: Double)

/**
 * Multi-layer receptor tolerance replay engine across 12 pharmacologic receptor families.
 */
object ToleranceEngine {
    val RECEPTOR_CLASSES: List<ReceptorClassSpec> = listOf(
        ReceptorClassSpec("psychedelic5HT2A", "5-HT2A (Psychedelics)", 1.2, 18.0, 2.5, 3.5, confidence = ConfidenceTier.MEDIUM),
        ReceptorClassSpec("muOpioid", "Mu-Opioid (Opioids)", 0.3, 4.0, 1.8, 20.0, 1.1, 180.0, defaultVdLPerKg = 3.5, confidence = ConfidenceTier.MEDIUM),
        ReceptorClassSpec("catecholamineStimulant", "DAT / NET (Stimulants)", 0.8, 9.0, 0.4, 12.0, 1.6, 270.0, defaultVdLPerKg = 4.0, confidence = ConfidenceTier.MEDIUM),
        ReceptorClassSpec("serotonergicReleaser", "5-HT Release (Empathogens)", 0.5, 12.0, 1.0, 4.0, synthMax = 1.0, synthTauDays = 14.0, defaultVdLPerKg = 6.5, confidence = ConfidenceTier.LOW),
        ReceptorClassSpec("gaba", "GABA-A (Benzos / Alcohol)", 0.4, 6.0, 2.0, 14.0, defaultVdLPerKg = 1.1, confidence = ConfidenceTier.MEDIUM),
        ReceptorClassSpec("alpha2Delta", "α2δ (Gabapentinoids)", 0.3, 6.0, 0.8, 10.0, defaultVdLPerKg = 0.5, confidence = ConfidenceTier.LOW),
        ReceptorClassSpec("nmdaAntagonist", "NMDA (Dissociatives)", 0.4, 4.0, 1.0, 3.0, defaultVdLPerKg = 2.5, confidence = ConfidenceTier.LOW),
        ReceptorClassSpec("cannabinoidCB1", "CB1 (Cannabinoids)", 0.3, 6.0, 1.2, 4.0, defaultVdLPerKg = 3.4, confidence = ConfidenceTier.MEDIUM),
        ReceptorClassSpec("adenosine", "Adenosine A2A (Caffeine)", 0.0, 1.0, 1.0, 5.0, confidence = ConfidenceTier.HIGH),
        ReceptorClassSpec("nicotinic", "nAChR (Nicotine)", 0.8, 2.0, 0.4, 1.0, confidence = ConfidenceTier.MEDIUM),
    )

    fun classFor(substanceName: String, category: SubstanceCategory): ReceptorClassSpec? {
        val lower = substanceName.lowercase()
        return when {
            lower == "caffeine" -> RECEPTOR_CLASSES.first { it.id == "adenosine" }
            lower == "nicotine" -> RECEPTOR_CLASSES.first { it.id == "nicotinic" }
            lower == "alcohol" || lower == "ethanol" || lower == "ghb" || lower == "gbl" ->
                RECEPTOR_CLASSES.first { it.id == "gaba" }
            category == SubstanceCategory.PSYCHEDELIC -> RECEPTOR_CLASSES.first { it.id == "psychedelic5HT2A" }
            category == SubstanceCategory.OPIOID -> RECEPTOR_CLASSES.first { it.id == "muOpioid" }
            category == SubstanceCategory.EMPATHOGEN -> RECEPTOR_CLASSES.first { it.id == "serotonergicReleaser" }
            category == SubstanceCategory.STIMULANT || category == SubstanceCategory.EUGEROIC ->
                RECEPTOR_CLASSES.first { it.id == "catecholamineStimulant" }
            category == SubstanceCategory.BENZODIAZEPINE || category == SubstanceCategory.BARBITURATE ->
                RECEPTOR_CLASSES.first { it.id == "gaba" }
            category == SubstanceCategory.GABAPENTINOID -> RECEPTOR_CLASSES.first { it.id == "alpha2Delta" }
            category == SubstanceCategory.DISSOCIATIVE -> RECEPTOR_CLASSES.first { it.id == "nmdaAntagonist" }
            category == SubstanceCategory.CANNABINOID -> RECEPTOR_CLASSES.first { it.id == "cannabinoidCB1" }
            else -> null
        }
    }

    /** Replays up to 365 days of logged doses to produce per-receptor-class tolerance snapshots. */
    fun replay(
        entries: List<DoseEntry>,
        nowMs: Long,
        categoryFor: (String) -> SubstanceCategory,
        referenceDoseMgFor: (String) -> Double?,
        halfLifeMinFor: (String) -> Double?,
    ): List<ToleranceSnapshot> {
        val lookbackMs = 365L * 86_400_000L
        val windowEntries = entries
            .filter { !it.route.isLocalOnly && !it.isUnknownDose && it.timestampMs in (nowMs - lookbackMs)..nowMs }
            .sortedBy { it.timestampMs }
        if (windowEntries.isEmpty()) return emptyList()

        val byClass = windowEntries.groupBy { classFor(it.substance, categoryFor(it.substance)) }
            .filterKeys { it != null }
            .mapKeys { it.key!! }

        return byClass.map { (spec, classEntries) ->
            var sAcute = 0.0
            var sAdapt = 0.0
            var sDeep = 0.0
            var sSynth = 0.0
            var chronic = 0.0
            var lastMs = classEntries.first().timestampMs

            // Regularity CV modifier (down-only when dosing is irregular)
            val regularityFactor = if (classEntries.size >= 3) {
                val intervals = classEntries.zipWithNext { a, b -> (b.timestampMs - a.timestampMs) / 3_600_000.0 }
                    .filter { it > 0.25 }
                if (intervals.size >= 2) {
                    val mean = intervals.average()
                    val variance = intervals.sumOf { (it - mean) * (it - mean) } / intervals.size
                    val cv = if (mean > 0) sqrt(variance) / mean else 0.0
                    0.7 + 0.3 / (1.0 + cv)
                } else 1.0
            } else 1.0

            val contribMap = mutableMapOf<String, Pair<Double, Long>>()
            for (d in classEntries) {
                val dtMin = ((d.timestampMs - lastMs) / 60_000.0).coerceAtLeast(0.0)
                if (dtMin > 0.0) {
                    sAcute *= exp(-dtMin / (spec.acuteTauHours * 60.0))
                    sAdapt *= exp(-dtMin / (spec.adaptTauDays * 1440.0))
                    sDeep *= exp(-dtMin / (spec.deepTauDays * 1440.0))
                    sSynth *= exp(-dtMin / (spec.synthTauDays * 1440.0))
                    chronic *= exp(-dtMin / (21.0 * 1440.0))
                }
                val mg = DoseQuantity.parse(d.amount, d.unit, d.substance).toMilligrams() ?: 0.0
                val refMg = (referenceDoseMgFor(d.substance) ?: defaultRef(spec.id)).coerceAtLeast(0.05)
                val escalation = (mg / refMg).coerceAtLeast(0.0)
                val occ = PkModel.hillOccupancy(escalation, 0.45, 1.0)
                if (occ >= 0.05) {
                    val hlMin = (halfLifeMinFor(d.substance) ?: 300.0).coerceIn(30.0, 4320.0)
                    val expDurMin = (hlMin * 2.5).coerceAtMost(24.0 * 60.0)
                    sAcute = PdModel.stepShift(sAcute, expDurMin, spec.acuteTauHours * 60.0, spec.acuteMax, occ)
                    sAdapt = PdModel.stepShift(sAdapt, expDurMin, spec.adaptTauDays * 1440.0, spec.adaptMax, occ, regularityFactor)
                    chronic = PdModel.stepShift(chronic, expDurMin, 21.0 * 1440.0, 1.0, occ)
                    val deepGate = PdModel.smoothstep(escalation, 0.5, 1.0) * PdModel.smoothstep(chronic, 0.25, 0.35)
                    if (spec.deepMax > 0.0) {
                        sDeep = PdModel.stepShift(sDeep, expDurMin, spec.deepTauDays * 1440.0, spec.deepMax, occ, deepGate)
                    }
                    if (spec.synthMax > 0.0) {
                        sSynth = PdModel.stepShift(sSynth, expDurMin, spec.synthTauDays * 1440.0, spec.synthMax, occ)
                    }
                    val prev = contribMap[d.substance]
                    val ageDecay = exp(-((nowMs - d.timestampMs) / 60_000.0) / max(spec.adaptTauDays * 1440.0, spec.acuteTauHours * 60.0))
                    val cVal = (prev?.first ?: 0.0) + occ * ageDecay
                    contribMap[d.substance] = cVal to d.timestampMs
                }
                lastMs = d.timestampMs
            }
            // Decay to nowMs
            val tailMin = ((nowMs - lastMs) / 60_000.0).coerceAtLeast(0.0)
            sAcute *= exp(-tailMin / (spec.acuteTauHours * 60.0))
            sAdapt *= exp(-tailMin / (spec.adaptTauDays * 1440.0))
            sDeep *= exp(-tailMin / (spec.deepTauDays * 1440.0))
            sSynth *= exp(-tailMin / (spec.synthTauDays * 1440.0))
            chronic *= exp(-tailMin / (21.0 * 1440.0))

            val shift = PdModel.shift(sAcute, sAdapt, sDeep, sSynth)
            val u = spec.confidence.uncertainty
            val recoveryMin = PdModel.shiftDecayMinutes(
                listOf(
                    sAcute to spec.acuteTauHours * 60.0,
                    sAdapt to spec.adaptTauDays * 1440.0,
                    sDeep to spec.deepTauDays * 1440.0,
                    sSynth to spec.synthTauDays * 1440.0,
                ),
                targetShift = 1.10,
            )
            val contribs = contribMap.entries
                .map { (name, pair) -> ToleranceContributor(name, pair.first, pair.second) }
                .filter { exp(-((nowMs - it.lastDoseMs) / 60_000.0) / (spec.adaptTauDays * 1440.0)) >= 0.05 }
                .sortedByDescending { it.contribution }

            ToleranceSnapshot(
                receptorClass = spec,
                sAcute = sAcute,
                sAdaptive = sAdapt,
                sDeep = sDeep,
                sSynthesis = sSynth,
                chronicExposure = chronic,
                shift = shift,
                shiftLow = max(1.0, shift / (1.0 + u)),
                shiftHigh = shift * (1.0 + u),
                recoveryHours = recoveryMin / 60.0,
                contributors = contribs,
            )
        }.filter { it.shift > 1.03 }.sortedByDescending { it.shift }
    }

    /** Forward recovery curve assuming no additional doses after [nowMs]. */
    fun projectRecovery(snapshot: ToleranceSnapshot, nowMs: Long, horizonDays: Int = 14, steps: Int = 48): List<ToleranceProjectionPoint> {
        val spec = snapshot.receptorClass
        val totalMin = horizonDays * 1440.0
        return List(steps) { i ->
            val dtMin = totalMin * i / (steps - 1).coerceAtLeast(1)
            val s = PdModel.shift(
                snapshot.sAcute * exp(-dtMin / (spec.acuteTauHours * 60.0)),
                snapshot.sAdaptive * exp(-dtMin / (spec.adaptTauDays * 1440.0)),
                snapshot.sDeep * exp(-dtMin / (spec.deepTauDays * 1440.0)),
                snapshot.sSynthesis * exp(-dtMin / (spec.synthTauDays * 1440.0)),
            )
            ToleranceProjectionPoint(nowMs + (dtMin * 60_000.0).toLong(), s)
        }
    }

    private fun defaultRef(classId: String): Double = when (classId) {
        "psychedelic5HT2A" -> 0.15
        "muOpioid" -> 20.0
        "catecholamineStimulant" -> 40.0
        "serotonergicReleaser" -> 120.0
        "gaba" -> 10.0
        "alpha2Delta" -> 300.0
        "nmdaAntagonist" -> 50.0
        "cannabinoidCB1" -> 15.0
        "adenosine" -> 150.0
        "nicotinic" -> 2.0
        else -> 50.0
    }
}
