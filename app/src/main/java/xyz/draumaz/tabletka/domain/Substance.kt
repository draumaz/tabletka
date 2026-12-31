package xyz.draumaz.tabletka.domain

import kotlin.math.sqrt

data class PhaseShape(val onset: Double, val comeup: Double, val peak: Double, val offset: Double)

enum class SubstanceCategory(
    val wireValue: String,
    val displayName: String,
    val acuteToleranceFactor: Double,
    val wakePromoting: Boolean,
    val synthesizedPhaseShape: PhaseShape,
    val hueSeed: Float,
    val familyGroup: String,
) {
    STIMULANT("Stimulant", "Stimulant", 0.75, true, PhaseShape(0.06, 0.15, 0.20, 0.65), 28f, "Stimulants"),
    EUGEROIC("Eugeroic", "Eugeroic", 0.20, true, PhaseShape(0.08, 0.15, 0.35, 0.50), 42f, "Stimulants"),
    EMPATHOGEN("Empathogen", "Empathogen", 0.70, true, PhaseShape(0.07, 0.18, 0.27, 0.55), 330f, "Empathogens"),
    PSYCHEDELIC("Psychedelic", "Psychedelic", 0.0, false, PhaseShape(0.08, 0.20, 0.30, 0.50), 278f, "Hallucinogens"),
    DYSDELIC("Dysdelic", "Dysdelic", 0.0, false, PhaseShape(0.08, 0.20, 0.30, 0.50), 262f, "Hallucinogens"),
    DELIRIANT("Deliriant", "Deliriant", 0.0, false, PhaseShape(0.08, 0.20, 0.30, 0.50), 246f, "Hallucinogens"),
    DISSOCIATIVE("Dissociative", "Dissociative", 0.25, false, PhaseShape(0.06, 0.17, 0.27, 0.56), 210f, "Hallucinogens"),
    OPIOID("Opioid", "Opioid", 0.0, false, PhaseShape(0.06, 0.16, 0.24, 0.60), 12f, "Opioids & Analgesics"),
    ANALGESIC("Analgesic", "Analgesic", 0.0, false, PhaseShape(0.06, 0.16, 0.24, 0.60), 18f, "Opioids & Analgesics"),
    BENZODIAZEPINE("Benzodiazepine", "Benzodiazepine", 0.0, false, PhaseShape(0.07, 0.18, 0.30, 0.52), 192f, "Depressants"),
    BARBITURATE("Barbiturate", "Barbiturate", 0.0, false, PhaseShape(0.07, 0.18, 0.30, 0.52), 200f, "Depressants"),
    DEPRESSANT("Depressant", "Depressant", 0.0, false, PhaseShape(0.07, 0.18, 0.30, 0.52), 186f, "Depressants"),
    GABAPENTINOID("Gabapentinoid", "Gabapentinoid", 0.0, false, PhaseShape(0.07, 0.18, 0.30, 0.52), 172f, "Depressants"),
    OREXIN_ANTAGONIST("OrexinAntagonist", "Orexin Antagonist", 0.0, false, PhaseShape(0.07, 0.18, 0.30, 0.52), 220f, "Depressants"),
    CANNABINOID("Cannabinoid", "Cannabinoid", 0.0, false, PhaseShape(0.06, 0.18, 0.26, 0.56), 132f, "Cannabinoids"),
    SSRI("SSRI", "SSRI", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 160f, "Pharmaceuticals"),
    SNRI("SNRI", "SNRI", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 152f, "Pharmaceuticals"),
    TCA("TCA", "TCA", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 144f, "Pharmaceuticals"),
    MAOI("MAOI", "MAOI", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 350f, "Pharmaceuticals"),
    ANTIDEPRESSANT("Antidepressant", "Antidepressant", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 164f, "Pharmaceuticals"),
    ANTIPSYCHOTIC("Antipsychotic", "Antipsychotic", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 232f, "Pharmaceuticals"),
    MOOD_STABILIZER("MoodStabilizer", "Mood Stabilizer", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 240f, "Pharmaceuticals"),
    ANTIHISTAMINE("Antihistamine", "Antihistamine", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 198f, "Pharmaceuticals"),
    CARDIOVASCULAR("Cardiovascular", "Cardiovascular", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 355f, "Pharmaceuticals"),
    NOOTROPIC("Nootropic", "Nootropic", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 88f, "Supplements"),
    SUPPLEMENT("Supplement", "Supplement", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 108f, "Supplements"),
    VITAMIN("Vitamin", "Vitamin", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 96f, "Supplements"),
    MINERAL("Mineral", "Mineral", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 120f, "Supplements"),
    RESEARCH_CHEMICAL("ResearchChemical", "Research Chemical", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 296f, "Other"),
    OTHER("Other", "Other", 0.0, false, PhaseShape(0.08, 0.20, 0.25, 0.55), 215f, "Other");

    val modelsBodyLoad: Boolean get() = this != VITAMIN && this != MINERAL

    companion object {
        fun parse(raw: String?): SubstanceCategory {
            val k = raw?.trim().orEmpty()
            return entries.firstOrNull {
                it.wireValue.equals(k, ignoreCase = true) || it.displayName.equals(k, ignoreCase = true)
            } ?: OTHER
        }
    }
}

