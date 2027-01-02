package xyz.draumaz.tabletka.data.io

import xyz.draumaz.tabletka.data.json.JsonCodec
import xyz.draumaz.tabletka.data.json.JsonValue
import xyz.draumaz.tabletka.domain.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

enum class ImportFormat(val label: String) {
    ENCRYPTED_BACKUP("Encrypted Backup"),
    TABLETKA_V2("Tabletka / Piru JSON v2"),
    PSYCHONAUT_WIKI("PsychonautWiki Journal"),
    LEGACY_PIRU("Legacy Piru JSON"),
    DRUGS_PRO("DrugsPRO JSON"),
    PSYLOGS_WEB("psylogs.substance.wiki JSON"),
    DELIMITED_TABLE("CSV / TSV Spreadsheet"),
    UNKNOWN("Unknown format"),
}

/** Human-facing copy is supplied by the caller. JSON and CSV retain stable interchange keys. */
data class ReportLabels(
    val notice: String,
    val interactions: String,
    val sessions: String,
    val note: String,
    val unknownAmount: String,
    val route: (RouteOfAdministration) -> String,
)

data class ParsedJournalBundle(
    val format: ImportFormat,
    val doses: List<DoseEntry> = emptyList(),
    val sessions: List<Session> = emptyList(),
    val dailyItems: List<DailyDoseItem> = emptyList(),
    val inventory: List<InventoryItem> = emptyList(),
    val customSubstances: List<CustomSubstance> = emptyList(),
    val customUnits: List<CustomUnitPreset> = emptyList(),
    val labs: List<LabMeasurement> = emptyList(),
    val favorites: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
)

/**
 * Multi-format journal importer & exporter supporting Tabletka/Piru JSON v2,
 * PsychonautWiki Journal JSON, DrugsPRO JSON, psylogs.substance.wiki JSON,
 * RFC-4180 CSV/TSV/SSV (with multi-language headers & formula neutralization),
 * and Markdown reports.
 */
object ImportExportEngine {
    const val EXPORT_VERSION = 2

    fun detectFormat(rawText: String): ImportFormat {
        val trimmed = rawText.trimStart('\uFEFF').trim()
        if (trimmed.isEmpty()) return ImportFormat.UNKNOWN
        if (trimmed.startsWith("{")) {
            val root = try { JsonCodec.parse(trimmed) as? JsonValue.Obj } catch (_: Exception) { return ImportFormat.UNKNOWN }
                ?: return ImportFormat.UNKNOWN
            return when {
                root.contains("sealed") && root.contains("kind") -> ImportFormat.ENCRYPTED_BACKUP
                root.contains("piruExportVersion") -> ImportFormat.TABLETKA_V2
                root.contains("experiences") -> ImportFormat.PSYCHONAUT_WIKI
                root.contains("doseEntries") -> ImportFormat.LEGACY_PIRU
                root.contains("v") && root.arr("e") != null && root.arr("u") != null -> ImportFormat.DRUGS_PRO
                root.arr("doses") != null -> ImportFormat.PSYLOGS_WEB
                else -> ImportFormat.UNKNOWN
            }
        }
        if (trimmed.contains(',') || trimmed.contains('\t') || trimmed.contains(';')) {
            return ImportFormat.DELIMITED_TABLE
        }
        return ImportFormat.UNKNOWN
    }

