package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.DurationProfile
import xyz.draumaz.tabletka.domain.DurationRange
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.domain.SubstanceCategory
import xyz.draumaz.tabletka.domain.TimelineCurveMode
import xyz.draumaz.tabletka.engine.TimelineCurveEngine.DoseCurveInput
import kotlin.math.ceil

/** One projection for the session preview, journal rows and the interactive chart. */
internal class SessionProjection(
    session: Session,
    categoryFor: (String) -> SubstanceCategory,
    halfLifeFor: (String) -> Double?,
) {
    val startMs = session.startDateMs
    private val doses = session.doses

    class Series(
        val name: String,
        val category: SubstanceCategory,
        val inputs: List<DoseCurveInput>,
        val halfLife: Double?,
        val effectEndMs: Long,
        val amountEndMs: Long?,
    )

    val series = session.doses.groupBy { it.substance }.map { (name, doses) ->
        val category = categoryFor(name)
        val halfLife = halfLifeFor(name)?.takeIf { it.isFinite() && it > 0.0 }
        val minutes = halfLife ?: SessionClustering.FALLBACK_EFFECT_MINUTES
        val duration = DurationProfile(total = DurationRange(minutes * 1.8, minutes * 2.4))
        val shape = TimelineCurveEngine.shapeParams(duration, category)
        val inputs = doses.map { DoseCurveInput(it.timestampMs, it.effectiveEndMs, 0.7, shape) }
        // The last part of a spread-out intake has its own tail.
        val extentMs = ceil(TimelineCurveEngine.curveExtentMinutes(shape) * 60_000).toLong()
        val effectEnd = inputs.maxOf { it.endMs } + extentMs
        val amountEnd = if (halfLife != null && category.modelsBodyLoad) {
            doses.filter { !it.isUnknownDose && !it.route.isLocalOnly && it.amount > 0 }
                .maxOfOrNull { it.timestampMs + BodyLevelsEngine.activeDurationMs(halfLife) }
        } else null
        Series(name, category, inputs, halfLife, effectEnd, amountEnd)
    }

    val effectEndMs = maxOf(startMs + 60_000L, session.lastDoseDateMs, series.maxOfOrNull { it.effectEndMs } ?: startMs)
    val amountEndMs = maxOf(effectEndMs, series.mapNotNull { it.amountEndMs }.maxOrNull() ?: effectEndMs)

    /** An amount can still be active after the last effect curve has faded. */
    fun initialMode(preferred: TimelineCurveMode, nowMs: Long): TimelineCurveMode =
        if (nowMs > effectEndMs && nowMs <= amountEndMs) TimelineCurveMode.BODY_AMOUNT else preferred

    fun effectPoints(line: Series, steps: Int, endMs: Long = effectEndMs) =
        TimelineCurveEngine.sampleCombinedCurve(line.inputs, startMs, endMs, steps)

    fun amountSeries(): List<BodyLevelSeries> {
        val byName = series.associateBy { it.name }
        return BodyLevelsEngine.sampleHistory(
            doses, startMs, amountEndMs,
            categoryFor = { byName.getValue(it).category },
            halfLifeMinFor = { byName.getValue(it).halfLife },
            targetPoints = 144,
        )
    }
}
