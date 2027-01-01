package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.DurationProfile
import xyz.draumaz.tabletka.domain.SubstanceCategory
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Acute effect curve renderer using split flat-top generalized Gaussians × crest dome,
 * acute tolerance gate, Fritsch-Carlson monotone cubic Hermite measured courses,
 * flat-rate consumption convolution, and Hill redose superposition.
 */
object TimelineCurveEngine {
    const val CREST_HI = 0.92
    const val FOOT_LO = 0.03
    const val DOME_DEPTH = 0.10
    const val UNKNOWN_INTENSITY = 0.60
    const val HILL_H = 1.4
    const val HILL_K = 0.78
    const val DISPLAY_GAMMA = 0.5
    const val MAX_CURVE_EXTENT_MINUTES = 48.0 * 60.0

    data class ShapeParams(
        val crestTime: Double,
        val sigmaRise: Double,
        val pRise: Double,
        val sigmaFall: Double,
        val pFall: Double,
        val sRise: Double,
        val sFall: Double,
        val peakEnd: Double,
        val totalEnd: Double,
        val acuteToleranceFactor: Double,
    )

    private fun fitGeneralizedSide(rNear: Double, rFar: Double, pMax: Double): Pair<Double, Double> {
        val rn = max(1.0, rNear)
        val rf = max(rn + 1.0, rFar)
        val hNear = -2.0 * ln(CREST_HI)
        val hFar = -2.0 * ln(FOOT_LO)
        val p = (ln(hFar / hNear) / ln(rf / rn)).coerceIn(1.6, pMax)
        val sigma = rn / hNear.pow(1.0 / p)
        return max(1e-3, sigma) to p
    }

    fun shapeParams(rawDuration: DurationProfile, category: SubstanceCategory): ShapeParams {
        val filled = rawDuration.fillingMissingPhases(category)
        val bnd = filled.phaseBoundaries
        val a = bnd.onsetEnd
        var b = bnd.comeupEnd + (filled.comeup?.spread ?: 0.0) / 2.0
        val c = max(bnd.peakEnd, b + 1e-3)
        val d = max(bnd.offsetEnd + (filled.offset?.spread ?: 0.0) / 2.0, c + 1.0)
        // Synthesize come-up window if come-up phase is missing/compressed
        if (bnd.comeupEnd - a <= 1.0) {
            val window = min(max(0.6 * a, min(8.0, max(a, 0.0))), (c - a) / 2.0)
            b = a + max(window, 1.0)
        }
        val mu = b + 0.40 * (c - b)
        val sRise = max(1.0, (mu - b) + (filled.peak?.spread ?: 0.0) / 2.0)
        val sFall = max(1.0, (c - mu) + (filled.peak?.spread ?: 0.0) / 2.0)
        val (sigRise, pRise) = fitGeneralizedSide(mu - b, mu - a, 1000.0)
        val (sigFall, pFall) = fitGeneralizedSide(c - mu, d - mu, 6.0)
        val totalEnd = max(filled.estimatedTotalMinutes, d)
        return ShapeParams(
            crestTime = mu,
            sigmaRise = sigRise,
            pRise = pRise,
            sigmaFall = sigFall,
            pFall = pFall,
            sRise = sRise,
            sFall = sFall,
            peakEnd = c,
            totalEnd = totalEnd,
            acuteToleranceFactor = category.acuteToleranceFactor,
        )
    }

    fun evaluateShape(tMin: Double, params: ShapeParams): Double {
        if (tMin <= 0.0) return 0.0
        val dt = tMin - params.crestTime
        val isRise = dt <= 0.0
        val dist = abs(dt)
        val sigma = if (isRise) params.sigmaRise else params.sigmaFall
        val p = if (isRise) params.pRise else params.pFall
        val s = if (isRise) params.sRise else params.sFall
        val u = dist / s
        val dome = 1.0 - DOME_DEPTH * (1.0 - exp(-0.5 * u * u))
        val gauss = exp(-0.5 * (dist / sigma).pow(p))
        var y = (gauss * dome).coerceIn(0.0, 1.0)
        // Acute tolerance gate (descending limb only)
        if (tMin > params.peakEnd && params.acuteToleranceFactor > 0.0) {
            val denom = max(params.totalEnd, params.peakEnd + 1.0) - params.peakEnd
            val x = ((tMin - params.peakEnd) / denom).coerceIn(0.0, 1.0)
            val gate = max(0.0, 1.0 - params.acuteToleranceFactor * x * x * (3.0 - 2.0 * x))
            y *= gate
        }
        return y
    }

    /** Convolved over a flat-rate consumption span using 12..32 midpoint slices. */
    fun evaluateSpan(tMin: Double, spanMin: Double, params: ShapeParams): Double {
        if (spanMin <= 0.0) return evaluateShape(tMin, params)
        val slices = ceil(spanMin / 3.0).toInt().coerceIn(12, 32)
        val dt = spanMin / slices
        var sum = 0.0
        for (i in 0 until slices) {
            sum += evaluateShape(tMin - (i + 0.5) * dt, params)
        }
        return sum / slices
    }

    /** Hill redose superposition: guarantees 4 × 20 mg ≡ 1 × 80 mg. */
    fun hillSuperpose(summedMagnitude: Double): Double {
        if (summedMagnitude <= 0.0) return 0.0
        val mh = summedMagnitude.pow(HILL_H)
        val kh = HILL_K.pow(HILL_H)
        return mh / (kh + mh)
    }

