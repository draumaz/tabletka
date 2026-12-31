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

    /** Keep explicitly linked doses together within the cap. Infer the rest from the most recent dose. */
    fun cluster(
        entries: List<DoseEntry>,
        durationMinutesFor: (DoseEntry) -> Double?,
        existingMeta: Map<String, Session> = emptyMap(),
    ): List<Session> {
        if (entries.isEmpty()) return emptyList()
        val sorted = entries.sortedBy { it.timestampMs }
        // Manually combined and imported sessions can span a gap the automatic
        // heuristics would split. Reserve their full span when adding earlier doses.
        val linkedEnds = mutableMapOf<String, Long>()
        for (d in sorted) {
            if (!d.sessionId.isNullOrBlank()) linkedEnds[d.sessionId] = d.timestampMs
        }

        class OpenSession(first: DoseEntry, firstDurMs: Long) {
            var linkedId = first.sessionId?.takeIf { it.isNotBlank() }
            val startMs: Long = first.timestampMs
            var lastMs: Long = first.effectiveEndMs
            var peakTailMs: Long = if (first.isBackgroundMed) 0L else min((TAIL_SCALE * firstDurMs).toLong(), EFFECT_TAIL_CAP_MS)
            var effectEndMs: Long = if (first.isBackgroundMed) first.effectiveEndMs else first.timestampMs + min(firstDurMs, EFFECT_TAIL_CAP_MS)
            val doses: MutableList<DoseEntry> = mutableListOf(first)
            val isMaintenance: Boolean get() = doses.all { it.isBackgroundMed }

            fun add(d: DoseEntry, durMs: Long) {
                doses.add(d)
                if (!d.sessionId.isNullOrBlank()) linkedId = d.sessionId
                if (d.effectiveEndMs > lastMs) lastMs = d.effectiveEndMs
                if (!d.isBackgroundMed) {
                    val tail = min((TAIL_SCALE * durMs).toLong(), EFFECT_TAIL_CAP_MS)
                    if (tail > peakTailMs) peakTailMs = tail
                    val end = d.timestampMs + min(durMs, EFFECT_TAIL_CAP_MS)
                    if (end > effectEndMs) effectEndMs = end
                }
            }
        }

        fun OpenSession.accepts(d: DoseEntry, link: String?): Boolean {
            if (d.timestampMs - startMs >= HORIZON_MS) return false
            if (link != null) {
                if (linkedId != null) return link == linkedId
                if (linkedEnds.getValue(link) - startMs >= HORIZON_MS) return false
            }
            val gap = d.timestampMs - lastMs
            val freshCeiling = if (isMaintenance) CEILING_MAX_MS else peakTailMs.coerceIn(CEILING_MAX_MS, CEILING_DURATION_MAX_MS)
            val ceiling = decayingCeilingMs(lastMs - startMs, freshCeiling)

            return when {
                gap > ceiling -> false
                d.isBackgroundMed -> {
                    if (!isMaintenance && d.timestampMs <= effectEndMs) true
                    else isMaintenance && gap <= FLOOR_MS
                }
                isMaintenance -> false
                else -> gap <= FLOOR_MS || d.timestampMs <= effectEndMs
            }
        }

        val sessions = mutableListOf<OpenSession>()
        val assigned = mutableMapOf<String, OpenSession>()
        var recent: OpenSession? = null
        for (d in sorted) {
            val durMin = durationMinutesFor(d) ?: FALLBACK_EFFECT_MINUTES
            val durMs = (durMin * 60_000.0).toLong().coerceAtLeast(60_000L)
            val link = d.sessionId?.takeIf { it.isNotBlank() }
            val current = assigned[link] ?: recent
            recent = if (current != null && current.accepts(d, link)) {
                current.apply { add(d, durMs) }
            } else {
                OpenSession(d, durMs).also { sessions.add(it) }
            }
            if (link != null) assigned[link] = recent
        }

        val usedIds = mutableSetOf<String>()
        return sessions.map { open ->
            // Stable across reloads even for a fresh session with no database link.
            // A long imported session split at the horizon must not reuse a list key.
            val id = open.linkedId?.takeIf { usedIds.add(it) } ?: run {
                val first = open.doses.asSequence().takeWhile { it.timestampMs == open.startMs }.minOf { it.id }
                var seed = "session:$first"
                var key = UUID.nameUUIDFromBytes(seed.toByteArray()).toString()
                while (key in linkedEnds || !usedIds.add(key)) {
                    seed = "session:$seed"
                    key = UUID.nameUUIDFromBytes(seed.toByteArray()).toString()
                }
                key
            }
            val prev = existingMeta[id]
            Session(
                id = id,
                startDateMs = open.startMs,
                lastDoseDateMs = open.lastMs,
                title = prev?.title,
                note = prev?.note,
                checkInIntervalMinutes = prev?.checkInIntervalMinutes,
                checkInOffsetsMinutes = prev?.checkInOffsetsMinutes ?: emptyList(),
                checkInOffered = prev?.checkInOffered ?: false,
                doses = open.doses.map { it.copy(sessionId = id) },
                notes = prev?.notes ?: emptyList(),
            )
        }.sortedByDescending { it.startDateMs }
    }
}