    fun exportTabletkaV2(
        appVersion: String,
        sessions: List<Session>,
        allDoses: List<DoseEntry>,
        dailyItems: List<DailyDoseItem>,
        inventory: List<InventoryItem>,
        customSubstances: List<CustomSubstance>,
        customUnits: List<CustomUnitPreset>,
        labs: List<LabMeasurement>,
        favorites: List<String>,
        profile: UserProfile,
    ): String {
        val orphanDoses = allDoses.filter { d -> sessions.none { s -> s.doses.any { it.id == d.id } } }
        val root = JsonCodec.objOf(
            "piruExportVersion" to JsonCodec.num(EXPORT_VERSION),
            "appVersion" to JsonCodec.str(appVersion),
            "exportedAt" to JsonCodec.num(System.currentTimeMillis()),
            "sessions" to JsonCodec.arr(sessions.map { encodeSession(it) }),
            "orphanDoses" to JsonCodec.arr(orphanDoses.map { encodeDose(it) }),
            "dailyDoseItems" to JsonCodec.arr(dailyItems.map { encodeDailyItem(it) }),
            "inventory" to JsonCodec.arr(inventory.map { encodeInventory(it) }),
            "customSubstances" to JsonCodec.arr(customSubstances.map { encodeCustomSubstance(it) }),
            "customUnits" to JsonCodec.arr(customUnits.map {
                JsonCodec.objOf(
                    "id" to JsonCodec.str(it.id),
                    "substanceName" to JsonCodec.str(it.substanceName),
                    "label" to JsonCodec.str(it.label),
                    "amountPerUnit" to JsonCodec.num(it.amountPerUnit),
                    "unit" to JsonCodec.str(it.unit),
                )
            }),
            "labMeasurements" to JsonCodec.arr(labs.map {
                JsonCodec.objOf(
                    "id" to JsonCodec.str(it.id),
                    "date" to JsonCodec.num(it.dateMs),
                    "analyteKey" to JsonCodec.str(it.analyteKey),
                    "value" to JsonCodec.num(it.valueCanonical),
                    "inputUnit" to JsonCodec.str(it.inputUnit),
                    "esterID" to JsonCodec.str(it.esterId),
                    "excludedFromCalibration" to JsonCodec.bool(it.excludedFromCalibration),
                    "note" to JsonCodec.str(it.note),
                )
            }),
            "favorites" to JsonCodec.arr(favorites.map { JsonCodec.str(it) }),
            "profile" to JsonCodec.objOf(
                "disclosureTier" to JsonCodec.str(profile.disclosureTier.wireValue),
                "libraryMode" to JsonCodec.str(profile.libraryMode.wireValue),
                "bodyWeightKg" to JsonCodec.num(profile.bodyWeightKg),
                "bedtimeMinutes" to JsonCodec.num(profile.bedtimeMinutes),
                "wakeMinutes" to JsonCodec.num(profile.wakeMinutes),
                "dayStartsAtHour" to JsonCodec.num(profile.dayStartsAtHour),
                "grapefruitLoggingEnabled" to JsonCodec.bool(profile.grapefruitLoggingEnabled),
                "aldh2Deficient" to JsonCodec.bool(profile.aldh2Deficient),
                "cyp2d6" to JsonCodec.str(profile.cyp2d6.wireValue),
                "cyp2c19" to JsonCodec.str(profile.cyp2c19.wireValue),
                "cyp2c9" to JsonCodec.str(profile.cyp2c9.wireValue),
                "sourcePriority" to JsonCodec.arr(profile.sourcePriority.map { JsonCodec.str(it) }),
            ),
        )
        return JsonCodec.stringify(root, pretty = true, sortKeys = true)
    }

    fun exportPsychonautWikiJson(sessions: List<Session>, customSubstances: List<CustomSubstance>): String {
        val experiences = sessions.map { s ->
            JsonCodec.objOf(
                "title" to JsonCodec.str(s.title ?: "Session"),
                "text" to JsonCodec.str(s.note ?: ""),
                "creationDate" to JsonCodec.num(s.startDateMs),
                "sortDate" to JsonCodec.num(s.startDateMs),
                "ingestions" to JsonCodec.arr(s.doses.map { d ->
                    JsonCodec.objOf(
                        "substanceName" to JsonCodec.str(d.substance),
                        "time" to JsonCodec.num(d.timestampMs),
                        "endTime" to d.endTimeMs?.let { JsonCodec.num(it) },
                        "dose" to if (d.isUnknownDose) JsonValue.Null else JsonCodec.num(d.amount),
                        "units" to JsonCodec.str(d.unit),
                        "isDoseAnEstimate" to JsonCodec.bool(d.isApproximate),
                        "estimatedDoseStandardDeviation" to d.amountDeviation?.let { JsonCodec.num(it) },
                        "administrationRoute" to JsonCodec.str(d.route.wireValue.uppercase(Locale.ROOT)),
                        "notes" to JsonCodec.str(d.notes ?: ""),
                    )
                }),
                "timedNotes" to JsonCodec.arr(s.notes.map { n ->
                    JsonCodec.objOf(
                        "time" to JsonCodec.num(n.timestampMs),
                        "note" to JsonCodec.str(n.text),
                        "color" to JsonCodec.str("BLUE"),
                    )
                }),
            )
        }
        val root = JsonCodec.objOf(
            "exportSource" to JsonCodec.str("Tabletka Android 1.0"),
            "experiences" to JsonCodec.arr(experiences),
            "customSubstances" to JsonCodec.arr(customSubstances.map {
                JsonCodec.objOf(
                    "name" to JsonCodec.str(it.name),
                    "units" to JsonCodec.str(it.unit),
                    "description" to JsonCodec.str(it.notes),
                )
            }),
        )
        return JsonCodec.stringify(root, pretty = true, sortKeys = true)
    }

