package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.SubstanceCategory
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tanh

/**
 * 3-axis homeostatic PopPK-PD effect projection engine with CYP DDI clearance
 * multipliers, 27-point quadrature uncertainty bands, and Borbély two-process SleepHorizon.
 */
object EffectEngine {
    const val FEELING_MAX = 1.5
    const val ENERGY_MAX = 3.6
    const val DELTA_HR_MAX = 42.0
    const val DELTA_SBP_MAX = 44.0

    data class DrugInput(
        val substance: String,
        val category: SubstanceCategory,
        val timestampMs: Long,
        val amountMg: Double,
        val halfLifeHours: Double,
        val tmaxHours: Double = 1.5,
        val bioavailability: Double = 0.75,
        val vdLPerKg: Double = 3.0,
        val isCypInhibitor: Boolean = false,
        val cypInhibitionStrength: Double = 0.0, // 0.25 weak, 0.55 mod, 0.85 strong
        val isCypInducer: Boolean = false,
        val cypInductionStrength: Double = 0.0, // 0.25 weak, 0.70 mod, 1.50 strong
        val isProdrug: Boolean = false,
        val referenceDoseMg: Double = 50.0,
        val caffeineA2aWeight: Double = 0.0,
        val melatoninWeight: Double = 0.0,
        val respOpioidWeight: Double = 0.0,
        val respAlcoholWeight: Double = 0.0,
        val respGabaWeight: Double = 0.0,
    )

    data class EffectPoint(
        val timestampMs: Long,
        val mood: Double, // -1.5..+1.5
        val focus: Double, // -3.6..+3.6
        val bodyPct: Double, // 0..100
        val deltaHr: Double, // bpm
        val deltaSbp: Double, // mmHg
        val respDanger: Double, // 0..3 (hazard >= 1.25)
        val caffeineA2a: Double, // 0..1
        val melatoninOcc: Double, // 0..1
        val sedation: Double,
        val wakefulness: Double,
    ) {
        val moodWord: String
            get() = when {
                mood <= -0.15 -> "Comedown"
                mood < 0.06 -> "Baseline"
                mood < 0.35 -> "Mild"
                mood < 0.85 -> "Good"
                else -> "Euphoric"
            }

        val focusWord: String
            get() = when {
                focus <= -0.45 -> "Exhausted"
                focus <= -0.15 -> "Foggy"
                focus < 0.15 -> "Baseline"
                focus < 0.65 -> "Light"
                focus < 1.80 -> "Clear"
                else -> "Driven"
            }

        val bodyWord: String
            get() = when {
                bodyPct < 15.0 -> "Calm"
                bodyPct < 35.0 -> "Active"
                bodyPct < 65.0 -> "Elevated"
                else -> "Strained"
            }

        val isRespHazard: Boolean get() = respDanger >= 1.25
    }

    data class BandPoint(
        val timestampMs: Long,
        val moodP10: Double,
        val moodMedian: Double,
        val moodP90: Double,
        val focusP10: Double,
        val focusMedian: Double,
        val focusP90: Double,
        val bodyP10: Double,
        val bodyMedian: Double,
        val bodyP90: Double,
        val deltaHrMedian: Double,
        val respDangerMedian: Double,
    )

    data class RandomEffects(
        val etaCl: Double = 0.0,
        val etaLag: Double = 0.0,
        val etaEc50: Double = 0.0,
    )

    /** Builds a clean DrugInput from a substance name/category/dose using sensible defaults. */
    fun buildDrugInput(
        substance: String,
        category: SubstanceCategory,
        timestampMs: Long,
        amountMg: Double,
        halfLifeMinutes: Double?,
        tmaxMinutes: Double?,
        bioavailability: Double?,
        referenceDoseMg: Double?,
        isStrongInhibitor: Boolean = false,
        isInducer: Boolean = false,
    ): DrugInput {
        val lower = substance.lowercase()
        val hlH = ((halfLifeMinutes ?: defaultHalfLifeMinutes(category)) / 60.0).coerceIn(0.25, 240.0)
        val tmH = ((tmaxMinutes ?: 75.0) / 60.0).coerceIn(0.08, 12.0)
        val ref = (referenceDoseMg ?: defaultRefDoseMg(category)).coerceAtLeast(0.1)
        return DrugInput(
            substance = substance,
            category = category,
            timestampMs = timestampMs,
            amountMg = amountMg.coerceAtLeast(0.0),
            halfLifeHours = hlH,
            tmaxHours = tmH,
            bioavailability = (bioavailability ?: 0.75).coerceIn(0.05, 1.0),
            isCypInhibitor = isStrongInhibitor,
            cypInhibitionStrength = if (isStrongInhibitor) 0.55 else 0.0,
            isCypInducer = isInducer,
            cypInductionStrength = if (isInducer) 0.70 else 0.0,
            referenceDoseMg = ref,
            caffeineA2aWeight = if (lower.contains("caffeine")) 1.0 else 0.0,
            melatoninWeight = if (lower.contains("melatonin")) 1.0 else 0.0,
            respOpioidWeight = if (category == SubstanceCategory.OPIOID) 1.0 else 0.0,
            respAlcoholWeight = if (lower.contains("alcohol") || lower.contains("ethanol")) 1.0 else 0.0,
            respGabaWeight = if (category == SubstanceCategory.BENZODIAZEPINE || category == SubstanceCategory.BARBITURATE ||
                lower == "ghb" || lower == "gbl" || lower == "1,4-butanediol"
            ) 1.0 else 0.0,
        )
    }

