package xyz.draumaz.tabletka.features.tools

import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.data.catalog.CatalogDatabase
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.*
import xyz.draumaz.tabletka.features.journal.FlowRowCompat
import java.util.UUID
import kotlin.math.pow

enum class ToolRoute(@StringRes val title: Int) {
    LIBRARY(R.string.tool_library),
    MY_MEDS(R.string.my_meds),
    INVENTORY(R.string.inventory),
    INTERACTIONS(R.string.tool_interactions),
    HALF_LIFE(R.string.half_life_calc),
    STEADY_STATE(R.string.steady_state),
    INJECTION_LEVELS(R.string.injection_levels),
    BENZO_EQ(R.string.benzo_eq),
    OPIOID_MME(R.string.opioid_mme),
    SOLUTION_MATH(R.string.solution_calc),
    PHARMA_TABLE(R.string.pharma_table),
    RECEPTOR_SEARCH(R.string.receptor_search),
    RECOVERY(R.string.recovery_guide),
    DRUG_CLASSES(R.string.drug_classes),
    EFFECT_GLOSSARY(R.string.effect_glossary),
}

@Composable
fun PageScope.ToolsScreen(
    state: JournalState,
    onOpenTool: (ToolRoute) -> Unit,
    onOpenBackup: () -> Unit,
) {
    Panels(
        first = {
            PageTitle(stringResource(R.string.tools))
            SectionTitle(stringResource(R.string.core_tools))
            Group(
                { ActionRow(stringResource(R.string.tool_library), stringResource(R.string.compounds_hint, state.summaries.size), Icons.AutoMirrored.Rounded.MenuBook, Tone.Primary) { onOpenTool(ToolRoute.LIBRARY) } },
                { ActionRow(stringResource(R.string.my_meds), stringResource(R.string.routines_hint, state.dailyItems.size), Icons.Rounded.Medication, Tone.Secondary) { onOpenTool(ToolRoute.MY_MEDS) } },
                { ActionRow(stringResource(R.string.inventory), stringResource(R.string.supplies_hint, state.inventoryStates.size), Icons.Rounded.Inventory2, Tone.Tertiary) { onOpenTool(ToolRoute.INVENTORY) } },
                { ActionRow(stringResource(R.string.checker), stringResource(R.string.checker_hint), Icons.Rounded.WarningAmber, Tone.Primary) { onOpenTool(ToolRoute.INTERACTIONS) } },
                { ActionRow(stringResource(R.string.backup_tools), stringResource(R.string.backup_tools_hint), Icons.Rounded.CloudDone, Tone.Secondary, onOpenBackup) },
            )
        },
        second = {
            SectionTitle(stringResource(R.string.calculators))
            val calcs = listOf(
                Triple(ToolRoute.HALF_LIFE, Icons.Rounded.Timer, Tone.Primary),
                Triple(ToolRoute.STEADY_STATE, Icons.AutoMirrored.Rounded.ShowChart, Tone.Secondary),
                Triple(ToolRoute.INJECTION_LEVELS, Icons.Rounded.Vaccines, Tone.Tertiary),
                Triple(ToolRoute.BENZO_EQ, Icons.Rounded.SwapHoriz, Tone.Primary),
                Triple(ToolRoute.OPIOID_MME, Icons.Rounded.Calculate, Tone.Secondary),
                Triple(ToolRoute.SOLUTION_MATH, Icons.Rounded.Science, Tone.Tertiary),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                calcs.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { (route, icon, tone) ->
                            ToolGridTile(stringResource(route.title), icon, tone, Modifier.weight(1f)) { onOpenTool(route) }
                        }
                    }
                }
            }
            SectionTitle(stringResource(R.string.reference))
            Group(
                { ActionRow(stringResource(R.string.pharma_table), stringResource(R.string.pharma_table_hint), Icons.Rounded.TableRows, Tone.Primary) { onOpenTool(ToolRoute.PHARMA_TABLE) } },
                { ActionRow(stringResource(R.string.receptor_target), stringResource(R.string.receptor_hint), Icons.Rounded.Hub, Tone.Secondary) { onOpenTool(ToolRoute.RECEPTOR_SEARCH) } },
                { ActionRow(stringResource(R.string.drug_classes), stringResource(R.string.drug_classes_hint), Icons.Rounded.Category, Tone.Tertiary) { onOpenTool(ToolRoute.DRUG_CLASSES) } },
                { ActionRow(stringResource(R.string.effect_glossary), stringResource(R.string.glossary_hint), Icons.Rounded.GlossaryPlaceholder(), Tone.Primary) { onOpenTool(ToolRoute.EFFECT_GLOSSARY) } },
                { ActionRow(stringResource(R.string.recovery_guide), stringResource(R.string.recovery_hint), Icons.Rounded.Spa, Tone.Secondary) { onOpenTool(ToolRoute.RECOVERY) } },
            )
        },
    )
}

