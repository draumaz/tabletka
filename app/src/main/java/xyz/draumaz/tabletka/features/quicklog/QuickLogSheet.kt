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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.*
import xyz.draumaz.tabletka.features.journal.FlowRowCompat
import xyz.draumaz.tabletka.features.journal.MealChips
import xyz.draumaz.tabletka.features.journal.sessionClock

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

    // The journal already shows active alerts. Compare the draft once it has an item.
    val warnings = if (staged.isEmpty()) emptyList() else remember(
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

    QuickLogFrame(dismiss) {
        val finishTyping = rememberFinishTyping()
        val searchSource = remember { MutableInteractionSource() }
        val focused by searchSource.collectIsFocusedAsState()
        fun pick(name: String) {
            finishTyping()
            pending.add(Pick(name))
            query = ""
        }

        val term = query.trim()
        val results = if (term.isEmpty()) null else rememberQuickMatches(
            term, state.summaries, state.profile.libraryMode, combinationProducts, state.dailyItems,
        )
        val showRecent = results == null && next == null && (staged.isEmpty() || focused) && state.doses.isNotEmpty()
        val recentTime = if (showRecent) sessionClock(Long.MAX_VALUE, emptyList()) else null
        val recent = remember(state.doses, recentTime) {
            recentTime?.let { recentDoses(state.doses, it) }.orEmpty()
        }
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
            item(key = "search") {
                Column(
                    Modifier.padding(bottom = if (results != null) 9.dp else 0.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.log_dose), Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineMediumEmphasized)
                    ItemSearchField(query, { query = it }, source = searchSource)
                }
            }
            if (results != null) {
                matchRows(
                    results, term, onSubstance = ::pick,
                    onCombination = { finishTyping(); stageCombination(it) },
                    onRoutine = { finishTyping(); stageRoutine(it); query = "" },
                    onCustom = { finishTyping(); onCreateCustom(it) },
                )
            } else if (recentTime != null) {
                recentRows(recent, recentTime) { dose ->
                    finishTyping()
                    staged.add(dose.asNewDraft())
                    query = ""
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
                                pluralStringResource(R.plurals.interactions, warnings.size, warnings.size),
                                style = MaterialTheme.typography.titleSmallEmphasized,
                            )
                            warnings.take(3).forEach { f ->
                                Text("• ${stringResource(f.severity.labelRes)}: ${f.substanceA} + ${f.substanceB} — ${f.summary.take(90)}", style = MaterialTheme.typography.bodySmall)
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
                                Text(
                                    quickLogTitle(
                                        item.substance, item.displayName, item.productName, item.isomer, item.releaseForm, item.saltForm,
                                    ),
                                    style = MaterialTheme.typography.titleMediumEmphasized,
                                )
                                if (ladder != null) {
                                    Crossfade(level, animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(), label = "dose level") {
                                        Text(
                                            if (it != null) "${stringResource(it.labelRes)} · ${ladder.sourceSlug}" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            minLines = 1,
                                        )
                                    }
                                }
                            }
                            SpringIconButton({ staged.removeAt(idx) }) { Icon(Icons.Rounded.Close, stringResource(R.string.remove)) }
                        }

                        // Stepper row
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SpringIconButton(
                                enabled = !item.isUnknown && item.validAmount,
                                onClick = { staged[idx] = item.stepped(increase = false) },
                                modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                            ) { Icon(Icons.Rounded.Remove, stringResource(R.string.decrease)) }
                            OutlinedTextField(
                                value = if (item.isUnknown) "" else item.amountText,
                                onValueChange = { staged[idx] = item.copy(amountText = it) },
                                isError = !item.validAmount,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                enabled = !item.isUnknown,
                                singleLine = true,
                                label = { Text(stringResource(R.string.dose_unit, item.unit)) },
                                modifier = Modifier.weight(1f),
                            )
                            SpringIconButton(
                                enabled = !item.isUnknown && item.validAmount,
                                onClick = { staged[idx] = item.stepped(increase = true) },
                                modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                            ) { Icon(Icons.Rounded.Add, stringResource(R.string.increase)) }
                        }

                        // Keep an imported unit or route available even after trying another choice.
                        val units = remember(item.id) {
                            listOf("µg", "mg", "g", "mL", "tabs", "caps", "puffs", "drinks", item.unit).distinct()
                        }
                        FlowRowCompat(units) { u ->
                            SpringFilterChip(item.unit == u, { staged[idx] = item.copy(unit = u) }, { Text(u) })
                        }

                        val routes = remember(item.id) {
                            listOf(
                                RouteOfAdministration.ORAL, RouteOfAdministration.SUBLINGUAL,
                                RouteOfAdministration.INSUFFLATION, RouteOfAdministration.INHALATION,
                                RouteOfAdministration.INTRAMUSCULAR, RouteOfAdministration.SUBCUTANEOUS, item.route,
                            ).distinct()
                        }
                        FlowRowCompat(routes) { r ->
                            SpringFilterChip(item.route == r, { staged[idx] = item.copy(route = r) }, { Text(stringResource(r.labelRes)) })
                        }

                        // Modifiers
                        FlowRowCompat(listOf("approx", "unknown", "volume")) { tag ->
                            when (tag) {
                                "approx" -> SpringFilterChip(item.isApproximate, { staged[idx] = item.copy(isApproximate = !item.isApproximate) }, { Text(stringResource(R.string.approx)) })
                                "unknown" -> SpringFilterChip(item.isUnknown, { staged[idx] = item.copy(isUnknown = !item.isUnknown) }, { Text(stringResource(R.string.unknown)) })
                                "volume" -> if (item.substance.equals("Alcohol", true)) {
                                    SpringFilterChip(showVolumeCalc, { showVolumeCalc = !showVolumeCalc }, { Text(stringResource(R.string.abv_ml)) })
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
                                    OutlinedTextField(abvText, { abvText = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.abv)) }, singleLine = true)
                                    SpringTextButton({
                                        val g = DoseQuantity.ethanolGrams(volMlText.toDoubleOrNull() ?: 0.0, abvText.toDoubleOrNull() ?: 0.0)
                                        staged[idx] = item.copy(amountText = g.editableAmount(), unit = "g")
                                    }) { Text(stringResource(R.string.apply)) }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = item.notes,
                            onValueChange = { staged[idx] = item.copy(notes = it) },
                            label = { Text(stringResource(R.string.note_optional)) },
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
                        Text(stringResource(R.string.when_entry), style = MaterialTheme.typography.labelLargeEmphasized)
                        FlowRowCompat(state.profile.quickOffsetsMinutes) { off ->
                            val shortcut = EntryTime.Relative(off)
                            SpringFilterChip(
                                selected = entryTime == shortcut,
                                onClick = { entryTime = shortcut },
                                label = { Text(if (off == 0) stringResource(R.string.now) else stringResource(R.string.less_minutes, off)) },
                            )
                        }
                        EntryTimeButton(entryTime) { entryTime = it }
                        if (staged.any { it.route == RouteOfAdministration.ORAL }) {
                            Text(stringResource(R.string.meal), style = MaterialTheme.typography.labelLargeEmphasized)
                            MealChips(meal) { meal = it }
                        }
                        OutlinedTextField(tagsText, { tagsText = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.tags_hint)) }, singleLine = true)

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
                            Text(if (staged.size == 1) stringResource(R.string.save_entry) else pluralStringResource(R.plurals.save_entries, staged.size, staged.size))
                        }
                    }
                }
            }
        }
    }
}

/** Speed up the sheet's travel without changing the editor, scrim or dismissal. */
@Composable
private fun QuickLogFrame(dismiss: () -> Unit, content: @Composable () -> Unit) {
    val motion = MaterialTheme.motionScheme
    val sheetMotion = remember(motion) {
        object : MotionScheme by motion {
            override fun <T> defaultSpatialSpec() = spring<T>(dampingRatio = 0.8f, stiffness = 520f)
        }
    }
    MaterialTheme(motionScheme = sheetMotion) {
        SheetFrame(dismiss) {
            MaterialTheme(motionScheme = motion, content = content)
        }
    }
}