    private fun defaultHalfLifeMinutes(cat: SubstanceCategory): Double = when (cat) {
        SubstanceCategory.STIMULANT -> 360.0
        SubstanceCategory.EMPATHOGEN -> 480.0
        SubstanceCategory.PSYCHEDELIC -> 240.0
        SubstanceCategory.DISSOCIATIVE -> 180.0
        SubstanceCategory.OPIOID -> 240.0
        SubstanceCategory.BENZODIAZEPINE -> 600.0
        SubstanceCategory.CANNABINOID -> 180.0
        SubstanceCategory.DEPRESSANT -> 240.0
        else -> 360.0
    }

    private fun defaultRefDoseMg(cat: SubstanceCategory): Double = when (cat) {
        SubstanceCategory.STIMULANT -> 40.0
        SubstanceCategory.EMPATHOGEN -> 120.0
        SubstanceCategory.PSYCHEDELIC -> 0.15
        SubstanceCategory.OPIOID -> 20.0
        SubstanceCategory.BENZODIAZEPINE -> 10.0
        SubstanceCategory.CANNABINOID -> 15.0
        SubstanceCategory.DEPRESSANT -> 42_000.0
        else -> 50.0
    }

    fun simulate(
        doses: List<DrugInput>,
        startMs: Long,
        endMs: Long,
        weightKg: Double = 70.0,
        stepMinutes: Double = 30.0,
        eta: RandomEffects = RandomEffects(),
    ): List<EffectPoint> {
        if (endMs <= startMs) return emptyList()
        val model = Model(doses, weightKg, eta)
        val state = ModelState()
        val steps = ((endMs - startMs) / (stepMinutes * 60_000.0)).toInt().coerceIn(2, 600)
        return List(steps + 1) { i ->
            val tMs = startMs + (i * stepMinutes * 60_000.0).toLong()
            state.advance(model, tMs, stepMinutes / 60.0)
        }
    }

    /**
     * Keep the model's history at each half-hour sample. Between samples, advance a
     * copy of the preceding state to the cursor. This makes reversals independent of
     * drag history and avoids interpolating a later intake into an earlier reading.
     */
    class SessionTimeline(
        doses: List<DrugInput>,
        private val startMs: Long,
        private val endMs: Long,
        weightKg: Double = 70.0,
    ) {
        private class Checkpoint(val point: EffectPoint, val state: ModelState)

        private val model = Model(doses, weightKg, RandomEffects())
        private val checkpoints: List<Checkpoint>
        val samples: List<EffectPoint> get() = checkpoints.map { it.point }

        init {
            require(endMs >= startMs)
            val span = endMs - startMs
            // Cover the exact chart end, even for a partial last step or a very long session.
            val stepMs = maxOf(30 * 60_000L, ceil(span / 600.0).toLong())
            val steps = ceil(span.toDouble() / stepMs).toInt()
            val state = ModelState()
            var previousMs = startMs
            checkpoints = List(steps + 1) { i ->
                val time = if (i == steps) endMs else startMs + i * stepMs
                val deltaMs = if (i == 0) stepMs else time - previousMs
                val point = state.advance(model, time, deltaMs / 3_600_000.0)
                previousMs = time
                Checkpoint(point, state.copy())
            }
        }

        fun at(timeMs: Long): EffectPoint {
            val time = timeMs.coerceIn(startMs, endMs)
            val index = checkpoints.binarySearchBy(time) { it.point.timestampMs }
            if (index >= 0) return checkpoints[index].point
            val before = checkpoints[-index - 2]
            val hours = (time - before.point.timestampMs) / 3_600_000.0
            return before.state.copy().advance(model, time, hours)
        }
    }

