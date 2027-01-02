package xyz.draumaz.tabletka.domain

import java.util.UUID

data class DoseEntry(
    val id: String = UUID.randomUUID().toString(),
    val substance: String,
    val amount: Double,
    val unit: String = "mg",
    val route: RouteOfAdministration = RouteOfAdministration.ORAL,
    val timestampMs: Long,
    val endTimeMs: Long? = null,
    val timeZoneId: String? = null,
    val saltForm: String? = null,
    val isomer: String? = null,
    val releaseForm: String? = null,
    val substanceUid: String? = null,
    val productName: String? = null,
    val displayNameSnapshot: String? = null,
    val medSlotMinutes: Int? = null,
    val notes: String? = null,
    val tags: List<String> = emptyList(),
    val sessionId: String? = null,
    val isBackgroundMed: Boolean = false,
    val locationName: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val hadGrapefruit: Boolean? = null,
    val meal: MealState? = null,
    val isApproximate: Boolean = false,
    val amountDeviation: Double? = null,
    val isUnknownDose: Boolean = false,
    val relativeAmount: RelativeAmount? = null,
    val isExcludedFromInventory: Boolean = false,
    val volumeMl: Double? = null,
    val abv: Double? = null,
    val drinkName: String? = null,
    val combinationName: String? = null,
    val injectionSite: String? = null,
) {
    val effectiveAmount: Double get() = if (isUnknownDose) 0.0 else amount.coerceAtLeast(0.0)
    val effectiveEndMs: Long get() = maxOf(timestampMs, endTimeMs ?: timestampMs)
    internal val doseProduct: String? get() = productName.takeUnless { isSustenanceCaffeine }
    val displayTitle: String get() = doseProduct?.takeIf { it.isNotBlank() }
        ?: displayNameSnapshot?.takeIf { it.isNotBlank() }
        ?: substance
    val identityKey: String get() = Psid.identityKey(substanceUid, substance, isomer, releaseForm, saltForm)
    val dedupKey: String
        get() = "${substance.trim().lowercase()}|$timestampMs|${if (isUnknownDose) "?" else amount.doseFormatted()}|${unit.trim().lowercase()}|${route.wireValue}"
}

enum class SessionNoteKind(val wireValue: String, val label: String) {
    OBSERVATION("observation", "Observation"),
    CHECK_IN("checkIn", "Check-in"),
    SUMMARY("summary", "Summary");

    companion object {
        fun parse(raw: String?): SessionNoteKind =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: OBSERVATION
    }
}

data class SessionNote(
    val id: String = UUID.randomUUID().toString(),
    val sessionId: String,
    val timestampMs: Long,
    val text: String = "",
    val kind: SessionNoteKind = SessionNoteKind.OBSERVATION,
    val shulgin: Int? = null, // 0..4 => ±, +, ++, +++, ++++
    val mood: Int? = null, // -3..+3
    val energy: Int? = null, // -3..+3
    val social: Int? = null, // -3..+3
    val worked: Int? = null, // -1..+1
    val descriptors: List<String> = emptyList(),
    val heartRate: Double? = null,
)

data class Session(
    val id: String = UUID.randomUUID().toString(),
    val startDateMs: Long,
    val lastDoseDateMs: Long,
    val title: String? = null,
    val note: String? = null,
    val checkInIntervalMinutes: Int? = null,
    val checkInOffsetsMinutes: List<Int> = emptyList(),
    val checkInOffered: Boolean = false,
    val doses: List<DoseEntry> = emptyList(),
    val notes: List<SessionNote> = emptyList(),
) {
    val isMaintenance: Boolean get() = doses.isNotEmpty() && doses.all { it.isBackgroundMed }
}

enum class MedFrequency(val wireValue: String, val label: String) {
    DAILY("daily", "Every day"),
    EVERY_OTHER_DAY("everyOtherDay", "Every other day"),
    EVERY_N_DAYS("everyNDays", "Every N days"),
    SPECIFIC_DAYS("specificDays", "Specific weekdays"),
    WEEKLY("weekly", "Weekly"),
    BIWEEKLY("biweekly", "Every 2 weeks"),
    MONTHLY("monthly", "Monthly");

