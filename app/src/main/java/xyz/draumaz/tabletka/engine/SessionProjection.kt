package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.DosePhase
import xyz.draumaz.tabletka.domain.DurationProfile
import xyz.draumaz.tabletka.domain.DurationRange
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.domain.SubstanceCategory
import xyz.draumaz.tabletka.domain.TimelineCurveMode
import xyz.draumaz.tabletka.engine.TimelineCurveEngine.DoseCurveInput
import kotlin.math.ceil
import kotlin.math.roundToLong

internal data class PhaseWindow(val phase: DosePhase, val startMs: Long, val endMs: Long)

internal fun List<PhaseWindow>.phaseAt(timeMs: Long): PhaseWindow? =
    firstOrNull { timeMs >= it.startMs && timeMs < it.endMs }

/** Each intake keeps its own timing, even when several contribute to one curve. */
internal class DoseProjection(
    val entry: DoseEntry,
    profile: DurationProfile?,
    halfLife: Double?,
    category: SubstanceCategory,
) {
    val input: DoseCurveInput
    val effectEndMs: Long
    val phases: List<PhaseWindow>

    init {
        val duration = profile?.fillingMissingPhases(category)?.takeIf {
            it.estimatedTotalMinutes.isFinite() && (it.peak?.midpoint ?: 0.0) > 0.0
        } ?: run {
            val minutes = halfLife?.takeIf { it.isFinite() && it > 0.0 } ?: SessionClustering.FALLBACK_EFFECT_MINUTES
            DurationProfile(total = DurationRange(minutes * 1.8, minutes * 2.4)).fillingMissingPhases(category)
        }
        val shape = TimelineCurveEngine.shapeParams(duration, category)
        val start = entry.timestampMs
        val end = entry.effectiveEndMs
        input = DoseCurveInput(start, end, 0.7, shape)
        val bounds = duration.phaseBoundaries
        val afterEnd = if (bounds.afterglowEnd > bounds.offsetEnd) bounds.afterglowEnd else 0.0
        val extent = maxOf(TimelineCurveEngine.curveExtentMinutes(shape), afterEnd)
            .coerceAtMost(TimelineCurveEngine.MAX_CURVE_EXTENT_MINUTES)
        effectEndMs = end + ceil(extent * 60_000).toLong()

        // For an intake spread over time the first part starts the rise, the middle
        // anchors the crest (as in sampleCombinedCurve), and the last part fades out.
        val middle = start + (end - start) / 2
        phases = buildList {
            var from = start
            fun addPhase(phase: DosePhase, anchor: Long, minutes: Double) {
                if (!minutes.isFinite()) return
                val to = minOf(effectEndMs, anchor + (minutes * 60_000).roundToLong())
                if (to > from) add(PhaseWindow(phase, from, to))
                from = maxOf(from, to)
            }
            addPhase(DosePhase.ONSET, start, bounds.onsetEnd)
            addPhase(DosePhase.COME_UP, middle, bounds.comeupEnd)
            addPhase(DosePhase.PEAK, end, bounds.peakEnd)
            addPhase(DosePhase.OFFSET, end, bounds.offsetEnd)
            addPhase(DosePhase.AFTERGLOW, end, bounds.afterglowEnd)
        }
    }
}

/** One projection for the session preview, journal rows and the interactive chart. */
internal class SessionProjection(
    session: Session,
    categoryFor: (String) -> SubstanceCategory,
    halfLifeFor: (String) -> Double?,
    effectProfiles: Map<String, DurationProfile> = emptyMap(),
) {
    val startMs = session.startDateMs
    private val doses = session.doses

    class Series(
        val name: String,
        val category: SubstanceCategory,
        val doses: List<DoseProjection>,
        val halfLife: Double?,
        val amountEndMs: Long?,
    ) {
        val inputs = doses.map { it.input }
        val effectEndMs = doses.maxOf { it.effectEndMs }
        val transitions = doses.flatMap { dose -> dose.phases.map { it.startMs } }
    }

    val series = session.doses.groupBy { it.substance }.map { (name, doses) ->
        val category = categoryFor(name)
        val halfLife = halfLifeFor(name)?.takeIf { it.isFinite() && it > 0.0 }
        val projected = doses.map { DoseProjection(it, effectProfiles[it.id], halfLife, category) }
        val amountEnd = if (halfLife != null && category.modelsBodyLoad) {
            doses.filter { !it.isUnknownDose && !it.route.isLocalOnly && it.amount > 0 }
                .maxOfOrNull { it.timestampMs + BodyLevelsEngine.activeDurationMs(halfLife) }
        } else null
        Series(name, category, projected, halfLife, amountEnd)
    }

    val effectEndMs = maxOf(startMs + 60_000L, session.lastDoseDateMs, series.maxOfOrNull { it.effectEndMs } ?: startMs)
    val amountEndMs = maxOf(effectEndMs, series.mapNotNull { it.amountEndMs }.maxOrNull() ?: effectEndMs)
    val showSeconds = series.any { line ->
        line.doses.any { dose -> dose.phases.any { it.endMs - it.startMs < 60_000L } }
    }

    /** An amount can still be active after the last effect curve has faded. */
    fun initialMode(preferred: TimelineCurveMode, nowMs: Long): TimelineCurveMode =
        if (nowMs > effectEndMs && nowMs <= amountEndMs) TimelineCurveMode.BODY_AMOUNT else preferred

    fun effectPoints(line: Series, steps: Int, endMs: Long = effectEndMs) =
        TimelineCurveEngine.sampleCombinedCurve(line.inputs, startMs, endMs, steps, transitions = line.transitions)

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