enum class DoseLevel(val label: String, val rank: Int) {
    SUB("Sub-threshold", 0),
    THRESHOLD("Threshold", 1),
    LIGHT("Light", 2),
    COMMON("Common", 3),
    STRONG("Strong", 4),
    HEAVY("Heavy", 5),
}

enum class DosingPrecision { NONE, RECOMMENDED, CRITICAL }

data class DoseRange(
    val unit: String = "mg",
    val threshold: Double? = null,
    val lightMin: Double? = null,
    val lightMax: Double? = null,
    val commonMin: Double? = null,
    val commonMax: Double? = null,
    val strongMin: Double? = null,
    val strongMax: Double? = null,
    val heavy: Double? = null,
    val sourceSlug: String = "literature",
    val note: String? = null,
) {
    /** Heavy/reference anchor used for dose scaling and curve amplitudes. */
    val heavyReference: Double?
        get() = heavy
            ?: strongMax
            ?: commonMax?.let { it * 1.5 }
            ?: lightMax?.let { it * 3.0 }
            ?: threshold?.let { it * 10.0 }

    val commonMidpoint: Double?
        get() = when {
            commonMin != null && commonMax != null -> (commonMin + commonMax) / 2.0
            commonMax != null -> commonMax
            commonMin != null -> commonMin
            lightMax != null -> lightMax
            else -> threshold
        }

    val dosingPrecision: DosingPrecision
        get() {
            val mids = listOfNotNull(
                threshold,
                if (lightMin != null && lightMax != null) (lightMin + lightMax) / 2.0 else lightMin ?: lightMax,
                if (commonMin != null && commonMax != null) (commonMin + commonMax) / 2.0 else commonMin ?: commonMax,
                if (strongMin != null && strongMax != null) (strongMin + strongMax) / 2.0 else strongMin ?: strongMax,
                heavy,
            )
            if (mids.isEmpty()) return DosingPrecision.NONE
            val factor = DoseQuantity.massFactorMg(DoseQuantity.normalizeUnit(unit)) ?: return DosingPrecision.NONE
            val avgMg = mids.average() * factor
            return when {
                avgMg < 1.0 -> DosingPrecision.CRITICAL
                avgMg < 5.0 -> DosingPrecision.RECOMMENDED
                else -> DosingPrecision.NONE
            }
        }

    fun isBaseReleaseForm(releaseForm: String?): Boolean =
        releaseForm.isNullOrBlank() || releaseForm == "0" || releaseForm.equals("IR", ignoreCase = true)

    fun classify(amount: Double, unit: String, releaseForm: String? = null): DoseLevel? {
        if (!isBaseReleaseForm(releaseForm)) return null
        val converted = DoseQuantity.parse(amount, unit).convertTo(this.unit) ?: return null
        if (converted <= 0.0) return DoseLevel.SUB
        heavy?.let { if (converted >= it) return DoseLevel.HEAVY }
        strongMax?.let { if (converted > it) return DoseLevel.STRONG }
        if (strongMin != null && strongMax != null && converted in strongMin..strongMax) return DoseLevel.STRONG
        if (strongMin != null && strongMax == null && converted >= strongMin) return DoseLevel.STRONG
        commonMax?.let { if (converted > it) return DoseLevel.COMMON }
        if (commonMin != null && commonMax != null && converted in commonMin..commonMax) return DoseLevel.COMMON
        if (commonMin != null && commonMax == null && converted >= commonMin) return DoseLevel.COMMON
        lightMax?.let { if (converted > it) return DoseLevel.LIGHT }
        if (lightMin != null && lightMax != null && converted in lightMin..lightMax) return DoseLevel.LIGHT
        if (lightMin != null && lightMax == null && converted >= lightMin) return DoseLevel.LIGHT
        threshold?.let { if (converted >= it) return DoseLevel.THRESHOLD }
        return DoseLevel.SUB
    }

    /** Normalized scaling ratio (amount / heavyReference) in this ladder's unit. */
    fun magnitude(amount: Double, unit: String, substanceName: String? = null): Double? {
        val ref = heavyReference?.takeIf { it > 0.0 } ?: return null
        val converted = DoseQuantity.parse(amount, unit, substanceName).convertTo(this.unit) ?: return null
        return converted / ref
    }
}

