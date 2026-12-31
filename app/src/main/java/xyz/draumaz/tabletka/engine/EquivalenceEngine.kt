package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.BenzoEquivalent
import xyz.draumaz.tabletka.domain.OpioidConvertibility
import xyz.draumaz.tabletka.domain.OpioidMmeEntry

object EquivalenceEngine {
    fun toDiazepamMg(doseMg: Double, entry: BenzoEquivalent): Double =
        doseMg.coerceAtLeast(0.0) * entry.diazepamPerMg

    fun convertBenzo(doseMg: Double, from: BenzoEquivalent, to: BenzoEquivalent): Double {
        val diaz = toDiazepamMg(doseMg, from)
        return if (to.diazepamPerMg > 0.0) diaz / to.diazepamPerMg else 0.0
    }

    sealed class OpioidConversion {
        data class Linear(val mme: Double, val factor: Double) : OpioidConversion()
        data class Refused(val convertibility: OpioidConvertibility, val reason: String) : OpioidConversion()
    }

    /** CDC 2022 oral MME conversion with explicit refusal for methadone, fentanyl, and buprenorphine. */
    fun toOralMme(doseMg: Double, entry: OpioidMmeEntry): OpioidConversion {
        return when (entry.convertibility) {
            OpioidConvertibility.LINEAR -> {
                val factor = entry.mmePerMg ?: return OpioidConversion.Refused(entry.convertibility, entry.note)
                OpioidConversion.Linear(doseMg.coerceAtLeast(0.0) * factor, factor)
            }
            else -> OpioidConversion.Refused(entry.convertibility, entry.note)
        }
    }
}

/** Volumetric dosing solution math (powder mass, solvent volume, concentration, target dose volume). */
object SolutionMath {
    fun concentrationMgPerMl(powderMg: Double, solventMl: Double): Double =
        if (solventMl > 0.0 && powderMg >= 0.0) powderMg / solventMl else 0.0

    fun doseVolumeMl(desiredDoseMg: Double, concentrationMgPerMl: Double): Double =
        if (concentrationMgPerMl > 0.0 && desiredDoseMg >= 0.0) desiredDoseMg / concentrationMgPerMl else 0.0

    fun doseMassMg(volumeMl: Double, concentrationMgPerMl: Double): Double =
        if (volumeMl >= 0.0 && concentrationMgPerMl >= 0.0) volumeMl * concentrationMgPerMl else 0.0

    fun totalDosesInSolution(powderMg: Double, desiredDoseMg: Double): Double =
        if (desiredDoseMg > 0.0 && powderMg >= 0.0) powderMg / desiredDoseMg else 0.0
}
