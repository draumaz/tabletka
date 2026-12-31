package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.Session
import java.util.UUID
import kotlin.math.min

/**
 * Duration-aware session clustering with decaying sleep ceiling and strict 24 h cap.
 */
object SessionClustering {
    const val FLOOR_MS = 3L * 3_600_000L
    const val CEILING_MAX_MS = 6L * 3_600_000L
    const val CEILING_DURATION_MAX_MS = 9L * 3_600_000L
    const val CEILING_KNEE_MS = 3L * 3_600_000L
    const val CEILING_END_MS = 60_000L
    const val KNEE_MS = 21L * 3_600_000L
    const val HORIZON_MS = 24L * 3_600_000L
    const val TAIL_SCALE = 1.2
    const val EFFECT_TAIL_CAP_MS = 9L * 3_600_000L
    const val FALLBACK_EFFECT_MINUTES = 240.0

    fun decayingCeilingMs(elapsedMs: Long, freshCeilingMs: Long): Long {
        val fresh = freshCeilingMs.coerceIn(CEILING_MAX_MS, CEILING_DURATION_MAX_MS)
        return when {
            elapsedMs <= 0L -> fresh
            elapsedMs <= KNEE_MS -> {
                val frac = elapsedMs.toDouble() / KNEE_MS.toDouble()
                (fresh - (fresh - CEILING_KNEE_MS) * frac).toLong()
            }
            elapsedMs < HORIZON_MS -> {
                val frac = (elapsedMs - KNEE_MS).toDouble() / (HORIZON_MS - KNEE_MS).toDouble()
                (CEILING_KNEE_MS - (CEILING_KNEE_MS - CEILING_END_MS) * frac).toLong()
            }
            else -> CEILING_END_MS
        }
    }

    /**
     * Groups [entries] into contiguous [Session] objects preserving existing session IDs/titles
     * where possible when a dose already carries a matching sessionId.
     */
    fun cluster(
        entries: List<DoseEntry>,
        durationMinutesFor: (DoseEntry) -> Double?,
        existingMeta: Map<String, Session> = emptyMap(),
    ): List<Session> {
        if (entries.isEmpty()) return emptyList()
        val sorted = entries.sortedBy { it.timestampMs }

        class OpenSession(first: DoseEntry, firstDurMs: Long) {
            val id: String = first.sessionId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            var startMs: Long = first.timestampMs
            var lastMs: Long = first.effectiveEndMs
            var peakTailMs: Long = if (first.isBackgroundMed) 0L else min((TAIL_SCALE * firstDurMs).toLong(), EFFECT_TAIL_CAP_MS)
            var effectEndMs: Long = if (first.isBackgroundMed) first.effectiveEndMs else first.timestampMs + min(firstDurMs, EFFECT_TAIL_CAP_MS)
            val doses: MutableList<DoseEntry> = mutableListOf(first)
            val isMaintenance: Boolean get() = doses.all { it.isBackgroundMed }

            fun add(d: DoseEntry, durMs: Long) {
                doses.add(d)
                if (d.effectiveEndMs > lastMs) lastMs = d.effectiveEndMs
                if (!d.isBackgroundMed) {
                    val tail = min((TAIL_SCALE * durMs).toLong(), EFFECT_TAIL_CAP_MS)
                    if (tail > peakTailMs) peakTailMs = tail
                    val end = d.timestampMs + min(durMs, EFFECT_TAIL_CAP_MS)
                    if (end > effectEndMs) effectEndMs = end
                }
            }
        }

        val sessions = mutableListOf<OpenSession>()
        for (d in sorted) {
            val durMin = durationMinutesFor(d) ?: FALLBACK_EFFECT_MINUTES
            val durMs = (durMin * 60_000.0).toLong().coerceAtLeast(60_000L)
            val current = sessions.lastOrNull()
            if (current == null) {
                sessions.add(OpenSession(d, durMs))
                continue
            }
            val elapsed = d.timestampMs - current.startMs
            val gap = d.timestampMs - current.lastMs
            val freshCeiling = if (current.isMaintenance) CEILING_MAX_MS else current.peakTailMs.coerceIn(CEILING_MAX_MS, CEILING_DURATION_MAX_MS)
            val ceiling = decayingCeilingMs(current.lastMs - current.startMs, freshCeiling)

            val join = when {
                elapsed >= HORIZON_MS -> false
                gap > ceiling -> false
                d.isBackgroundMed -> {
                    if (!current.isMaintenance && d.timestampMs <= current.effectEndMs) true
                    else current.isMaintenance && gap <= FLOOR_MS
                }
                current.isMaintenance -> false
                else -> gap <= FLOOR_MS || d.timestampMs <= current.effectEndMs
            }

            if (join) current.add(d, durMs)
            else sessions.add(OpenSession(d, durMs))
        }

        return sessions.map { open ->
            val prev = existingMeta[open.id]
            Session(
                id = open.id,
                startDateMs = open.startMs,
                lastDoseDateMs = open.lastMs,
                title = prev?.title,
                note = prev?.note,
                checkInIntervalMinutes = prev?.checkInIntervalMinutes,
                checkInOffsetsMinutes = prev?.checkInOffsetsMinutes ?: emptyList(),
                checkInOffered = prev?.checkInOffered ?: false,
                doses = open.doses.map { it.copy(sessionId = open.id) },
                notes = prev?.notes ?: emptyList(),
            )
        }.sortedByDescending { it.startDateMs }
    }
}