data class DurationRange(val minMinutes: Double, val maxMinutes: Double) {
    val min: Double get() = minMinutes.coerceIn(0.0, MAX_MINUTES)
    val max: Double get() = maxMinutes.coerceIn(min, MAX_MINUTES)
    val midpoint: Double get() = (min + max) / 2.0
    val spread: Double get() = (max - min).coerceAtLeast(0.0)

    companion object {
        const val MAX_MINUTES = 52_596_000.0
    }
}

data class PhaseBoundaries(
    val onsetEnd: Double,
    val comeupEnd: Double,
    val peakEnd: Double,
    val offsetEnd: Double,
    val afterglowEnd: Double,
)

data class DurationProfile(
    val onset: DurationRange? = null,
    val comeup: DurationRange? = null,
    val peak: DurationRange? = null,
    val offset: DurationRange? = null,
    val afterglow: DurationRange? = null,
    val total: DurationRange? = null,
    val sourceSlug: String = "literature",
) {
    val phaseBoundaries: PhaseBoundaries
        get() {
            val o = onset?.midpoint ?: 0.0
            val c = o + (comeup?.midpoint ?: 0.0)
            val p = c + (peak?.midpoint ?: 0.0)
            val off = p + (offset?.midpoint ?: 0.0)
            val ag = off + (afterglow?.midpoint ?: 0.0)
            return PhaseBoundaries(o, c, p, off, ag)
        }

    val estimatedTotalMinutes: Double
        get() = maxOf(total?.midpoint ?: 0.0, phaseBoundaries.offsetEnd)

    fun timelineDurationMinutes(category: SubstanceCategory): Double? {
        if (!category.modelsBodyLoad) return null
        val totalMin = estimatedTotalMinutes
        return if (totalMin in 1.0..MAX_ACUTE_TIMELINE_MINUTES) totalMin else null
    }

    fun fillingMissingPhases(category: SubstanceCategory): DurationProfile {
        val totalMid = total?.midpoint ?: return this
        if (totalMid <= 0.0) return this
        val shape = category.synthesizedPhaseShape
        val hasMissing = comeup == null || peak == null || offset == null
        val known = (onset?.midpoint ?: 0.0) + (comeup?.midpoint ?: 0.0) +
            (peak?.midpoint ?: 0.0) + (offset?.midpoint ?: 0.0)
        val missingBudget = totalMid - known
        if (!hasMissing || missingBudget <= 0.1 * totalMid) return this

        val newOnset = onset ?: DurationRange(totalMid * shape.onset * 0.8, totalMid * shape.onset * 1.2)
        val remain = (totalMid - newOnset.midpoint).coerceAtLeast(1.0)
        val weightSum = (if (comeup == null) shape.comeup else 0.0) +
            (if (peak == null) shape.peak else 0.0) +
            (if (offset == null) shape.offset else 0.0)
        val avail = (remain - (comeup?.midpoint ?: 0.0) - (peak?.midpoint ?: 0.0) - (offset?.midpoint ?: 0.0))
            .coerceAtLeast(1.0)
        fun fill(w: Double): DurationRange {
            val mid = avail * (w / weightSum.coerceAtLeast(1e-6))
            return DurationRange(mid * 0.85, mid * 1.15)
        }
        return copy(
            onset = newOnset,
            comeup = comeup ?: fill(shape.comeup),
            peak = peak ?: fill(shape.peak),
            offset = offset ?: fill(shape.offset),
        )
    }

    fun shiftingForMeal(meal: MealState?, foodDelayMinutes: Double?): DurationProfile {
        if (meal == null || foodDelayMinutes == null || foodDelayMinutes <= 0.0) return this
        val shift = foodDelayMinutes * meal.fedFraction
        if (shift <= 0.0) return this
        return copy(
            onset = onset?.let { DurationRange(it.min + shift, it.max + shift) },
            total = total?.let { DurationRange(it.min + shift, it.max + shift) },
        )
    }

    companion object {
        const val MAX_ACUTE_TIMELINE_MINUTES = 1440.0
    }
}

