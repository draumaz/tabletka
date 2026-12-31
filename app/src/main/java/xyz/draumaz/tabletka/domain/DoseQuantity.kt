package xyz.draumaz.tabletka.domain

import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

enum class UnitFamily { MASS, VOLUME, COUNT }

/**
 * Exact dose quantity preserving physical family so mass/volume/count are never
 * accidentally conflated. Mass uses milligrams as base unit (avoids 0.08 g != 80 mg drift).
 */
sealed class DoseQuantity {
    abstract val family: UnitFamily
    abstract val originalValue: Double
    abstract val normalizedUnit: String

    data class Mass(
        val milligrams: Double,
        override val originalValue: Double,
        override val normalizedUnit: String,
    ) : DoseQuantity() {
        override val family: UnitFamily get() = UnitFamily.MASS
    }

    data class Volume(
        val milliliters: Double,
        override val originalValue: Double,
        override val normalizedUnit: String,
    ) : DoseQuantity() {
        override val family: UnitFamily get() = UnitFamily.VOLUME
    }

    data class Count(
        val count: Double,
        override val normalizedUnit: String,
    ) : DoseQuantity() {
        override val family: UnitFamily get() = UnitFamily.COUNT
        override val originalValue: Double get() = count
    }

    /** Converts this quantity to [targetUnit] if compatible, otherwise returns null (never silently falls back). */
    fun convertTo(targetUnit: String, customUnitFactorMg: Double? = null): Double? {
        val target = normalizeUnit(targetUnit)
        val targetMassFactor = massFactorMg(target)
        val targetVolFactor = volumeFactorMl(target)
        return when (this) {
            is Mass -> {
                if (targetMassFactor != null) milligrams / targetMassFactor
                else null
            }
            is Volume -> {
                if (targetVolFactor != null) milliliters / targetVolFactor
                else null
            }
            is Count -> {
                if (normalizedUnit == target) count
                else if (customUnitFactorMg != null && targetMassFactor != null) {
                    (count * customUnitFactorMg) / targetMassFactor
                } else null
            }
        }
    }

    fun toMilligrams(): Double? = (this as? Mass)?.milligrams

