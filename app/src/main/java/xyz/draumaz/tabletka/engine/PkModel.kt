package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.EsterPkProfile
import xyz.draumaz.tabletka.domain.ReleaseProfile
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Pure pharmacokinetic mathematical core.
 * All time arguments are in minutes except Depot Ester PK, which operates in days.
 */
object PkModel {
    const val LN2 = 0.6931471805599453
    const val EPS = 1e-10
    const val ALCOHOL_SIGMA_LN_CL = 0.22
    const val Z_90 = 1.2815515655446004

    fun eliminationRate(halfLifeMinutes: Double): Double =
        if (halfLifeMinutes > 0.0) LN2 / halfLifeMinutes else 0.0

    /** One-compartment Bateman shape function with L'Hôpital limit as ka -> ke. */
    fun concentration(tMin: Double, ke: Double, ka: Double = 4.0 * ke): Double {
        if (tMin <= 0.0 || ke <= 0.0 || ka <= 0.0) return 0.0
        if (abs(ka - ke) < EPS) return (ke * tMin * exp(-ke * tMin)).coerceAtLeast(0.0)
        return max(0.0, (ka / (ka - ke)) * (exp(-ke * tMin) - exp(-ka * tMin)))
    }

    fun tmax(ke: Double, ka: Double): Double {
        if (ke <= 0.0 || ka <= 0.0) return 0.0
        if (abs(ka - ke) < EPS) return 1.0 / ke
        return ln(ka / ke) / (ka - ke)
    }

    /** Estimates absorption rate ka from observed Tmax and elimination rate ke via Newton-Raphson. */
    fun estimateKa(targetTmaxMin: Double, ke: Double): Double {
        if (targetTmaxMin <= 0.0 || ke <= 0.0) return 4.0 * ke
        // Maximum possible Tmax for ka > ke is 1/ke (achieved as ka -> ke+)
        if (targetTmaxMin >= 1.0 / ke) return 1.01 * ke
        var ka = max(4.0 * ke, 1.01 * ke)
        for (i in 0 until 50) {
            val diff = ka - ke
            val f = ln(ka / ke) / diff - targetTmaxMin
            val df = ((diff / ka) - ln(ka / ke)) / (diff * diff)
            if (abs(df) < 1e-18) break
            val next = (ka - f / df).coerceAtLeast(1.01 * ke)
            if (abs(next - ka) < 1e-6) return next
            ka = next
        }
        return if (ka.isFinite() && ka > ke) ka else 4.0 * ke
    }

    fun plasmaConcentrationMgPerL(
        tMin: Double,
        doseMg: Double,
        bioavailability: Double,
        vdLPerKg: Double,
        weightKg: Double,
        ke: Double,
        ka: Double,
    ): Double {
        val denom = vdLPerKg * weightKg
        if (denom <= 0.0 || doseMg <= 0.0 || bioavailability <= 0.0) return 0.0
        return (bioavailability * doseMg / denom) * concentration(tMin, ke, ka)
    }

    fun molarConcentrationMolPerL(mgPerL: Double, molecularWeight: Double): Double =
        if (molecularWeight > 0.0) mgPerL / 1000.0 / molecularWeight else 0.0

    fun freeNanomolar(mgPerL: Double, molecularWeight: Double, fu: Double): Double =
        molarConcentrationMolPerL(mgPerL, molecularWeight) * 1e9 * fu.coerceIn(0.0, 1.0)

    fun hillOccupancy(conc: Double, halfMax: Double, hill: Double = 1.0): Double {
        if (conc <= 0.0 || halfMax <= 0.0) return 0.0
        if (abs(hill - 1.0) < 1e-9) return conc / (halfMax + conc)
        val ch = conc.pow(hill)
        val kh = halfMax.pow(hill)
        return ch / (kh + ch)
    }

    /** Total uneliminated fraction remaining in body (gut + central compartment). */
    fun fractionInBody(tMin: Double, ke: Double, ka: Double = 4.0 * ke): Double {
        if (tMin <= 0.0) return 1.0
        if (ke <= 0.0 || ka <= 0.0) return 1.0
        if (abs(ka - ke) < EPS) return ((1.0 + ke * tMin) * exp(-ke * tMin)).coerceIn(0.0, 1.0)
        return ((ka * exp(-ke * tMin) - ke * exp(-ka * tMin)) / (ka - ke)).coerceIn(0.0, 1.0)
    }

