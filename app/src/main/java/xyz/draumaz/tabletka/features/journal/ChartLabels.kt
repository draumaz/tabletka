package xyz.draumaz.tabletka.features.journal

import android.content.res.Resources
import xyz.draumaz.tabletka.R

internal val TickKind.labelRes: Int get() = when (this) {
    TickKind.START -> R.string.tick_start
    TickKind.DOSE -> R.string.tick_dose
    TickKind.DOSE_END -> R.string.tick_dose_end
    TickKind.NOW -> R.string.now
    TickKind.NOTE -> R.string.note
    TickKind.END -> R.string.tick_end
    TickKind.PHASE -> R.string.tick_phase
    TickKind.CLOCK -> R.string.tick_time
}

internal fun Resources.effectWord(word: String): String {
    val id = when (word) {
        "Comedown" -> R.string.effect_comedown
        "Baseline" -> R.string.effect_baseline
        "Mild" -> R.string.effect_mild
        "Good" -> R.string.effect_good
        "Euphoric" -> R.string.effect_euphoric
        "Exhausted" -> R.string.effect_exhausted
        "Foggy" -> R.string.effect_foggy
        "Light" -> R.string.effect_light
        "Clear" -> R.string.effect_clear
        "Driven" -> R.string.effect_driven
        "Calm" -> R.string.effect_calm
        "Active" -> R.string.effect_active
        "Elevated" -> R.string.effect_elevated
        "Strained" -> R.string.effect_strained
        else -> return word
    }
    return getString(id)
}
