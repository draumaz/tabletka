package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.DoseQuantity
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.domain.SubstanceCategory
import xyz.draumaz.tabletka.domain.UnitFamily
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

data class ActiveSubstanceState(
    val substance: String,
    val unit: String,
    val family: UnitFamily,
    val remainingAmount: Double,
    val occasionTotal: Double,
    val fractionRemaining: Double,
    val lastDoseId: String,
    val lastDoseMs: Long,
    val estimatedClearMs: Long,
    val estimatedBac: Double? = null,
)

data class BodyLevelSeries(
    val substance: String,
    val unit: String,
    val points: List<Pair<Long, Double>>, // (timestampMs, amountInBody)
    val peakAmount: Double,
) {
    val normalizedPoints: List<Pair<Long, Double>>
        get() = if (peakAmount > 1e-9) points.map { it.first to (it.second / peakAmount) } else points
}

/** The common unit and amount for combining entries on a single body-load curve. */
internal fun DoseEntry.bodyLoadQuantity(): Pair<String, Double> =
    when (val q = DoseQuantity.parse(amount, unit, substance)) {
        is DoseQuantity.Mass -> "mg" to q.milligrams
        is DoseQuantity.Volume -> "mL" to q.milliliters
        is DoseQuantity.Count -> q.normalizedUnit to q.count
    }

data class SteadyStateResult(
    val points: List<Pair<Double, Double>>, // (hours, mgInBody)
    val peakMg: Double,
    val troughMg: Double,
    val hoursToSteadyState: Double,
    val accumulationRatio: Double,
)

object BodyLevelsEngine {
    const val ACTIVE_FLOOR = 0.03
    const val TAIL_HALF_LIVES = 14.0

    // The chart and Active now both use fractionInBody with ka = 4 * ke.
    // Solve once in half-lives so the projected end includes the absorption phase.
    private val activeHalfLives: Double = run {
        var low = 0.0
        var high = TAIL_HALF_LIVES
        repeat(32) {
            val mid = (low + high) / 2
            if (PkModel.fractionInBody(mid, PkModel.LN2) > ACTIVE_FLOOR) low = mid else high = mid
        }
        high
    }

    internal fun activeDurationMs(halfLifeMinutes: Double): Long =
        kotlin.math.ceil(activeHalfLives * halfLifeMinutes * 60_000).toLong()