private fun Icons.Rounded.GlossaryPlaceholder(): ImageVector = Icons.Rounded.AutoStories

@Composable
private fun ToolGridTile(title: String, icon: ImageVector, tone: Tone, modifier: Modifier, onClick: () -> Unit) {
    Surface(modifier.cardAction(onClick = onClick), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BadgeIcon(icon, tone)
            Text(title, style = MaterialTheme.typography.titleSmallEmphasized, maxLines = 2)
        }
    }
}

@Composable
fun ToolFrame(title: String, onBack: () -> Unit, trailing: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    LazyToolFrame(title, onBack, trailing) {
        item { Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content) }
    }
}

@Composable
private fun LazyToolFrame(
    title: String, onBack: () -> Unit, trailing: (@Composable () -> Unit)? = null,
    rows: LazyListScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
            contentPadding = pageContentPadding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SpringIconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmallEmphasized)
                    trailing?.invoke()
                }
            }
            rows()
        }
    }
}

@Composable
fun MyMedsScreen(
    state: JournalState,
    onSave: (DailyDoseItem) -> Unit,
    onDelete: (String) -> Unit,
    onCheckOff: (DailyDoseItem, Int) -> Unit,
    onBack: () -> Unit,
) {
    var editing by remember { mutableStateOf<DailyDoseItem?>(null) }
    var showAdd by remember { mutableStateOf(false) }

    ToolFrame(
        stringResource(R.string.my_meds), onBack,
        trailing = { SpringIconButton({ showAdd = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.add_med)) } },
    ) {
        if (state.dailyItems.isEmpty()) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Text(stringResource(R.string.no_meds), Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            val grouped = state.dailyItems.groupBy { it.routineName }
            grouped.forEach { (routine, list) ->
                SectionTitle(routineLabel(routine))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    list.forEachIndexed { idx, item ->
                        Surface(
                            Modifier.fillMaxWidth().cardAction { editing = item },
                            shape = groupShape(idx, list.size),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            OptionRow(
                                title = item.substance,
                                detail = "${item.amount.doseFormatted()} ${item.unit} · ${stringResource(item.frequency.labelRes)} · ${item.reminderTimesMinutes.joinToString { AdherenceEngine.formatMinutes(it) }}",
                                leading = { BadgeIcon(Icons.Rounded.Medication, Tone.Secondary) },
                                trailing = {
                                    SpringTextButton({ onCheckOff(item, item.reminderTimesMinutes.firstOrNull() ?: 480) }) { Text(stringResource(R.string.log_action)) }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAdd || editing != null) {
        val base = editing
        var name by remember { mutableStateOf(base?.substance.orEmpty()) }
        var amt by remember { mutableStateOf(base?.amount?.doseFormatted() ?: "10") }
        var unit by remember { mutableStateOf(base?.unit ?: "mg") }
        var routine by remember { mutableStateOf(base?.routineName ?: "Morning") }
        var freq by remember { mutableStateOf(base?.frequency ?: MedFrequency.DAILY) }
        var hour by remember { mutableStateOf(((base?.reminderTimesMinutes?.firstOrNull() ?: 480) / 60).toString()) }
        var min by remember { mutableStateOf(((base?.reminderTimesMinutes?.firstOrNull() ?: 480) % 60).toString().padStart(2, '0')) }
        var remind by remember { mutableStateOf(base?.remind ?: true) }
        var quiet by remember { mutableStateOf(base?.isQuiet ?: false) }
        var bgMed by remember { mutableStateOf(base?.isBackgroundMed ?: false) }

        DetailSheet(if (base == null) stringResource(R.string.add_schedule) else stringResource(R.string.edit_med, base.substance), { showAdd = false; editing = null }) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.substance)) }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(amt, { amt = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.amount)) }, singleLine = true)
                OutlinedTextField(unit, { unit = it }, Modifier.width(90.dp), label = { Text(stringResource(R.string.unit)) }, singleLine = true)
            }
            Text(stringResource(R.string.routine), style = MaterialTheme.typography.labelLargeEmphasized)
            FlowRowCompat(routinePresets.keys.toList()) { r ->
                SpringFilterChip(routine == r, { routine = r }, { Text(routineLabel(r)) })
            }
            Text(stringResource(R.string.frequency), style = MaterialTheme.typography.labelLargeEmphasized)
            FlowRowCompat(MedFrequency.entries) { f ->
                SpringFilterChip(freq == f, { freq = f }, { Text(stringResource(f.labelRes)) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(hour, { hour = it.filter { c -> c.isDigit() } }, Modifier.weight(1f), label = { Text(stringResource(R.string.med_hour)) }, singleLine = true)
                OutlinedTextField(min, { min = it.filter { c -> c.isDigit() } }, Modifier.weight(1f), label = { Text(stringResource(R.string.med_minute)) }, singleLine = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpringFilterChip(remind, { remind = !remind }, { Text(stringResource(R.string.remind)) })
                SpringFilterChip(quiet, { quiet = !quiet }, { Text(stringResource(R.string.quiet)) })
                SpringFilterChip(bgMed, { bgMed = !bgMed }, { Text(stringResource(R.string.background_med)) })
            }
            SpringButton(
                onClick = {
                    if (name.isBlank()) return@SpringButton
                    val slot = ((hour.toIntOrNull() ?: 8).coerceIn(0, 23) * 60) + (min.toIntOrNull() ?: 0).coerceIn(0, 59)
                    onSave(
                        DailyDoseItem(
                            id = base?.id ?: UUID.randomUUID().toString(),
                            substance = name.trim(),
                            amount = (amt.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            unit = DoseQuantity.normalizeUnit(unit),
                            routineName = routine,
                            frequency = freq,
                            reminderTimesMinutes = listOf(slot),
                            remind = remind,
                            isQuiet = quiet,
                            isBackgroundMed = bgMed,
                            startDateMs = base?.startDateMs ?: System.currentTimeMillis() - 86_400_000L,
                        )
                    )
                    showAdd = false; editing = null
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) { Text(stringResource(R.string.save_schedule)) }
            if (base != null) {
                SpringTextButton({ onDelete(base.id); editing = null }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
fun InventoryScreen(
    state: JournalState,
    onSaveItem: (InventoryItem) -> Unit,
    onAddEvent: (String, ManualStockEvent) -> Unit,
    onDeleteItem: (String) -> Unit,
    onBack: () -> Unit,
) {
    var showAdd by remember { mutableStateOf(false) }
    var restockFor by remember { mutableStateOf<InventoryItem?>(null) }

    ToolFrame(stringResource(R.string.inventory), onBack, trailing = { SpringIconButton({ showAdd = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.add_supply)) } }) {
        if (state.inventoryStates.isEmpty()) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Text(stringResource(R.string.no_supplies), Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            state.inventoryStates.forEach { st ->
                val color = when (st.status) {
                    StockStatus.OUT -> MaterialTheme.colorScheme.error
                    StockStatus.LOW -> MaterialTheme.colorScheme.tertiary
                    StockStatus.OK -> MaterialTheme.colorScheme.primary
                }
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(st.item.displayTitle, style = MaterialTheme.typography.titleMediumEmphasized)
                                Text(
                                    stringResource(when (st.status) {
                                        StockStatus.OK -> R.string.in_stock
                                        StockStatus.LOW -> R.string.stock_low
                                        StockStatus.OUT -> R.string.stock_out
                                    }) + st.estimatedDaysLeft?.let { " · " + stringResource(R.string.stock_left, it.toInt()) }.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = color,
                                )
                            }
                            Text(
                                "${st.currentQuantity.doseFormatted()} ${st.item.unit}",
                                style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                            )
                        }
                        LinearProgressIndicator(
                            progress = { st.fillFraction.toFloat() },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                            color = color,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SpringTextButton({ restockFor = st.item }) { Text(stringResource(R.string.restock_adjust)) }
                            Spacer(Modifier.weight(1f))
                            SpringTextButton({ onDeleteItem(st.item.id) }) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var qty by remember { mutableStateOf("30") }
        var unit by remember { mutableStateOf("tabs") }
        var strength by remember { mutableStateOf("") }
        var lowAt by remember { mutableStateOf("5") }
        DetailSheet(stringResource(R.string.track_supply), { showAdd = false }) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.substance)) }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(qty, { qty = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.starting_amount)) }, singleLine = true)
                OutlinedTextField(unit, { unit = it }, Modifier.width(100.dp), label = { Text(stringResource(R.string.unit)) }, singleLine = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(strength, { strength = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.per_unit_mg)) }, singleLine = true)
                OutlinedTextField(lowAt, { lowAt = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.low_alert)) }, singleLine = true)
            }
            SpringButton(
                onClick = {
                    val startQty = qty.toDoubleOrNull() ?: return@SpringButton
                    if (name.isBlank()) return@SpringButton
                    val now = System.currentTimeMillis()
                    onSaveItem(
                        InventoryItem(
                            substance = name.trim(),
                            unit = DoseQuantity.normalizeUnit(unit),
                            trackingStartMs = now - 60_000L,
                            baselineQuantity = startQty,
                            lowStockThreshold = lowAt.toDoubleOrNull(),
                            unitStrengthMg = strength.toDoubleOrNull(),
                            restocks = listOf(ManualStockEvent(kind = StockEventKind.INITIAL, amount = startQty, dateMs = now, setsBaseline = true)),
                        )
                    )
                    showAdd = false
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) { Text(stringResource(R.string.save_supply)) }
        }
    }

    restockFor?.let { item ->
        var amt by remember { mutableStateOf("30") }
        var kind by remember { mutableStateOf(StockEventKind.RESTOCK) }
        DetailSheet(stringResource(R.string.update_supply, item.displayTitle), { restockFor = null }) {
            ChoiceStrip(listOf(StockEventKind.RESTOCK, StockEventKind.ADJUSTMENT), kind, { stringResource(it.labelRes) }) { kind = it }
            OutlinedTextField(amt, { amt = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.supply_amount, item.unit)) }, singleLine = true)
            SpringButton(
                onClick = {
                    val v = amt.toDoubleOrNull() ?: return@SpringButton
                    onAddEvent(item.id, ManualStockEvent(kind = kind, amount = v, dateMs = System.currentTimeMillis()))
                    restockFor = null
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) { Text(stringResource(R.string.apply)) }
        }
    }
}