    fun compressDisplayAmplitude(rawAmplitude: Double): Double =
        rawAmplitude.coerceAtLeast(0.0).pow(DISPLAY_GAMMA)

    /** Effective end time (minutes) where the shape crosses 1.5% tail threshold, capped at 48 h. */
    fun curveExtentMinutes(params: ShapeParams): Double {
        val searchEnd = min(MAX_CURVE_EXTENT_MINUTES, max(params.totalEnd * 1.6, params.peakEnd + 60.0))
        var t = params.crestTime
        val step = 5.0
        while (t < searchEnd) {
            if (evaluateShape(t, params) < 0.015) return t
            t += step
        }
        return searchEnd
    }

    data class DoseCurveInput(
        val startMs: Long,
        val endMs: Long,
        val doseMagnitude: Double,
        val shape: ShapeParams,
    )

    data class CurvePoint(val timestampMs: Long, val value: Double)

    /** Evaluates the combined normalized curve for a single substance across [fromMs..toMs]. */
    fun sampleCombinedCurve(
        doses: List<DoseCurveInput>,
        fromMs: Long,
        toMs: Long,
        steps: Int = 96,
        applyDisplayGamma: Boolean = true,
        transitions: List<Long> = emptyList(),
    ): List<CurvePoint> {
        if (doses.isEmpty() || toMs <= fromMs || steps < 2) return emptyList()
        // Keep the true onset and crest even when a short curve shares a multi-day axis.
        val times = sortedSetOf<Long>()
        for (i in 0 until steps) times += fromMs + ((toMs - fromMs) * i) / (steps - 1)
        // Keep phase markers on the evaluated curve even on a long, sparsely sampled axis.
        transitions.filterTo(times) { it in fromMs..toMs }
        for (dose in doses) {
            if (dose.startMs in fromMs..toMs) times += dose.startMs
            val span = (dose.endMs - dose.startMs).coerceAtLeast(0L)
            val crest = dose.startMs + span / 2 + (dose.shape.crestTime * 60_000).toLong()
            val tail = dose.startMs + span + (dose.shape.totalEnd * 60_000).toLong()
            if (crest in fromMs..toMs) times += crest
            if (tail in fromMs..toMs) times += tail
        }
        val ts = times.toLongArray()
        val raw = DoubleArray(ts.size)
        var peak = 0.0
        for ((i, tMs) in ts.withIndex()) {
            var sumMag = 0.0
            for (d in doses) {
                val elapsedMin = (tMs - d.startMs) / 60_000.0
                if (elapsedMin <= 0.0) continue
                val spanMin = ((d.endMs - d.startMs) / 60_000.0).coerceAtLeast(0.0)
                if (elapsedMin > MAX_CURVE_EXTENT_MINUTES + spanMin) continue
                sumMag += d.doseMagnitude * evaluateSpan(elapsedMin, spanMin, d.shape)
            }
            val y = hillSuperpose(sumMag)
            raw[i] = y
            if (y > peak) peak = y
        }
        if (peak <= 1e-6) return ts.map { CurvePoint(it, 0.0) }
        val norm = if (applyDisplayGamma) min(1.0 / peak, 20.0) else 1.0
        return List(ts.size) { i ->
            val v = (raw[i] * norm).coerceIn(0.0, 1.0)
            CurvePoint(ts[i], if (applyDisplayGamma) compressDisplayAmplitude(v) else v)
        }
    }

    /** Fritsch-Carlson monotone cubic Hermite interpolation for measured EffectCourses. */
    fun interpolateMonotoneCubic(points: List<Pair<Double, Double>>, x: Double): Double {
        if (points.isEmpty()) return 0.0
        if (points.size == 1) return points[0].second
        if (x <= points.first().first) return points.first().second
        if (x >= points.last().first) return points.last().second

        val n = points.size
        val h = DoubleArray(n - 1) { points[it + 1].first - points[it].first }
        val d = DoubleArray(n - 1) { (points[it + 1].second - points[it].second) / h[it].coerceAtLeast(1e-9) }
        val m = DoubleArray(n)
        m[0] = d[0]
        m[n - 1] = d[n - 2]
        for (i in 1 until n - 1) {
            m[i] = if (d[i - 1] * d[i] <= 0.0) 0.0 else (d[i - 1] + d[i]) / 2.0
        }
        for (i in 0 until n - 1) {
            if (abs(d[i]) < 1e-12) {
                m[i] = 0.0
                m[i + 1] = 0.0
            } else {
                val a = m[i] / d[i]
                val b = m[i + 1] / d[i]
                val sumSq = a * a + b * b
                if (sumSq > 9.0) {
                    val tau = 3.0 / kotlin.math.sqrt(sumSq)
                    m[i] = tau * a * d[i]
                    m[i + 1] = tau * b * d[i]
                }
            }
        }
        var idx = 0
        for (i in 0 until n - 1) {
            if (x >= points[i].first && x <= points[i + 1].first) {
                idx = i
                break
            }
        }
        val t = (x - points[idx].first) / h[idx].coerceAtLeast(1e-9)
        val t2 = t * t
        val t3 = t2 * t
        val h00 = 2 * t3 - 3 * t2 + 1
        val h10 = t3 - 2 * t2 + t
        val h01 = -2 * t3 + 3 * t2
        val h11 = t3 - t2
        return h00 * points[idx].second + h10 * h[idx] * m[idx] + h01 * points[idx + 1].second + h11 * h[idx] * m[idx + 1]
    }
}
