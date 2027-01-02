package xyz.draumaz.tabletka.sync

import android.content.ContentValues
import androidx.core.database.sqlite.transaction
import xyz.draumaz.tabletka.data.json.JsonValue
import xyz.draumaz.tabletka.data.store.JournalDatabase
import xyz.draumaz.tabletka.data.store.ProfileManager

/** Invoked under the repository's edit lock. No network I/O inside a transaction. */
internal class SyncStore(journal: JournalDatabase) {
    init { check(journal.profileId == ProfileManager.OWNER_ID) }
    private val db = journal.writableDatabase

    // Tracking is installed only on explicit pairing. Triggers catch every SQL
    // writer, including imports, bulk edits, session links and Sustenance.
    fun pair(journal: String) = db.transaction {
        execSQL("CREATE TABLE IF NOT EXISTS sync_state (journal TEXT PRIMARY KEY, revision INTEGER NOT NULL)")
        execSQL("""CREATE TABLE IF NOT EXISTS sync_index (
            kind TEXT NOT NULL, id TEXT NOT NULL, base TEXT, sent TEXT, dirty INTEGER NOT NULL DEFAULT 1,
            PRIMARY KEY(kind, id))""")
        execSQL("DELETE FROM sync_state")
        execSQL("DELETE FROM sync_index")
        execSQL("INSERT INTO sync_state VALUES (?,0)", arrayOf(journal))
        for (kind in RecordKind.entries) {
            execSQL("INSERT INTO sync_index(kind,id) SELECT '${kind.wire}',id FROM ${kind.table}")
            for (op in operations) {
                val row = if (op == "DELETE") "OLD" else "NEW"
                execSQL("""CREATE TRIGGER IF NOT EXISTS track_${kind.table}_$op AFTER $op ON ${kind.table}
                    BEGIN
                        INSERT INTO sync_index(kind,id) VALUES ('${kind.wire}',$row.id)
                        ON CONFLICT(kind,id) DO UPDATE SET dirty=1;
                    END""")
            }
        }
    }

    fun unpair() = db.transaction {
        for (kind in RecordKind.entries) for (op in operations) {
            execSQL("DROP TRIGGER IF EXISTS track_${kind.table}_$op")
        }
        execSQL("DROP TABLE IF EXISTS sync_index")
        execSQL("DROP TABLE IF EXISTS sync_state")
    }

    fun revision(journal: String): Long =
        db.rawQuery("SELECT revision FROM sync_state WHERE journal=?", arrayOf(journal)).use {
            if (!it.moveToFirst()) throw SyncException(SyncIssue.SERVER_CHANGED)
            it.getLong(0)
        }

    private fun setRevision(journal: String, revision: Long) {
        val values = ContentValues().apply { put("revision", revision) }
        check(db.update("sync_state", values, "journal=?", arrayOf(journal)) == 1)
    }

    private fun read(key: RecordKey): SyncRecord {
        val value = db.rawQuery("SELECT * FROM ${key.kind.table} WHERE id=?", arrayOf(key.id)).use { c ->
            if (!c.moveToFirst()) return@use null
            val row = mutableMapOf<String, JsonValue>()
            for (field in key.kind.textFields) {
                val i = c.getColumnIndexOrThrow(field)
                if (!c.isNull(i)) row[field] = JsonValue.Str(c.getString(i))
            }
            for (field in key.kind.numericFields) {
                val i = c.getColumnIndexOrThrow(field)
                if (!c.isNull(i)) row[field] = JsonValue.Num(c.getDouble(i))
            }
            JsonValue.Obj(row)
        }
        return SyncRecord(key, value)
    }

    private fun applyRecord(record: SyncRecord) {
        val (kind, id) = record.key
        if (record.value == null) {
            db.delete(kind.table, "id=?", arrayOf(id))
            return
        }
        val values = ContentValues()
        values.put("id", id)
        // RemoteState has validated all names, required fields and types.
        for ((name, v) in record.value.entries) {
            when (v) {
                is JsonValue.Str -> values.put(name, v.value)
                is JsonValue.Num -> if (name in RecordKind.REAL_FIELDS) values.put(name, v.value)
                    else values.put(name, v.value.toLong())
                else -> error("Invalid record")
            }
        }
        db.replaceOrThrow(kind.table, null, values)
    }

    data class Merge(val changed: Boolean, val conflicts: Int)

    fun merge(remote: RemoteState, onConflict: () -> Unit): Merge = db.transaction {
        val before = revision(remote.journal)
        require(remote.revision >= before && (remote.revision == before) == remote.records.isEmpty())
        var changed = false
        var conflicts = 0
        for (record in remote.records) {
            val key = record.key
            val args = arrayOf(key.kind.wire, key.id)
            val (base, sent) = rawQuery("SELECT base,sent FROM sync_index WHERE kind=? AND id=?", args).use {
                if (it.moveToFirst()) it.getString(0) to it.getString(1) else null to null
            }
            val local = read(key).digest
            val resolution = resolveRecord(base, sent, local, record.digest)
            if (resolution == Resolution.CONFLICT_ACCEPT || resolution == Resolution.CONFLICT_DELETE) {
                if (conflicts++ == 0) onConflict()
            }
            if (resolution == Resolution.ACCEPT || resolution == Resolution.CONFLICT_ACCEPT) {
                applyRecord(record)
                changed = true
            }
            val dirty = resolution == Resolution.KEEP || resolution == Resolution.CONFLICT_DELETE
            execSQL("INSERT OR REPLACE INTO sync_index(kind,id,base,dirty) VALUES(?,?,?,?)",
                arrayOf<Any>(key.kind.wire, key.id, record.digest, if (dirty) 1 else 0))
        }
        if (remote.revision != before) setRevision(remote.journal, remote.revision)
        Merge(changed, conflicts)
    }

    /** Save the exact version being sent so edits while the request is in flight remain dirty. */
    fun stage(): List<SyncRecord> = db.transaction {
        val dirty = rawQuery("SELECT kind,id,base FROM sync_index WHERE dirty=1 OR sent IS NOT NULL", null).use { c ->
            buildList {
                while (c.moveToNext()) add(RecordKey(RecordKind.parse(c.getString(0)), c.getString(1)) to c.getString(2))
            }
        }
        dirty.mapNotNull { (key, base) ->
            val local = read(key)
            val send = local.digest != (base ?: DELETED)
            execSQL("UPDATE sync_index SET sent=?,dirty=0 WHERE kind=? AND id=?",
                arrayOf(local.digest.takeIf { send }, key.kind.wire, key.id))
            local.takeIf { send }
        }
    }

    fun acknowledge(journal: String, base: Long, revision: Long) = db.transaction {
        check(revision(journal) == base && revision == base + 1)
        execSQL("UPDATE sync_index SET base=sent,sent=NULL WHERE sent IS NOT NULL")
        setRevision(journal, revision)
    }

    private companion object {
        val operations = listOf("INSERT", "UPDATE", "DELETE")
    }
}