@Composable
fun InteractionCheckerScreen(
    state: JournalState,
    catalog: CatalogDatabase,
    categoryFor: (String) -> SubstanceCategory,
    onBack: () -> Unit,
) {
    val selected = remember {
        mutableStateListOf<String>().apply {
            state.activeNow.forEach { if (it.substance !in this) add(it.substance) }
        }
    }
    var query by remember { mutableStateOf("") }
    val finishTyping = rememberFinishTyping()
    val term = query.trim()
    val matches by produceState("" to emptyList<SubstanceSummary>(), term, state.summaries) {
        value = term to if (term.isEmpty()) emptyList() else withContext(Dispatchers.Default) {
            SearchEngine.search(term, state.summaries, limit = 8)
        }
    }
    val findings = remember(selected.toList()) {
        InteractionEngine.evaluatePairs(
            substances = selected.map { it to categoryFor(it) },
            db = catalog.interactionDb,
            concurrent = true,
            includeMild = true,
        )
    }

    ToolFrame(stringResource(R.string.checker), onBack) {
        Column {
            ItemSearchField(query, { query = it }, stringResource(R.string.add_substance))
            val hits = matches.second.takeIf { term.isNotEmpty() && it.isNotEmpty() }
            AnimatedSection(hits, "comparison suggestions") { suggestions ->
                Box(Modifier.inactiveIf(matches.first != term).padding(top = 12.dp)) {
                    FlowRowCompat(suggestions) { s ->
                        SpringSuggestionChip(onClick = {
                            finishTyping()
                            if (s.canonicalName !in selected) selected.add(s.canonicalName)
                            query = ""
                        }, label = { Text(s.displayName) })
                    }
                }
            }
        }
        val quick = listOf("Alcohol", "Alprazolam", "MDMA", "Sertraline", "Phenelzine", "Oxycodone", "Tramadol", "Caffeine", "Cocaine", "LSD", "Lithium")
        // Keep searched and active substances removable even when they aren't shortcuts.
        Box(Modifier.animateContentSize(spring(1f, 500f))) {
            FlowRowCompat(quick + selected.filterNot { it in quick }) { name ->
                SpringFilterChip(name in selected, {
                    finishTyping()
                    if (name in selected) selected.remove(name) else selected.add(name)
                }, { Text(name) })
            }
        }
        AnimatedSection(findings.takeIf { selected.size >= 2 }, "comparison results") { results ->
            InteractionResults(results)
        }
    }
}

