package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.CypRole
import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.SubstanceCategory
import kotlin.math.max
import kotlin.math.min

enum class InteractionSeverity(val rank: Int, val label: String) {
    CAUTION(0, "Caution"),
    UNSAFE(1, "Unsafe"),
    DANGEROUS(2, "Dangerous");

    companion object {
        fun parse(raw: String?): InteractionSeverity? = when (raw?.trim()?.lowercase()) {
            "caution", "moderate" -> CAUTION
            "unsafe", "high" -> UNSAFE
            "dangerous", "severe", "contraindicated" -> DANGEROUS
            else -> null
        }
    }
}

enum class InteractionProminence { BACKGROUND, NOTABLE, BLOCKING }

data class InteractionRule(
    val classA: String,
    val classB: String,
    val severity: InteractionSeverity,
    val summary: String,
    val escalate: String? = null,
)

data class PairOverride(
    val normA: String,
    val normB: String,
    val verdict: String, // suppress | caution | unsafe | dangerous
    val summary: String,
    val metabolite: String? = null,
)

data class InteractionFinding(
    val id: String,
    val substanceA: String,
    val substanceB: String,
    val severity: InteractionSeverity,
    val prominence: InteractionProminence,
    val summary: String,
    val kind: String, // class | override | pk
    val pathway: String? = null,
    val metabolite: String? = null,
    val isPersistent: Boolean = false,
    val isEfficacyLoss: Boolean = false,
    val displayScore: Double = 1.0,
) {
    val pairKey: String
        get() {
            val (x, y) = listOf(substanceA.trim().lowercase(), substanceB.trim().lowercase()).sorted()
            return "$x|$y"
        }
}

data class InteractionDatabase(
    val rules: List<InteractionRule>,
    val overrides: List<PairOverride>,
    val substanceClasses: Map<String, Set<String>>,
    val categoryClasses: Map<String, Set<String>>,
    val cypRoles: List<CypRole>,
) {
    fun classesFor(normName: String, category: SubstanceCategory? = null): Set<String> {
        val explicit = substanceClasses[normName]
        if (!explicit.isNullOrEmpty()) return explicit
        return category?.let { categoryClasses[it.wireValue] }.orEmpty()
    }
}

object InteractionEngine {
    val PERSISTENT_CLASSES = setOf(
        "maoi", "lithium", "ssri", "snri", "tca", "pde5Inhibitor", "buspirone", "qtProlonging",
    )

    private fun pairKey(a: String, b: String): String {
        val (x, y) = listOf(a.trim().lowercase(), b.trim().lowercase()).sorted()
        return "$x|$y"
    }

    private fun isPersistentPair(classesA: Set<String>, classesB: Set<String>): Boolean =
        classesA.any { it in PERSISTENT_CLASSES } || classesB.any { it in PERSISTENT_CLASSES }

    private fun pkSeverity(perpetratorStrength: String, victimStrength: String): InteractionSeverity? =
        when (perpetratorStrength.lowercase()) {
            "strong" -> when (victimStrength.lowercase()) {
                "narrowti" -> InteractionSeverity.DANGEROUS
                "sensitive", "moderatesensitive", "substrate" -> InteractionSeverity.UNSAFE
                else -> null
            }
            "moderate" -> when (victimStrength.lowercase()) {
                "narrowti" -> InteractionSeverity.UNSAFE
                "sensitive", "moderatesensitive", "substrate" -> InteractionSeverity.CAUTION
                else -> null
            }
            else -> null
        }