    /** Calculates currently active substances above the 3% active floor. */
    fun activeNow(
        entries: List<DoseEntry>,
        nowMs: Long,
        weightKg: Double,
        categoryFor: (String) -> SubstanceCategory,
        halfLifeMinFor: (String) -> Double?,
        isZeroOrder: (String) -> Boolean = { it.equals("alcohol", true) || it.equals("ethanol", true) },
    ): List<ActiveSubstanceState> {
        val eligible = entries.filter {
            !it.route.isLocalOnly && !it.isUnknownDose && it.timestampMs <= nowMs &&
                categoryFor(it.substance).modelsBodyLoad
        }
        val grouped = eligible.groupBy {
            val q = DoseQuantity.parse(it.amount, it.unit, it.substance)
            it.substance to q.family
        }
        val out = mutableListOf<ActiveSubstanceState>()
        for ((key, group) in grouped) {
            val (name, family) = key
            val sorted = group.sortedBy { it.timestampMs }
            if (isZeroOrder(name) && family == UnitFamily.MASS) {
                val vmax = PkModel.scaledVmaxMgPerMin(125.0, weightKg)
                val ka = PkModel.estimateKa(45.0, 0.003)
                val zDoses = sorted.mapNotNull { d ->
                    val mg = DoseQuantity.parse(d.amount, d.unit, d.substance).toMilligrams() ?: return@mapNotNull null
                    PkModel.ZeroOrderDose(d.timestampMs / 60_000.0, d.effectiveEndMs / 60_000.0, mg * 0.85)
                }
                if (zDoses.isEmpty()) continue
                val course = PkModel.ZeroOrderCourse(zDoses, ka, vmax)
                val nowMin = nowMs / 60_000.0
                val remMg = course.inBodyMg(nowMin)
                val circMg = course.circulatingMg(nowMin)
                val occasionMg = sorted.filter { it.timestampMs >= nowMs - 24L * 3_600_000L }
                    .sumOf { DoseQuantity.parse(it.amount, it.unit, it.substance).toMilligrams() ?: 0.0 }
                    .coerceAtLeast(remMg)
                if (occasionMg > 0 && remMg >= occasionMg * ACTIVE_FLOOR) {
                    val bac = PkModel.bacFromCirculatingMg(circMg, 0.62, weightKg)
                    val clearMs = (course.clearanceTimeMin() * 60_000.0).toLong()
                    out.add(
                        ActiveSubstanceState(
                            substance = name,
                            unit = "g",
                            family = family,
                            remainingAmount = remMg / 1000.0,
                            occasionTotal = occasionMg / 1000.0,
                            fractionRemaining = (remMg / occasionMg).coerceIn(0.0, 1.0),
                            lastDoseId = sorted.last().id,
                            lastDoseMs = sorted.last().timestampMs,
                            estimatedClearMs = clearMs,
                            estimatedBac = bac,
                        )
                    )
                }
            } else {
                val hlMin = halfLifeMinFor(name) ?: continue
                if (hlMin <= 0.0) continue
                val ke = PkModel.eliminationRate(hlMin)
                val ka = 4.0 * ke
                var rem = 0.0
                var total = 0.0
                val unitLabel = when (family) {
                    UnitFamily.MASS -> "mg"
                    UnitFamily.VOLUME -> "mL"
                    UnitFamily.COUNT -> sorted.last().unit
                }
                for (d in sorted) {
                    val ageMin = (nowMs - d.timestampMs) / 60_000.0
                    if (ageMin > 10.0 * hlMin) continue
                    val q = DoseQuantity.parse(d.amount, d.unit, d.substance)
                    val v = when (q) {
                        is DoseQuantity.Mass -> q.milligrams
                        is DoseQuantity.Volume -> q.milliliters
                        is DoseQuantity.Count -> q.count
                    }
                    total += v
                    rem += v * PkModel.fractionInBody(ageMin, ke, ka)
                }
                if (total > 0.0 && rem >= total * ACTIVE_FLOOR) {
                    val clearMin = -ln(ACTIVE_FLOOR) / ke
                    val clearMs = sorted.last().timestampMs + (clearMin * 60_000.0).toLong()
                    out.add(
                        ActiveSubstanceState(
                            substance = name,
                            unit = unitLabel,
                            family = family,
                            remainingAmount = rem,
                            occasionTotal = total,
                            fractionRemaining = (rem / total).coerceIn(0.0, 1.0),
                            lastDoseId = sorted.last().id,
                            lastDoseMs = sorted.last().timestampMs,
                            estimatedClearMs = clearMs,
                        )
                    )
                }
            }
        }
        return out.sortedByDescending { it.fractionRemaining }
    }

    /** The card is ranked by fraction remaining, but navigation follows the latest active dose. */
    fun activeSessionId(active: List<ActiveSubstanceState>, sessions: List<Session>): String? {
        val latest = active.maxByOrNull { it.lastDoseMs } ?: return null
        return sessions.firstOrNull { session -> session.doses.any { it.id == latest.lastDoseId } }?.id
    }

