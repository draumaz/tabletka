package xyz.draumaz.tabletka.features.quicklog

import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.*
import xyz.draumaz.tabletka.features.journal.FlowRowCompat

private class Pick(
    val name: String,
    val amount: Double? = null,
    val unit: String? = null,
    val route: RouteOfAdministration? = null,
)

@Composable
fun QuickLogSheet(
    state: JournalState,
    prefillSubstance: String?,
    prefillTimestampMs: Long? = null,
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
    var entryTime by remember(prefillTimestampMs) {
        mutableStateOf<EntryTime>(prefillTimestampMs?.let { EntryTime.Exact(it) } ?: EntryTime.Relative(0))
    }
    var tagsText by remember { mutableStateOf("") }
    var meal by remember { mutableStateOf<MealState?>(null) }
    var showVolumeCalc by remember { mutableStateOf(false) }
    var volMlText by remember { mutableStateOf("355") }
    var abvText by remember { mutableStateOf("5.0") }

    val staged = remember { mutableStateListOf<StagedDose>() }
    val pending = remember {
        mutableStateListOf<Pick>().apply {
            if (!prefillSubstance.isNullOrBlank()) add(Pick(prefillSubstance, prefillAmount, prefillUnit, prefillRoute))
        }
    }
    // Process taps in order, even when the same name is picked twice. Closing the
    // sheet cancels publication, and a cold database lookup never delays IME dismissal.
    val next = pending.firstOrNull()
    LaunchedEffect(next, state.catalogReady) {
        if (next == null || !state.catalogReady) return@LaunchedEffect
        val detail = withContext(Dispatchers.IO) { detailFor(next.name) }
        val route = next.route ?: detail?.summary?.defaultRoute ?: RouteOfAdministration.ORAL
        val ladder = detail?.doseRange(route, state.profile.sourcePriority)
        val alcohol = next.name.equals("Alcohol", true)
        staged.add(
            StagedDose(
                substance = next.name,
                displayName = detail?.summary?.displayName?.takeUnless { it == next.name },
                amountText = (next.amount ?: ladder?.commonMidpoint ?: if (alcohol) 14.0 else 10.0).editableAmount(),
                unit = next.unit ?: ladder?.unit ?: if (alcohol) "g" else "mg",
                route = route,
            )
        )
        pending.removeAt(0)
    }

    val routines = remember(state.dailyItems) {
        state.dailyItems.groupBy { it.routineName }.entries.toList()
    }

    val recents = remember(state.doses) {
        state.doses.map { it.substance }.distinct().take(8)
    }

    val warnings = remember(
        staged.map { it.substance }, state.activeNow, interactionDb, state.summaries,
        state.profile.mutedInteractionPairs, state.profile.warnOnMildActive,
    ) {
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

    fun stageRoutine(items: List<DailyDoseItem>) {
        items.forEach { item ->
            staged.add(
                StagedDose(
                    substance = item.substance,
                    amountText = item.amount.editableAmount(),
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
                    amountText = comp.amountPerUnit?.editableAmount().orEmpty(),
                    unit = comp.unit,
                    route = comp.route,
                    isUnknown = comp.amountPerUnit == null,
                    productName = combo.displayName,
                )
            )
        }
        query = ""
    }

    SheetFrame(dismiss) {
        val finishTyping = rememberFinishTyping()
        val searchSource = remember { MutableInteractionSource() }
        val focused by searchSource.collectIsFocusedAsState()
        fun pick(name: String) {
            finishTyping()
            pending.add(Pick(name))
            query = ""
        }

        val term = query.trim()
        val results = rememberQuickMatches(term, state.summaries, state.profile.libraryMode, combinationProducts)
        val expanded = focused || query.isNotEmpty() || staged.isNotEmpty() || next != null
        val bottom = WindowInsets.safeDrawing.exclude(WindowInsets.ime).asPaddingValues().calculateBottomPadding()
        // SheetFrame already reserves the status bar. Expand to that stable boundary.
        LazyColumn(
            modifier = Modifier.fillMaxWidth().animateContentSize(spring(1f, 450f))
                .then(if (expanded) Modifier.fillMaxHeight() else Modifier)
                .imePadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp + bottom),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            item(key = "header") {
                Text("Log dose", Modifier.semantics { heading() }.padding(bottom = 10.dp),
                    style = MaterialTheme.typography.headlineMediumEmphasized)
            }
            item(key = "search") {
                Box(Modifier.padding(bottom = 10.dp)) {
                    ItemSearchField(query, { query = it }, source = searchSource)
                }
            }
            if (term.isNotEmpty()) {
                matchRows(results, term, ::pick, { finishTyping(); stageCombination(it) },
                    { finishTyping(); onCreateCustom(it) })
            } else {
                item(key = "suggestions") {
                    Column(Modifier.animateItem().fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (routines.isNotEmpty()) {
                            Text("Routines", style = MaterialTheme.typography.labelLargeEmphasized)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(routines) { (name, list) ->
                                    SpringAssistChip(
                                        onClick = { finishTyping(); stageRoutine(list) },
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
                                    SpringSuggestionChip(
                                        onClick = { pick(name) },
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
                                SpringSuggestionChip(onClick = { pick(name) }, label = { Text(name) })
                            }
                        }
                    }
                }
            }

            if (next != null) {
                item(key = "loading") {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }

            // Interaction warnings
            if (warnings.isNotEmpty()) {
                item(key = "warnings") {
                    val worst = warnings.first()
                    Surface(
                        Modifier.animateItem().fillMaxWidth().padding(top = 10.dp),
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
            }

            // Staged doses editor
            itemsIndexed(staged, key = { _, stagedDose -> stagedDose.id }) { idx, item ->
                val detail by produceState<SubstanceDetail?>(null, item.substance, state.customSubstances, state.catalogReady) {
                    if (state.catalogReady) value = withContext(Dispatchers.IO) { detailFor(item.substance) }
                }
                val ladder = detail?.doseRange(item.route, state.profile.sourcePriority)
                val level = if (!item.isUnknown && item.amount != null) {
                    val parsedQty = DoseQuantity.parse(item.amount, item.unit, item.substance, customUnits)
                    val targetAmt = parsedQty.convertTo(ladder?.unit ?: item.unit) ?: item.amount
                    ladder?.classify(targetAmt, ladder.unit, item.releaseForm)
                } else null

                Surface(Modifier.animateItem().fillMaxWidth().padding(top = 10.dp), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.displayName ?: item.substance, style = MaterialTheme.typography.titleMediumEmphasized)
                                if (ladder != null) {
                                    Crossfade(level, animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(), label = "dose level") {
                                        Text(
                                            if (it != null) "${it.label} · ${ladder.sourceSlug}" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            minLines = 1,
                                        )
                                    }
                                }
                            }
                            SpringIconButton({ staged.removeAt(idx) }) { Icon(Icons.Rounded.Close, "Remove") }
                        }

                        // Stepper row
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SpringIconButton(
                                enabled = !item.isUnknown && item.validAmount,
                                onClick = { staged[idx] = item.stepped(increase = false) },
                                modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                            ) { Icon(Icons.Rounded.Remove, "Decrease") }
                            OutlinedTextField(
                                value = if (item.isUnknown) "" else item.amountText,
                                onValueChange = { staged[idx] = item.copy(amountText = it) },
                                isError = !item.validAmount,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                enabled = !item.isUnknown,
                                singleLine = true,
                                label = { Text("Dose (${item.unit})") },
                                modifier = Modifier.weight(1f),
                            )
                            SpringIconButton(
                                enabled = !item.isUnknown && item.validAmount,
                                onClick = { staged[idx] = item.stepped(increase = true) },
                                modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                            ) { Icon(Icons.Rounded.Add, "Increase") }
                        }

                        // Unit quick pills
                        FlowRowCompat(listOf("µg", "mg", "g", "mL", "tabs", "caps", "puffs", "drinks")) { u ->
                            SpringFilterChip(item.unit == u, { staged[idx] = item.copy(unit = u) }, { Text(u) })
                        }

                        // Route pills
                        FlowRowCompat(listOf(RouteOfAdministration.ORAL, RouteOfAdministration.SUBLINGUAL, RouteOfAdministration.INSUFFLATION, RouteOfAdministration.INHALATION, RouteOfAdministration.INTRAMUSCULAR, RouteOfAdministration.SUBCUTANEOUS)) { r ->
                            SpringFilterChip(item.route == r, { staged[idx] = item.copy(route = r) }, { Text(r.shortName) })
                        }

                        // Modifiers
                        FlowRowCompat(listOf("approx", "unknown", "volume")) { tag ->
                            when (tag) {
                                "approx" -> SpringFilterChip(item.isApproximate, { staged[idx] = item.copy(isApproximate = !item.isApproximate) }, { Text("Approx ~") })
                                "unknown" -> SpringFilterChip(item.isUnknown, { staged[idx] = item.copy(isUnknown = !item.isUnknown) }, { Text("Unknown") })
                                "volume" -> if (item.substance.equals("Alcohol", true)) {
                                    SpringFilterChip(showVolumeCalc, { showVolumeCalc = !showVolumeCalc }, { Text("ABV × mL") })
                                }
                            }
                        }

                        val motion = MaterialTheme.motionScheme
                        AnimatedVisibility(
                            visible = showVolumeCalc && item.substance.equals("Alcohol", true),
                            enter = expandVertically(motion.defaultSpatialSpec(), Alignment.Top) + fadeIn(motion.defaultEffectsSpec()),
                            exit = shrinkVertically(motion.fastSpatialSpec(), Alignment.Top) + fadeOut(motion.fastEffectsSpec()),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(drinkPresets) { p ->
                                        SpringSuggestionChip(
                                            onClick = {
                                                val grams = DoseQuantity.ethanolGrams(p.volumeMl, p.abv)
                                                staged[idx] = item.copy(amountText = grams.editableAmount(), unit = "g", volumeMl = p.volumeMl, abv = p.abv, productName = p.name)
                                            },
                                            label = { Text("${p.name} (${p.abv}%)") },
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(volMlText, { volMlText = it }, Modifier.weight(1f), label = { Text("mL") }, singleLine = true)
                                    OutlinedTextField(abvText, { abvText = it }, Modifier.weight(1f), label = { Text("ABV %") }, singleLine = true)
                                    SpringTextButton({
                                        val g = DoseQuantity.ethanolGrams(volMlText.toDoubleOrNull() ?: 0.0, abvText.toDoubleOrNull() ?: 0.0)
                                        staged[idx] = item.copy(amountText = g.editableAmount(), unit = "g")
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

            if (staged.isNotEmpty()) {
                item(key = "context") {
                    Column(Modifier.animateItem().fillMaxWidth().padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("When", style = MaterialTheme.typography.labelLargeEmphasized)
                        FlowRowCompat(state.profile.quickOffsetsMinutes) { off ->
                            val shortcut = EntryTime.Relative(off)
                            SpringFilterChip(
                                selected = entryTime == shortcut,
                                onClick = { entryTime = shortcut },
                                label = { Text(if (off == 0) "Now" else "-${off}m") },
                            )
                        }
                        EntryTimeButton(entryTime) { entryTime = it }
                        if (staged.any { it.route == RouteOfAdministration.ORAL }) {
                            Text("Meal", style = MaterialTheme.typography.labelLargeEmphasized)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MealState.entries.forEach { m ->
                                    SpringFilterChip(meal == m, { meal = if (meal == m) null else m }, { Text(m.displayName) })
                                }
                            }
                        }
                        OutlinedTextField(tagsText, { tagsText = it }, Modifier.fillMaxWidth(), label = { Text("Tags (comma separated)") }, singleLine = true)

                        SpringButton(
                            enabled = pending.isEmpty() && staged.all { it.validAmount },
                            onClick = {
                                if (pending.isNotEmpty()) return@SpringButton
                                val entries = entriesForSave(staged, entryTime, System.currentTimeMillis(), tagsText, meal)
                                    ?: return@SpringButton
                                onCommit(entries)
                                dismiss()
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        ) {
                            Icon(Icons.Rounded.Check, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (staged.size == 1) "Save entry" else "Save ${staged.size} entries")
                        }
                    }
                }
            }
        }
    }
}