    private data class PreparedDose(val input: DrugInput, val ke: Double, val ka: Double, val doseNorm: Double)

    private class Model(doses: List<DrugInput>, weightKg: Double, eta: RandomEffects) {
        private val wtScale = if (weightKg > 25.0) (weightKg / 70.0).coerceIn(0.65, 1.55) else 1.0
        private val clMultGlobal = run {
            val inh = doses.maxOfOrNull { it.cypInhibitionStrength } ?: 0.0
            val ind = doses.maxOfOrNull { it.cypInductionStrength } ?: 0.0
            max(0.25, (1.0 - inh * 0.5) * (1.0 + ind * 0.5))
        }
        val ec50Scale = exp(eta.etaEc50)
        private val lagScale = exp(eta.etaLag)
        private val clScale = exp(eta.etaCl) * clMultGlobal
        val prepared = doses.map { d ->
            val ke = (PkModel.LN2 / d.halfLifeHours) * clScale
            val ka = PkModel.estimateKa(d.tmaxHours * lagScale * 60.0, ke / 60.0) * 60.0
            val doseNorm = (d.amountMg / (d.referenceDoseMg * wtScale)).coerceIn(0.0, 4.0)
            PreparedDose(d, ke, ka, doseNorm)
        }
    }

    private data class ModelState(
        var depFast: Double = 0.0,
        var depSlow: Double = 0.0,
        var depSert: Double = 0.0,
        var cs: Double = 0.0,
        var cFast: Double = 0.0,
        var cogWear: Double = 0.0,
        var autWake: Double = 0.0,
        var centralWake: Double = 0.0,
        var sedState: Double = 0.0,
    ) {
        fun advance(model: Model, tMs: Long, dtH: Double): EffectPoint {
            var stimDrive = 0.0
            var empDrive = 0.0
            var psyDrive = 0.0
            var opDrive = 0.0
            var gabaDrive = 0.0
            var cbDrive = 0.0
            var dissDrive = 0.0
            var sumRespOp = 0.0
            var sumRespAlc = 0.0
            var sumRespGaba = 0.0
            var caffOcc = 0.0
            var melOcc = 0.0

            for ((d, ke, ka, doseNorm) in model.prepared) {
                val ageH = (tMs - d.timestampMs) / 3_600_000.0
                if (ageH <= 0.0 || ageH > 240.0) continue
                val concShape = PkModel.concentration(ageH, ke, ka)
                val expLevel = doseNorm * concShape / model.ec50Scale
                val occ = PkModel.hillOccupancy(expLevel, 0.35, 1.1)

                when (d.category) {
                    SubstanceCategory.STIMULANT, SubstanceCategory.EUGEROIC -> stimDrive += expLevel
                    SubstanceCategory.EMPATHOGEN -> {
                        empDrive += expLevel
                        stimDrive += 0.4 * expLevel
                    }
                    SubstanceCategory.PSYCHEDELIC -> psyDrive += expLevel
                    SubstanceCategory.DISSOCIATIVE -> dissDrive += expLevel
                    SubstanceCategory.OPIOID -> opDrive += expLevel
                    SubstanceCategory.BENZODIAZEPINE, SubstanceCategory.BARBITURATE,
                    SubstanceCategory.DEPRESSANT, SubstanceCategory.GABAPENTINOID,
                    SubstanceCategory.OREXIN_ANTAGONIST -> gabaDrive += expLevel
                    SubstanceCategory.CANNABINOID -> cbDrive += expLevel
                    else -> Unit
                }
                sumRespOp += d.respOpioidWeight * expLevel
                sumRespAlc += d.respAlcoholWeight * expLevel
                sumRespGaba += d.respGabaWeight * expLevel
                if (d.caffeineA2aWeight > 0) caffOcc = max(caffOcc, occ * d.caffeineA2aWeight)
                if (d.melatoninWeight > 0) melOcc = max(melOcc, occ * d.melatoninWeight)
            }

            // Vesicular depletion & opponent-process dynamics
            depFast = min(0.85, depFast * exp(-dtH / 6.0) + 0.14 * (stimDrive + empDrive) * dtH)
            val slowGate = PdModel.smoothstep(empDrive + 0.5 * stimDrive, 0.13, 0.21)
            depSlow = min(0.60, depSlow * exp(-dtH / 48.0) + 0.04 * slowGate * dtH)
            depSert = min(0.75, depSert * exp(-dtH / 36.0) + 0.12 * empDrive * dtH)

            val rawReward = 0.65 * stimDrive * (1.0 - 0.55 * depFast) +
                1.25 * empDrive * (1.0 - 0.60 * depSert) +
                0.70 * opDrive + 0.35 * gabaDrive + 0.40 * cbDrive + 0.45 * psyDrive + 0.25 * dissDrive

            val tauCs = if (rawReward > cs) 4.15 else 4.5
            cs += (rawReward - cs) * (1.0 - exp(-dtH / tauCs))
            val tauFast = if (rawReward > cFast) 0.5 else 2.5
            cFast += (rawReward - cFast) * (1.0 - exp(-dtH / tauFast))

            val moodRaw = rawReward - 0.32 * cs - 0.28 * depSlow - 0.20 * depSert
            val moodSoft = if (moodRaw > 0.95) 0.95 + 0.35 * tanh((moodRaw - 0.95) / 0.35) else moodRaw
            val mood = moodSoft.coerceIn(-FEELING_MAX, FEELING_MAX)

            // Arnsten inverted-U focus & cognitive wear
            val cortex = stimDrive + 0.5 * empDrive + 0.35 * caffOcc
            cogWear = min(1.4, cogWear * exp(-dtH / 14.0) + 0.07 * cortex * dtH)
            val invertedU = cortex * exp(-0.58 * max(0.0, cortex - 0.88))
            val sedTarget = 0.85 * gabaDrive + 0.60 * opDrive + 0.35 * cbDrive + 0.25 * dissDrive
            sedState += (sedTarget - sedState) * (1.0 - exp(-dtH / 0.55))
            val focus = (2.1 * invertedU - 0.65 * cogWear - 1.15 * sedState - 0.45 * psyDrive - 0.6 * dissDrive)
                .coerceIn(-ENERGY_MAX, ENERGY_MAX)

            // Peripheral autonomic + central wakefulness
            val autTarget = PkModel.hillOccupancy(5.06 * (0.45 * stimDrive + 0.70 * empDrive + 0.25 * psyDrive), 1.0, 1.45)
            val tauAut = if (autTarget > autWake) 0.55 else 2.20
            autWake += (autTarget - autWake) * (1.0 - exp(-dtH / tauAut))
            val cWakeTarget = PkModel.hillOccupancy(0.45 * (stimDrive + empDrive + 0.8 * caffOcc), 0.30, 1.1)
            centralWake += (cWakeTarget - centralWake) * (1.0 - exp(-dtH / 0.9))
            val bodyPct = (100.0 * (0.52 * autWake + 0.48 * centralWake)).coerceIn(0.0, 100.0)

            val deltaHr = (DELTA_HR_MAX * (0.65 * autWake + 0.25 * centralWake)).coerceIn(0.0, DELTA_HR_MAX)
            val deltaSbp = (DELTA_SBP_MAX * (0.70 * autWake + 0.15 * centralWake)).coerceIn(0.0, DELTA_SBP_MAX)

            // Respiratory depression synergy
            val respRaw = sumRespOp + 0.55 * sumRespAlc + 0.18 * sumRespGaba +
                2.2 * sumRespOp * (sumRespGaba + sumRespAlc) + 1.4 * sumRespAlc * sumRespGaba
            val respDanger = 3.0 * respRaw / (respRaw + 0.8)

            return EffectPoint(
                timestampMs = tMs,
                mood = mood,
                focus = focus,
                bodyPct = bodyPct,
                deltaHr = deltaHr,
                deltaSbp = deltaSbp,
                respDanger = respDanger,
                caffeineA2a = caffOcc,
                melatoninOcc = melOcc,
                sedation = sedState,
                wakefulness = autWake + (0.13 / 0.95) * centralWake * exp(-5.5 * autWake),
            )
        }
    }