data class HalfLife(
    val minutes: Double? = null,
    val minMinutes: Double? = null,
    val maxMinutes: Double? = null,
    val sourceSlug: String = "literature",
) {
    val representativeMinutes: Double?
        get() = when {
            minutes != null && minutes > 0.0 -> minutes
            minMinutes != null && maxMinutes != null && minMinutes > 0.0 && maxMinutes > 0.0 ->
                sqrt(minMinutes * maxMinutes)
            minMinutes != null && minMinutes > 0.0 -> minMinutes
            maxMinutes != null && maxMinutes > 0.0 -> maxMinutes
            else -> null
        }
}

enum class ReceptorStrength(val tier: Int, val label: String) {
    WEAK(1, "Weak"),
    MODERATE(2, "Moderate"),
    STRONG(3, "Strong"),
}

data class ReceptorBinding(
    val target: String,
    val kind: String,
    val valueNm: Double,
    val action: String?,
    val sourceSlug: String,
) {
    val strength: ReceptorStrength
        get() {
            val isFunctional = kind.equals("EC50", true) || kind.equals("IC50", true)
            return when {
                isFunctional && valueNm < 1_000 -> ReceptorStrength.STRONG
                isFunctional && valueNm < 10_000 -> ReceptorStrength.MODERATE
                !isFunctional && valueNm < 100 -> ReceptorStrength.STRONG
                !isFunctional && valueNm < 1_000 -> ReceptorStrength.MODERATE
                else -> ReceptorStrength.WEAK
            }
        }
}

data class PkRouteProfile(
    val route: RouteOfAdministration,
    val tmaxMinutes: Double? = null,
    val bioavailability: Double? = null,
    val vdLPerKg: Double? = null,
    val fu: Double? = null,
    val foodDelayMinutes: Double? = null,
    val isZeroOrder: Boolean = false,
    val vmaxMgPerMinRef: Double? = null,
    val weightRefKg: Double? = null,
    val sourceSlug: String = "literature",
)

data class CypRole(
    val substanceNorm: String,
    val pathway: String,
    val role: String, // substrate | inhibitor | inducer
    val strength: String, // strong | moderate | weak | narrowTI | sensitive | moderateSensitive | substrate
    val fm: Double? = null,
    val isProdrugActivation: Boolean = false,
    val kinetics: String? = null,
    val washoutHours: Double? = null,
    val note: String? = null,
)

data class ActiveMetabolite(
    val name: String,
    val formationPct: Double,
    val potencyPct: Double,
    val halfLifeMinutes: Double? = null,
    val mechanismVsParent: String = "scaled",
)

data class EsterPkProfile(
    val id: String,
    val analyte: String, // estradiol | testosterone
    val name: String,
    val route: RouteOfAdministration,
    val canonicalUnit: String,
    val altUnit: String,
    val altFactor: Double,
    val d: Double,
    val k1: Double,
    val k2: Double,
    val k3: Double,
    val typicalIntervalDays: Int,
    val source: String,
)

data class ReleaseInput(
    val fraction: Double,
    val lagMinutes: Double,
    val kind: String, // first_order | zero_order
    val param: Double, // ka (min^-1) or window (min)
)

data class ReleaseProfile(
    val product: String,
    val substance: String,
    val releaseForm: String,
    val halfLifeMinutes: Double,
    val inputs: List<ReleaseInput>,
    val note: String? = null,
)

data class CombinationComponent(
    val position: Int,
    val substanceName: String,
    val amountPerUnit: Double?,
    val unit: String,
    val route: RouteOfAdministration,
)