    /** Samples historic body-load curves across [startMs..endMs] normalized to each substance's peak. */
    fun sampleHistory(
        entries: List<DoseEntry>,
        startMs: Long,
        endMs: Long,
        categoryFor: (String) -> SubstanceCategory,
        halfLifeMinFor: (String) -> Double?,
        targetPoints: Int = 96,
    ): List<BodyLevelSeries> {
        if (endMs <= startMs || targetPoints < 2) return emptyList()
        val eligible = entries.filter {
            !it.route.isLocalOnly && !it.isUnknownDose &&
                categoryFor(it.substance).modelsBodyLoad &&
                it.timestampMs <= endMs
        }
        // Keep incompatible units separate. The chart exposes these amounts directly.
        data class SampleDose(val timeMs: Long, val amount: Double)
        val groups = linkedMapOf<Pair<String, String>, MutableList<SampleDose>>()
        for (entry in eligible) {
            val (unit, amount) = entry.bodyLoadQuantity()
            groups.getOrPut(entry.substance to unit) { mutableListOf() }.add(SampleDose(entry.timestampMs, amount))
        }
        return groups.mapNotNull { (key, doses) ->
            val (name, unit) = key
            val hlMin = halfLifeMinFor(name) ?: return@mapNotNull null
            if (hlMin <= 0.0) return@mapNotNull null
            val ke = PkModel.eliminationRate(hlMin)
            val ka = 4.0 * ke
            val cutoffMs = (TAIL_HALF_LIVES * hlMin * 60_000.0).toLong()
            val relevant = doses.filter { it.timeMs >= startMs - cutoffMs }
            if (relevant.isEmpty()) return@mapNotNull null
            val times = sortedSetOf<Long>()
            for (i in 0 until targetPoints) {
                times += startMs + ((endMs - startMs) * i) / (targetPoints - 1)
            }
            // The amount jumps at intake. Sample both sides so interpolation never
            // attributes part of the dose to a time before it was taken.
            for (dose in relevant) {
                if (dose.timeMs > startMs) times += dose.timeMs - 1
                if (dose.timeMs >= startMs) times += dose.timeMs
            }
            val pts = ArrayList<Pair<Long, Double>>(times.size)
            var peak = 0.0
            for (tMs in times) {
                var sum = 0.0
                for (d in relevant) {
                    val ageMin = (tMs - d.timeMs) / 60_000.0
                    if (ageMin < 0.0 || ageMin > TAIL_HALF_LIVES * hlMin) continue
                    sum += d.amount * PkModel.fractionInBody(ageMin, ke, ka)
                }
                if (sum > peak) peak = sum
                pts.add(tMs to sum)
            }
            if (peak <= 1e-6) null else BodyLevelSeries(name, unit, pts, peak)
        }.sortedByDescending { it.peakAmount }
    }

    /** Steady-state accumulation projector for repeated dosing schedules. */
    fun projectSteadyState(
        doseMg: Double,
        intervalHours: Double,
        halfLifeHours: Double,
        totalDoses: Int = 12,
        pointsPerInterval: Int = 12,
    ): SteadyStateResult {
        val safeInterval = intervalHours.coerceIn(1.0, 720.0)
        val safeHl = halfLifeHours.coerceIn(0.25, 1000.0)
        val ke = PkModel.LN2 / safeHl
        val ka = 4.0 * ke
        val totalH = safeInterval * totalDoses
        val steps = (totalDoses * pointsPerInterval).coerceIn(24, 240)
        val pts = ArrayList<Pair<Double, Double>>(steps + 1)
        for (i in 0..steps) {
            val h = totalH * i / steps
            var sum = 0.0
            for (k in 0 until totalDoses) {
                val age = h - k * safeInterval
                if (age >= 0.0) sum += doseMg * PkModel.fractionInBody(age, ke, ka)
            }
            pts.add(h to sum)
        }
        val lastInterval = pts.takeLast(pointsPerInterval + 1).map { it.second }
        val peak = lastInterval.maxOrNull() ?: doseMg
        val trough = lastInterval.minOrNull() ?: 0.0
        val ratio = 1.0 / (1.0 - exp(-ke * safeInterval)).coerceAtLeast(1e-6)
        return SteadyStateResult(
            points = pts,
            peakMg = peak,
            troughMg = trough,
            hoursToSteadyState = safeHl * 5.0,
            accumulationRatio = ratio,
        )
    }

    /** Estimates residual caffeine (mg) at target bedtime hour (e.g. 23:00). */
    fun caffeineAtBedtimeMg(
        entries: List<DoseEntry>,
        bedtimeMs: Long,
        halfLifeMinutes: Double = 300.0,
    ): Double {
        val ke = PkModel.eliminationRate(halfLifeMinutes)
        return entries
            .filter { it.substance.equals("caffeine", true) && !it.isUnknownDose && it.timestampMs <= bedtimeMs }
            .sumOf { d ->
                val ageMin = (bedtimeMs - d.timestampMs) / 60_000.0
                val mg = DoseQuantity.parse(d.amount, d.unit, d.substance).toMilligrams() ?: d.amount
                if (ageMin <= 48.0 * 60.0) mg * PkModel.fractionInBody(ageMin, ke, 4.0 * ke) else 0.0
            }
    }
}