    /** Fixed 1-minute RK4 integration of Michaelis-Menten saturable elimination. */
    fun saturableEliminationMgPerL(
        durationMinutes: Int,
        doseMg: Double,
        bioavailability: Double,
        vdLPerKg: Double,
        weightKg: Double,
        ka: Double,
        vmaxMgPerLMin: Double,
        kmMgPerL: Double,
    ): DoubleArray {
        val out = DoubleArray(durationMinutes + 1)
        val vol = (vdLPerKg * weightKg).coerceAtLeast(1.0)
        val scale = bioavailability * doseMg / vol
        var g = 1.0
        var c = 0.0
        out[0] = 0.0
        val h = 1.0
        fun dg(gv: Double) = -ka * gv
        fun dc(gv: Double, cv: Double) = ka * gv * scale - (vmaxMgPerLMin * max(0.0, cv)) / (kmMgPerL + max(0.0, cv))
        for (t in 1..durationMinutes) {
            val k1g = dg(g); val k1c = dc(g, c)
            val k2g = dg(g + 0.5 * h * k1g); val k2c = dc(g + 0.5 * h * k1g, c + 0.5 * h * k1c)
            val k3g = dg(g + 0.5 * h * k2g); val k3c = dc(g + 0.5 * h * k2g, c + 0.5 * h * k2c)
            val k4g = dg(g + h * k3g); val k4c = dc(g + h * k3g, c + h * k3c)
            g = (g + (h / 6.0) * (k1g + 2 * k2g + 2 * k3g + k4g)).coerceAtLeast(0.0)
            c = (c + (h / 6.0) * (k1c + 2 * k2c + 2 * k3c + k4c)).coerceAtLeast(0.0)
            out[t] = c
        }
        return out
    }

    /** Fixed 1-minute RK4 integration of saturable prodrug activation -> active metabolite. */
    fun saturableProdrugActivation(
        durationMinutes: Int,
        doseMg: Double,
        bioavailability: Double,
        vdLPerKg: Double,
        weightKg: Double,
        ka: Double,
        keParent: Double,
        vmax: Double,
        km: Double,
        fConv: Double,
        keMetabolite: Double,
    ): Pair<DoubleArray, DoubleArray> {
        val parent = DoubleArray(durationMinutes + 1)
        val met = DoubleArray(durationMinutes + 1)
        val scale = bioavailability * doseMg / (vdLPerKg * weightKg).coerceAtLeast(1.0)
        var g = 1.0; var p = 0.0; var m = 0.0
        val h = 1.0
        for (t in 1..durationMinutes) {
            fun step(gv: Double, pv: Double, mv: Double): Triple<Double, Double, Double> {
                val sat = vmax * max(0.0, pv) / (km + max(0.0, pv))
                return Triple(
                    -ka * gv,
                    ka * gv * scale - keParent * max(0.0, pv) - sat,
                    fConv * sat - keMetabolite * max(0.0, mv),
                )
            }
            val k1 = step(g, p, m)
            val k2 = step(g + 0.5 * h * k1.first, p + 0.5 * h * k1.second, m + 0.5 * h * k1.third)
            val k3 = step(g + 0.5 * h * k2.first, p + 0.5 * h * k2.second, m + 0.5 * h * k2.third)
            val k4 = step(g + h * k3.first, p + h * k3.second, m + h * k3.third)
            g = max(0.0, g + h / 6.0 * (k1.first + 2 * k2.first + 2 * k3.first + k4.first))
            p = max(0.0, p + h / 6.0 * (k1.second + 2 * k2.second + 2 * k3.second + k4.second))
            m = max(0.0, m + h / 6.0 * (k1.third + 2 * k2.third + 2 * k3.third + k4.third))
            parent[t] = p
            met[t] = m
        }
        return parent to met
    }