    /** Exports RFC-4180 CSV with UTF-8 BOM and formula-injection neutralization prefix ('). */
    fun exportCsv(doses: List<DoseEntry>): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
        val sb = StringBuilder("\uFEFF")
        sb.appendLine("Date,Substance,Amount,Unit,Route,Approximate,Notes,Tags,Location,Latitude,Longitude")
        for (d in doses.sortedBy { it.timestampMs }) {
            val cols = listOf(
                iso.format(Date(d.timestampMs)),
                neutralizeCsv(d.substance),
                if (d.isUnknownDose) "" else d.amount.doseFormatted(),
                neutralizeCsv(d.unit),
                d.route.wireValue,
                if (d.isApproximate) "true" else "false",
                neutralizeCsv(d.notes.orEmpty()),
                neutralizeCsv(d.tags.joinToString("; ")),
                neutralizeCsv(d.locationName.orEmpty()),
                d.latitude?.toString().orEmpty(),
                d.longitude?.toString().orEmpty(),
            )
            sb.appendLine(cols.joinToString(",") { escapeCsv(it) })
        }
        return sb.toString()
    }

    fun exportMarkdownReport(
        title: String,
        sessions: List<Session>,
        interactionsSummary: List<String>,
        labels: ReportLabels,
    ): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        return buildString {
            appendLine("# $title")
            appendLine()
            appendLine("> ${labels.notice}")
            appendLine()
            if (interactionsSummary.isNotEmpty()) {
                appendLine("## ${labels.interactions}")
                interactionsSummary.forEach { appendLine("- $it") }
                appendLine()
            }
            appendLine("## ${labels.sessions} (${sessions.size})")
            for (s in sessions.sortedByDescending { it.startDateMs }) {
                appendLine("### ${s.title ?: fmt.format(Date(s.startDateMs))}")
                if (!s.note.isNullOrBlank()) appendLine(s.note)
                for (d in s.doses.sortedBy { it.timestampMs }) {
                    val amt = if (d.isUnknownDose) labels.unknownAmount else formatDose(d.amount, d.unit, d.isApproximate, d.amountDeviation)
                    val noteSuffix = d.notes?.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
                    appendLine("- `${fmt.format(Date(d.timestampMs))}` **${d.substance}** · $amt · ${labels.route(d.route)}$noteSuffix")
                }
                for (n in s.notes.sortedBy { it.timestampMs }) {
                    appendLine("  - ${labels.note} `${fmt.format(Date(n.timestampMs))}`: ${n.text}")
                }
                appendLine()
            }
        }
    }

    fun parseImport(rawText: String): ParsedJournalBundle {
        val format = detectFormat(rawText)
        return when (format) {
            ImportFormat.TABLETKA_V2 -> parseTabletkaV2(rawText)
            ImportFormat.PSYCHONAUT_WIKI -> parsePsychonautWiki(rawText)
            ImportFormat.LEGACY_PIRU -> parseLegacyPiru(rawText)
            ImportFormat.DRUGS_PRO -> parseDrugsPro(rawText)
            ImportFormat.PSYLOGS_WEB -> parsePsylogsWeb(rawText)
            ImportFormat.DELIMITED_TABLE -> parseCsv(rawText)
            ImportFormat.ENCRYPTED_BACKUP -> ParsedJournalBundle(format, warnings = listOf("Encrypted backup requires passphrase."))
            ImportFormat.UNKNOWN -> ParsedJournalBundle(format, warnings = listOf("Unrecognized file format."))
        }
    }

    private fun parseTabletkaV2(raw: String): ParsedJournalBundle {
        val root = JsonCodec.parse(raw) as JsonValue.Obj
        val sessions = mutableListOf<Session>()
        val doses = mutableListOf<DoseEntry>()
        root.arr("sessions")?.items?.forEach { node ->
            val s = node as? JsonValue.Obj ?: return@forEach
            val sid = s.str("id") ?: UUID.randomUUID().toString()
            val sDoses = s.arr("doses")?.items?.mapNotNull { decodeDose(it as? JsonValue.Obj, sid) }.orEmpty()
            val sNotes = s.arr("notes")?.items?.mapNotNull { decodeNote(it as? JsonValue.Obj, sid) }.orEmpty()
            doses.addAll(sDoses)
            sessions.add(
                Session(
                    id = sid,
                    startDateMs = s.long("startDate") ?: sDoses.minOfOrNull { it.timestampMs } ?: System.currentTimeMillis(),
                    lastDoseDateMs = s.long("lastDoseDate") ?: sDoses.maxOfOrNull { it.effectiveEndMs } ?: System.currentTimeMillis(),
                    title = s.str("title"),
                    note = s.str("note"),
                    checkInIntervalMinutes = s.int("checkInIntervalMinutes"),
                    checkInOffsetsMinutes = s.arr("checkInOffsetsMinutes")?.items
                        ?.mapNotNull { (it as? JsonValue.Num)?.value?.toInt() }.orEmpty(),
                    checkInOffered = s.bool("checkInOffered") ?: false,
                    doses = sDoses,
                    notes = sNotes,
                )
            )
        }
        root.arr("orphanDoses")?.items?.forEach { node ->
            decodeDose(node as? JsonValue.Obj, null)?.let { doses.add(it) }
        }
        val daily = root.arr("dailyDoseItems")?.items?.mapNotNull { node ->
            val o = node as? JsonValue.Obj ?: return@mapNotNull null
            DailyDoseItem(
                id = o.str("id") ?: UUID.randomUUID().toString(),
                substance = o.str("substance") ?: return@mapNotNull null,
                amount = (o.num("amount") ?: 0.0).coerceAtLeast(0.0),
                unit = o.str("unit") ?: "mg",
                route = RouteOfAdministration.parse(o.str("route")),
                routineName = o.str("category") ?: o.str("routineName") ?: "Morning",
                remind = o.bool("remind") ?: true,
                isQuiet = o.bool("isQuiet") ?: false,
                isAsNeeded = o.bool("isAsNeeded") ?: false,
                isBackgroundMed = o.bool("isBackgroundMed") ?: false,
                frequency = MedFrequency.parse(o.str("frequency")),
                reminderTimesMinutes = o.arr("reminderTimesMinutes")?.items
                    ?.mapNotNull { (it as? JsonValue.Num)?.value?.toInt()?.coerceIn(0, 1439) }
                    ?.takeIf { it.isNotEmpty() } ?: listOf(480),
            )
        }.orEmpty()
        val customs = root.arr("customSubstances")?.items?.mapNotNull { node ->
            val o = node as? JsonValue.Obj ?: return@mapNotNull null
            CustomSubstance(
                id = o.str("id") ?: UUID.randomUUID().toString(),
                name = o.str("name") ?: return@mapNotNull null,
                displayName = o.str("displayName"),
                category = SubstanceCategory.parse(o.str("category")),
                defaultRoute = RouteOfAdministration.parse(o.str("defaultRoute")),
                unit = o.str("unit") ?: "mg",
                notes = o.str("notes") ?: "",
                halfLifeMinutes = o.num("halfLifeMinutes"),
            )
        }.orEmpty()
        val units = root.arr("customUnits")?.items?.mapNotNull { node ->
            val o = node as? JsonValue.Obj ?: return@mapNotNull null
            CustomUnitPreset(
                id = o.str("id") ?: UUID.randomUUID().toString(),
                substanceName = o.str("substanceName") ?: return@mapNotNull null,
                label = o.str("label") ?: return@mapNotNull null,
                amountPerUnit = (o.num("amountPerUnit") ?: 0.0).coerceAtLeast(0.0),
                unit = o.str("unit") ?: "mg",
            )
        }.orEmpty()
        val inv = root.arr("inventory")?.items?.mapNotNull { node ->
            val o = node as? JsonValue.Obj ?: return@mapNotNull null
            val events = o.arr("restocks")?.items?.mapNotNull { ev ->
                val e = ev as? JsonValue.Obj ?: return@mapNotNull null
                ManualStockEvent(
                    id = e.str("id") ?: UUID.randomUUID().toString(),
                    kind = StockEventKind.parse(e.str("kind")),
                    amount = e.num("amount") ?: 0.0,
                    dateMs = e.long("date") ?: System.currentTimeMillis(),
                    note = e.str("note"),
                    setsBaseline = e.bool("setsBaseline") ?: false,
                )
            }.orEmpty()
            InventoryItem(
                id = o.str("id") ?: UUID.randomUUID().toString(),
                substance = o.str("substance") ?: return@mapNotNull null,
                unit = o.str("unit") ?: "mg",
                trackingStartMs = o.long("trackingStart") ?: System.currentTimeMillis(),
                lowStockThreshold = o.num("lowStockThreshold"),
                baselineQuantity = o.num("baselineQuantity"),
                unitStrengthMg = o.num("unitStrengthMG"),
                packSize = o.num("packSize"),
                restocks = events,
            )
        }.orEmpty()
        val labs = root.arr("labMeasurements")?.items?.mapNotNull { node ->
            val o = node as? JsonValue.Obj ?: return@mapNotNull null
            LabMeasurement(
                id = o.str("id") ?: UUID.randomUUID().toString(),
                dateMs = o.long("date") ?: return@mapNotNull null,
                analyteKey = o.str("analyteKey") ?: "estradiol",
                valueCanonical = o.num("value") ?: return@mapNotNull null,
                inputUnit = o.str("inputUnit") ?: "pg/mL",
                esterId = o.str("esterID"),
                excludedFromCalibration = o.bool("excludedFromCalibration") ?: false,
                note = o.str("note"),
            )
        }.orEmpty()
        val favs = root.arr("favorites")?.items?.mapNotNull { (it as? JsonValue.Str)?.value }.orEmpty()
        return ParsedJournalBundle(ImportFormat.TABLETKA_V2, doses, sessions, daily, inv, customs, units, labs, favs)
    }

    private fun parsePsychonautWiki(raw: String): ParsedJournalBundle {
        val root = JsonCodec.parse(raw) as JsonValue.Obj
        val doses = mutableListOf<DoseEntry>()
        val sessions = mutableListOf<Session>()
        root.arr("experiences")?.items?.forEach { node ->
            val exp = node as? JsonValue.Obj ?: return@forEach
            val sid = UUID.randomUUID().toString()
            val expDoses = exp.arr("ingestions")?.items?.mapNotNull { ingNode ->
                val ing = ingNode as? JsonValue.Obj ?: return@mapNotNull null
                val name = ing.str("substanceName") ?: return@mapNotNull null
                val ts = ing.long("time") ?: return@mapNotNull null
                val amt = ing.num("dose")
                val unknown = amt == null
                DoseEntry(
                    substance = name,
                    amount = amt ?: 0.0,
                    unit = DoseQuantity.normalizeUnit(ing.str("units") ?: "mg"),
                    route = RouteOfAdministration.parse(ing.str("administrationRoute")),
                    timestampMs = ts,
                    endTimeMs = ing.long("endTime")?.takeIf { it > ts },
                    notes = ing.str("notes")?.takeIf { it.isNotBlank() },
                    isApproximate = ing.bool("isDoseAnEstimate") ?: false,
                    amountDeviation = ing.num("estimatedDoseStandardDeviation"),
                    isUnknownDose = unknown,
                    sessionId = sid,
                )
            }.orEmpty()
            val notes = exp.arr("timedNotes")?.items?.mapNotNull { nNode ->
                val n = nNode as? JsonValue.Obj ?: return@mapNotNull null
                SessionNote(
                    sessionId = sid,
                    timestampMs = n.long("time") ?: return@mapNotNull null,
                    text = n.str("note") ?: "",
                    kind = SessionNoteKind.OBSERVATION,
                )
            }.orEmpty()
            doses.addAll(expDoses)
            if (expDoses.isNotEmpty()) {
                sessions.add(
                    Session(
                        id = sid,
                        startDateMs = expDoses.minOf { it.timestampMs },
                        lastDoseDateMs = expDoses.maxOf { it.effectiveEndMs },
                        title = exp.str("title"),
                        note = exp.str("text")?.takeIf { it.isNotBlank() },
                        doses = expDoses,
                        notes = notes,
                    )
                )
            }
        }
        val customs = root.arr("customSubstances")?.items?.mapNotNull { node ->
            val o = node as? JsonValue.Obj ?: return@mapNotNull null
            CustomSubstance(
                name = o.str("name") ?: return@mapNotNull null,
                unit = o.str("units") ?: "mg",
                notes = o.str("description") ?: "",
            )
        }.orEmpty()
        return ParsedJournalBundle(ImportFormat.PSYCHONAUT_WIKI, doses = doses, sessions = sessions, customSubstances = customs)
    }

    private fun parseLegacyPiru(raw: String): ParsedJournalBundle {
        val root = JsonCodec.parse(raw) as JsonValue.Obj
        val doses = root.arr("doseEntries")?.items?.mapNotNull { node ->
            val o = node as? JsonValue.Obj ?: return@mapNotNull null
            val ts = o.str("timestamp")?.let { parseIso(it) } ?: o.long("timestamp") ?: return@mapNotNull null
            DoseEntry(
                substance = o.str("substance") ?: return@mapNotNull null,
                amount = o.num("amount") ?: 0.0,
                unit = o.str("unit") ?: "mg",
                route = RouteOfAdministration.parse(o.str("route")),
                timestampMs = ts,
                notes = o.str("notes"),
            )
        }.orEmpty()
        return ParsedJournalBundle(ImportFormat.LEGACY_PIRU, doses = doses)
    }

    private fun parseDrugsPro(raw: String): ParsedJournalBundle {
        val root = JsonCodec.parse(raw) as JsonValue.Obj
        val usage = root.arr("u")?.items?.mapNotNull { it as? JsonValue.Obj }.orEmpty()
        val doses = usage.mapNotNull { u ->
            val name = u.str("name") ?: return@mapNotNull null
            val dateIso = u.str("dateISO") ?: return@mapNotNull null
            val ts = parseIso(dateIso) ?: return@mapNotNull null
            val doseStr = u.str("dose").orEmpty().trim()
            val match = Regex("""^(\d+(?:\.\d+)?)\s*(.*)$""").find(doseStr)
            val amt = match?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val unit = match?.groupValues?.get(2)?.takeIf { it.isNotBlank() }?.let { DoseQuantity.normalizeUnit(it) } ?: "mg"
            DoseEntry(
                substance = name,
                amount = amt,
                unit = unit,
                route = RouteOfAdministration.parse(u.str("roa")),
                timestampMs = ts,
                isUnknownDose = match == null,
            )
        }
        return ParsedJournalBundle(ImportFormat.DRUGS_PRO, doses = doses)
    }

    private fun parsePsylogsWeb(raw: String): ParsedJournalBundle {
        val root = JsonCodec.parse(raw) as JsonValue.Obj
        val doses = root.arr("doses")?.items?.mapNotNull { node ->
            val o = node as? JsonValue.Obj ?: return@mapNotNull null
            val name = o.str("substance") ?: o.str("name") ?: return@mapNotNull null
            val ts = (o.str("timestamp") ?: o.str("date") ?: o.str("time"))?.let { parseIso(it) }
                ?: o.long("timestamp") ?: return@mapNotNull null
            val amt = o.num("amount") ?: o.num("dose") ?: 0.0
            val unit = DoseQuantity.normalizeUnit(o.str("unit") ?: o.str("units") ?: "mg")
            DoseEntry(
                substance = name,
                amount = amt,
                unit = unit,
                route = RouteOfAdministration.parse(o.str("route") ?: o.str("roa")),
                timestampMs = ts,
                notes = o.str("notes") ?: o.str("note"),
            )
        }.orEmpty()
        return ParsedJournalBundle(ImportFormat.PSYLOGS_WEB, doses = doses)
    }

    private fun parseCsv(raw: String): ParsedJournalBundle {
        val clean = raw.trimStart('\uFEFF')
        val lines = clean.split(Regex("\r\n|\n|\r")).filter { it.isNotBlank() }
        if (lines.size < 2) return ParsedJournalBundle(ImportFormat.DELIMITED_TABLE, warnings = listOf("No data rows found."))
        val delim = listOf('\t', ';', ',').maxByOrNull { ch ->
            lines.take(20).count { it.contains(ch) } * 100 - lines.take(20).map { splitCsvLine(it, ch).size }.distinct().size
        } ?: ','
        val headers = splitCsvLine(lines.first(), delim).map { it.trim().lowercase(Locale.ROOT) }
        fun findCol(vararg names: String): Int = headers.indexOfFirst { h -> names.any { h == it || h.contains(it) } }
        val dateIdx = findCol("date", "time", "timestamp", "datum", "fecha", "日期")
        val subIdx = findCol("substance", "name", "drug", "med", "compound", "substancia", "物质")
        val amtIdx = findCol("amount", "dose", "dosage", "qty", "dosis", "剂量")
        val unitIdx = findCol("unit", "units", "einheit", "unidad", "单位")
        val routeIdx = findCol("route", "roa", "via", "weg", "途径")
        val noteIdx = findCol("note", "notes", "comment", "notas", "备注")
        val tagIdx = findCol("tag", "tags", "label", "标签")
        if (subIdx < 0 || dateIdx < 0) {
            return ParsedJournalBundle(ImportFormat.DELIMITED_TABLE, warnings = listOf("Could not detect Date and Substance columns."))
        }
        val doses = mutableListOf<DoseEntry>()
        for (line in lines.drop(1)) {
            val cols = splitCsvLine(line, delim)
            val sub = cols.getOrNull(subIdx)?.trim().orEmpty()
            val dt = cols.getOrNull(dateIdx)?.trim()?.let { parseIso(it) } ?: continue
            if (sub.isEmpty()) continue
            val rawAmt = cols.getOrNull(amtIdx)?.trim().orEmpty()
            val amt = rawAmt.toDoubleOrNull()
            val unit = cols.getOrNull(unitIdx)?.trim()?.takeIf { it.isNotEmpty() }?.let { DoseQuantity.normalizeUnit(it) } ?: "mg"
            val route = RouteOfAdministration.parse(cols.getOrNull(routeIdx))
            val notes = cols.getOrNull(noteIdx)?.trim()?.takeIf { it.isNotEmpty() }
            val tags = cols.getOrNull(tagIdx)?.split(';', ',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            doses.add(
                DoseEntry(
                    substance = sub,
                    amount = amt ?: 0.0,
                    unit = unit,
                    route = route,
                    timestampMs = dt,
                    isUnknownDose = amt == null,
                    notes = notes,
                    tags = tags,
                )
            )
        }
        return ParsedJournalBundle(ImportFormat.DELIMITED_TABLE, doses = doses)
    }

    private fun splitCsvLine(line: String, delim: Char): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    sb.append('"')
                    i++
                }
                c == '"' -> inQuotes = !inQuotes
                c == delim && !inQuotes -> {
                    out.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(c)
            }
            i++
        }
        out.add(sb.toString())
        return out
    }

    fun neutralizeCsv(s: String): String =
        if (s.isNotEmpty() && s[0] in charArrayOf('=', '+', '-', '@')) "'$s" else s

    private fun escapeCsv(s: String): String =
        if (s.contains(',') || s.contains('"') || s.contains('\n') || s.contains('\r')) {
            "\"${s.replace("\"", "\"\"")}\""
        } else s

    private fun parseIso(raw: String): Long? {
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd",
        )
        for (p in patterns) {
            try {
                val fmt = SimpleDateFormat(p, Locale.US).apply {
                    if (p.endsWith("'Z'")) timeZone = TimeZone.getTimeZone("UTC")
                }
                return fmt.parse(raw.trim())?.time
            } catch (_: Exception) {
                // next pattern
            }
        }
        return null
    }

    private fun encodeDose(d: DoseEntry): JsonValue.Obj = JsonCodec.objOf(
        "id" to JsonCodec.str(d.id),
        "substance" to JsonCodec.str(d.substance),
        "amount" to JsonCodec.num(d.amount),
        "unit" to JsonCodec.str(d.unit),
        "route" to JsonCodec.str(d.route.wireValue),
        "timestamp" to JsonCodec.num(d.timestampMs),
        "endTime" to d.endTimeMs?.let { JsonCodec.num(it) },
        "notes" to JsonCodec.str(d.notes),
        "tags" to JsonCodec.arr(d.tags.map { JsonCodec.str(it) }),
        "saltForm" to JsonCodec.str(d.saltForm),
        "isomer" to JsonCodec.str(d.isomer),
        "releaseForm" to JsonCodec.str(d.releaseForm),
        "productName" to JsonCodec.str(d.productName),
        "substanceUID" to JsonCodec.str(d.substanceUid),
        "meal" to JsonCodec.str(d.meal?.wireValue),
        "isApproximate" to JsonCodec.bool(d.isApproximate),
        "amountDeviation" to d.amountDeviation?.let { JsonCodec.num(it) },
        "isUnknownDose" to JsonCodec.bool(d.isUnknownDose),
        "isBackgroundMed" to JsonCodec.bool(d.isBackgroundMed),
        "hadGrapefruit" to d.hadGrapefruit?.let { JsonCodec.bool(it) },
        "isExcludedFromInventory" to JsonCodec.bool(d.isExcludedFromInventory),
        "injectionSite" to JsonCodec.str(d.injectionSite),
        "medSlotMinutes" to d.medSlotMinutes?.let { JsonCodec.num(it) },
    )

    private fun decodeDose(o: JsonValue.Obj?, sessionId: String?): DoseEntry? {
        o ?: return null
        val sub = o.str("substance") ?: return null
        val ts = o.long("timestamp") ?: return null
        return DoseEntry(
            id = o.str("id") ?: UUID.randomUUID().toString(),
            substance = sub,
            amount = (o.num("amount") ?: 0.0).coerceAtLeast(0.0),
            unit = DoseQuantity.normalizeUnit(o.str("unit") ?: "mg"),
            route = RouteOfAdministration.parse(o.str("route")),
            timestampMs = ts,
            endTimeMs = o.long("endTime")?.takeIf { it > ts },
            notes = o.str("notes"),
            tags = o.arr("tags")?.items?.mapNotNull { (it as? JsonValue.Str)?.value }.orEmpty(),
            saltForm = o.str("saltForm"),
            isomer = o.str("isomer"),
            releaseForm = o.str("releaseForm"),
            productName = o.str("productName"),
            substanceUid = o.str("substanceUID"),
            meal = MealState.parse(o.str("meal")),
            isApproximate = o.bool("isApproximate") ?: false,
            amountDeviation = o.num("amountDeviation"),
            isUnknownDose = o.bool("isUnknownDose") ?: false,
            isBackgroundMed = o.bool("isBackgroundMed") ?: false,
            hadGrapefruit = o.bool("hadGrapefruit"),
            isExcludedFromInventory = o.bool("isExcludedFromInventory") ?: false,
            injectionSite = o.str("injectionSite"),
            medSlotMinutes = o.int("medSlotMinutes"),
            sessionId = sessionId,
        )
    }

    private fun encodeNote(n: SessionNote): JsonValue.Obj = JsonCodec.objOf(
        "id" to JsonCodec.str(n.id),
        "timestamp" to JsonCodec.num(n.timestampMs),
        "text" to JsonCodec.str(n.text),
        "kind" to JsonCodec.str(n.kind.wireValue),
        "shulgin" to n.shulgin?.let { JsonCodec.num(it) },
        "mood" to n.mood?.let { JsonCodec.num(it) },
        "energy" to n.energy?.let { JsonCodec.num(it) },
        "social" to n.social?.let { JsonCodec.num(it) },
        "worked" to n.worked?.let { JsonCodec.num(it) },
        "descriptors" to JsonCodec.arr(n.descriptors.map { JsonCodec.str(it) }),
        "heartRate" to n.heartRate?.let { JsonCodec.num(it) },
    )

    private fun decodeNote(o: JsonValue.Obj?, sessionId: String): SessionNote? {
        o ?: return null
        val ts = o.long("timestamp") ?: return null
        return SessionNote(
            id = o.str("id") ?: UUID.randomUUID().toString(),
            sessionId = sessionId,
            timestampMs = ts,
            text = o.str("text") ?: "",
            kind = SessionNoteKind.parse(o.str("kind")),
            shulgin = o.int("shulgin"),
            mood = o.int("mood"),
            energy = o.int("energy"),
            social = o.int("social"),
            worked = o.int("worked"),
            descriptors = o.arr("descriptors")?.items?.mapNotNull { (it as? JsonValue.Str)?.value }.orEmpty(),
            heartRate = o.num("heartRate"),
        )
    }

    private fun encodeSession(s: Session): JsonValue.Obj = JsonCodec.objOf(
        "id" to JsonCodec.str(s.id),
        "startDate" to JsonCodec.num(s.startDateMs),
        "lastDoseDate" to JsonCodec.num(s.lastDoseDateMs),
        "title" to JsonCodec.str(s.title),
        "note" to JsonCodec.str(s.note),
        "checkInIntervalMinutes" to s.checkInIntervalMinutes?.let { JsonCodec.num(it) },
        "checkInOffsetsMinutes" to JsonCodec.arr(s.checkInOffsetsMinutes.map { JsonCodec.num(it) }),
        "checkInOffered" to JsonCodec.bool(s.checkInOffered),
        "doses" to JsonCodec.arr(s.doses.map { encodeDose(it) }),
        "notes" to JsonCodec.arr(s.notes.map { encodeNote(it) }),
    )

    private fun encodeDailyItem(i: DailyDoseItem): JsonValue.Obj = JsonCodec.objOf(
        "id" to JsonCodec.str(i.id),
        "substance" to JsonCodec.str(i.substance),
        "amount" to JsonCodec.num(i.amount),
        "unit" to JsonCodec.str(i.unit),
        "route" to JsonCodec.str(i.route.wireValue),
        "category" to JsonCodec.str(i.routineName),
        "remind" to JsonCodec.bool(i.remind),
        "isQuiet" to JsonCodec.bool(i.isQuiet),
        "isAsNeeded" to JsonCodec.bool(i.isAsNeeded),
        "isBackgroundMed" to JsonCodec.bool(i.isBackgroundMed),
        "frequency" to JsonCodec.str(i.frequency.wireValue),
        "reminderTimesMinutes" to JsonCodec.arr(i.reminderTimesMinutes.map { JsonCodec.num(it) }),
    )

    private fun encodeInventory(i: InventoryItem): JsonValue.Obj = JsonCodec.objOf(
        "id" to JsonCodec.str(i.id),
        "substance" to JsonCodec.str(i.substance),
        "unit" to JsonCodec.str(i.unit),
        "trackingStart" to JsonCodec.num(i.trackingStartMs),
        "lowStockThreshold" to i.lowStockThreshold?.let { JsonCodec.num(it) },
        "baselineQuantity" to i.baselineQuantity?.let { JsonCodec.num(it) },
        "unitStrengthMG" to i.unitStrengthMg?.let { JsonCodec.num(it) },
        "packSize" to i.packSize?.let { JsonCodec.num(it) },
        "restocks" to JsonCodec.arr(i.restocks.map {
            JsonCodec.objOf(
                "id" to JsonCodec.str(it.id),
                "kind" to JsonCodec.str(it.kind.wireValue),
                "amount" to JsonCodec.num(it.amount),
                "date" to JsonCodec.num(it.dateMs),
                "note" to JsonCodec.str(it.note),
                "setsBaseline" to JsonCodec.bool(it.setsBaseline),
            )
        }),
    )

    private fun encodeCustomSubstance(c: CustomSubstance): JsonValue.Obj = JsonCodec.objOf(
        "id" to JsonCodec.str(c.id),
        "name" to JsonCodec.str(c.name),
        "displayName" to JsonCodec.str(c.displayName),
        "category" to JsonCodec.str(c.category.wireValue),
        "defaultRoute" to JsonCodec.str(c.defaultRoute.wireValue),
        "unit" to JsonCodec.str(c.unit),
        "notes" to JsonCodec.str(c.notes),
        "halfLifeMinutes" to c.halfLifeMinutes?.let { JsonCodec.num(it) },
    )
}
