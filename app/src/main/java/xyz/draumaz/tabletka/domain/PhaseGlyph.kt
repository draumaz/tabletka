package xyz.draumaz.tabletka.domain

/** Single source of truth for dose phase labels and compact indicators. */
enum class DosePhase(val label: String, val symbol: String) {
    ONSET("Onset", "·"),
    COME_UP("Come-up", "↗"),
    PEAK("Peak", "▲"),
    OFFSET("Offset", "↘"),
    AFTERGLOW("Aftereffects", "◌"),
    ENDED("Ended", "○"),
}

object PhaseResolver {
    fun phaseAt(elapsedMinutes: Double, boundaries: PhaseBoundaries): DosePhase {
        val total = boundaries.offsetEnd.coerceAtLeast(boundaries.peakEnd)
        return when {
            elapsedMinutes < 0.0 -> DosePhase.ONSET
            elapsedMinutes < boundaries.onsetEnd -> DosePhase.ONSET
            elapsedMinutes < boundaries.comeupEnd -> DosePhase.COME_UP
            elapsedMinutes < boundaries.peakEnd -> DosePhase.PEAK
            elapsedMinutes < total -> DosePhase.OFFSET
            elapsedMinutes < boundaries.afterglowEnd -> DosePhase.AFTERGLOW
            else -> DosePhase.ENDED
        }
    }

    fun progressFraction(elapsedMinutes: Double, boundaries: PhaseBoundaries): Double {
        val total = boundaries.offsetEnd.coerceAtLeast(1.0)
        return (elapsedMinutes / total).coerceIn(0.0, 1.0)
    }
}
