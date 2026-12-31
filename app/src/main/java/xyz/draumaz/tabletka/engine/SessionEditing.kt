package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.domain.SessionNote
import xyz.draumaz.tabletka.domain.SessionNoteKind

object SessionEditing {
    /** Use the whole journal, even when the session was opened from a filtered list. */
    fun previousFor(current: Session, sessions: List<Session>): Session? =
        sessions.asSequence().filter { it.startDateMs < current.startDateMs }
            .maxByOrNull { it.startDateMs }?.takeIf { fits(current, it) }

    private fun fits(current: Session, previous: Session): Boolean {
        val end = maxOf(current.lastDoseDateMs, previous.lastDoseDateMs)
        return current.id != previous.id && previous.startDateMs < current.startDateMs &&
            end - previous.startDateMs in 0L until SessionClustering.HORIZON_MS
    }

    /** Keep the open session's identity, so its detail page and check-in stay valid. */
    fun combine(current: Session, previous: Session): Session {
        require(fits(current, previous))
        val doses = (previous.doses + current.doses).sortedBy { it.timestampMs }
            .map { it.copy(sessionId = current.id) }
        val schedule = if (current.checkInIntervalMinutes != null || current.checkInOffsetsMinutes.isNotEmpty()) current else previous
        var summary: SessionNote? = null
        val notes = (current.withSummary() + previous.withSummary()).map { note ->
            val moved = note.copy(sessionId = current.id)
            when {
                moved.kind != SessionNoteKind.SUMMARY -> moved
                summary != null -> moved.copy(kind = SessionNoteKind.OBSERVATION)
                else -> moved.also { summary = it }
            }
        }
        return current.copy(
            startDateMs = previous.startDateMs,
            lastDoseDateMs = maxOf(current.lastDoseDateMs, previous.lastDoseDateMs),
            title = current.title?.takeIf { it.isNotBlank() } ?: previous.title,
            note = summary?.text?.takeIf { it.isNotBlank() },
            checkInIntervalMinutes = schedule.checkInIntervalMinutes,
            checkInOffsetsMinutes = schedule.checkInOffsetsMinutes,
            checkInOffered = current.checkInOffered || previous.checkInOffered,
            doses = doses,
            notes = notes.sortedBy { it.timestampMs },
        )
    }

    // Older backups stored the summary only as plain text on the session.
    private fun Session.withSummary(): List<SessionNote> =
        if (note.isNullOrBlank() || notes.any { it.kind == SessionNoteKind.SUMMARY }) notes
        else notes + SessionNote(sessionId = id, timestampMs = lastDoseDateMs, text = note, kind = SessionNoteKind.SUMMARY)
}