    /** 27-point quadrature uncertainty bands across (etaCL, etaLag, etaEC50). */
    fun simulateWithBands(
        doses: List<DrugInput>,
        startMs: Long,
        endMs: Long,
        weightKg: Double = 70.0,
        stepMinutes: Double = 60.0,
    ): List<BandPoint> {
        val nodes = doubleArrayOf(-1.2816, 0.0, 1.2816)
        val w = doubleArrayOf(0.25, 0.50, 0.25)
        val sdCl = 0.30; val sdLag = 0.25; val sdEc50 = 0.28

        val runs = ArrayList<Pair<Double, List<EffectPoint>>>(27)
        for (i in 0..2) for (j in 0..2) for (k in 0..2) {
            val weight = w[i] * w[j] * w[k]
            val pts = simulate(
                doses, startMs, endMs, weightKg, stepMinutes,
                RandomEffects(nodes[i] * sdCl, nodes[j] * sdLag, nodes[k] * sdEc50),
            )
            runs.add(weight to pts)
        }
        val count = runs.firstOrNull()?.second?.size ?: return emptyList()
        fun weightedQuantile(values: List<Pair<Double, Double>>, q: Double): Double {
            val sorted = values.sortedBy { it.first }
            var cum = 0.0
            for ((v, wt) in sorted) {
                val mid = cum + 0.5 * wt
                if (mid >= q) return v
                cum += wt
            }
            return sorted.last().first
        }
        return List(count) { idx ->
            val ts = runs[0].second[idx].timestampMs
            val moods = runs.map { it.second[idx].mood to it.first }
            val focuses = runs.map { it.second[idx].focus to it.first }
            val bodies = runs.map { it.second[idx].bodyPct to it.first }
            val hrs = runs.map { it.second[idx].deltaHr to it.first }
            val resp = runs.map { it.second[idx].respDanger to it.first }
            BandPoint(
                timestampMs = ts,
                moodP10 = weightedQuantile(moods, 0.10),
                moodMedian = weightedQuantile(moods, 0.50),
                moodP90 = weightedQuantile(moods, 0.90),
                focusP10 = weightedQuantile(focuses, 0.10),
                focusMedian = weightedQuantile(focuses, 0.50),
                focusP90 = weightedQuantile(focuses, 0.90),
                bodyP10 = weightedQuantile(bodies, 0.10),
                bodyMedian = weightedQuantile(bodies, 0.50),
                bodyP90 = weightedQuantile(bodies, 0.90),
                deltaHrMedian = weightedQuantile(hrs, 0.50),
                respDangerMedian = weightedQuantile(resp, 0.50),
            )
        }
    }