    companion object {
        fun parse(raw: String?): MedFrequency =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: DAILY
    }
}

data class DailyDoseItem(
    val id: String = UUID.randomUUID().toString(),
    val substance: String,
    val amount: Double,
    val unit: String = "mg",
    val route: RouteOfAdministration = RouteOfAdministration.ORAL,
    val sortOrder: Int = 0,
    val routineName: String = "Morning",
    val substanceUid: String? = null,
    val isomer: String? = null,
    val releaseForm: String? = null,
    val saltForm: String? = null,
    val productName: String? = null,
    val isBackgroundMed: Boolean = false,
    val remind: Boolean = true,
    val useAlarm: Boolean = false,
    val isQuiet: Boolean = false,
    val isAsNeeded: Boolean = false,
    val maxPerDay: Int? = null,
    val frequency: MedFrequency = MedFrequency.DAILY,
    val frequencyDays: List<Int> = emptyList(), // 1=Sun..7=Sat
    val frequencyIntervalDays: Int = 3,
    val startDateMs: Long = 0L,
    val reminderTimesMinutes: List<Int> = listOf(480), // 08:00
    val askAgainOverrideMinutes: List<Int>? = null,
    val windowStartMinutes: Int? = null,
    val cutoffMinutes: Int? = null,
    val preCutoffReminderMinutes: Int? = null,
    val intervalHours: Int? = null,
    val shiftsFromLastDose: Boolean = false,
) {
    val identityKey: String get() = Psid.identityKey(substanceUid, substance, isomer, releaseForm, saltForm)
}

enum class StockEventKind(val wireValue: String, val label: String) {
    INITIAL("initial", "Starting stock"),
    RESTOCK("restock", "Restock"),
    ADJUSTMENT("adjustment", "Adjustment");

    companion object {
        fun parse(raw: String?): StockEventKind =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: RESTOCK
    }
}

data class ManualStockEvent(
    val id: String = UUID.randomUUID().toString(),
    val kind: StockEventKind,
    val amount: Double,
    val dateMs: Long,
    val note: String? = null,
    val setsBaseline: Boolean = false,
)

data class InventoryItem(
    val id: String = UUID.randomUUID().toString(),
    val substance: String,
    val unit: String = "mg",
    val trackingStartMs: Long,
    val saltForm: String? = null,
    val isomer: String? = null,
    val productName: String? = null,
    val displayNameSnapshot: String? = null,
    val substanceUid: String? = null,
    val lowStockThreshold: Double? = null,
    val lowStockNotified: Boolean = false,
    val baselineQuantity: Double? = null,
    val doseSize: Double? = null,
    val unitStrengthMg: Double? = null,
    val packSize: Double? = null,
    val restocks: List<ManualStockEvent> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
    val sortOrder: Int = 0,
) {
    val displayTitle: String get() = productName?.takeIf { it.isNotBlank() }
        ?: displayNameSnapshot?.takeIf { it.isNotBlank() }
        ?: substance
}

data class CustomSubstance(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val displayName: String? = null,
    val category: SubstanceCategory = SubstanceCategory.OTHER,
    val defaultRoute: RouteOfAdministration = RouteOfAdministration.ORAL,
    val unit: String = "mg",
    val notes: String = "",
    val doseRange: DoseRange? = null,
    val durationProfile: DurationProfile? = null,
    val halfLifeMinutes: Double? = null,
    val interactionClasses: List<String> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class CustomUnitPreset(
    val id: String = UUID.randomUUID().toString(),
    val substanceName: String,
    val label: String,
    val amountPerUnit: Double,
    val unit: String = "mg",
    val sortOrder: Double = 0.0,
)

data class CustomDrinkPreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val abv: Double,
    val volumeMl: Double,
    val substanceName: String = "Alcohol",
)

