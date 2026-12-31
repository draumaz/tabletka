package xyz.draumaz.tabletka.features.quicklog

import xyz.draumaz.tabletka.domain.*
import java.math.BigDecimal
import java.util.UUID

internal data class StagedDose(
    val id: String = UUID.randomUUID().toString(),
    val substance: String,
    val displayName: String? = null,
    val amountText: String = "10",
    val unit: String = "mg",
    val route: RouteOfAdministration = RouteOfAdministration.ORAL,
    val isApproximate: Boolean = false,
    val isUnknown: Boolean = false,
    val relativeAmount: RelativeAmount? = null,
    val meal: MealState? = null,
    val productName: String? = null,
    val releaseForm: String? = null,
    val saltForm: String? = null,
    val isomer: String? = null,
    val notes: String = "",
    val hadGrapefruit: Boolean = false,
    val excludeInventory: Boolean = false,
    val volumeMl: Double? = null,
    val abv: Double? = null,
) {
    // Leave the IME draft intact. A partial number cannot save an earlier value.
    val amount = parseDraftAmount(amountText)
    val validAmount get() = isUnknown || amount != null

    fun stepped(increase: Boolean): StagedDose {
        if (isUnknown || amount == null) return this
        val step = when {
            amount <= 1.0 -> 0.1
            amount <= 10.0 -> 1.0
            amount <= 100.0 -> 5.0
            else -> 25.0
        }
        val next = BigDecimal.valueOf(amount) + BigDecimal.valueOf(if (increase) step else -step)
        return copy(amountText = next.max(BigDecimal.ZERO).stripTrailingZeros().toPlainString())
    }
}

/** Resolve the time once at Save. An unfinished amount blocks the entire batch. */
internal fun entriesForSave(
    staged: List<StagedDose>, entryTime: EntryTime, nowMs: Long, tagsText: String, meal: MealState?,
): List<DoseEntry>? {
    if (staged.isEmpty()) return null
    val ts = entryTime.resolve(nowMs)
    val tags = tagsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    return staged.map { s ->
        DoseEntry(
            substance = s.substance,
            displayNameSnapshot = s.displayName,
            amount = if (s.isUnknown) 0.0 else s.amount ?: return null,
            unit = DoseQuantity.normalizeUnit(s.unit),
            route = s.route,
            timestampMs = ts,
            productName = s.productName,
            releaseForm = s.releaseForm,
            saltForm = s.saltForm,
            isomer = s.isomer,
            meal = if (s.route == RouteOfAdministration.ORAL) meal else null,
            notes = s.notes.trim().ifBlank { null },
            tags = tags,
            isApproximate = s.isApproximate && !s.isUnknown,
            isUnknownDose = s.isUnknown,
            hadGrapefruit = if (s.hadGrapefruit) true else null,
            isExcludedFromInventory = s.excludeInventory,
            volumeMl = s.volumeMl,
            abv = s.abv,
        )
    }
}