    /** Zero-order (alcohol) single-dose body mass in mg. */
    fun zeroOrderInBodyMg(
        tMin: Double,
        doseMg: Double,
        bioavailability: Double,
        ka: Double,
        vmaxMgPerMin: Double,
    ): Double {
        if (tMin <= 0.0) return 0.0
        val absorbed = bioavailability * doseMg * (1.0 - exp(-ka * tMin))
        return max(0.0, absorbed - vmaxMgPerMin * tMin)
    }

    fun zeroOrderPeakMinutes(doseMg: Double, bioavailability: Double, ka: Double, vmaxMgPerMin: Double): Double {
        val fdKa = bioavailability * doseMg * ka
        return if (vmaxMgPerMin < fdKa && ka > 0.0) -ln(vmaxMgPerMin / fdKa) / ka else 0.0
    }

    fun scaledVmaxMgPerMin(vmaxRef: Double, weightKg: Double, weightRefKg: Double = 70.0): Double =
        vmaxRef * (weightKg.coerceIn(20.0, 300.0) / weightRefKg)

    fun bacFromCirculatingMg(circulatingMg: Double, vdLPerKg: Double, weightKg: Double): Double {
        val volL = vdLPerKg * weightKg.coerceIn(20.0, 300.0)
        return if (volL > 0.0) (circulatingMg / volL) / 10_000.0 else 0.0
    }

    /**
     * Exact event-driven solver for multi-dose zero-order (alcohol) intake, supporting both
     * boluses and constant-rate sipping intervals with analytical zero-crossing knot splitting.
     */
    data class ZeroOrderDose(
        val startMin: Double,
        val endMin: Double,
        val mgAbsorbed: Double, // F * doseMg
    )

    class ZeroOrderCourse(
        doses: List<ZeroOrderDose>,
        private val ka: Double,
        private val vmaxMgPerMin: Double,
    ) {
        private data class Knot(val tMin: Double, val gut: Double, val circ: Double, val rate: Double)
        private val knots = ArrayList<Knot>()

        init {
            if (doses.isNotEmpty() && vmaxMgPerMin > 0.0) {
                val events = sortedSetOf<Double>()
                for (d in doses) {
                    events.add(d.startMin)
                    if (d.endMin > d.startMin) events.add(d.endMin)
                }
                val times = events.toList()
                var g = 0.0
                var c = 0.0
                for (i in times.indices) {
                    val t = times[i]
                    // Add instantaneous boluses at t
                    for (d in doses) {
                        if (abs(d.endMin - d.startMin) < 1e-9 && abs(d.startMin - t) < 1e-9) {
                            g += d.mgAbsorbed
                        }
                    }
                    // Sum active sipping rates on [t, nextT)
                    val rate = if (i < times.lastIndex) {
                        doses.sumOf { d ->
                            if (d.endMin > d.startMin && d.startMin <= t + 1e-9 && d.endMin > t + 1e-9) {
                                d.mgAbsorbed / (d.endMin - d.startMin)
                            } else 0.0
                        }
                    } else 0.0
                    knots.add(Knot(t, g, c, rate))
                    if (i < times.lastIndex) {
                        val dt = times[i + 1] - t
                        val (ng, nc) = advance(g, c, rate, dt)
                        g = ng
                        c = nc
                    }
                }
            }
        }

        private fun advance(g0: Double, c0: Double, rate: Double, dt: Double): Pair<Double, Double> {
            if (dt <= 0.0) return g0 to c0
            val eq = rate / ka
            val gEnd = max(0.0, eq + (g0 - eq) * exp(-ka * dt))
            val absorbed = rate * dt + (g0 - gEnd)
            // Analytical zero-crossing check when c == 0, net inflow starts negative (ka*g0 < vmax)
            // but sustained sipping (rate > vmax) pushes g(t) up past vmax/ka during this interval.
            val cNoFloor = c0 + absorbed - vmaxMgPerMin * dt
            if (c0 <= 1e-12 && rate > vmaxMgPerMin && ka * g0 < vmaxMgPerMin) {
                val num = vmaxMgPerMin - rate
                val den = ka * g0 - rate
                if (den < 0.0 && num < 0.0 && num > den) {
                    val tStar = -(1.0 / ka) * ln(num / den)
                    if (tStar in 0.0..dt) {
                        val (gMid, _) = advanceSimple(g0, c0, rate, tStar)
                        val (_, cEnd) = advanceSimple(gMid, 0.0, rate, dt - tStar)
                        return gEnd to max(0.0, cEnd)
                    }
                }
            }
            return gEnd to max(0.0, cNoFloor)
        }

        private fun advanceSimple(g0: Double, c0: Double, rate: Double, dt: Double): Pair<Double, Double> {
            val eq = rate / ka
            val gEnd = max(0.0, eq + (g0 - eq) * exp(-ka * dt))
            val absorbed = rate * dt + (g0 - gEnd)
            return gEnd to max(0.0, c0 + absorbed - vmaxMgPerMin * dt)
        }

        fun stateAt(tMin: Double): Pair<Double, Double> {
            if (knots.isEmpty() || tMin < knots.first().tMin) return 0.0 to 0.0
            var idx = 0
            for (i in knots.indices) {
                if (knots[i].tMin <= tMin) idx = i else break
            }
            val k = knots[idx]
            return advance(k.gut, k.circ, k.rate, tMin - k.tMin)
        }

        fun inBodyMg(tMin: Double): Double {
            val (g, c) = stateAt(tMin)
            return g + c
        }

        fun circulatingMg(tMin: Double): Double = stateAt(tMin).second

        fun clearanceTimeMin(): Double {
            if (knots.isEmpty()) return 0.0
            val last = knots.last()
            var t = last.tMin
            var (g, c) = last.gut to last.circ
            if (c <= 1.0 && ka * g <= vmaxMgPerMin) return t
            val step = 1.0
            val maxT = t + 72.0 * 60.0
            while (t < maxT && (c > 1.0 || ka * g > vmaxMgPerMin)) {
                val next = advance(g, c, 0.0, step)
                g = next.first
                c = next.second
                t += step
            }
            return t
        }
    }