@Composable
private fun InteractionResults(results: List<InteractionFinding>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(stringResource(R.string.results_count, results.size))
        if (results.isEmpty()) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(stringResource(R.string.no_interactions), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            results.forEach { f ->
                val bg = when (f.severity) {
                    InteractionSeverity.DANGEROUS -> MaterialTheme.colorScheme.errorContainer
                    InteractionSeverity.UNSAFE -> MaterialTheme.colorScheme.tertiaryContainer
                    InteractionSeverity.CAUTION -> MaterialTheme.colorScheme.secondaryContainer
                }
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = bg) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${stringResource(f.severity.labelRes)} · ${f.substanceA} + ${f.substanceB}", style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(f.summary, style = MaterialTheme.typography.bodySmall)
                        f.pathway?.let { Text(stringResource(R.string.pathway, it), style = MaterialTheme.typography.labelSmall) }
                        f.metabolite?.let { Text(stringResource(R.string.metabolite_formed, it), style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
        }
    }
}

@Composable
fun HalfLifeCalculatorScreen(onBack: () -> Unit) {
    var doseText by remember { mutableStateOf("100") }
    var hlHoursText by remember { mutableStateOf("5") }
    val dose = doseText.toDoubleOrNull()?.coerceAtLeast(0.1) ?: 100.0
    val hlH = hlHoursText.toDoubleOrNull()?.coerceAtLeast(0.1) ?: 5.0
    val ke = PkModel.LN2 / (hlH * 60.0)
    val remaining = stringResource(R.string.remaining)
    val curve = remember(dose, hlH, remaining) {
        val totalMin = hlH * 60.0 * 6.0
        val pts = List(60) { i ->
            val t = totalMin * i / 59.0
            (t * 60_000.0).toLong() to PkModel.fractionInBody(t, ke, 4.0 * ke)
        }
        ChartSeries(remaining, Color(0xFF9575CD), pts)
    }

    ToolFrame(stringResource(R.string.half_life_calc), onBack) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(doseText, { doseText = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.dose_mg)) }, singleLine = true)
            OutlinedTextField(hlHoursText, { hlHoursText = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.half_life_hours)) }, singleLine = true)
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MultiCurveChart(listOf(curve), Modifier.fillMaxWidth().height(150.dp))
                listOf(1, 2, 3, 5).forEach { n ->
                    val rem = dose * 0.5.pow(n.toDouble())
                    Text(
                        stringResource(R.string.decay_after, n, (hlH * n).doseFormatted(), rem.doseFormatted()),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    )
                }
            }
        }
    }
}

