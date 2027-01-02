package xyz.draumaz.tabletka.design

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.ConfidenceTier
import xyz.draumaz.tabletka.engine.InteractionSeverity
import xyz.draumaz.tabletka.engine.ReceptorClassSpec
import java.text.SimpleDateFormat

@get:StringRes
internal val DosePhase.labelRes: Int get() = when (this) {
    DosePhase.ONSET -> R.string.phase_onset
    DosePhase.COME_UP -> R.string.phase_come_up
    DosePhase.PEAK -> R.string.phase_peak
    DosePhase.OFFSET -> R.string.phase_offset
    DosePhase.AFTERGLOW -> R.string.phase_afterglow
    DosePhase.ENDED -> R.string.phase_ended
}

@get:StringRes
internal val RouteOfAdministration.labelRes: Int get() = when (this) {
    RouteOfAdministration.ORAL -> R.string.route_oral
    RouteOfAdministration.SUBLINGUAL -> R.string.route_sublingual
    RouteOfAdministration.BUCCAL -> R.string.route_buccal
    RouteOfAdministration.INSUFFLATION -> R.string.route_insufflation
    RouteOfAdministration.INHALATION -> R.string.route_inhalation
    RouteOfAdministration.INTRAVENOUS -> R.string.route_intravenous
    RouteOfAdministration.INTRAMUSCULAR -> R.string.route_intramuscular
    RouteOfAdministration.SUBCUTANEOUS -> R.string.route_subcutaneous
    RouteOfAdministration.TRANSDERMAL -> R.string.route_transdermal
    RouteOfAdministration.TOPICAL -> R.string.route_topical
    RouteOfAdministration.RECTAL -> R.string.route_rectal
    RouteOfAdministration.OTHER -> R.string.route_other
}

@get:StringRes
internal val MealState.labelRes: Int get() = when (this) {
    MealState.EMPTY -> R.string.meal_empty
    MealState.LIGHT -> R.string.meal_light
    MealState.FULL -> R.string.meal_full
}

@get:StringRes
internal val SubstanceCategory.labelRes: Int get() = when (this) {
    SubstanceCategory.STIMULANT -> R.string.category_stimulant
    SubstanceCategory.EUGEROIC -> R.string.category_eugeroic
    SubstanceCategory.EMPATHOGEN -> R.string.category_empathogen
    SubstanceCategory.PSYCHEDELIC -> R.string.category_psychedelic
    SubstanceCategory.DYSDELIC -> R.string.category_dysdelic
    SubstanceCategory.DELIRIANT -> R.string.category_deliriant
    SubstanceCategory.DISSOCIATIVE -> R.string.category_dissociative
    SubstanceCategory.OPIOID -> R.string.category_opioid
    SubstanceCategory.ANALGESIC -> R.string.category_analgesic
    SubstanceCategory.BENZODIAZEPINE -> R.string.category_benzodiazepine
    SubstanceCategory.BARBITURATE -> R.string.category_barbiturate
    SubstanceCategory.DEPRESSANT -> R.string.category_depressant
    SubstanceCategory.GABAPENTINOID -> R.string.category_gabapentinoid
    SubstanceCategory.OREXIN_ANTAGONIST -> R.string.category_orexin_antagonist
    SubstanceCategory.CANNABINOID -> R.string.category_cannabinoid
    SubstanceCategory.SSRI -> R.string.category_ssri
    SubstanceCategory.SNRI -> R.string.category_snri
    SubstanceCategory.TCA -> R.string.category_tca
    SubstanceCategory.MAOI -> R.string.category_maoi
    SubstanceCategory.ANTIDEPRESSANT -> R.string.category_antidepressant
    SubstanceCategory.ANTIPSYCHOTIC -> R.string.category_antipsychotic
    SubstanceCategory.MOOD_STABILIZER -> R.string.category_mood_stabilizer
    SubstanceCategory.ANTIHISTAMINE -> R.string.category_antihistamine
    SubstanceCategory.CARDIOVASCULAR -> R.string.category_cardiovascular
    SubstanceCategory.NOOTROPIC -> R.string.category_nootropic
    SubstanceCategory.SUPPLEMENT -> R.string.category_supplement
    SubstanceCategory.VITAMIN -> R.string.category_vitamin
    SubstanceCategory.MINERAL -> R.string.category_mineral
    SubstanceCategory.RESEARCH_CHEMICAL -> R.string.category_research_chemical
    SubstanceCategory.OTHER -> R.string.category_other
}

@get:StringRes
internal val DoseLevel.labelRes: Int get() = when (this) {
    DoseLevel.SUB -> R.string.dose_level_sub
    DoseLevel.THRESHOLD -> R.string.dose_level_threshold
    DoseLevel.LIGHT -> R.string.dose_level_light
    DoseLevel.COMMON -> R.string.dose_level_common
    DoseLevel.STRONG -> R.string.dose_level_strong
    DoseLevel.HEAVY -> R.string.dose_level_heavy
}

@get:StringRes
internal val SessionNoteKind.labelRes: Int get() = when (this) {
    SessionNoteKind.OBSERVATION -> R.string.note_kind_observation
    SessionNoteKind.CHECK_IN -> R.string.note_kind_check_in
    SessionNoteKind.SUMMARY -> R.string.note_kind_summary
}