data class LabMeasurement(
    val id: String = UUID.randomUUID().toString(),
    val dateMs: Long,
    val analyteKey: String, // estradiol | testosterone
    val valueCanonical: Double, // pg/mL or ng/dL
    val inputUnit: String,
    val esterId: String? = null,
    val excludedFromCalibration: Boolean = false,
    val note: String? = null,
)

enum class DisclosureTier(val wireValue: String, val label: String) {
    SIMPLE("casual", "Simple"),
    DETAILED("harm-reduction", "Detailed");

    companion object {
        fun parse(raw: String?): DisclosureTier =
            if (raw == "casual") SIMPLE else DETAILED
    }
}

enum class LibraryMode(val wireValue: String, val label: String) {
    STANDARD("standard", "Standard"),
    MEDICAL("medical", "Medical");

    companion object {
        fun parse(raw: String?): LibraryMode =
            if (raw == "medical") MEDICAL else STANDARD
    }
}

enum class CypPhenotype(val wireValue: String, val label: String) {
    POOR("poor", "Poor"),
    INTERMEDIATE("intermediate", "Intermediate"),
    NORMAL("normal", "Normal"),
    RAPID("rapid", "Rapid"),
    ULTRARAPID("ultrarapid", "Ultrarapid");

    companion object {
        fun parse(raw: String?): CypPhenotype =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: NORMAL
    }
}

enum class TimelineCurveMode(val wireValue: String, val label: String) {
    EFFECT("effect", "Effect"),
    BODY_AMOUNT("body", "Amount in body");
}

data class UserProfile(
    val disclosureTier: DisclosureTier = DisclosureTier.DETAILED,
    val libraryMode: LibraryMode = LibraryMode.STANDARD,
    val bodyWeightKg: Double = 60.0,
    val bedtimeMinutes: Int = 23 * 60,
    val wakeMinutes: Int = 7 * 60,
    val dayStartsAtHour: Int = 4,
    val grapefruitLoggingEnabled: Boolean = false,
    val aldh2Deficient: Boolean = false,
    val cyp2d6: CypPhenotype = CypPhenotype.NORMAL,
    val cyp2c19: CypPhenotype = CypPhenotype.NORMAL,
    val cyp2c9: CypPhenotype = CypPhenotype.NORMAL,
    val timelineCurveMode: TimelineCurveMode = TimelineCurveMode.EFFECT,
    val stackBusySessions: Boolean = true,
    val splitDaysAtNoon: Boolean = false,
    val warnOnMildActive: Boolean = true,
    val onboardingDone: Boolean = false,
    val sourcePriority: List<String> = DEFAULT_SOURCE_PRIORITY,
    val mutedInteractionPairs: Set<String> = emptySet(),
    val pinnedTabs: List<String> = DEFAULT_TABS,
    val quickOffsetsMinutes: List<Int> = listOf(0, 15, 30, 60),
    val recentSearches: List<String> = emptyList(),
) {
    companion object {
        val DEFAULT_SOURCE_PRIORITY = listOf("literature", "psychonautwiki", "tripsit", "openfda", "pubchem")
        val DEFAULT_TABS = listOf("journal", "tools", "insights", "settings")
    }
}

data class NotificationPrefs(
    val masterEnabled: Boolean = true,
    val routineEnabled: Boolean = true,
    val routineFollowUpEnabled: Boolean = true,
    val checkInEnabled: Boolean = true,
    val inventoryEnabled: Boolean = true,
    val hydrationEnabled: Boolean = false,
    val sleepEnabled: Boolean = false,
    val quietHoursEnabled: Boolean = false,
    val quietHoursStartMinutes: Int = 23 * 60,
    val quietHoursEndMinutes: Int = 7 * 60,
    val hideReminderNames: Boolean = false,
    val hideDetails: Boolean = false,
    val askAgainDefaultMinutes: List<Int> = listOf(10),
)

data class ProfileMeta(
    val id: String,
    val name: String,
    val isOwner: Boolean = false,
    val isDecoy: Boolean = false,
    val colorHue: Float = 268f,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class SnapshotMetadata(
    val filename: String,
    val createdAtMs: Long,
    val sizeBytes: Long,
    val label: String,
)