@Composable
fun SteadyStateCalculatorScreen(onBack: () -> Unit) {
    var doseText by remember { mutableStateOf("20") }
    var intervalText by remember { mutableStateOf("12") }
    var hlText by remember { mutableStateOf("11") }
    val res = remember(doseText, intervalText, hlText) {
        BodyLevelsEngine.projectSteadyState(
            doseText.toDoubleOrNull() ?: 20.0,
            intervalText.toDoubleOrNull() ?: 12.0,
            hlText.toDoubleOrNull() ?: 11.0,
        )
    }
    val maxY = res.peakMg.coerceAtLeast(1.0)
    val series = ChartSeries(stringResource(R.string.body_load), Color(0xFF4FC3F7), res.points.map { (it.first * 3_600_000.0).toLong() to (it.second / maxY) })

    ToolFrame(stringResource(R.string.steady_state), onBack) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(doseText, { doseText = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.dose_mg)) }, singleLine = true)
            OutlinedTextField(intervalText, { intervalText = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.interval_h)) }, singleLine = true)
            OutlinedTextField(hlText, { hlText = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.half_life_short)) }, singleLine = true)
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MultiCurveChart(listOf(series), Modifier.fillMaxWidth().height(160.dp))
                Text(stringResource(R.string.peak_trough, res.peakMg.doseFormatted(), res.troughMg.doseFormatted()), style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"))
                Text(stringResource(R.string.accumulation, res.accumulationRatio, res.hoursToSteadyState.doseFormatted()), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun InjectionLevelsCalculatorScreen(esters: List<EsterPkProfile>, onBack: () -> Unit) {
    if (esters.isEmpty()) return
    var selected by remember { mutableStateOf(esters.first()) }
    var doseText by remember { mutableStateOf("4") }
    var intervalText by remember { mutableStateOf(selected.typicalIntervalDays.toString()) }
    val doseMg = doseText.toDoubleOrNull()?.coerceAtLeast(0.1) ?: 4.0
    val intervalDays = intervalText.toIntOrNull()?.coerceIn(1, 120) ?: 7

    val series = remember(selected, doseMg, intervalDays) {
        val inj = List(6) { k -> Triple(k * intervalDays * 86_400_000L, doseMg, selected) }
        val totalMs = 6 * intervalDays * 86_400_000L
        val raw = List(72) { i ->
            val t = (totalMs * i) / 71L
            t to PkModel.depotCourseConcentration(t, inj)
        }
        val peak = raw.maxOfOrNull { it.second }?.coerceAtLeast(1.0) ?: 1.0
        Triple(ChartSeries(selected.name, Color(0xFFBA68C8), raw.map { it.first to (it.second / peak) }), peak, raw.last().second)
    }

    ToolFrame(stringResource(R.string.injection_levels), onBack) {
        FlowRowCompat(esters) { e ->
            SpringFilterChip(selected.id == e.id, { selected = e; intervalText = e.typicalIntervalDays.toString() }, { Text(e.name) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(doseText, { doseText = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.dose_mg)) }, singleLine = true)
            OutlinedTextField(intervalText, { intervalText = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.interval_days)) }, singleLine = true)
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MultiCurveChart(listOf(series.first), Modifier.fillMaxWidth().height(160.dp))
                Text(
                    stringResource(R.string.injection_peaks, series.second.doseFormatted(), series.third.doseFormatted(), selected.canonicalUnit),
                    style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"),
                )
                Text(stringResource(R.string.source_estimate, selected.source), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun BenzoEquivalenceScreen(entries: List<BenzoEquivalent>, onBack: () -> Unit) {
    var selected by remember { mutableStateOf(entries.firstOrNull { it.name == "Alprazolam" } ?: entries.firstOrNull()) }
    var amountText by remember { mutableStateOf("1") }
    val amt = amountText.toDoubleOrNull() ?: 1.0

    ToolFrame(stringResource(R.string.benzo_eq), onBack) {
        if (selected != null) {
            val eq = EquivalenceEngine.toDiazepamMg(amt, selected!!)
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.eq_mg, amt.doseFormatted(), selected!!.name), style = MaterialTheme.typography.titleMediumEmphasized)
                    Text(stringResource(R.string.eq_diazepam, eq.doseFormatted()), style = MaterialTheme.typography.displaySmallEmphasized.copy(fontFeatureSettings = "tnum"))
                    Text(selected!!.source, style = MaterialTheme.typography.bodySmall)
                }
            }
            OutlinedTextField(amountText, { amountText = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.dose_mg)) }, singleLine = true)
        }
        entries.forEachIndexed { idx, e ->
            Surface(Modifier.fillMaxWidth().cardAction { selected = e }, shape = groupShape(idx, entries.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name, style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(stringResource(R.string.eq_metabolites, e.halfLifeHours ?: "—", e.activeMetabolites ?: "—"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(stringResource(R.string.eq_range, e.rangeText ?: e.equivDoseMg.doseFormatted()), style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
fun OpioidMmeScreen(entries: List<OpioidMmeEntry>, onBack: () -> Unit) {
    var selected by remember { mutableStateOf(entries.firstOrNull { it.name == "Oxycodone" } ?: entries.firstOrNull()) }
    var amountText by remember { mutableStateOf("10") }
    val amt = amountText.toDoubleOrNull() ?: 10.0

    ToolFrame(stringResource(R.string.mme_cdc), onBack) {
        if (selected != null) {
            val res = EquivalenceEngine.toOralMme(amt, selected!!)
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = if (res is EquivalenceEngine.OpioidConversion.Linear) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.eq_mg, amt.doseFormatted(), selected!!.name), style = MaterialTheme.typography.titleMediumEmphasized)
                    when (res) {
                        is EquivalenceEngine.OpioidConversion.Linear -> {
                            Text("≈ ${res.mme.doseFormatted()} MME", style = MaterialTheme.typography.displaySmallEmphasized.copy(fontFeatureSettings = "tnum"))
                            Text(stringResource(R.string.eq_factor, res.factor, selected!!.note), style = MaterialTheme.typography.bodySmall)
                        }
                        is EquivalenceEngine.OpioidConversion.Refused -> {
                            Text(stringResource(R.string.no_linear), style = MaterialTheme.typography.headlineSmallEmphasized)
                            Text(res.reason, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            OutlinedTextField(amountText, { amountText = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.oral_mg)) }, singleLine = true)
        }
        entries.forEachIndexed { idx, e ->
            Surface(Modifier.fillMaxWidth().cardAction { selected = e }, shape = groupShape(idx, entries.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name, style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(e.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    Text(e.mmePerMg?.let { "${it}×" } ?: stringResource(when (e.convertibility) {
                        OpioidConvertibility.LINEAR -> R.string.eq_linear
                        OpioidConvertibility.NONLINEAR -> R.string.eq_nonlinear
                        OpioidConvertibility.TRANSDERMAL -> R.string.eq_transdermal
                        OpioidConvertibility.EXCLUDED -> R.string.eq_excluded
                    }), style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"))
                }
            }
        }
    }
}

@Composable
fun SolutionMathScreen(onBack: () -> Unit) {
    var powderMg by remember { mutableStateOf("100") }
    var solventMl by remember { mutableStateOf("50") }
    var desiredMg by remember { mutableStateOf("2") }
    val p = powderMg.toDoubleOrNull() ?: 0.0
    val s = solventMl.toDoubleOrNull() ?: 0.0
    val d = desiredMg.toDoubleOrNull() ?: 0.0
    val conc = SolutionMath.concentrationMgPerMl(p, s)
    val vol = SolutionMath.doseVolumeMl(d, conc)
    val count = SolutionMath.totalDosesInSolution(p, d)

    ToolFrame(stringResource(R.string.solution_calc), onBack) {
        OutlinedTextField(powderMg, { powderMg = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.mass_mg)) }, singleLine = true)
        OutlinedTextField(solventMl, { solventMl = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.solvent_ml)) }, singleLine = true)
        OutlinedTextField(desiredMg, { desiredMg = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.desired_mg)) }, singleLine = true)
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.concentration, conc.doseFormatted()), style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"))
                Text(stringResource(R.string.solution_draw, vol.doseFormatted()), style = MaterialTheme.typography.displaySmallEmphasized.copy(fontFeatureSettings = "tnum"))
                Text(stringResource(R.string.solution_total, count.doseFormatted()), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"))
            }
        }
    }
}