data class CombinationProduct(
    val id: Int,
    val slug: String,
    val canonicalName: String,
    val displayName: String,
    val unitWord: String,
    val defaultRoute: RouteOfAdministration,
    val regulatoryStatus: String?,
    val aliases: List<String>,
    val components: List<CombinationComponent>,
)

data class BenzoEquivalent(
    val name: String,
    val normName: String,
    val equivDoseMg: Double,
    val rangeText: String?,
    val halfLifeHours: String?,
    val activeMetabolites: String?,
    val cited: Boolean,
    val source: String,
) {
    val diazepamPerMg: Double get() = if (equivDoseMg > 0) 10.0 / equivDoseMg else 0.0
}

enum class OpioidConvertibility { LINEAR, NONLINEAR, TRANSDERMAL, EXCLUDED }

data class OpioidMmeEntry(
    val name: String,
    val normName: String,
    val mmePerMg: Double?,
    val convertibility: OpioidConvertibility,
    val note: String,
)

data class DrugClassGuide(
    val slug: String,
    val name: String,
    val mechanism: String,
    val pkSummary: String,
    val cautions: String,
    val recovery: String,
)

data class EffectConcept(
    val id: String,
    val domain: String,
    val name: String,
    val summary: String,
)

data class DrinkPreset(
    val id: String,
    val name: String,
    val abv: Double,
    val volumeMl: Double,
    val substance: String = "Alcohol",
)

data class SubstanceSummary(
    val id: Long,
    val slug: String,
    val canonicalName: String,
    val displayName: String,
    val normName: String,
    val psid: String,
    val category: SubstanceCategory,
    val medicalCategory: String?,
    val displayClass: String,
    val regulatoryStatus: String?,
    val isApprovedMedicine: Boolean,
    val whoEssential: Boolean,
    val atcPrimary: String?,
    val defaultRoute: RouteOfAdministration,
    val popularity: Double,
    val aliases: List<String> = emptyList(),
    val halfLifeMinutes: Double? = null,
    val isCustom: Boolean = false,
)

data class SubstanceDetail(
    val summary: SubstanceSummary,
    val description: String?,
    val sourceSlug: String,
    val sourceUrl: String?,
    val pubchemCid: Long?,
    val cas: String?,
    val unii: String?,
    val inchikey: String?,
    val smiles: String?,
    val formula: String?,
    val molecularWeight: Double?,
    val xlogp: Double?,
    val tpsa: Double?,
    val hbd: Int?,
    val hba: Int?,
    val iupac: String?,
    val doseRanges: Map<RouteOfAdministration, List<DoseRange>> = emptyMap(),
    val durations: Map<RouteOfAdministration, List<DurationProfile>> = emptyMap(),
    val halfLife: HalfLife? = null,
    val pkRoutes: Map<RouteOfAdministration, PkRouteProfile> = emptyMap(),
    val bindings: List<ReceptorBinding> = emptyList(),
    val cypRoles: List<CypRole> = emptyList(),
    val activeMetabolites: List<ActiveMetabolite> = emptyList(),
    val effects: List<String> = emptyList(),
    val interactionClasses: List<String> = emptyList(),
    val releaseProfiles: List<ReleaseProfile> = emptyList(),
    val personalNotes: String = "",
) {
    /** Resolves preferred dose range for [route] obeying [sourcePriority]. */
    fun doseRange(route: RouteOfAdministration, sourcePriority: List<String>): DoseRange? {
        val candidates = doseRanges[route] ?: doseRanges.values.firstOrNull() ?: return null
        return candidates.minByOrNull { c ->
            val idx = sourcePriority.indexOf(c.sourceSlug)
            if (idx >= 0) idx else Int.MAX_VALUE
        }
    }

    /** Resolves preferred duration profile for [route] obeying [sourcePriority]. */
    fun durationProfile(route: RouteOfAdministration, sourcePriority: List<String>): DurationProfile? {
        val candidates = durations[route] ?: durations.values.firstOrNull() ?: return null
        return candidates.minByOrNull { c ->
            val idx = sourcePriority.indexOf(c.sourceSlug)
            if (idx >= 0) idx else Int.MAX_VALUE
        }
    }

    fun pkRoute(route: RouteOfAdministration): PkRouteProfile? =
        pkRoutes[route] ?: pkRoutes[RouteOfAdministration.ORAL] ?: pkRoutes.values.firstOrNull()
}
