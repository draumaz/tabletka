package xyz.draumaz.tabletka.sync

import xyz.draumaz.tabletka.data.json.JsonCodec
import xyz.draumaz.tabletka.data.json.JsonValue
import java.security.MessageDigest
import java.util.Base64

internal const val MAX_SYNC_BYTES = 16 * 1024 * 1024
internal const val DELETED = "-"

/** Only these journal records can cross the network. Never use a wire key as an SQL identifier. */
internal enum class RecordKind(
    val wire: String,
    val table: String,
    strings: String,
    numbers: String,
    required: String,
) {
    DOSE(
        "dose", "doses",
        "substance unit route salt_form isomer release_form substance_uid product_name display_name_snapshot notes tags_csv session_id meal drink_name injection_site",
        "amount timestamp_ms end_time_ms med_slot_minutes is_background_med had_grapefruit is_approximate amount_deviation is_unknown_dose relative_amount is_excluded_inventory volume_ml abv",
        "substance amount unit route timestamp_ms is_background_med is_approximate is_unknown_dose is_excluded_inventory",
    ),
    SESSION("session", "session_meta", "title note check_in_offsets_json", "check_in_interval check_in_offered", "check_in_offered"),
    NOTE("note", "session_notes", "session_id text kind descriptors_json", "timestamp_ms shulgin mood energy social worked heart_rate", "session_id text kind timestamp_ms"),
    SUBSTANCE("substance", "custom_substances", "json_blob", "", "json_blob"),
    UNIT("unit", "custom_units", "json_blob", "", "json_blob");

    val textFields = strings.split(' ').toSet()
    val numericFields = numbers.split(' ').filter(String::isNotEmpty).toSet()
    private val mandatory = required.split(' ')

    fun validate(id: String, value: JsonValue.Obj) {
        require(mandatory.all { value.contains(it) })
        value.entries.forEach { (field, v) ->
            when (field) {
                in textFields -> require(v is JsonValue.Str)
                in numericFields -> {
                    require(v is JsonValue.Num && v.value.isFinite())
                    if (field !in REAL_FIELDS) require(v.value in -8.64e15..8.64e15 && v.value.toLong().toDouble() == v.value)
                }
                else -> error("Unknown record field")
            }
        }
        value.str("json_blob")?.let {
            val custom = JsonCodec.parse(it) as JsonValue.Obj
            require(custom.str("id") == id)
            if (this == SUBSTANCE) require(!custom.str("name").isNullOrEmpty())
            if (this == UNIT) require(!custom.str("substanceName").isNullOrEmpty() && !custom.str("label").isNullOrEmpty())
        }
    }

    companion object {
        val REAL_FIELDS = setOf("amount", "amount_deviation", "volume_ml", "abv", "heart_rate")
        fun parse(name: String?) = entries.first { it.wire == name }
    }
}

internal data class RecordKey(val kind: RecordKind, val id: String) {
    init { require(id.isNotBlank() && id.toByteArray().size <= 512 && '\u0000' !in id) }
}

internal data class SyncRecord(val key: RecordKey, val value: JsonValue.Obj?) {
    val digest: String by lazy {
        if (value == null) DELETED else {
            val bytes = JsonCodec.stringify(value, sortKeys = true).toByteArray()
            Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))
        }
    }

    fun json() = JsonCodec.objOf(
        "kind" to JsonCodec.str(key.kind.wire), "id" to JsonCodec.str(key.id), "value" to (value ?: JsonValue.Null),
    )

    companion object {
        fun decode(json: JsonValue.Obj): SyncRecord {
            val key = RecordKey(RecordKind.parse(json.str("kind")), requireNotNull(json.str("id")))
            val value = when (val raw = json["value"]) {
                JsonValue.Null -> null
                is JsonValue.Obj -> JsonValue.Obj(raw.entries.filterValues { it != JsonValue.Null })
                else -> error("Missing value")
            }
            if (value != null) key.kind.validate(key.id, value)
            return SyncRecord(key, value)
        }
    }
}

internal data class RemoteState(
    val journal: String, val revision: Long, val time: Long, val updated: Long,
    val records: List<SyncRecord>, val hasActive: Boolean,
) {
    companion object {
        fun parse(json: JsonValue.Obj, pull: Boolean): RemoteState {
            require(json.num("protocol") == 1.0)
            val id = requireNotNull(json.str("journal"))
            require(id.matches(Regex("[0-9a-f]{32}")))
            val revision = requireNotNull(json.long("revision"))
            require(revision >= 0 && revision.toDouble() == json.num("revision"))
            val seen = hashSetOf<RecordKey>()
            val records = if (!pull) emptyList() else requireNotNull(json.arr("records")).items.map {
                SyncRecord.decode(it as JsonValue.Obj).also { row -> require(seen.add(row.key)) }
            }
            return RemoteState(id, revision, requireNotNull(json.long("time")), requireNotNull(json.long("updated")), records, json.bool("hasActive") == true)
        }
    }
}

internal enum class Resolution { SAME, ACCEPT, KEEP, CONFLICT_ACCEPT, CONFLICT_DELETE }

/**
 * Three-way merge by stable ID. A pending hash identifies our own write when its
 * HTTP acknowledgement was lost and a newer local edit has already happened.
 * Conflicting deletions win. For two edits the first committed version wins.
 */
internal fun resolveRecord(base: String?, sent: String?, local: String, remote: String): Resolution = when {
    local == remote -> Resolution.SAME
    remote == sent -> Resolution.KEEP
    local == (base ?: DELETED) -> Resolution.ACCEPT
    remote == base && remote != DELETED -> Resolution.KEEP
    local == DELETED -> Resolution.CONFLICT_DELETE
    else -> Resolution.CONFLICT_ACCEPT
}