@get:StringRes
internal val MedFrequency.labelRes: Int get() = when (this) {
    MedFrequency.DAILY -> R.string.frequency_daily
    MedFrequency.EVERY_OTHER_DAY -> R.string.frequency_every_other_day
    MedFrequency.EVERY_N_DAYS -> R.string.frequency_every_n_days
    MedFrequency.SPECIFIC_DAYS -> R.string.frequency_specific_days
    MedFrequency.WEEKLY -> R.string.frequency_weekly
    MedFrequency.BIWEEKLY -> R.string.frequency_biweekly
    MedFrequency.MONTHLY -> R.string.frequency_monthly
}

@get:StringRes
internal val DisclosureTier.labelRes: Int get() = when (this) {
    DisclosureTier.SIMPLE -> R.string.details_simple
    DisclosureTier.DETAILED -> R.string.details_detailed
}

@get:StringRes
internal val LibraryMode.labelRes: Int get() = when (this) {
    LibraryMode.STANDARD -> R.string.catalog_standard
    LibraryMode.MEDICAL -> R.string.catalog_medical
}

@get:StringRes
internal val TimelineCurveMode.labelRes: Int get() = when (this) {
    TimelineCurveMode.EFFECT -> R.string.curve_effect
    TimelineCurveMode.BODY_AMOUNT -> R.string.curve_body_amount
}

@get:StringRes
internal val InteractionSeverity.labelRes: Int get() = when (this) {
    InteractionSeverity.CAUTION -> R.string.severity_caution
    InteractionSeverity.UNSAFE -> R.string.severity_unsafe
    InteractionSeverity.DANGEROUS -> R.string.severity_dangerous
}

@get:StringRes
internal val CypPhenotype.labelRes: Int get() = when (this) {
    CypPhenotype.POOR -> R.string.phenotype_poor
    CypPhenotype.INTERMEDIATE -> R.string.phenotype_intermediate
    CypPhenotype.NORMAL -> R.string.phenotype_normal
    CypPhenotype.RAPID -> R.string.phenotype_rapid
    CypPhenotype.ULTRARAPID -> R.string.phenotype_ultrarapid
}

@get:StringRes
internal val ReceptorStrength.labelRes: Int get() = when (this) {
    ReceptorStrength.WEAK -> R.string.receptor_strength_weak
    ReceptorStrength.MODERATE -> R.string.receptor_strength_moderate
    ReceptorStrength.STRONG -> R.string.receptor_strength_strong
}

@get:StringRes
internal val ConfidenceTier.labelRes: Int get() = when (this) {
    ConfidenceTier.HIGH -> R.string.confidence_high
    ConfidenceTier.MEDIUM -> R.string.confidence_medium
    ConfidenceTier.LOW -> R.string.confidence_low
    ConfidenceTier.UNVERIFIED -> R.string.confidence_unverified
}

@get:StringRes
internal val StockEventKind.labelRes: Int get() = when (this) {
    StockEventKind.INITIAL -> R.string.stock_event_initial
    StockEventKind.RESTOCK -> R.string.stock_event_restock
    StockEventKind.ADJUSTMENT -> R.string.stock_event_adjustment
}

// The journal keeps its portable preset names. Imported custom routines keep their original spelling.
internal val routinePresets = mapOf(
    "Morning" to R.string.morning,
    "Afternoon" to R.string.afternoon,
    "Evening" to R.string.evening,
    "Night" to R.string.night,
    "Anytime" to R.string.anytime,
)

@Composable
internal fun routineLabel(name: String) = routinePresets[name]?.let { stringResource(it) } ?: name

@Composable
internal fun ReceptorClassSpec.localizedName() = when (id) {
    "psychedelic5HT2A" -> stringResource(R.string.receptor_psychedelic_5ht2_a)
    "muOpioid" -> stringResource(R.string.receptor_mu_opioid)
    "catecholamineStimulant" -> stringResource(R.string.receptor_catecholamine_stimulant)
    "serotonergicReleaser" -> stringResource(R.string.receptor_serotonergic_releaser)
    "gaba" -> stringResource(R.string.receptor_gaba)
    "alpha2Delta" -> stringResource(R.string.receptor_alpha2_delta)
    "nmdaAntagonist" -> stringResource(R.string.receptor_nmda_antagonist)
    "cannabinoidCB1" -> stringResource(R.string.receptor_cannabinoid_cb1)
    "adenosine" -> stringResource(R.string.receptor_adenosine)
    "nicotinic" -> stringResource(R.string.receptor_nicotinic)
    else -> displayName
}

/** Use the selected language's day/month order and the journal's 24-hour clock. */
@Composable
internal fun rememberJournalDateFormat(weekday: Boolean = true, time: Boolean = true): SimpleDateFormat {
    val locale = LocalLocale.current.platformLocale
    return remember(locale, weekday, time) {
        val pattern = DateFormat.getBestDateTimePattern(locale, if (weekday) "MMMEd" else "MMMd")
        SimpleDateFormat(if (time) "$pattern · HH:mm" else pattern, locale)
    }
}