    companion object {
        const val STANDARD_DRINK_ETHANOL_G = 14.0
        const val STANDARD_DRINK_ETHANOL_MG = 14_000.0
        const val ETHANOL_DENSITY_G_PER_ML = 0.789

        private val massFactorsMg = mapOf(
            "µg" to 0.001,
            "ng" to 0.000001,
            "mg" to 1.0,
            "g" to 1000.0,
            "kg" to 1_000_000.0,
        )

        private val volumeFactorsMl = mapOf(
            "µl" to 0.001,
            "ml" to 1.0,
            "l" to 1000.0,
        )

        fun massFactorMg(normalizedUnit: String): Double? = massFactorsMg[normalizedUnit.lowercase()]

        fun volumeFactorMl(normalizedUnit: String): Double? = volumeFactorsMl[normalizedUnit.lowercase()]

        fun normalizeUnit(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return "mg"
            val lower = trimmed.lowercase(Locale.ROOT)
                .replace('\u03bc', '\u00b5') // Greek mu -> micro sign
            return when (lower) {
                "µg", "ug", "mcg", "microgram", "micrograms" -> "µg"
                "ng", "nanogram", "nanograms" -> "ng"
                "mg", "milligram", "milligrams" -> "mg"
                "g", "gm", "gram", "grams" -> "g"
                "kg", "kilogram", "kilograms" -> "kg"
                "ml", "milliliter", "milliliters", "millilitre", "millilitres", "cc" -> "mL"
                "l", "liter", "liters", "litre", "litres" -> "L"
                "µl", "ul", "microliter", "microliters" -> "µL"
                "tab", "tabs", "tablet", "tablets" -> "tabs"
                "cap", "caps", "capsule", "capsules" -> "caps"
                "drop", "drops" -> "drops"
                "puff", "puffs" -> "puffs"
                "spray", "sprays" -> "sprays"
                "pump", "pumps" -> "pumps"
                "pen", "pens" -> "pens"
                "patch", "patches" -> "patches"
                "drink", "drinks" -> "drinks"
                "iu", "i.u.", "international unit", "international units" -> "iu"
                else -> trimmed.replace('\u03bc', '\u00b5')
            }
        }

        /** Extracts the leading mass unit from qualified strings like "mg THC" if present. */
        fun basisMassUnit(raw: String): String? {
            val norm = raw.trim().lowercase(Locale.ROOT).replace('\u03bc', '\u00b5')
            val first = norm.split(Regex("\\s+")).firstOrNull() ?: return null
            return first.takeIf { it in massFactorsMg }
        }

        /**
         * Parses [value] + [unit] into an exact [DoseQuantity].
         * Colloquial alcohol "drinks" converts to 14 g pure ethanol (NIAAA standard drink).
         * Qualified units ("mg THC", "g active GHB") stay [Count] so they never silently cross-convert.
         */
        fun parse(
            value: Double,
            unit: String,
            substanceName: String? = null,
            customAliases: List<CustomUnitPreset> = emptyList(),
        ): DoseQuantity {
            val safe = if (value.isFinite() && value >= 0.0) value else 0.0
            val norm = normalizeUnit(unit)
            // Custom alias lookup first
            val alias = customAliases.firstOrNull {
                normalizeUnit(it.label).equals(norm, ignoreCase = true) &&
                    (substanceName == null || it.substanceName.equals(substanceName, ignoreCase = true))
            }
            if (alias != null) {
                return parse(safe * alias.amountPerUnit, alias.unit, substanceName, emptyList())
            }
            // Standard drink alias for alcohol / ethanol
            if (norm == "drinks" && substanceName != null &&
                (substanceName.equals("alcohol", true) || substanceName.equals("ethanol", true))
            ) {
                return Mass(safe * STANDARD_DRINK_ETHANOL_MG, safe, norm)
            }
            // Qualified units containing spaces (e.g. "mg THC") remain Count
            if (norm.contains(' ')) {
                return Count(safe, norm)
            }
            massFactorMg(norm)?.let { factor ->
                return Mass(safe * factor, safe, norm)
            }
            volumeFactorMl(norm)?.let { factor ->
                return Volume(safe * factor, safe, norm)
            }
            return Count(safe, norm)
        }

        /** Computes ethanol grams from beverage volume (mL) and ABV (%). */
        fun ethanolGrams(volumeMl: Double, abvPercent: Double): Double {
            if (!volumeMl.isFinite() || !abvPercent.isFinite()) return 0.0
            return (volumeMl.coerceAtLeast(0.0) * (abvPercent.coerceIn(0.0, 100.0) / 100.0) * ETHANOL_DENSITY_G_PER_ML)
        }

        /** Computes mass in mg from vial/solution volume (mL) and concentration (mg/mL). */
        fun solutionMassMg(volumeMl: Double, concentrationMgPerMl: Double): Double {
            if (!volumeMl.isFinite() || !concentrationMgPerMl.isFinite()) return 0.0
            return volumeMl.coerceAtLeast(0.0) * concentrationMgPerMl.coerceAtLeast(0.0)
        }
    }
}

/** Round-trip a saved amount through an editable field without rounding or grouping. */
fun Double.editableAmount(): String =
    if (isFinite()) BigDecimal.valueOf(this).stripTrailingZeros().toPlainString() else ""

fun parseDraftAmount(text: String, decimal: Char = DecimalFormatSymbols.getInstance().decimalSeparator): Double? {
    val normalized = text.replace(decimal, '.')
    if (normalized.any { it !in '0'..'9' && it != '.' }) return null
    return normalized.toDoubleOrNull()?.takeIf { it.isFinite() }
}

fun Double.doseFormatted(): String {
    if (!isFinite()) return "0"
    val v = this
    if (abs(v) < 1e-9) return "0"
    if (abs(v - v.roundToLong()) < 1e-6 && abs(v) < 1e9) return v.roundToLong().toString()
    val symbols = DecimalFormatSymbols(Locale.US)
    val pattern = when {
        abs(v) >= 100 -> "#,##0.#"
        abs(v) >= 10 -> "#,##0.#"
        abs(v) >= 1 -> "0.##"
        abs(v) >= 0.01 -> "0.###"
        else -> "0.####"
    }
    return DecimalFormat(pattern, symbols).format(v)
}

fun formatDose(amount: Double, unit: String, isApproximate: Boolean = false, deviation: Double? = null): String {
    val prefix = if (isApproximate) "~" else ""
    val spread = if (deviation != null && deviation > 0.0) " ± ${deviation.doseFormatted()}" else ""
    return "$prefix${amount.doseFormatted()}$spread $unit"
}
