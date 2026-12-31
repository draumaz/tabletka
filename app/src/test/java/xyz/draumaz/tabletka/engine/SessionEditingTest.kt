package xyz.draumaz.tabletka.engine

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.data.io.ImportExportEngine
import xyz.draumaz.tabletka.domain.*

class SessionEditingTest {
    private val hour = 3_600_000L
    private fun dose(id: String, at: Long, link: String? = null) =
        DoseEntry(id, "Example", 1.0, timestampMs = at, sessionId = link)

    private fun session(id: String, at: Long) =
        Session(id, at, at, doses = listOf(dose("dose-$id", at, id)))

    private fun cluster(entries: List<DoseEntry>, meta: List<Session> = emptyList()) =
        SessionClustering.cluster(entries, { 90.0 }, meta.associateBy { it.id })

    @Test fun previousIsTheNearestStrictlyEarlierSessionWithinTheHorizon() {
        val before = session("a", 0)
        val previous = session("b", 5 * hour)
        val current = session("c", 12 * hour)
        val sessions = listOf(before, current, session("next", 15 * hour), previous)
        assertEquals(previous, SessionEditing.previousFor(current, sessions))
        assertNull(SessionEditing.previousFor(before, sessions))
        assertNull(SessionEditing.previousFor(current, listOf(session("tie", current.startDateMs))))
        val boundary = current.copy(lastDoseDateMs = previous.startDateMs + 24 * hour)
        assertNull(SessionEditing.previousFor(boundary, sessions))
        assertThrows(IllegalArgumentException::class.java) { SessionEditing.combine(boundary, previous) }
        assertEquals(previous, SessionEditing.previousFor(boundary.copy(lastDoseDateMs = boundary.lastDoseDateMs - 1), sessions))
        assertNull(SessionEditing.previousFor(current, listOf(previous.copy(lastDoseDateMs = 29 * hour))))
    }

    @Test fun combiningPreservesBothTimelinesAndOneSummaryAcrossBackupAndReload() {
        val checkIn = SessionNote("rating", "a", hour, mood = -1, worked = 1, kind = SessionNoteKind.CHECK_IN)
        val summary = SessionNote("summary", "b", 12 * hour, "Later", SessionNoteKind.SUMMARY)
        val earlier = session("a", 0).copy(title = "Earlier", note = "Legacy text", notes = listOf(checkIn),
            checkInIntervalMinutes = 45, checkInOffsetsMinutes = listOf(45, 60), checkInOffered = true)
        val current = session("b", 12 * hour).copy(notes = listOf(summary), note = summary.text)
        val combined = SessionEditing.combine(current, earlier)
        assertEquals(current.id, combined.id)
        assertEquals("Earlier", combined.title)
        assertEquals(0L, combined.startDateMs)
        assertEquals(12 * hour, combined.lastDoseDateMs)
        assertEquals(listOf(0L, 12 * hour), combined.doses.map { it.timestampMs })
        assertTrue(combined.doses.all { it.sessionId == current.id })
        assertEquals("Later", combined.note)
        assertEquals(summary, combined.notes.single { it.kind == SessionNoteKind.SUMMARY })
        assertEquals("Legacy text", combined.notes.single { it.kind == SessionNoteKind.OBSERVATION }.text)
        assertEquals(checkIn.copy(sessionId = current.id), combined.notes[1])
        assertEquals(45, combined.checkInIntervalMinutes)
        assertEquals(listOf(45, 60), combined.checkInOffsetsMinutes)
        assertTrue(combined.checkInOffered)

        val json = ImportExportEngine.exportTabletkaV2("test", listOf(combined), combined.doses,
            emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), UserProfile())
        val backup = ImportExportEngine.parseImport(json)
        val restored = cluster(backup.doses, backup.sessions).single()
        assertEquals(combined, restored)
    }

    @Test fun openSessionKeepsItsTitleAndScheduleAndInheritsAnEarlierSummary() {
        val earlier = session("a", 0).copy(title = "First", checkInIntervalMinutes = 15, note = "Summary")
        val current = session("b", 9 * hour).copy(title = "Second", checkInIntervalMinutes = 30,
            checkInOffsetsMinutes = listOf(30))
        val combined = SessionEditing.combine(current, earlier)
        assertEquals(current.title, combined.title)
        assertEquals(current.checkInIntervalMinutes, combined.checkInIntervalMinutes)
        assertEquals(current.checkInOffsetsMinutes, combined.checkInOffsetsMinutes)
        assertEquals("Summary", combined.notes.single().text)
        assertEquals(SessionNoteKind.SUMMARY, combined.notes.single().kind)
    }

    @Test fun stableAcrossReloadAndRemovingFirstAndBridgingDoses() {
        val raw = (0..3).map { dose("d$it", it * 3 * hour) }
        val original = cluster(raw).single().copy(title = "Together")
        assertEquals(original, cluster(raw.reversed(), listOf(original)).single())
        val remaining = original.doses.filterNot { it.id in setOf("d0", "d2") }
        val result = cluster(remaining, listOf(original)).single()
        assertEquals(original.id, result.id)
        assertEquals("Together", result.title)
        assertEquals(3 * hour, result.startDateMs)
        assertEquals(remaining, result.doses)
    }

    @Test fun backdatingCannotStealTheIdOrSplitALinkedPairAtTheHorizon() {
        val earlier = dose("a", 0)
        val pair = listOf(dose("b", hour, "joined"), dose("c", 24 * hour, "joined"))
        val result = cluster(pair + earlier)
        assertEquals(2, result.size)
        assertEquals(pair, result.first().doses)
        val closer = cluster(pair + earlier.copy(timestampMs = 30 * 60_000L)).single()
        assertEquals("joined", closer.id)
        assertEquals(3, closer.doses.size)
    }

    @Test fun distinctLinksStaySeparateAndOverlongImportsNeverDuplicateListKeys() {
        val entries = listOf(dose("a", 0, "a"), dose("b", hour, "b"), dose("c", 25 * hour, "b"))
        val result = cluster(entries)
        assertEquals(3, result.map { it.id }.distinct().size)
        assertEquals(result, cluster(entries.reversed()))
    }

    @Test fun simultaneousEntriesHaveOneStableKeyEvenWhenAnImportUsesThatKey() {
        val simultaneous = listOf(dose("b", 0), dose("a", 0))
        val key = cluster(simultaneous).single().id
        assertEquals(key, cluster(simultaneous.reversed()).single().id)
        val imported = dose("later", 26 * hour, key)
        val result = cluster(simultaneous + imported)
        assertEquals(key, result.first().id)
        assertNotEquals(key, result.last().id)
    }

    @Test fun anInterveningEntryDoesNotBreakTheLinkOrDivertTheFollowingDose() {
        val entries = listOf(
            dose("a", 0, "linked"), dose("b", 8 * hour),
            dose("c", 16 * hour, "linked"), dose("d", 17 * hour),
        )
        val result = cluster(entries)
        assertEquals(2, result.size)
        assertEquals(listOf("a", "c", "d"), result.single { it.id == "linked" }.doses.map { it.id })
        assertEquals("b", result.single { it.id != "linked" }.doses.single().id)
    }
}
