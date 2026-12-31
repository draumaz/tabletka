package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.DoseQuantity
import xyz.draumaz.tabletka.domain.InventoryItem
import xyz.draumaz.tabletka.domain.StockEventKind
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max

enum class StockStatus(val label: String) { OK("In stock"), LOW("Low"), OUT("Out") }

data class InventoryState(
    val item: InventoryItem,
    val currentQuantity: Double,
    val fillFraction: Double,
    val status: StockStatus,
    val dailyConsumption: Double?,
    val estimatedDaysLeft: Double?,
)

/**
 * Pure ledger replay inventory engine. Never trusts a mutable counter as truth:
 * replays sorted manual stock events merged with converted logged doses.
 */
object InventoryEngine {
    /** Converts a dose amount into [item]'s unit, bridging mass <-> count/volume via unitStrengthMg. */
    fun convertDoseToItemUnit(dose: DoseEntry, item: InventoryItem): Double? {
        if (dose.isUnknownDose || dose.isExcludedFromInventory) return null
        val q = DoseQuantity.parse(dose.amount, dose.unit, dose.substance)
        q.convertTo(item.unit)?.let { return it }
        val strengthMg = item.unitStrengthMg?.takeIf { it > 0.0 } ?: return null
        val targetNorm = DoseQuantity.normalizeUnit(item.unit)
        val doseMg = q.toMilligrams()
        if (doseMg != null && DoseQuantity.massFactorMg(targetNorm) == null) {
            return doseMg / strengthMg
        }
        val itemMassFactor = DoseQuantity.massFactorMg(targetNorm)
        if (itemMassFactor != null && q !is DoseQuantity.Mass) {
            return (q.originalValue * strengthMg) / itemMassFactor
        }
        return null
    }

    /** Matches a logged dose to the single most-specific owning inventory item. */
    fun ownerOf(dose: DoseEntry, items: List<InventoryItem>): InventoryItem? {
        if (dose.isUnknownDose || dose.isExcludedFromInventory) return null
        val dBase = (dose.substanceUid?.takeIf { it.isNotBlank() } ?: dose.substance.trim().lowercase())
        val candidates = items.filter { item ->
            val iBase = (item.substanceUid?.takeIf { it.isNotBlank() } ?: item.substance.trim().lowercase())
            val sameBase = iBase == dBase || item.substance.equals(dose.substance, ignoreCase = true)
            val sameSalt = (item.saltForm?.trim()?.lowercase().orEmpty()) == (dose.saltForm?.trim()?.lowercase().orEmpty())
            sameBase && sameSalt && dose.timestampMs >= item.trackingStartMs
        }
        if (candidates.isEmpty()) return null
        return candidates.maxWithOrNull(
            compareBy<InventoryItem>(
                {
                    when {
                        !it.productName.isNullOrBlank() && it.productName.equals(dose.productName, true) -> 2
                        !it.isomer.isNullOrBlank() && it.isomer.equals(dose.isomer, true) -> 1
                        else -> 0
                    }
                },
                { if (convertDoseToItemUnit(dose, it) != null) 1 else 0 },
                { strengthTier(dose, it) },
                { -it.createdAtMs },
            )
        )
    }

    private fun strengthTier(dose: DoseEntry, item: InventoryItem): Int {
        val strengthMg = item.unitStrengthMg?.takeIf { it > 0.0 }
        val doseMg = DoseQuantity.parse(dose.amount, dose.unit, dose.substance).toMilligrams()
        if (strengthMg != null && doseMg != null) {
            val ratio = doseMg / strengthMg
            if (abs(ratio - 1.0) < 0.001) return 4
            if (abs(ratio - kotlin.math.round(ratio)) < 0.001) return 3
            if (abs(ratio * 2.0 - kotlin.math.round(ratio * 2.0)) < 0.001) return 2
        }
        return if (DoseQuantity.normalizeUnit(dose.unit) == DoseQuantity.normalizeUnit(item.unit)) 1 else 0
    }

    /** Replays sorted manual events and matched consumptions, flooring at 0 on each step. */
    fun replay(
        item: InventoryItem,
        allDoses: List<DoseEntry>,
        allItems: List<InventoryItem>,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): InventoryState {
        data class LedgerOp(val dateMs: Long, val sortKind: Int, val delta: Double, val isAdjust: Boolean)
        val ops = mutableListOf<LedgerOp>()
        for (ev in item.restocks) {
            when (ev.kind) {
                StockEventKind.INITIAL -> ops.add(LedgerOp(ev.dateMs, 0, ev.amount, true))
                StockEventKind.RESTOCK -> ops.add(LedgerOp(ev.dateMs, 1, ev.amount, false))
                StockEventKind.ADJUSTMENT -> ops.add(LedgerOp(ev.dateMs, 2, ev.amount, true))
            }
        }
        val matchedDoses = allDoses.filter { it.timestampMs >= item.trackingStartMs && ownerOf(it, allItems)?.id == item.id }
        for (d in matchedDoses) {
            val qty = convertDoseToItemUnit(d, item) ?: continue
            ops.add(LedgerOp(d.timestampMs, 3, -qty, false))
        }
        ops.sortWith(compareBy<LedgerOp>({ it.dateMs }, { it.sortKind }))

        var balance = 0.0
        for (op in ops) {
            balance = if (op.isAdjust) max(0.0, op.delta) else max(0.0, balance + op.delta)
        }

        val baseline = item.baselineQuantity?.takeIf { it > 0.0 }
            ?: item.restocks.filter { it.setsBaseline || it.kind == StockEventKind.INITIAL }
                .maxByOrNull { it.dateMs }?.amount?.takeIf { it > 0.0 }
            ?: balance.takeIf { it > 0.0 }
            ?: 1.0
        val fill = (balance / baseline).coerceIn(0.0, 1.0)
        val status = when {
            balance <= 1e-6 -> StockStatus.OUT
            item.lowStockThreshold != null && balance <= item.lowStockThreshold -> StockStatus.LOW
            else -> StockStatus.OK
        }

        // 7-day rolling consumption gated on >= 5 distinct journal days
        val sevenDaysAgo = nowMs - 7L * 86_400_000L
        val recent = matchedDoses.filter { it.timestampMs in sevenDaysAgo..nowMs }
        val cal = Calendar.getInstance(timeZone)
        val distinctDays = recent.map {
            cal.timeInMillis = it.timestampMs
            cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
        }.toSet().size
        val dailyRate = if (distinctDays >= 5) {
            recent.sumOf { convertDoseToItemUnit(it, item) ?: 0.0 } / 7.0
        } else null
        val daysLeft = if (dailyRate != null && dailyRate > 1e-6) balance / dailyRate else null

        return InventoryState(
            item = item,
            currentQuantity = balance,
            fillFraction = fill,
            status = status,
            dailyConsumption = dailyRate,
            estimatedDaysLeft = daysLeft,
        )
    }
}