@Composable
fun PharmaTableScreen(summaries: List<SubstanceSummary>, onOpenSubstance: (String) -> Unit, onBack: () -> Unit) {
    val withHl = remember(summaries) { summaries.filter { it.halfLifeMinutes != null }.sortedBy { it.halfLifeMinutes } }
    LazyToolFrame(stringResource(R.string.pharma_table), onBack) {
        item {
            Text(stringResource(R.string.sorted_by_hl, withHl.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        itemsIndexed(withHl, key = { _, s -> "${s.id}_${s.normName}" }) { idx, s ->
            Surface(Modifier.fillMaxWidth().cardAction { onOpenSubstance(s.canonicalName) }, shape = groupShape(idx, withHl.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.displayName, style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(stringResource(s.category.labelRes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("t½ ${formatDurationShort(s.halfLifeMinutes!!)}", style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
fun ReceptorSearchScreen(catalog: CatalogDatabase, onOpenSubstance: (String) -> Unit, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("5-HT2A") }
    val finishTyping = rememberFinishTyping()
    val targets by produceState(emptyList<String>(), catalog) {
        value = withContext(Dispatchers.IO) { catalog.availableTargets() }
    }
    // A new query must not leave tappable results from the previous one on screen.
    val term = query
    val hits by key(catalog, term) {
        produceState(emptyList<Triple<SubstanceSummary, ReceptorBinding, Double>>()) {
            value = withContext(Dispatchers.IO) { catalog.searchByTarget(term) }
        }
    }
    LazyToolFrame(stringResource(R.string.receptor_target), onBack) {
        item {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.target_hint)) }, singleLine = true)
        }
        item {
            FlowRowCompat(targets.take(14)) { t ->
                SpringFilterChip(query.equals(t, true), { finishTyping(); query = t }, { Text(t) })
            }
        }
        itemsIndexed(hits) { idx, (s, b, _) ->
            Surface(Modifier.fillMaxWidth().cardAction { finishTyping(); onOpenSubstance(s.canonicalName) }, shape = groupShape(idx, hits.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.displayName, style = MaterialTheme.typography.titleSmallEmphasized)
                        Text("${b.target} · ${b.action ?: b.kind}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${b.kind} ${b.valueNm.doseFormatted()} nM", style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
fun DrugClassesScreen(classes: List<DrugClassGuide>, onBack: () -> Unit) {
    LazyToolFrame(stringResource(R.string.drug_classes), onBack) {
        items(classes, key = { it.slug }) { c ->
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleMediumEmphasized)
                    Text(c.mechanism, style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.class_pk, c.pkSummary), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.class_cautions, c.cautions), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
fun EffectGlossaryScreen(effects: List<EffectConcept>, onBack: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(effects, query) {
        if (query.isBlank()) effects else effects.filter { it.name.contains(query, true) || it.domain.contains(query, true) || it.summary.contains(query, true) }
    }
    LazyToolFrame(stringResource(R.string.effect_glossary), onBack) {
        item {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.filter_effects)) }, singleLine = true)
        }
        itemsIndexed(filtered, key = { _, e -> e.id }) { idx, e ->
            Surface(Modifier.fillMaxWidth(), shape = groupShape(idx, filtered.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text(e.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(e.domain, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(e.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun RecoveryGuideScreen(classes: List<DrugClassGuide>, onBack: () -> Unit) {
    LazyToolFrame(stringResource(R.string.recovery_guide), onBack) {
        item {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    stringResource(R.string.recovery_water),
                    Modifier.padding(14.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        items(classes, key = { it.slug }) { c ->
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleSmallEmphasized)
                    Text(c.recovery, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
