package xyz.draumaz.tabletka.engine

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Pharmacodynamic right-shift tolerance ODE core.
 * Effective EC50 shifts right by S = exp(sAcute + sAdaptive + sDeep + sSynthesis) >= 1.
 */
object PdModel {
    fun shift(sAcute: Double, sAdaptive: Double, sDeep: Double, sSynthesis: Double): Double =
        exp((sAcute + sAdaptive + sDeep + sSynthesis).coerceAtLeast(0.0))

    /** Closed-form leaky exponential integration step. */
    fun stepShift(
        current: Double,
        dtMinutes: Double,
        tauMinutes: Double,
        sMax: Double,
        occupancy: Double,
        drive: Double = 1.0,
    ): Double {
        if (dtMinutes <= 0.0 || tauMinutes <= 0.0) return current
        val target = max(0.0, sMax) * occupancy.coerceIn(0.0, 1.0) * max(0.0, drive)
        return target + (current - target) * exp(-dtMinutes / tauMinutes)
    }

    fun smoothstep(value: Double, edge0: Double, edge1: Double): Double {
        if (edge1 <= edge0) return if (value >= edge1) 1.0 else 0.0
        val u = ((value - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return u * u * (3.0 - 2.0 * u)
    }

    /** Response attenuation fraction given reported occupancy and right-shift S >= 1. */
    fun responseFraction(reportedOccupancy: Double, shift: Double, occupancyCap: Double = 1.0): Double {
        val oEff = min(0.999999, min(reportedOccupancy, occupancyCap)).coerceAtLeast(0.0)
        val r = oEff / (1.0 - oEff)
        return ((r + 1.0) / (r + max(1.0, shift))).coerceIn(0.0, 1.0)
    }

    /** Gaddum competitive occupancy combination across ligands sharing a receptor. */
    fun gaddumOccupancy(occupancies: List<Double>): Double {
        var rSum = 0.0
        for (o in occupancies) {
            if (o >= 1.0) return 1.0
            if (o > 0.0) rSum += o / (1.0 - o)
        }
        return if (rSum <= 0.0) 0.0 else rSum / (1.0 + rSum)
    }

    /** Solves time (minutes) for multi-layer shift exp(sum s_i * exp(-t / tau_i)) to decay to [targetShift]. */
    fun shiftDecayMinutes(
        layers: List<Pair<Double, Double>>, // (shiftExponent, tauMinutes)
        targetShift: Double = 1.10,
    ): Double {
        val active = layers.filter { it.first > 1e-6 && it.second > 0.0 }
        if (active.isEmpty()) return 0.0
        fun eval(t: Double): Double = exp(active.sumOf { (s, tau) -> s * exp(-t / tau) })
        if (eval(0.0) <= targetShift) return 0.0
        var hi = 60.0
        val maxHi = 2_628_000.0 // ~5 years
        while (hi < maxHi && eval(hi) > targetShift) hi *= 2.0
        hi = min(hi, maxHi)
        var lo = 0.0
        for (i in 0 until 60) {
            val mid = (lo + hi) / 2.0
            if (eval(mid) > targetShift) lo = mid else hi = mid
        }
        return hi
    }
}