    /** Borbély two-process sleep horizon returning estimated consolidated sleep onset timestamp. */
    fun estimateSleepOnsetMs(
        points: List<EffectPoint>,
        wakeHourOfDay: Double = 7.0,
        bedHourOfDay: Double = 23.0,
        dayStartMs: Long,
    ): Long? {
        if (points.isEmpty()) return null
        val cPeakHour = (wakeHourOfDay + 9.5) % 24.0
        fun processS(hoursAwake: Double) = 1.0 - (1.0 - 0.18) * exp(-max(0.0, hoursAwake) / 18.2)
        fun processC(hourOfDay: Double) = 0.16 * cos(2.0 * PI * (hourOfDay - cPeakHour) / 24.0)
        val habAwake = ((bedHourOfDay - wakeHourOfDay) + 24.0) % 24.0
        val theta = processS(habAwake) - processC(bedHourOfDay)

        val propensities = points.map { pt ->
            val hFromDayStart = (pt.timestampMs - dayStartMs) / 3_600_000.0
            val hourOfDay = ((hFromDayStart % 24.0) + 24.0) % 24.0
            val hoursAwake = max(0.0, hFromDayStart - wakeHourOfDay)
            val sEff = processS(hoursAwake) * (1.0 - 0.30 * pt.caffeineA2a)
            val melEff = (0.14 * pt.melatoninOcc) / (1.0 + 9.0 * pt.wakefulness)
            val prop = sEff - processC(hourOfDay) - (0.95 * pt.wakefulness - 0.34 * pt.sedation - melEff) - theta
            Triple(pt.timestampMs, prop, pt.wakefulness)
        }
        val minStartMs = dayStartMs + ((bedHourOfDay - 1.0) * 3_600_000.0).toLong()
        val consolidatedMs = 3L * 3_600_000L
        for (i in propensities.indices) {
            val (ts, prop, w0) = propensities[i]
            if (ts < minStartMs || prop < 0.0) continue
            val ok = propensities.drop(i).takeWhile { it.first <= ts + consolidatedMs }.all { (_, pj, wj) ->
                pj >= -0.02 && !(wj > 0.12 && wj > w0 + 0.005) && !(wj > 0.05 && wj > w0 + 0.020)
            }
            if (ok) return ts
        }
        return null
    }
}
