package xyz.draumaz.tabletka.features.journal

import xyz.draumaz.tabletka.domain.CustomUnitPreset
import xyz.draumaz.tabletka.domain.DoseQuantity
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.domain.SubstanceCategory
import xyz.draumaz.tabletka.engine.EffectEngine
import xyz.draumaz.tabletka.engine.EffectEngine.EffectPoint
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class EffectReading(val mood: String, val focus: String, val body: String, val hrShift: String)

internal data class SessionCursor(val timeMs: Long?, val label: String?, val reading: EffectReading?)

internal class SessionEffects(
    session: Session,
    endMs: Long,
    weightKg: Double,
    customUnits: List<CustomUnitPreset>,
    categoryFor: (String) -> SubstanceCategory,
    halfLifeFor: (String) -> Double?,
    private val word: (String) -> String = { it },
    private val bpmText: (String) -> String = { "$it bpm" },
) {
    private val startMs = session.startDateMs
    val excludedCount: Int
    private val timeline: EffectEngine.SessionTimeline?
    private val peaks: EffectReading?

    init {
        val inputs = session.doses.mapNotNull { dose ->
            if (dose.isUnknownDose || dose.route.isLocalOnly) return@mapNotNull null
            val mg = DoseQuantity.parse(dose.amount, dose.unit, dose.substance, customUnits)
                .toMilligrams()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            EffectEngine.buildDrugInput(
                dose.substance, categoryFor(dose.substance), dose.timestampMs, mg,
                halfLifeFor(dose.substance), 75.0, 0.75, null,
            )
        }
        excludedCount = session.doses.size - inputs.size
        timeline = if (inputs.isEmpty()) null else EffectEngine.SessionTimeline(inputs, startMs, endMs, weightKg)
        // The four session extremes can occur at different times.
        peaks = timeline?.samples?.let { points ->
            EffectReading(
                word(points.maxBy { abs(it.mood) }.moodWord),
                word(points.maxBy { abs(it.focus) }.focusWord),
                points.maxBy { it.bodyPct }.bodyLabel(),
                points.maxBy { it.deltaHr }.hrLabel(),
            )
        }
    }

    fun cursorAt(timeMs: Long?, zone: ZoneId, showSeconds: Boolean = false) = SessionCursor(
        timeMs, timeMs?.let { sessionTimeLabel(it, startMs, zone, showSeconds) }, readingAt(timeMs),
    )

    private fun readingAt(timeMs: Long?): EffectReading? {
        if (timeMs == null) return peaks
        val point = timeline?.at(timeMs) ?: return null
        return EffectReading(word(point.moodWord), word(point.focusWord), point.bodyLabel(), point.hrLabel())
    }

    private fun EffectPoint.bodyLabel() = "${word(bodyWord)} (${bodyPct.toInt()}%)"

    private fun EffectPoint.hrLabel(): String {
        val bpm = deltaHr.roundToInt()
        return bpmText(if (bpm > 0) "+$bpm" else bpm.toString())
    }
}
