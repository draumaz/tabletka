package xyz.draumaz.tabletka.sync

import xyz.draumaz.tabletka.data.json.JsonCodec.arr
import xyz.draumaz.tabletka.data.json.JsonCodec.num
import xyz.draumaz.tabletka.data.json.JsonCodec.objOf
import xyz.draumaz.tabletka.data.json.JsonCodec.str
import xyz.draumaz.tabletka.data.json.JsonValue
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.domain.SubstanceCategory
import xyz.draumaz.tabletka.domain.TimelineCurveMode
import xyz.draumaz.tabletka.engine.BodyLevelsEngine
import xyz.draumaz.tabletka.engine.DoseProjection
import xyz.draumaz.tabletka.engine.SessionProjection
import kotlin.math.roundToInt

/** The web view uses the exact grouping, active dose and curves shown in Tabletka.
 * Only the resulting estimates cross the wire. Body settings stay on this device. */
internal class SyncBatch(
    private val state: JournalState,
    val changes: List<SyncRecord>,
    val conflicts: Int,
) {
    fun upload(remote: RemoteState, now: Long, manual: Boolean): JsonValue.Obj? {
        if (changes.isEmpty() && !manual && (state.doses.isEmpty() || remote.time - remote.updated < 60_000L)) return null
        val summaries = state.summaries.associateBy { it.normName }
        fun category(name: String) = summaries[name.trim().lowercase()]?.category ?: SubstanceCategory.OTHER
        fun halfLife(name: String) = summaries[name.trim().lowercase()]?.halfLifeMinutes
        val levels = BodyLevelsEngine.activeNow(state.doses, now, state.profile.bodyWeightKg, ::category, ::halfLife)
        if (changes.isEmpty() && levels.isEmpty() && !manual && !remote.hasActive) return null
        val sessionId = BodyLevelsEngine.activeSessionId(levels, state.sessions)
        val current = state.sessions.firstOrNull { it.id == sessionId }
        val live = objOf(
            "asOf" to num(now),
            "session" to str(sessionId),
            "levels" to arr(levels.map { level ->
                val d = level.lastDose
                val hl = halfLife(d.substance)
                val projection = DoseProjection(d, state.effectProfiles[d.id], hl, category(d.substance))
                val end = if (level.estimatedBac != null || hl == null) level.estimatedClearMs
                    else d.timestampMs + BodyLevelsEngine.activeDurationMs(hl)
                objOf(
                    "dose" to str(d.id), "name" to str(level.substance), "unit" to str(level.unit),
                    "remaining" to num(level.remainingAmount), "until" to num(end),
                    "phases" to arr(projection.phases.map {
                        objOf("phase" to str(it.phase.name), "start" to num(it.startMs), "end" to num(it.endMs))
                    }),
                )
            }),
            "chart" to current?.let { SessionProjection(it, ::category, ::halfLife, state.effectProfiles).chart(now) },
        )
        return objOf(
            "journal" to str(remote.journal), "base" to num(remote.revision),
            "changes" to arr(changes.map { it.json() }),
            "groups" to if (changes.isEmpty()) null else arr(state.sessions.map { s ->
                objOf("id" to str(s.id), "doses" to arr(s.doses.map { str(it.id) }))
            }),
            "live" to live,
        )
    }

    private fun SessionProjection.chart(now: Long): JsonValue.Obj {
        val mode = initialMode(state.profile.timelineCurveMode, now)
        val end = if (mode == TimelineCurveMode.BODY_AMOUNT) amountEndMs else effectEndMs
        fun line(name: String, points: List<Pair<Long, Double>>, unit: String? = null, peak: Double? = null) = objOf(
            "name" to str(name),
            "unit" to unit?.let(::str), "peak" to peak?.let(::num),
            "points" to arr(points.map { (time, value) ->
                arr(listOf(num(time), num((value.coerceIn(0.0, 1.0) * 1000).roundToInt())))
            }),
        )
        val lines = if (mode == TimelineCurveMode.BODY_AMOUNT) {
            amountSeries().take(12).map { line(it.substance, it.normalizedPoints, it.unit, it.peakAmount) }
        } else {
            series.take(12).map { s -> line(s.name, effectPoints(s, 120).map { it.timestampMs to it.value }) }
        }
        return objOf("from" to num(startMs), "to" to num(end), "mode" to str(mode.wireValue), "lines" to arr(lines))
    }
}
