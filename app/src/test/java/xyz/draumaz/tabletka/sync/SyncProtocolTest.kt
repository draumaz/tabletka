package xyz.draumaz.tabletka.sync

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.data.json.JsonCodec
import xyz.draumaz.tabletka.data.json.JsonValue
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.SessionClustering

class SyncProtocolTest {
    private val id = "0".repeat(32)
    private val header = """"protocol":1,"journal":"$id","revision":3,"time":123,"updated":100"""
    private val session = """{"kind":"session","id":"s","value":{"title":"Evening","check_in_offered":0}}"""
    private val deletion = """{"kind":"dose","id":"a","value":null}"""

    private fun pull(records: String) = RemoteState.parse(
        JsonCodec.parse("""{$header,"records":[$records]}""") as JsonValue.Obj, true,
    )

    @Test fun baselineAndReplayedRecords() {
        assertEquals(Resolution.SAME, resolveRecord("old", null, "new", "new"))
        assertEquals(Resolution.ACCEPT, resolveRecord("old", null, "old", "new"))
        assertEquals(Resolution.ACCEPT, resolveRecord(null, null, DELETED, "new"))
        assertEquals(Resolution.KEEP, resolveRecord("old", null, "local", "old"))
    }

    @Test fun lostAcknowledgementDoesNotRevertNewerLocalEditsOrDeletes() {
        assertEquals(Resolution.KEEP, resolveRecord(null, "sent", "changed", "sent"))
        assertEquals(Resolution.KEEP, resolveRecord("old", "sent", DELETED, "sent"))
        assertEquals(Resolution.KEEP, resolveRecord("old", DELETED, "restored", DELETED))
        // A staged write can also be rejected by the server. Never mistake
        // staging for acknowledgement when a peer edited the same record.
        assertEquals(Resolution.CONFLICT_ACCEPT, resolveRecord("old", "sent", "sent", "newer"))
        assertEquals(Resolution.CONFLICT_DELETE, resolveRecord("old", DELETED, DELETED, "newer"))
    }

    @Test fun concurrentEditsFlagRecoveryAndDeletionsWinEvenOnFirstPair() {
        assertEquals(Resolution.CONFLICT_ACCEPT, resolveRecord("old", null, "mine", "theirs"))
        assertEquals(Resolution.CONFLICT_DELETE, resolveRecord("old", null, DELETED, "theirs"))
        assertEquals(Resolution.CONFLICT_ACCEPT, resolveRecord("old", null, "mine", DELETED))
        assertEquals(Resolution.CONFLICT_ACCEPT, resolveRecord(null, null, "stale-device", DELETED))
    }

    @Test fun rejectsMalformedBatchesBeforeApplyingAnything() {
        val bad = listOf(
            "$session,$session", session.replace("session", "kv"), deletion.replace("dose", "daily_items"),
            deletion.replace(",\"value\":null", ""), session.replace("title", "unknown_field"),
            session.replace("\"s\"", "\"\""), session.replace(":0", ":0.5"), session.replace(":0", ":false"),
            """{"kind":"unit","id":"k","value":{"json_blob":"{}"}}""",
            """{"kind":"note","id":"note","value":{}}""",
        )
        for (input in bad) assertTrue(input, runCatching { pull(input) }.isFailure)
        assertTrue(runCatching { JsonCodec.parse("[".repeat(120) + "0"+"]".repeat(120)) }.isFailure)
    }

    @Test fun hashesIgnoreKeyOrderAndOptionalNullFields() {
        val a = pull("$session,$deletion").records
        val b = pull("""{"id":"s","kind":"session","value":{"note":null,"check_in_offered":0.0,"title":"Evening"}}""")
        assertEquals(a[0].digest, b.records.single().digest)
        assertEquals(DELETED, a[1].digest)
        assertEquals(a[0], SyncRecord.decode(a[0].json()))
        assertEquals(a[1], SyncRecord.decode(a[1].json()))
        assertEquals(setOf("doses", "session_meta", "session_notes", "custom_substances", "custom_units"),
            RecordKind.entries.map { it.table }.toSet())
    }

    @Test fun dashboardFollowsChartPreferenceAndCanDisplayAMassAtTheCursor() {
        val dose = DoseEntry(id = "a", substance = "Test", amount = 1.5, unit = "g",
            route = RouteOfAdministration.ORAL, timestampMs = 1_000_000)
        val summary = SubstanceSummary(
            1, "test", "Test", "Test", "test", "P1", SubstanceCategory.STIMULANT,
            null, "dual_use", "otc", false, false, null, RouteOfAdministration.ORAL, 1.0,
            emptyList(), halfLifeMinutes = 100.0,
        )
        val state = JournalState(doses = listOf(dose), summaries = listOf(summary),
            sessions = SessionClustering.cluster(listOf(dose), { 90.0 }))
        fun projection(mode: TimelineCurveMode): JsonValue.Obj {
            val batch = SyncBatch(state.copy(profile = UserProfile(timelineCurveMode = mode)), emptyList(), 0)
            val body = batch.upload(pull(session), 1_900_000, manual = true)!!
            val live = body["live"] as JsonValue.Obj
            assertEquals(state.sessions.single().id, live.str("session"))
            return live["chart"] as JsonValue.Obj
        }
        val amount = projection(TimelineCurveMode.BODY_AMOUNT)
        assertEquals("body", amount.str("mode"))
        val line = amount.arr("lines")!!.items.single() as JsonValue.Obj
        assertEquals("mg", line.str("unit"))
        assertTrue(line.num("peak")!! > 0)
        val effect = projection(TimelineCurveMode.EFFECT)
        assertEquals("effect", effect.str("mode"))
        assertNull((effect.arr("lines")!!.items.single() as JsonValue.Obj).num("peak"))
    }

    @Test fun journalUploadUsesAppSessionIDsAndLeavesUnrelatedPrivateDataOut() {
        val dose = DoseEntry(id = "a", substance = "Caffeine", amount = 45.0, unit = "mg",
            route = RouteOfAdministration.ORAL, timestampMs = 1_000_000)
        val sessions = SessionClustering.cluster(listOf(dose), { 90.0 })
        val state = JournalState(doses = listOf(dose), sessions = sessions, favorites = setOf("Private"),
            profile = UserProfile(bodyWeightKg = 83.0, recentSearches = listOf("Private")))
        val remote = pull(session)
        val upload = SyncBatch(state, remote.records, 0).upload(remote, 2_000_000, false)!!
        val group = upload.arr("groups")!!.items.single() as JsonValue.Obj
        assertEquals(sessions.single().id, group.str("id"))
        assertEquals("a", (group.arr("doses")!![0] as JsonValue.Str).value)
        val wire = JsonCodec.stringify(upload)
        assertFalse(wire.contains("Private"))
        assertFalse(wire.contains("bodyWeight"))
        assertNull(SyncBatch(state, emptyList(), 0).upload(remote, 2_000_000, false))
    }
}