    /** Returns (earliestClearMin, medianClearMin, latestClearMin) for an 80% clearance band. */
    fun alcoholClearanceBand(doses: List<ZeroOrderDose>, ka: Double, vmaxMedian: Double): Triple<Double, Double, Double> {
        val fast = ZeroOrderCourse(doses, ka, vmaxMedian * exp(Z_90 * ALCOHOL_SIGMA_LN_CL)).clearanceTimeMin()
        val med = ZeroOrderCourse(doses, ka, vmaxMedian).clearanceTimeMin()
        val slow = ZeroOrderCourse(doses, ka, vmaxMedian * exp(-Z_90 * ALCOHOL_SIGMA_LN_CL)).clearanceTimeMin()
        return Triple(fast, med, slow)
    }

    /** 3-compartment Depot Ester PK (time in days). Returns pg/mL (estradiol) or ng/dL (testosterone). */
    fun depotConcentration(tDays: Double, doseMg: Double, ester: EsterPkProfile): Double {
        if (tDays <= 0.0 || doseMg <= 0.0) return 0.0
        val eps = 1e-6
        val k1 = ester.k1
        val k2 = if (abs(ester.k2 - k1) < eps) ester.k2 + eps else ester.k2
        val k3 = when {
            abs(ester.k3 - k1) < eps -> ester.k3 + 2 * eps
            abs(ester.k3 - k2) < eps -> ester.k3 + eps
            else -> ester.k3
        }
        val term1 = exp(-k1 * tDays) / ((k1 - k2) * (k1 - k3))
        val term2 = exp(-k2 * tDays) / ((k1 - k2) * (k2 - k3))
        val term3 = exp(-k3 * tDays) / ((k1 - k3) * (k2 - k3))
        return max(0.0, doseMg * ester.d * k1 * k2 * (term1 - term2 + term3))
    }

    /** Multi-dose linear superposition across prior depot injections (timestamps in ms). */
    fun depotCourseConcentration(
        atMs: Long,
        doses: List<Triple<Long, Double, EsterPkProfile>>,
    ): Double = doses.sumOf { (tsMs, mg, ester) ->
        val dtDays = (atMs - tsMs) / 86_400_000.0
        if (dtDays > 0.0) depotConcentration(dtDays, mg, ester) else 0.0
    }
}

/**
 * Multi-input extended-release formulation kinetics with analytical antiderivative
 * and midpoint convolution for flat-rate consumption spans.
 */
