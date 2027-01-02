package xyz.draumaz.tabletka.data.store

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import xyz.draumaz.tabletka.data.json.JsonCodec
import xyz.draumaz.tabletka.data.json.JsonValue
import xyz.draumaz.tabletka.domain.*

/**
 * Isolated per-profile SQLite database storing all user journal records.
 * Each local profile (including an optional Decoy Journal) gets its own physical file.
 */
class JournalDatabase(context: Context, val profileId: String) :
    SQLiteOpenHelper(context, "journal_${profileId.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.db", null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE doses (
                id TEXT PRIMARY KEY,
                substance TEXT NOT NULL,
                amount REAL NOT NULL,
                unit TEXT NOT NULL,
                route TEXT NOT NULL,
                timestamp_ms INTEGER NOT NULL,
                end_time_ms INTEGER,
                salt_form TEXT,
                isomer TEXT,
                release_form TEXT,
                substance_uid TEXT,
                product_name TEXT,
                display_name_snapshot TEXT,
                med_slot_minutes INTEGER,
                notes TEXT,
                tags_csv TEXT,
                session_id TEXT,
                is_background_med INTEGER NOT NULL DEFAULT 0,
                meal TEXT,
                had_grapefruit INTEGER,
                is_approximate INTEGER NOT NULL DEFAULT 0,
                amount_deviation REAL,
                is_unknown_dose INTEGER NOT NULL DEFAULT 0,
                relative_amount INTEGER,
                is_excluded_inventory INTEGER NOT NULL DEFAULT 0,
                volume_ml REAL,
                abv REAL,
                drink_name TEXT,
                injection_site TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_doses_ts ON doses(timestamp_ms)")
        db.execSQL(
            """
            CREATE TABLE session_meta (
                id TEXT PRIMARY KEY,
                title TEXT,
                note TEXT,
                check_in_interval INTEGER,
                check_in_offsets_json TEXT,
                check_in_offered INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE session_notes (
                id TEXT PRIMARY KEY,
                session_id TEXT NOT NULL,
                timestamp_ms INTEGER NOT NULL,
                text TEXT NOT NULL,
                kind TEXT NOT NULL,
                shulgin INTEGER,
                mood INTEGER,
                energy INTEGER,
                social INTEGER,
                worked INTEGER,
                descriptors_json TEXT,
                heart_rate REAL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE daily_items (
                id TEXT PRIMARY KEY,
                json_blob TEXT NOT NULL,
                sort_order INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE inventory (
                id TEXT PRIMARY KEY,
                json_blob TEXT NOT NULL,
                sort_order INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE custom_substances (
                id TEXT PRIMARY KEY,
                json_blob TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE custom_units (
                id TEXT PRIMARY KEY,
                json_blob TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE labs (
                id TEXT PRIMARY KEY,
                json_blob TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE TABLE favorites (substance TEXT PRIMARY KEY)")
        db.execSQL("CREATE TABLE kv (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun loadDoses(): List<DoseEntry> {
        val out = mutableListOf<DoseEntry>()
        readableDatabase.rawQuery("SELECT * FROM doses ORDER BY timestamp_ms DESC, id", null).use { c ->
            while (c.moveToNext()) {
                out.add(
                    DoseEntry(
                        id = c.getString(0),
                        substance = c.getString(1),
                        amount = c.getDouble(2),
                        unit = c.getString(3),
                        route = RouteOfAdministration.parse(c.getString(4)),
                        timestampMs = c.getLong(5),
                        endTimeMs = if (c.isNull(6)) null else c.getLong(6),
                        saltForm = c.getString(7),
                        isomer = c.getString(8),
                        releaseForm = c.getString(9),
                        substanceUid = c.getString(10),
                        productName = c.getString(11),
                        displayNameSnapshot = c.getString(12),
                        medSlotMinutes = if (c.isNull(13)) null else c.getInt(13),
                        notes = c.getString(14),
                        tags = c.getString(15)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                        sessionId = c.getString(16),
                        isBackgroundMed = c.getInt(17) != 0,
                        meal = MealState.parse(c.getString(18)),
                        hadGrapefruit = if (c.isNull(19)) null else c.getInt(19) != 0,
                        isApproximate = c.getInt(20) != 0,
                        amountDeviation = if (c.isNull(21)) null else c.getDouble(21),
                        isUnknownDose = c.getInt(22) != 0,
                        relativeAmount = if (c.isNull(23)) null else RelativeAmount.fromCode(c.getInt(23)),
                        isExcludedFromInventory = c.getInt(24) != 0,
                        volumeMl = if (c.isNull(25)) null else c.getDouble(25),
                        abv = if (c.isNull(26)) null else c.getDouble(26),
                        drinkName = c.getString(27),
                        injectionSite = c.getString(28),
                    )
                )
            }
        }
        return out
    }

    fun upsertDose(d: DoseEntry) {
        writeDose(d, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // Redelivery must never overwrite a dose the user has edited.
    fun insertNewDose(d: DoseEntry): Boolean = writeDose(d, SQLiteDatabase.CONFLICT_IGNORE)

    private fun writeDose(d: DoseEntry, conflict: Int): Boolean {
        val cv = ContentValues().apply {
            put("id", d.id)
            put("substance", d.substance)
            put("amount", d.amount)
            put("unit", d.unit)
            put("route", d.route.wireValue)
            put("timestamp_ms", d.timestampMs)
            put("end_time_ms", d.endTimeMs)
            put("salt_form", d.saltForm)
            put("isomer", d.isomer)
            put("release_form", d.releaseForm)
            put("substance_uid", d.substanceUid)
            put("product_name", d.productName)
            put("display_name_snapshot", d.displayNameSnapshot)
            put("med_slot_minutes", d.medSlotMinutes)
            put("notes", d.notes)
            put("tags_csv", d.tags.joinToString(","))
            put("session_id", d.sessionId)
            put("is_background_med", if (d.isBackgroundMed) 1 else 0)
            put("meal", d.meal?.wireValue)
            put("had_grapefruit", d.hadGrapefruit?.let { if (it) 1 else 0 })
            put("is_approximate", if (d.isApproximate) 1 else 0)
            put("amount_deviation", d.amountDeviation)
            put("is_unknown_dose", if (d.isUnknownDose) 1 else 0)
            put("relative_amount", d.relativeAmount?.code)
            put("is_excluded_inventory", if (d.isExcludedFromInventory) 1 else 0)
            put("volume_ml", d.volumeMl)
            put("abv", d.abv)
            put("drink_name", d.drinkName)
            put("injection_site", d.injectionSite)
        }
        return writableDatabase.insertWithOnConflict("doses", null, cv, conflict) != -1L
    }

    fun deleteDose(id: String) {
        writableDatabase.delete("doses", "id = ?", arrayOf(id))
    }

    // Only write the link. Replacing a whole dose from a screen snapshot can
    // overwrite an independent edit to its amount, time or notes.
    private fun SQLiteDatabase.linkDoses(sessionId: String, doses: List<DoseEntry>) {
        val link = ContentValues().apply { put("session_id", sessionId) }
        for (dose in doses) {
            check(update("doses", link, "id = ?", arrayOf(dose.id)) == 1)
        }
    }

    fun deleteDoses(session: Session, ids: Set<String>) = writableDatabase.transaction {
        val remaining = session.doses.filterNot { it.id in ids }
        require(ids.isNotEmpty() && remaining.size + ids.size == session.doses.size)
        for (id in ids) {
            check(delete("doses", "id = ?", arrayOf(id)) == 1)
        }
        if (remaining.isEmpty()) {
            delete("session_notes", "session_id = ?", arrayOf(session.id))
            delete("session_meta", "id = ?", arrayOf(session.id))
        } else {
            // Keep the detail page and its notes even if the first or bridging dose went away.
            linkDoses(session.id, remaining)
        }
    }

    fun combineSessions(combined: Session, previousId: String) = writableDatabase.transaction {
        linkDoses(combined.id, combined.doses)
        upsertSessionMeta(combined)
        for (note in combined.notes) upsertSessionNote(note)
        delete("session_meta", "id = ?", arrayOf(previousId))
    }

    fun renameSession(session: Session) = writableDatabase.transaction {
        linkDoses(session.id, session.doses)
        upsertSessionMeta(session)
    }

    fun saveSessionNote(session: Session, note: SessionNote) = writableDatabase.transaction {
        linkDoses(session.id, session.doses)
        upsertSessionNote(note)
        syncSummary(session, note.id, note)
    }

    // The legacy summary mirror must not bring back a deleted note on the next combine.
    private fun syncSummary(session: Session, id: String, replacement: SessionNote?) {
        val wasSummary = session.notes.any { it.id == id && it.kind == SessionNoteKind.SUMMARY }
        val summary = when {
            replacement?.kind == SessionNoteKind.SUMMARY -> replacement
            wasSummary -> session.notes.firstOrNull { it.id != id && it.kind == SessionNoteKind.SUMMARY }
            else -> return
        }
        upsertSessionMeta(session.copy(note = summary?.text?.takeIf { it.isNotBlank() }))
    }

    fun loadSessionMeta(): Map<String, Session> {
        val notesBySession = loadSessionNotes().groupBy { it.sessionId }
        val out = HashMap<String, Session>()
        readableDatabase.rawQuery("SELECT id, title, note, check_in_interval, check_in_offsets_json, check_in_offered FROM session_meta", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val offsets = try {
                    (JsonCodec.parse(c.getString(4) ?: "[]") as? JsonValue.Arr)?.items
                        ?.mapNotNull { (it as? JsonValue.Num)?.value?.toInt() }.orEmpty()
                } catch (_: Exception) { emptyList() }
                out[id] = Session(
                    id = id,
                    startDateMs = 0L,
                    lastDoseDateMs = 0L,
                    title = c.getString(1),
                    note = c.getString(2),
                    checkInIntervalMinutes = if (c.isNull(3)) null else c.getInt(3),
                    checkInOffsetsMinutes = offsets,
                    checkInOffered = c.getInt(5) != 0,
                    notes = notesBySession[id].orEmpty(),
                )
            }
        }
        // Include sessions that have notes even if no meta row yet
        for ((sid, list) in notesBySession) {
            if (sid !in out) out[sid] = Session(id = sid, startDateMs = 0L, lastDoseDateMs = 0L, notes = list)
        }
        return out
    }

    fun upsertSessionMeta(s: Session) {
        val cv = ContentValues().apply {
            put("id", s.id)
            put("title", s.title)
            put("note", s.note)
            put("check_in_interval", s.checkInIntervalMinutes)
            put("check_in_offsets_json", JsonCodec.stringify(JsonCodec.arr(s.checkInOffsetsMinutes.map { JsonCodec.num(it) })))
            put("check_in_offered", if (s.checkInOffered) 1 else 0)
        }
        writableDatabase.replaceOrThrow("session_meta", null, cv)
    }

    fun loadSessionNotes(): List<SessionNote> {
        val out = mutableListOf<SessionNote>()
        readableDatabase.rawQuery("SELECT * FROM session_notes ORDER BY timestamp_ms ASC, id", null).use { c ->
            while (c.moveToNext()) {
                val desc = try {
                    (JsonCodec.parse(c.getString(10) ?: "[]") as? JsonValue.Arr)?.items
                        ?.mapNotNull { (it as? JsonValue.Str)?.value }.orEmpty()
                } catch (_: Exception) { emptyList() }
                out.add(
                    SessionNote(
                        id = c.getString(0),
                        sessionId = c.getString(1),
                        timestampMs = c.getLong(2),
                        text = c.getString(3),
                        kind = SessionNoteKind.parse(c.getString(4)),
                        shulgin = if (c.isNull(5)) null else c.getInt(5),
                        mood = if (c.isNull(6)) null else c.getInt(6),
                        energy = if (c.isNull(7)) null else c.getInt(7),
                        social = if (c.isNull(8)) null else c.getInt(8),
                        worked = if (c.isNull(9)) null else c.getInt(9),
                        descriptors = desc,
                        heartRate = if (c.isNull(11)) null else c.getDouble(11),
                    )
                )
            }
        }
        return out
    }

    fun upsertSessionNote(n: SessionNote) {
        val cv = ContentValues().apply {
            put("id", n.id)
            put("session_id", n.sessionId)
            put("timestamp_ms", n.timestampMs)
            put("text", n.text)
            put("kind", n.kind.wireValue)
            put("shulgin", n.shulgin)
            put("mood", n.mood)
            put("energy", n.energy)
            put("social", n.social)
            put("worked", n.worked)
            put("descriptors_json", JsonCodec.stringify(JsonCodec.arr(n.descriptors.map { JsonCodec.str(it) })))
            put("heart_rate", n.heartRate)
        }
        writableDatabase.replaceOrThrow("session_notes", null, cv)
    }

    fun deleteSessionNote(session: Session, id: String) = writableDatabase.transaction {
        check(delete("session_notes", "id = ? AND session_id = ?", arrayOf(id, session.id)) == 1)
        syncSummary(session, id, null)
    }

    fun loadDailyItems(): List<DailyDoseItem> = loadJsonTable("daily_items") { o ->
        DailyDoseItem(
            id = o.str("id") ?: return@loadJsonTable null,
            substance = o.str("substance") ?: return@loadJsonTable null,
            amount = o.num("amount") ?: 0.0,
            unit = o.str("unit") ?: "mg",
            route = RouteOfAdministration.parse(o.str("route")),
            sortOrder = o.int("sortOrder") ?: 0,
            routineName = o.str("routineName") ?: "Morning",
            substanceUid = o.str("substanceUid"),
            isomer = o.str("isomer"),
            releaseForm = o.str("releaseForm"),
            saltForm = o.str("saltForm"),
            productName = o.str("productName"),
            isBackgroundMed = o.bool("isBackgroundMed") ?: false,
            remind = o.bool("remind") ?: true,
            useAlarm = o.bool("useAlarm") ?: false,
            isQuiet = o.bool("isQuiet") ?: false,
            isAsNeeded = o.bool("isAsNeeded") ?: false,
            maxPerDay = o.int("maxPerDay"),
            frequency = MedFrequency.parse(o.str("frequency")),
            frequencyDays = o.arr("frequencyDays")?.items?.mapNotNull { (it as? JsonValue.Num)?.value?.toInt() }.orEmpty(),
            frequencyIntervalDays = o.int("frequencyIntervalDays") ?: 3,
            startDateMs = o.long("startDateMs") ?: 0L,
            reminderTimesMinutes = o.arr("reminderTimesMinutes")?.items
                ?.mapNotNull { (it as? JsonValue.Num)?.value?.toInt() }?.takeIf { it.isNotEmpty() } ?: listOf(480),
            windowStartMinutes = o.int("windowStartMinutes"),
            cutoffMinutes = o.int("cutoffMinutes"),
            preCutoffReminderMinutes = o.int("preCutoffReminderMinutes"),
            intervalHours = o.int("intervalHours"),
            shiftsFromLastDose = o.bool("shiftsFromLastDose") ?: false,
        )
    }

    fun upsertDailyItem(i: DailyDoseItem) {
        val json = JsonCodec.objOf(
            "id" to JsonCodec.str(i.id),
            "substance" to JsonCodec.str(i.substance),
            "amount" to JsonCodec.num(i.amount),
            "unit" to JsonCodec.str(i.unit),
            "route" to JsonCodec.str(i.route.wireValue),
            "sortOrder" to JsonCodec.num(i.sortOrder),
            "routineName" to JsonCodec.str(i.routineName),
            "substanceUid" to JsonCodec.str(i.substanceUid),
            "isomer" to JsonCodec.str(i.isomer),
            "releaseForm" to JsonCodec.str(i.releaseForm),
            "saltForm" to JsonCodec.str(i.saltForm),
            "productName" to JsonCodec.str(i.productName),
            "isBackgroundMed" to JsonCodec.bool(i.isBackgroundMed),
            "remind" to JsonCodec.bool(i.remind),
            "useAlarm" to JsonCodec.bool(i.useAlarm),
            "isQuiet" to JsonCodec.bool(i.isQuiet),
            "isAsNeeded" to JsonCodec.bool(i.isAsNeeded),
            "maxPerDay" to i.maxPerDay?.let { JsonCodec.num(it) },
            "frequency" to JsonCodec.str(i.frequency.wireValue),
            "frequencyDays" to JsonCodec.arr(i.frequencyDays.map { JsonCodec.num(it) }),
            "frequencyIntervalDays" to JsonCodec.num(i.frequencyIntervalDays),
            "startDateMs" to JsonCodec.num(i.startDateMs),
            "reminderTimesMinutes" to JsonCodec.arr(i.reminderTimesMinutes.map { JsonCodec.num(it) }),
            "windowStartMinutes" to i.windowStartMinutes?.let { JsonCodec.num(it) },
            "cutoffMinutes" to i.cutoffMinutes?.let { JsonCodec.num(it) },
            "preCutoffReminderMinutes" to i.preCutoffReminderMinutes?.let { JsonCodec.num(it) },
            "intervalHours" to i.intervalHours?.let { JsonCodec.num(it) },
            "shiftsFromLastDose" to JsonCodec.bool(i.shiftsFromLastDose),
        )
        putJsonRow("daily_items", i.id, JsonCodec.stringify(json), i.sortOrder)
    }

    fun deleteDailyItem(id: String) {
        writableDatabase.delete("daily_items", "id = ?", arrayOf(id))
    }

    fun loadInventory(): List<InventoryItem> = loadJsonTable("inventory") { o ->
        val restocks = o.arr("restocks")?.items?.mapNotNull { n ->
            val e = n as? JsonValue.Obj ?: return@mapNotNull null
            ManualStockEvent(
                id = e.str("id") ?: return@mapNotNull null,
                kind = StockEventKind.parse(e.str("kind")),
                amount = e.num("amount") ?: 0.0,
                dateMs = e.long("dateMs") ?: 0L,
                note = e.str("note"),
                setsBaseline = e.bool("setsBaseline") ?: false,
            )
        }.orEmpty()
        InventoryItem(
            id = o.str("id") ?: return@loadJsonTable null,
            substance = o.str("substance") ?: return@loadJsonTable null,
            unit = o.str("unit") ?: "mg",
            trackingStartMs = o.long("trackingStartMs") ?: 0L,
            saltForm = o.str("saltForm"),
            isomer = o.str("isomer"),
            productName = o.str("productName"),
            displayNameSnapshot = o.str("displayNameSnapshot"),
            substanceUid = o.str("substanceUid"),
            lowStockThreshold = o.num("lowStockThreshold"),
            lowStockNotified = o.bool("lowStockNotified") ?: false,
            baselineQuantity = o.num("baselineQuantity"),
            doseSize = o.num("doseSize"),
            unitStrengthMg = o.num("unitStrengthMg"),
            packSize = o.num("packSize"),
            restocks = restocks,
            createdAtMs = o.long("createdAtMs") ?: 0L,
            sortOrder = o.int("sortOrder") ?: 0,
        )
    }

    fun upsertInventory(i: InventoryItem) {
        val json = JsonCodec.objOf(
            "id" to JsonCodec.str(i.id),
            "substance" to JsonCodec.str(i.substance),
            "unit" to JsonCodec.str(i.unit),
            "trackingStartMs" to JsonCodec.num(i.trackingStartMs),
            "saltForm" to JsonCodec.str(i.saltForm),
            "isomer" to JsonCodec.str(i.isomer),
            "productName" to JsonCodec.str(i.productName),
            "displayNameSnapshot" to JsonCodec.str(i.displayNameSnapshot),
            "substanceUid" to JsonCodec.str(i.substanceUid),
            "lowStockThreshold" to i.lowStockThreshold?.let { JsonCodec.num(it) },
            "lowStockNotified" to JsonCodec.bool(i.lowStockNotified),
            "baselineQuantity" to i.baselineQuantity?.let { JsonCodec.num(it) },
            "doseSize" to i.doseSize?.let { JsonCodec.num(it) },
            "unitStrengthMg" to i.unitStrengthMg?.let { JsonCodec.num(it) },
            "packSize" to i.packSize?.let { JsonCodec.num(it) },
            "createdAtMs" to JsonCodec.num(i.createdAtMs),
            "sortOrder" to JsonCodec.num(i.sortOrder),
            "restocks" to JsonCodec.arr(i.restocks.map {
                JsonCodec.objOf(
                    "id" to JsonCodec.str(it.id),
                    "kind" to JsonCodec.str(it.kind.wireValue),
                    "amount" to JsonCodec.num(it.amount),
                    "dateMs" to JsonCodec.num(it.dateMs),
                    "note" to JsonCodec.str(it.note),
                    "setsBaseline" to JsonCodec.bool(it.setsBaseline),
                )
            }),
        )
        putJsonRow("inventory", i.id, JsonCodec.stringify(json), i.sortOrder)
    }

    fun deleteInventory(id: String) {
        writableDatabase.delete("inventory", "id = ?", arrayOf(id))
    }

    fun loadCustomSubstances(): List<CustomSubstance> = loadJsonTable("custom_substances") { o ->
        val dr = o.obj("doseRange")?.let { d ->
            DoseRange(
                unit = d.str("unit") ?: "mg",
                threshold = d.num("threshold"),
                lightMin = d.num("lightMin"), lightMax = d.num("lightMax"),
                commonMin = d.num("commonMin"), commonMax = d.num("commonMax"),
                strongMin = d.num("strongMin"), strongMax = d.num("strongMax"),
                heavy = d.num("heavy"),
            )
        }
        val dur = o.obj("durationProfile")?.let { d ->
            fun r(k: String): DurationRange? = d.obj(k)?.let { DurationRange(it.num("min") ?: 0.0, it.num("max") ?: 0.0) }
            DurationProfile(r("onset"), r("comeup"), r("peak"), r("offset"), r("afterglow"), r("total"), "custom")
        }
        CustomSubstance(
            id = o.str("id") ?: return@loadJsonTable null,
            name = o.str("name") ?: return@loadJsonTable null,
            displayName = o.str("displayName"),
            category = SubstanceCategory.parse(o.str("category")),
            defaultRoute = RouteOfAdministration.parse(o.str("defaultRoute")),
            unit = o.str("unit") ?: "mg",
            notes = o.str("notes") ?: "",
            doseRange = dr,
            durationProfile = dur,
            halfLifeMinutes = o.num("halfLifeMinutes"),
            interactionClasses = o.arr("interactionClasses")?.items?.mapNotNull { (it as? JsonValue.Str)?.value }.orEmpty(),
            createdAtMs = o.long("createdAtMs") ?: 0L,
        )
    }

    fun upsertCustomSubstance(c: CustomSubstance) {
        val dr = c.doseRange?.let {
            JsonCodec.objOf(
                "unit" to JsonCodec.str(it.unit),
                "threshold" to JsonCodec.num(it.threshold),
                "lightMin" to JsonCodec.num(it.lightMin), "lightMax" to JsonCodec.num(it.lightMax),
                "commonMin" to JsonCodec.num(it.commonMin), "commonMax" to JsonCodec.num(it.commonMax),
                "strongMin" to JsonCodec.num(it.strongMin), "strongMax" to JsonCodec.num(it.strongMax),
                "heavy" to JsonCodec.num(it.heavy),
            )
        }
        fun enc(r: DurationRange?) = r?.let { JsonCodec.objOf("min" to JsonCodec.num(it.minMinutes), "max" to JsonCodec.num(it.maxMinutes)) }
        val dur = c.durationProfile?.let {
            JsonCodec.objOf(
                "onset" to enc(it.onset), "comeup" to enc(it.comeup), "peak" to enc(it.peak),
                "offset" to enc(it.offset), "afterglow" to enc(it.afterglow), "total" to enc(it.total),
            )
        }
        val json = JsonCodec.objOf(
            "id" to JsonCodec.str(c.id),
            "name" to JsonCodec.str(c.name),
            "displayName" to JsonCodec.str(c.displayName),
            "category" to JsonCodec.str(c.category.wireValue),
            "defaultRoute" to JsonCodec.str(c.defaultRoute.wireValue),
            "unit" to JsonCodec.str(c.unit),
            "notes" to JsonCodec.str(c.notes),
            "doseRange" to dr,
            "durationProfile" to dur,
            "halfLifeMinutes" to JsonCodec.num(c.halfLifeMinutes),
            "interactionClasses" to JsonCodec.arr(c.interactionClasses.map { JsonCodec.str(it) }),
            "createdAtMs" to JsonCodec.num(c.createdAtMs),
        )
        putJsonRow("custom_substances", c.id, JsonCodec.stringify(json), null)
    }

    fun deleteCustomSubstance(id: String) {
        writableDatabase.delete("custom_substances", "id = ?", arrayOf(id))
    }

    fun loadCustomUnits(): List<CustomUnitPreset> = loadJsonTable("custom_units") { o ->
        CustomUnitPreset(
            id = o.str("id") ?: return@loadJsonTable null,
            substanceName = o.str("substanceName") ?: return@loadJsonTable null,
            label = o.str("label") ?: return@loadJsonTable null,
            amountPerUnit = o.num("amountPerUnit") ?: 0.0,
            unit = o.str("unit") ?: "mg",
        )
    }

    fun upsertCustomUnit(u: CustomUnitPreset) {
        val json = JsonCodec.objOf(
            "id" to JsonCodec.str(u.id),
            "substanceName" to JsonCodec.str(u.substanceName),
            "label" to JsonCodec.str(u.label),
            "amountPerUnit" to JsonCodec.num(u.amountPerUnit),
            "unit" to JsonCodec.str(u.unit),
        )
        putJsonRow("custom_units", u.id, JsonCodec.stringify(json), null)
    }

    fun deleteCustomUnit(id: String) {
        writableDatabase.delete("custom_units", "id = ?", arrayOf(id))
    }

    fun loadLabs(): List<LabMeasurement> = loadJsonTable("labs") { o ->
        LabMeasurement(
            id = o.str("id") ?: return@loadJsonTable null,
            dateMs = o.long("dateMs") ?: return@loadJsonTable null,
            analyteKey = o.str("analyteKey") ?: "estradiol",
            valueCanonical = o.num("valueCanonical") ?: return@loadJsonTable null,
            inputUnit = o.str("inputUnit") ?: "pg/mL",
            esterId = o.str("esterId"),
            excludedFromCalibration = o.bool("excludedFromCalibration") ?: false,
            note = o.str("note"),
        )
    }.sortedByDescending { it.dateMs }

    fun upsertLab(l: LabMeasurement) {
        val json = JsonCodec.objOf(
            "id" to JsonCodec.str(l.id),
            "dateMs" to JsonCodec.num(l.dateMs),
            "analyteKey" to JsonCodec.str(l.analyteKey),
            "valueCanonical" to JsonCodec.num(l.valueCanonical),
            "inputUnit" to JsonCodec.str(l.inputUnit),
            "esterId" to JsonCodec.str(l.esterId),
            "excludedFromCalibration" to JsonCodec.bool(l.excludedFromCalibration),
            "note" to JsonCodec.str(l.note),
        )
        putJsonRow("labs", l.id, JsonCodec.stringify(json), null)
    }

    fun deleteLab(id: String) {
        writableDatabase.delete("labs", "id = ?", arrayOf(id))
    }

    fun loadFavorites(): Set<String> {
        val out = linkedSetOf<String>()
        readableDatabase.rawQuery("SELECT substance FROM favorites ORDER BY substance", null).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    fun setFavorite(substance: String, favorite: Boolean) {
        if (favorite) {
            val cv = ContentValues().apply { put("substance", substance) }
            writableDatabase.insertWithOnConflict("favorites", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        } else {
            writableDatabase.delete("favorites", "substance = ?", arrayOf(substance))
        }
    }

    fun getKv(key: String): String? {
        readableDatabase.rawQuery("SELECT value FROM kv WHERE key = ?", arrayOf(key)).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    fun putKv(key: String, value: String) {
        val cv = ContentValues().apply { put("key", key); put("value", value) }
        writableDatabase.insertWithOnConflict("kv", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun wipeAll() {
        writableDatabase.transaction {
            listOf("doses", "session_meta", "session_notes", "daily_items", "inventory", "custom_substances", "custom_units", "labs", "favorites")
                .forEach { delete(it, null, null) }
        }
    }

    private fun putJsonRow(table: String, id: String, json: String, sortOrder: Int?) {
        val cv = ContentValues().apply {
            put("id", id)
            put("json_blob", json)
            if (sortOrder != null) put("sort_order", sortOrder)
        }
        writableDatabase.insertWithOnConflict(table, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun <T> loadJsonTable(table: String, decode: (JsonValue.Obj) -> T?): List<T> {
        val out = mutableListOf<T>()
        readableDatabase.rawQuery("SELECT json_blob FROM $table", null).use { c ->
            while (c.moveToNext()) {
                val obj = try { JsonCodec.parse(c.getString(0)) as? JsonValue.Obj } catch (_: Exception) { null }
                obj?.let(decode)?.let { out.add(it) }
            }
        }
        return out
    }

    companion object {
        const val DB_VERSION = 1
    }
}
