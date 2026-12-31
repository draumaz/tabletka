package xyz.draumaz.tabletka.features.quicklog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.*
import xyz.draumaz.tabletka.features.journal.FlowRowCompat
import java.util.UUID

data class StagedDose(
    val id: String = UUID.randomUUID().toString(),
    val substance: String,
    val amount: Double = 10.0,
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
)

@Composable
fun QuickLogSheet(
    state: JournalState,
    prefillSubstance: String?,
    prefillAmount: Double? = null,
    prefillUnit: String? = null,
    prefillRoute: RouteOfAdministration? = null,
    interactionDb: InteractionDatabase,
    drinkPresets: List<DrinkPreset>,
    combinationProducts: List<CombinationProduct> = emptyList(),
    customUnits: List<CustomUnitPreset> = emptyList(),
    categoryFor: (String) -> SubstanceCategory,
    detailFor: (String) -> SubstanceDetail?,
    onCommit: (List<DoseEntry>) -> Unit,
    onCreateCustom: (String) -> Unit,
    dismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var offsetMinutes by remember { mutableIntStateOf(0) }
    var tagsText by remember { mutableStateOf("") }
    var meal by remember { mutableStateOf<MealState?>(null) }
    var showVolumeCalc by remember { mutableStateOf(false) }
    var volMlText by remember { mutableStateOf("355") }
    var abvText by remember { mutableStateOf("5.0") }

    val staged = remember {
        mutableStateListOf<StagedDose>().apply {
            if (!prefillSubstance.isNullOrBlank()) {
                val det = detailFor(prefillSubstance)
                val r = prefillRoute ?: det?.summary?.defaultRoute ?: RouteOfAdministration.ORAL
                val ladder = det?.doseRange(r, state.profile.sourcePriority)
                add(
                    StagedDose(
                        substance = prefillSubstance,
                        amount = prefillAmount ?: ladder?.commonMidpoint ?: 10.0,
                        unit = prefillUnit ?: ladder?.unit ?: "mg",
                        route = r,
                    )
                )
            }
        }
    }

    val searchResults = remember(query, state.summaries, state.profile.libraryMode) {
        if (query.isBlank()) emptyList()
        else SearchEngine.search(query, state.summaries, state.profile.libraryMode, limit = 10)
    }

    val comboResults = remember(query, combinationProducts) {
        val q = query.trim().lowercase()
        if (q.length < 2) emptyList()
        else combinationProducts.filter { c ->
            c.displayName.lowercase().contains(q) ||
                c.canonicalName.lowercase().contains(q) ||
                c.aliases.any { it.lowercase().contains(q) }
        }.take(5)
    }

    val routines = remember(state.dailyItems) {
        state.dailyItems.groupBy { it.routineName }.entries.toList()
    }

    val recents = remember(state.doses) {
        state.doses.map { it.substance }.distinct().take(8)
    }

    val warnings = remember(staged.toList(), state.activeNow) {
        val candidates = (staged.map { it.substance } + state.activeNow.map { it.substance })
            .distinct()
            .map { it to categoryFor(it) }
        InteractionEngine.evaluatePairs(
            substances = candidates,
            db = interactionDb,
            mutedPairs = state.profile.mutedInteractionPairs,
            concurrent = true,
            includeMild = state.profile.warnOnMildActive,
        )
    }

    fun stageSubstance(name: String) {
        val det = detailFor(name)
        val r = det?.summary?.defaultRoute ?: RouteOfAdministration.ORAL
        val ladder = det?.doseRange(r, state.profile.sourcePriority)
        val defaultAmt = ladder?.commonMidpoint ?: if (name.equals("Alcohol", true)) 14.0 else 10.0
        val defaultUnit = ladder?.unit ?: if (name.equals("Alcohol", true)) "g" else "mg"
        staged.add(StagedDose(substance = name, amount = defaultAmt, unit = defaultUnit, route = r))
        query = ""
    }

    fun stageRoutine(items: List<DailyDoseItem>) {
        items.forEach { item ->
            staged.add(
                StagedDose(
                    substance = item.substance,
                    amount = item.amount,
                    unit = item.unit,
                    route = item.route,
                    productName = item.productName,
                    releaseForm = item.releaseForm,
                    saltForm = item.saltForm,
                    isomer = item.isomer,
                )
            )
        }
    }

    fun stageCombination(combo: CombinationProduct) {
        combo.components.filter { it.substanceName.isNotBlank() }.forEach { comp ->
            staged.add(
                StagedDose(
                    substance = comp.substanceName,
                    amount = comp.amountPerUnit ?: 0.0,
                    unit = comp.unit,
                    route = comp.route,
                    isUnknown = comp.amountPerUnit == null,
                    productName = combo.displayName,
                )
            )
        }
        query = ""
    }

    DetailSheet("Log dose", dismiss) {
        // Search box
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search substances, brands, aliases…") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "Clear") }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        if (searchResults.isNotEmpty() || comboResults.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                searchResults.forEachIndexed { idx, s ->
                    Surface(
                        Modifier.fillMaxWidth().clickable { stageSubstance(s.displayName) },
                        shape = groupShape(idx, searchResults.size + comboResults.size),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s.displayName, style = MaterialTheme.typography.titleSmallEmphasized)
                                Text(s.category.displayName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Rounded.AddCircleOutline, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                comboResults.forEachIndexed { idx, c ->
                    Surface(
                        Modifier.fillMaxWidth().clickable { stageCombination(c) },
                        shape = groupShape(searchResults.size + idx, searchResults.size + comboResults.size),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(c.displayName, style = MaterialTheme.typography.titleSmallEmphasized)
                                Text(
                                    "Combo: ${c.components.joinToString(" + ") { it.substanceName }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                            Icon(Icons.Rounded.Layers, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                }
                TextButton({ onCreateCustom(query.trim()) }) {
                    Icon(Icons.Rounded.Add, null)
                    Spacer(Modifier.width(4.dp))
                    Text("Create custom substance \"$query\"")
                }
            }
        } else if (query.isBlank()) {
            if (routines.isNotEmpty()) {
                Text("Routines", style = MaterialTheme.typography.labelLargeEmphasized)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(routines) { (name, list) ->
                        AssistChip(
                            onClick = { stageRoutine(list) },
                            label = { Text("$name (${list.size})") },
                            leadingIcon = { Icon(Icons.Rounded.Medication, null, Modifier.size(16.dp)) },
                        )
                    }
                }
            }
            // Favorites + Recents with Active PK badge
            val quick = (state.favorites.toList() + recents).distinct().take(10)
            if (quick.isNotEmpty()) {
                Text("Quick pick", style = MaterialTheme.typography.labelLargeEmphasized)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(quick) { name ->
                        val active = state.activeNow.firstOrNull { it.substance.equals(name, true) }
                        SuggestionChip(
                            onClick = { stageSubstance(name) },
                            label = {
                                Text(
                                    if (active != null) "$name · ${active.remainingAmount.doseFormatted()}${active.unit}"
                                    else name,
                                )
                            },
                        )
                    }
                }
            }
            // Popular defaults when journal is empty
            if (quick.isEmpty()) {
                val defaults = listOf("Caffeine", "Alcohol", "Ibuprofen", "Melatonin", "Amphetamine", "Cannabis")
                Text("Common entries", style = MaterialTheme.typography.labelLargeEmphasized)
                FlowRowCompat(defaults) { name ->
                    SuggestionChip(onClick = { stageSubstance(name) }, label = { Text(name) })
                }
            }
        }

        // Interaction warnings
        if (warnings.isNotEmpty()) {
            val worst = warnings.first()
            Surface(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = if (worst.severity == InteractionSeverity.DANGEROUS) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer,
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "${warnings.size} interaction ${if (warnings.size == 1) "alert" else "alerts"}",
                        style = MaterialTheme.typography.titleSmallEmphasized,
                    )
                    warnings.take(3).forEach { f ->
                        Text("• ${f.severity.label}: ${f.substanceA} + ${f.substanceB} — ${f.summary.take(90)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        // Staged doses editor
        staged.forEachIndexed { idx, item ->
            val det = detailFor(item.substance)
            val ladder = det?.doseRange(item.route, state.profile.sourcePriority)
            val level = if (!item.isUnknown) {
                val parsedQty = DoseQuantity.parse(item.amount, item.unit, item.substance, customUnits)
                val targetAmt = parsedQty.convertTo(ladder?.unit ?: item.unit) ?: item.amount
                ladder?.classify(targetAmt, ladder.unit, item.releaseForm)
            } else null

            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.substance, style = MaterialTheme.typography.titleMediumEmphasized)
                            level?.let {
                                Text(
                                    "${it.label} · ${ladder?.sourceSlug ?: ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        IconButton({ staged.removeAt(idx) }) { Icon(Icons.Rounded.Close, "Remove") }
                    }

                    // Stepper row
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val step = when {
                            item.amount <= 1.0 -> 0.1
                            item.amount <= 10.0 -> 1.0
                            item.amount <= 100.0 -> 5.0
                            else -> 25.0
                        }
                        IconButton(
                            onClick = { staged[idx] = item.copy(amount = (item.amount - step).coerceAtLeast(0.0)) },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                        ) { Icon(Icons.Rounded.Remove, "Decrease") }
                        OutlinedTextField(
                            value = if (item.isUnknown) "" else item.amount.doseFormatted(),
                            onValueChange = { txt ->
                                txt.toDoubleOrNull()?.let { v -> staged[idx] = item.copy(amount = v.coerceAtLeast(0.0), isUnknown = false) }
                            },
                            enabled = !item.isUnknown,
                            singleLine = true,
                            label = { Text("Dose (${item.unit})") },
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { staged[idx] = item.copy(amount = item.amount + step) },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                        ) { Icon(Icons.Rounded.Add, "Increase") }
                    }

                    // Unit quick pills
                    FlowRowCompat(listOf("µg", "mg", "g", "mL", "tabs", "caps", "puffs", "drinks")) { u ->
                        FilterChip(item.unit == u, { staged[idx] = item.copy(unit = u) }, { Text(u) })
                    }

                    // Route pills
                    FlowRowCompat(listOf(RouteOfAdministration.ORAL, RouteOfAdministration.SUBLINGUAL, RouteOfAdministration.INSUFFLATION, RouteOfAdministration.INHALATION, RouteOfAdministration.INTRAMUSCULAR, RouteOfAdministration.SUBCUTANEOUS)) { r ->
                        FilterChip(item.route == r, { staged[idx] = item.copy(route = r) }, { Text(r.shortName) })
                    }

                    // Modifiers
                    FlowRowCompat(listOf("approx", "unknown", "volume")) { tag ->
                        when (tag) {
                            "approx" -> FilterChip(item.isApproximate, { staged[idx] = item.copy(isApproximate = !item.isApproximate) }, { Text("Approx ~") })
                            "unknown" -> FilterChip(item.isUnknown, { staged[idx] = item.copy(isUnknown = !item.isUnknown) }, { Text("Unknown") })
                            "volume" -> if (item.substance.equals("Alcohol", true)) {
                                FilterChip(showVolumeCalc, { showVolumeCalc = !showVolumeCalc }, { Text("ABV × mL") })
                            }
                        }
                    }

                    if (showVolumeCalc && item.substance.equals("Alcohol", true)) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(drinkPresets) { p ->
                                    SuggestionChip(
                                        onClick = {
                                            val grams = DoseQuantity.ethanolGrams(p.volumeMl, p.abv)
                                            staged[idx] = item.copy(amount = grams, unit = "g", volumeMl = p.volumeMl, abv = p.abv, productName = p.name)
                                        },
                                        label = { Text("${p.name} (${p.abv}%)") },
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(volMlText, { volMlText = it }, Modifier.weight(1f), label = { Text("mL") }, singleLine = true)
                                OutlinedTextField(abvText, { abvText = it }, Modifier.weight(1f), label = { Text("ABV %") }, singleLine = true)
                                TextButton({
                                    val g = DoseQuantity.ethanolGrams(volMlText.toDoubleOrNull() ?: 0.0, abvText.toDoubleOrNull() ?: 0.0)
                                    staged[idx] = item.copy(amount = g, unit = "g")
                                }) { Text("Apply") }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = item.notes,
                        onValueChange = { staged[idx] = item.copy(notes = it) },
                        label = { Text("Note (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // Tray-wide timing & context
        if (staged.isNotEmpty()) {
            Text("When", style = MaterialTheme.typography.labelLargeEmphasized)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.profile.quickOffsetsMinutes.forEach { off ->
                    FilterChip(
                        selected = offsetMinutes == off,
                        onClick = { offsetMinutes = off },
                        label = { Text(if (off == 0) "Now" else "-${off}m") },
                    )
                }
            }
            if (staged.any { it.route == RouteOfAdministration.ORAL }) {
                Text("Meal", style = MaterialTheme.typography.labelLargeEmphasized)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MealState.entries.forEach { m ->
                        FilterChip(meal == m, { meal = if (meal == m) null else m }, { Text(m.displayName) })
                    }
                }
            }
            OutlinedTextField(tagsText, { tagsText = it }, Modifier.fillMaxWidth(), label = { Text("Tags (comma separated)") }, singleLine = true)

            Button(
                onClick = {
                    val ts = System.currentTimeMillis() - offsetMinutes * 60_000L
                    val tags = tagsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    val entries = staged.map { s ->
                        DoseEntry(
                            substance = s.substance,
                            amount = if (s.isUnknown) 0.0 else s.amount.coerceAtLeast(0.0),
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
                    onCommit(entries)
                    dismiss()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shapes = ButtonDefaults.shapes(),
            ) {
                Icon(Icons.Rounded.Check, null)
                Spacer(Modifier.width(8.dp))
                Text(if (staged.size == 1) "Save entry" else "Save ${staged.size} entries")
            }
        }
    }
}