object DoseKinetics {
    fun centralBolus(tMin: Double, profile: ReleaseProfile): Double {
        if (tMin <= 0.0 || profile.inputs.isEmpty()) return 0.0
        val ke = PkModel.eliminationRate(profile.halfLifeMinutes)
        val totalFrac = profile.inputs.sumOf { it.fraction }.coerceAtLeast(1e-9)
        var sum = 0.0
        for (inp in profile.inputs) {
            val f = inp.fraction / totalFrac
            val te = tMin - inp.lagMinutes
            if (te <= 0.0) continue
            val contrib = if (inp.kind == "zero_order") {
                val w = inp.param.coerceAtLeast(1.0)
                if (te <= w) (1.0 - exp(-ke * te)) / (ke * w)
                else ((1.0 - exp(-ke * w)) / (ke * w)) * exp(-ke * (te - w))
            } else {
                PkModel.concentration(te, ke, inp.param.coerceAtLeast(ke * 1.05))
            }
            sum += f * contrib
        }
        return max(0.0, sum)
    }

    /** Convolved over a flat-rate sipping/intake span of [durationMin] minutes. */
    fun centralSpan(tMin: Double, durationMin: Double, profile: ReleaseProfile): Double {
        if (durationMin <= 0.0) return centralBolus(tMin, profile)
        val slices = 16
        val dt = durationMin / slices
        var sum = 0.0
        for (i in 0 until slices) {
            val offset = (i + 0.5) * dt
            sum += centralBolus(tMin - offset, profile)
        }
        return sum / slices
    }

    /** Finds peak time and peak value using a 400-step scan + 40-iteration ternary search. */
    fun peak(profile: ReleaseProfile): Pair<Double, Double> {
        val end = (profile.inputs.maxOfOrNull {
            it.lagMinutes + if (it.kind == "zero_order") it.param else 5.0 / it.param.coerceAtLeast(1e-3)
        } ?: 600.0) + profile.halfLifeMinutes * 2.0
        val steps = 400
        var bestT = 0.0
        var bestV = 0.0
        for (i in 1..steps) {
            val t = end * i / steps
            val v = centralBolus(t, profile)
            if (v > bestV) {
                bestV = v
                bestT = t
            }
        }
        var lo = max(0.0, bestT - end / steps)
        var hi = min(end, bestT + end / steps)
        for (i in 0 until 40) {
            val m1 = lo + (hi - lo) / 3.0
            val m2 = hi - (hi - lo) / 3.0
            if (centralBolus(m1, profile) < centralBolus(m2, profile)) lo = m1 else hi = m2
        }
        val tOpt = (lo + hi) / 2.0
        return tOpt to centralBolus(tOpt, profile)
    }

    fun fractionInBody(tMin: Double, profile: ReleaseProfile): Double {
        if (tMin <= 0.0 || profile.inputs.isEmpty()) return 1.0
        val ke = PkModel.eliminationRate(profile.halfLifeMinutes)
        val totalFrac = profile.inputs.sumOf { it.fraction }.coerceAtLeast(1e-9)
        var sum = 0.0
        for (inp in profile.inputs) {
            val f = inp.fraction / totalFrac
            val te = tMin - inp.lagMinutes
            val remain = when {
                te <= 0.0 -> 1.0
                inp.kind == "zero_order" -> {
                    val w = inp.param.coerceAtLeast(1.0)
                    if (te <= w) {
                        val unReleased = 1.0 - te / w
                        val inCentral = (1.0 - exp(-ke * te)) / (ke * w)
                        (unReleased + inCentral).coerceIn(0.0, 1.0)
                    } else {
                        ((1.0 - exp(-ke * w)) / (ke * w)) * exp(-ke * (te - w))
                    }
                }
                else -> PkModel.fractionInBody(te, ke, inp.param.coerceAtLeast(ke * 1.05))
            }
            sum += f * remain.coerceIn(0.0, 1.0)
        }
        return sum.coerceIn(0.0, 1.0)
    }

    fun normalizedLevel(tMin: Double, profile: ReleaseProfile): Double {
        val (_, pVal) = peak(profile)
        return if (pVal > 1e-12) (centralBolus(tMin, profile) / pVal).coerceIn(0.0, 1.0) else 0.0
    }
}