    /**
     * 4-layer interaction evaluation across a set of unique substance names:
     * Layer 0: explicit pair_overrides (suppress or clinical verdict)
     * Layer 1: curated class-pair rules
     * Layer 2a: mechanistic CYP enzyme PK perpetrator -> victim bridges (stored alongside PD)
     */
    fun evaluatePairs(
        substances: List<Pair<String, SubstanceCategory?>>,
        db: InteractionDatabase,
        mutedPairs: Set<String> = emptySet(),
        overlapFactorFor: ((String, String) -> Pair<Double, Double>)? = null, // (overlap, doseFactor)
        concurrent: Boolean = true,
        includeMild: Boolean = true,
    ): List<InteractionFinding> {
        val unique = substances.distinctBy { it.first.trim().lowercase() }
        if (unique.size < 2) return emptyList()

        val overrideMap = db.overrides.associateBy { pairKey(it.normA, it.normB) }
        val ruleMap = db.rules.associateBy { pairKey(it.classA, it.classB) }
        val rolesByName = db.cypRoles.groupBy { it.substanceNorm }

        val findings = mutableListOf<InteractionFinding>()
        for (i in unique.indices) {
            for (j in i + 1 until unique.size) {
                val (nameA, catA) = unique[i]
                val (nameB, catB) = unique[j]
                val normA = nameA.trim().lowercase()
                val normB = nameB.trim().lowercase()
                val pk = pairKey(normA, normB)
                if (pk in mutedPairs) continue

                val classesA = db.classesFor(normA, catA)
                val classesB = db.classesFor(normB, catB)
                val persistent = isPersistentPair(classesA, classesB)

                val (rawOverlap, doseFactor) = overlapFactorFor?.invoke(nameA, nameB) ?: (1.0 to 1.0)
                val overlap = if (concurrent || persistent) max(rawOverlap, 1.0) else rawOverlap

                // Layer 0: explicit pair override
                val ov = overrideMap[pk]
                if (ov != null) {
                    if (ov.verdict.equals("suppress", true)) continue
                    val sev = InteractionSeverity.parse(ov.verdict)
                    if (sev != null) {
                        val prom = prominenceFor(sev, overlap * doseFactor)
                        findings.add(
                            InteractionFinding(
                                id = "ov:$pk",
                                substanceA = nameA,
                                substanceB = nameB,
                                severity = sev,
                                prominence = prom,
                                summary = ov.summary,
                                kind = "override",
                                metabolite = ov.metabolite,
                                isPersistent = true,
                                displayScore = (sev.rank + 1) * max(0.3, overlap * doseFactor),
                            )
                        )
                    }
                    continue
                }

                // Also check class-targeted pair overrides (e.g. "tramadol" + "ssri")
                var matchedClassOverride = false
                for (cls in classesB) {
                    val cOv = overrideMap[pairKey(normA, cls)] ?: continue
                    matchedClassOverride = true
                    if (!cOv.verdict.equals("suppress", true)) {
                        InteractionSeverity.parse(cOv.verdict)?.let { sev ->
                            findings.add(
                                InteractionFinding(
                                    id = "ov:$pk:$cls",
                                    substanceA = nameA,
                                    substanceB = nameB,
                                    severity = sev,
                                    prominence = prominenceFor(sev, 1.0),
                                    summary = cOv.summary,
                                    kind = "override",
                                    metabolite = cOv.metabolite,
                                    isPersistent = true,
                                    displayScore = (sev.rank + 1) * 1.2,
                                )
                            )
                        }
                    }
                }
                for (cls in classesA) {
                    if (matchedClassOverride) break
                    val cOv = overrideMap[pairKey(normB, cls)] ?: continue
                    matchedClassOverride = true
                    if (!cOv.verdict.equals("suppress", true)) {
                        InteractionSeverity.parse(cOv.verdict)?.let { sev ->
                            findings.add(
                                InteractionFinding(
                                    id = "ov:$pk:$cls",
                                    substanceA = nameA,
                                    substanceB = nameB,
                                    severity = sev,
                                    prominence = prominenceFor(sev, 1.0),
                                    summary = cOv.summary,
                                    kind = "override",
                                    metabolite = cOv.metabolite,
                                    isPersistent = true,
                                    displayScore = (sev.rank + 1) * 1.2,
                                )
                            )
                        }
                    }
                }

                // Layer 1: curated class-pair PD rules (worst severity wins)
                if (!matchedClassOverride) {
                    var bestRule: InteractionRule? = null
                    for (ca in classesA) {
                        for (cb in classesB) {
                            val r = ruleMap[pairKey(ca, cb)] ?: continue
                            if (bestRule == null || r.severity.rank > bestRule.severity.rank) {
                                bestRule = r
                            }
                        }
                    }
                    if (bestRule != null) {
                        val relevance = if (persistent || concurrent) 1.0 else overlap * doseFactor
                        val skip = (!persistent && !concurrent && overlap < 0.05) ||
                            (!persistent && doseFactor <= 0.05) ||
                            (!includeMild && bestRule.severity == InteractionSeverity.CAUTION)
                        if (!skip) {
                            var sev = bestRule.severity
                            var note = bestRule.summary
                            // Alcohol + Benzodiazepine dose/overlap escalation
                            if (bestRule.escalate == "alcohol_benzo" && sev == InteractionSeverity.UNSAFE &&
                                overlap >= 0.25 && doseFactor >= 0.70
                            ) {
                                sev = InteractionSeverity.DANGEROUS
                                note = "$note Combined high dose and overlap escalates respiratory-depression risk to dangerous."
                            }
                            findings.add(
                                InteractionFinding(
                                    id = "cls:$pk",
                                    substanceA = nameA,
                                    substanceB = nameB,
                                    severity = sev,
                                    prominence = prominenceFor(sev, relevance),
                                    summary = note,
                                    kind = "class",
                                    isPersistent = persistent,
                                    displayScore = (sev.rank + 1) * relevance,
                                )
                            )
                        }
                    }
                }

                // Layer 2a: CYP PK perpetrator -> victim bridge (separate slot so PK never overwrites PD)
                val rolesA = rolesByName[normA].orEmpty()
                val rolesB = rolesByName[normB].orEmpty()
                if (rolesA.isNotEmpty() && rolesB.isNotEmpty()) {
                    var bestPk: InteractionFinding? = null
                    fun checkDirection(perpName: String, perpRoles: List<CypRole>, vicName: String, vicRoles: List<CypRole>) {
                        for (pr in perpRoles) {
                            if (pr.role != "inhibitor" && pr.role != "inducer") continue
                            for (vr in vicRoles) {
                                if (vr.role != "substrate" || vr.pathway != pr.pathway) continue
                                val sev = pkSeverity(pr.strength, vr.strength) ?: continue
                                val isLoss = if (vr.isProdrugActivation) pr.role == "inhibitor" else pr.role == "inducer"
                                val verb = when {
                                    isLoss && pr.role == "inhibitor" -> "blocks activation of prodrug"
                                    isLoss -> "speeds clearance of"
                                    else -> "slows clearance of"
                                }
                                val msg = "$perpName (${pr.strength} ${pr.pathway} ${pr.role}) $verb $vicName. ${vr.note ?: pr.note ?: ""}".trim()
                                val pkPersist = pr.role == "inducer" || pr.kinetics == "mbi" || (pr.washoutHours ?: 0.0) >= 24.0
                                val cand = InteractionFinding(
                                    id = "pk:$pk:${pr.pathway}",
                                    substanceA = perpName,
                                    substanceB = vicName,
                                    severity = sev,
                                    prominence = prominenceFor(sev, 1.0),
                                    summary = msg,
                                    kind = "pk",
                                    pathway = pr.pathway,
                                    isPersistent = pkPersist,
                                    isEfficacyLoss = isLoss,
                                    displayScore = (sev.rank + 1) * 0.95,
                                )
                                if (bestPk == null || cand.severity.rank > bestPk!!.severity.rank) bestPk = cand
                            }
                        }
                    }
                    checkDirection(nameA, rolesA, nameB, rolesB)
                    checkDirection(nameB, rolesB, nameA, rolesA)
                    bestPk?.let { findings.add(it) }
                }
            }
        }
        return findings.sortedWith(
            compareByDescending<InteractionFinding> { it.severity.rank }
                .thenByDescending { it.displayScore }
        )
    }

