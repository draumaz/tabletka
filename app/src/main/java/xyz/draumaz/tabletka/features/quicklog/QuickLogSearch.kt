package xyz.draumaz.tabletka.features.quicklog

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.CombinationProduct
import xyz.draumaz.tabletka.domain.DailyDoseItem
import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.LibraryMode
import xyz.draumaz.tabletka.domain.SubstanceSummary
import xyz.draumaz.tabletka.engine.SearchEngine
import xyz.draumaz.tabletka.features.journal.formatRelativeTime

internal data class QuickMatches(
    val term: String,
    val substances: List<SubstanceSummary> = emptyList(),
    val combinations: List<CombinationProduct> = emptyList(),
    val routines: List<Pair<String, List<DailyDoseItem>>> = emptyList(),
)

internal fun quickMatches(
    term: String, summaries: List<SubstanceSummary>, mode: LibraryMode, products: List<CombinationProduct>,
    dailyItems: List<DailyDoseItem> = emptyList(),
    routineNames: Map<String, String> = emptyMap(),
): QuickMatches {
    if (term.isBlank()) return QuickMatches("")
    val substances = SearchEngine.search(term, summaries, mode, limit = 10)
    val combinations = if (term.length < 2) emptyList() else products.asSequence().filter { product ->
        product.displayName.contains(term, ignoreCase = true) ||
            product.canonicalName.contains(term, ignoreCase = true) ||
            product.aliases.any { it.contains(term, ignoreCase = true) }
    }.take(5).toList()
    val routines = dailyItems.filter {
        it.routineName.contains(term, ignoreCase = true) ||
            routineNames[it.routineName]?.contains(term, ignoreCase = true) == true
    }
        .groupBy { it.routineName }.toList()
    return QuickMatches(term, substances, combinations, routines)
}

@Composable
internal fun rememberQuickMatches(
    term: String, summaries: List<SubstanceSummary>, mode: LibraryMode, products: List<CombinationProduct>,
    dailyItems: List<DailyDoseItem>,
): QuickMatches {
    // Keep the last rows in place until their replacements arrive. A new key cancels
    // publication of the previous search, including when the user clears the field.
    val routineNames = routinePresets.mapValues { stringResource(it.value) }
    val results by produceState(QuickMatches(""), term, summaries, mode, products, dailyItems, routineNames) {
        value = withContext(Dispatchers.Default) {
            quickMatches(term, summaries, mode, products, dailyItems, routineNames)
        }
    }
    return results
}

internal fun LazyListScope.recentRows(recent: List<DoseEntry>, nowMs: Long, onPick: (DoseEntry) -> Unit) {
    if (recent.isEmpty()) return
    item(key = "recentHeader") {
        Text(
            stringResource(R.string.recent_entries),
            Modifier.padding(top = 12.dp, bottom = 5.dp).semantics { heading() },
            style = MaterialTheme.typography.labelLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    itemsIndexed(recent, key = { _, dose -> "recent:${dose.id}" }) { index, dose ->
        val time = formatRelativeTime(dose.timestampMs, nowMs)
        MatchRow(
            name = quickLogTitle(
                dose.substance, dose.displayNameSnapshot, dose.doseProduct, dose.isomer, dose.releaseForm, dose.saltForm,
            ),
            detail = "${dose.recentAmount(stringResource(R.string.unknown_amount))} · ${stringResource(dose.route.labelRes)} · $time",
            index = index, count = recent.size, combination = false, enabled = true,
            modifier = Modifier.animateItem(placementSpec = null),
        ) { onPick(dose) }
    }
}

internal fun LazyListScope.matchRows(
    matches: QuickMatches, term: String,
    onSubstance: (String) -> Unit, onCombination: (CombinationProduct) -> Unit,
    onRoutine: (List<DailyDoseItem>) -> Unit, onCustom: (String) -> Unit,
) {
    if (matches.term.isEmpty()) return
    val current = matches.term == term
    val count = matches.substances.size + matches.combinations.size + matches.routines.size
    itemsIndexed(matches.routines, key = { _, r -> "routine:${r.first}" }) { index, (name, items) ->
        MatchRow(routineLabel(name), stringResource(R.string.routine_summary, items.joinToString { it.substance }),
            index, count, true, current, Modifier.animateItem()) { onRoutine(items) }
    }
    itemsIndexed(matches.substances, key = { _, s -> "sub:${s.id}:${s.normName}" }) { index, s ->
        MatchRow(s.displayName, stringResource(s.category.labelRes), matches.routines.size + index, count, false, current, Modifier.animateItem()) {
            onSubstance(s.canonicalName)
        }
    }
    itemsIndexed(matches.combinations, key = { _, c -> "combo:${c.id}" }) { index, c ->
        MatchRow(c.displayName, stringResource(R.string.combo_summary, c.components.joinToString(" + ") { it.substanceName }),
            matches.routines.size + matches.substances.size + index, count, true, current, Modifier.animateItem()) {
            onCombination(c)
        }
    }
    if (count == 0) {
        item(key = "noMatches") {
            Text(stringResource(R.string.no_matches), Modifier.animateItem().padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    item(key = "custom") {
        SpringTextButton({ onCustom(term) }, enabled = current, modifier = Modifier.animateItem()) {
            Icon(Icons.Rounded.Add, null)
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.create_substance, term))
        }
    }
}

@Composable
private fun MatchRow(
    name: String, detail: String, index: Int, count: Int, combination: Boolean,
    enabled: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.fillMaxWidth().cardAction(enabled = enabled, onClick = onClick),
        shape = groupShape(index, count),
        color = if (combination) colors.secondaryContainer else colors.surfaceContainerHigh,
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmallEmphasized)
                Text(detail, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = if (combination) colors.onSecondaryContainer else colors.onSurfaceVariant)
            }
            Icon(if (combination) Icons.Rounded.Layers else Icons.Rounded.AddCircleOutline, null,
                tint = if (combination) colors.onSecondaryContainer else colors.primary)
        }
    }
}