    private fun prominenceFor(severity: InteractionSeverity, relevance: Double): InteractionProminence =
        when (severity) {
            InteractionSeverity.DANGEROUS -> InteractionProminence.BLOCKING
            InteractionSeverity.UNSAFE -> if (relevance < 0.25) InteractionProminence.BACKGROUND else InteractionProminence.NOTABLE
            InteractionSeverity.CAUTION -> InteractionProminence.BACKGROUND
        }

    /** Computes active-window overlap peak between two dose intervals using 64 samples. */
    fun temporalOverlap(startAMs: Long, endAMs: Long, startBMs: Long, endBMs: Long): Double {
        val lo = max(startAMs, startBMs)
        val hi = min(endAMs, endBMs)
        if (hi <= lo) return 0.0
        val durA = (endAMs - startAMs).coerceAtLeast(1L).toDouble()
        val durB = (endBMs - startBMs).coerceAtLeast(1L).toDouble()
        var best = 0.0
        for (i in 0 until 64) {
            val t = lo + ((hi - lo) * i) / 63.0
            val uA = ((t - startAMs) / durA).coerceIn(0.0, 1.0)
            val uB = ((t - startBMs) / durB).coerceIn(0.0, 1.0)
            // Smooth bell envelope peaking around 35% of window
            val wA = kotlin.math.sin(Math.PI * uA.coerceIn(0.0, 1.0))
            val wB = kotlin.math.sin(Math.PI * uB.coerceIn(0.0, 1.0))
            val p = wA * wB
            if (p > best) best = p
        }
        return best
    }

    /** Filters entries pharmacologically active at [nowMs]. Excludes local-only (topical) routes. */
    fun activeEntries(
        entries: List<DoseEntry>,
        nowMs: Long,
        windowMsFor: (DoseEntry) -> Long,
    ): List<DoseEntry> = entries.filter { e ->
        if (e.route.isLocalOnly || e.timestampMs > nowMs) return@filter false
        val win = windowMsFor(e)
        nowMs <= e.timestampMs + win
    }
}
