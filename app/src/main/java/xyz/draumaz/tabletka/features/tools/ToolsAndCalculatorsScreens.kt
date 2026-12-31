package xyz.draumaz.tabletka.features.tools

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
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

enum class ToolRoute(val title: String) {
    LIBRARY("Substance library"),
    MY_MEDS("My meds"),
    INVENTORY("Inventory"),
    INTERACTIONS("Interactions"),
    HALF_LIFE("Half-life calculator"),
    STEADY_STATE("Steady state"),
    INJECTION_LEVELS("Injection levels"),
    BENZO_EQ("Diazepam equivalence"),
    OPIOID_MME("Opioid MME"),
    SOLUTION_MATH("Solution calculator"),
    PHARMA_TABLE("Pharmacology table"),
    RECEPTOR_SEARCH("Receptor search"),
    RECOVERY("Recovery guide"),
    DRUG_CLASSES("Drug classes"),
    EFFECT_GLOSSARY("Effect glossary"),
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
            SectionTitle("Core")
            Group(
                { ActionRow("Substance library", "${state.summaries.size} compounds & provenance", Icons.AutoMirrored.Rounded.MenuBook, Tone.Primary) { onOpenTool(ToolRoute.LIBRARY) } },
                { ActionRow("My meds", "${state.dailyItems.size} scheduled routines", Icons.Rounded.Medication, Tone.Secondary) { onOpenTool(ToolRoute.MY_MEDS) } },
                { ActionRow("Inventory", "${state.inventoryStates.size} tracked supplies", Icons.Rounded.Inventory2, Tone.Tertiary) { onOpenTool(ToolRoute.INVENTORY) } },
                { ActionRow("Interaction checker", "PD rules, CYP enzymes & overrides", Icons.Rounded.WarningAmber, Tone.Primary) { onOpenTool(ToolRoute.INTERACTIONS) } },
                { ActionRow("Backup & cleanup", "Encrypted backups, imports & tools", Icons.Rounded.CloudDone, Tone.Secondary, onOpenBackup) },
            )
        },
        second = {
            SectionTitle("Calculators")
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
                            ToolGridTile(route.title, icon, tone, Modifier.weight(1f)) { onOpenTool(route) }
                        }
                    }
                }
            }
            SectionTitle("Reference")
            Group(
                { ActionRow("Pharmacology table", "Sort half-lives across substances", Icons.Rounded.TableRows, Tone.Primary) { onOpenTool(ToolRoute.PHARMA_TABLE) } },
                { ActionRow("Receptor target search", "Filter by 5-HT2A, DAT, MOR, GABA-A…", Icons.Rounded.Hub, Tone.Secondary) { onOpenTool(ToolRoute.RECEPTOR_SEARCH) } },
                { ActionRow("Drug classes", "Mechanism & PK summaries", Icons.Rounded.Category, Tone.Tertiary) { onOpenTool(ToolRoute.DRUG_CLASSES) } },
                { ActionRow("Effect glossary", "Structured subjective effect concepts", Icons.Rounded.GlossaryPlaceholder(), Tone.Primary) { onOpenTool(ToolRoute.EFFECT_GLOSSARY) } },
                { ActionRow("Recovery guide", "Bounded hydration, rest & sleep tips", Icons.Rounded.Spa, Tone.Secondary) { onOpenTool(ToolRoute.RECOVERY) } },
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
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = NavClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SpringIconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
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
        "My meds", onBack,
        trailing = { SpringIconButton({ showAdd = true }) { Icon(Icons.Rounded.Add, "Add med") } },
    ) {
        if (state.dailyItems.isEmpty()) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Text("No scheduled medications or supplements yet. Tap + to create a routine.", Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            val grouped = state.dailyItems.groupBy { it.routineName }
            grouped.forEach { (routine, list) ->
                SectionTitle(routine)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    list.forEachIndexed { idx, item ->
                        Surface(
                            Modifier.fillMaxWidth().cardAction { editing = item },
                            shape = groupShape(idx, list.size),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            OptionRow(
                                title = item.substance,
                                detail = "${item.amount.doseFormatted()} ${item.unit} · ${item.frequency.label} · ${item.reminderTimesMinutes.joinToString { AdherenceEngine.formatMinutes(it) }}",
                                leading = { BadgeIcon(Icons.Rounded.Medication, Tone.Secondary) },
                                trailing = {
                                    SpringTextButton({ onCheckOff(item, item.reminderTimesMinutes.firstOrNull() ?: 480) }) { Text("Log") }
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

        DetailSheet(if (base == null) "Add scheduled med" else "Edit ${base.substance}", { showAdd = false; editing = null }) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Substance") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(amt, { amt = it }, Modifier.weight(1f), label = { Text("Amount") }, singleLine = true)
                OutlinedTextField(unit, { unit = it }, Modifier.width(90.dp), label = { Text("Unit") }, singleLine = true)
            }
            Text("Routine", style = MaterialTheme.typography.labelLargeEmphasized)
            FlowRowCompat(listOf("Morning", "Afternoon", "Evening", "Night", "Anytime")) { r ->
                SpringFilterChip(routine == r, { routine = r }, { Text(r) })
            }
            Text("Frequency", style = MaterialTheme.typography.labelLargeEmphasized)
            FlowRowCompat(MedFrequency.entries) { f ->
                SpringFilterChip(freq == f, { freq = f }, { Text(f.label) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(hour, { hour = it.filter { c -> c.isDigit() } }, Modifier.weight(1f), label = { Text("Hour (0-23)") }, singleLine = true)
                OutlinedTextField(min, { min = it.filter { c -> c.isDigit() } }, Modifier.weight(1f), label = { Text("Minute") }, singleLine = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpringFilterChip(remind, { remind = !remind }, { Text("Remind") })
                SpringFilterChip(quiet, { quiet = !quiet }, { Text("Quiet") })
                SpringFilterChip(bgMed, { bgMed = !bgMed }, { Text("Background") })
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
            ) { Text("Save schedule") }
            if (base != null) {
                SpringTextButton({ onDelete(base.id); editing = null }, modifier = Modifier.fillMaxWidth()) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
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

    ToolFrame("Inventory", onBack, trailing = { SpringIconButton({ showAdd = true }) { Icon(Icons.Rounded.Add, "Add supply") } }) {
        if (state.inventoryStates.isEmpty()) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Text("No supplies tracked yet. Add an item to count down automatically from logged doses.", Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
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
                                    "${st.status.label}${st.estimatedDaysLeft?.let { " · ~${it.toInt()}d left" } ?: ""}",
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
                            SpringTextButton({ restockFor = st.item }) { Text("Restock / adjust") }
                            Spacer(Modifier.weight(1f))
                            SpringTextButton({ onDeleteItem(st.item.id) }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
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
        DetailSheet("Track supply", { showAdd = false }) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Substance") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(qty, { qty = it }, Modifier.weight(1f), label = { Text("Starting amount") }, singleLine = true)
                OutlinedTextField(unit, { unit = it }, Modifier.width(100.dp), label = { Text("Unit") }, singleLine = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(strength, { strength = it }, Modifier.weight(1f), label = { Text("mg per unit (opt.)") }, singleLine = true)
                OutlinedTextField(lowAt, { lowAt = it }, Modifier.weight(1f), label = { Text("Low alert at") }, singleLine = true)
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
            ) { Text("Save supply") }
        }
    }

    restockFor?.let { item ->
        var amt by remember { mutableStateOf("30") }
        var kind by remember { mutableStateOf(StockEventKind.RESTOCK) }
        DetailSheet("Update ${item.displayTitle}", { restockFor = null }) {
            ChoiceStrip(listOf(StockEventKind.RESTOCK, StockEventKind.ADJUSTMENT), kind, { it.label }) { kind = it }
            OutlinedTextField(amt, { amt = it }, Modifier.fillMaxWidth(), label = { Text("Amount (${item.unit})") }, singleLine = true)
            SpringButton(
                onClick = {
                    val v = amt.toDoubleOrNull() ?: return@SpringButton
                    onAddEvent(item.id, ManualStockEvent(kind = kind, amount = v, dateMs = System.currentTimeMillis()))
                    restockFor = null
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) { Text("Apply") }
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

    ToolFrame("Interaction checker", onBack) {
        Column {
            ItemSearchField(query, { query = it }, "Add a substance")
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
        SectionTitle("Results (${results.size})")
        if (results.isEmpty()) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text("No documented class-pair, override, or CYP interactions found between the selected items. Always verify with a pharmacist or prescriber.", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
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
                        Text("${f.severity.label} · ${f.substanceA} + ${f.substanceB}", style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(f.summary, style = MaterialTheme.typography.bodySmall)
                        f.pathway?.let { Text("Pathway: $it", style = MaterialTheme.typography.labelSmall) }
                        f.metabolite?.let { Text("Active metabolite formed: $it", style = MaterialTheme.typography.labelSmall) }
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
    val curve = remember(dose, hlH) {
        val totalMin = hlH * 60.0 * 6.0
        val pts = List(60) { i ->
            val t = totalMin * i / 59.0
            (t * 60_000.0).toLong() to PkModel.fractionInBody(t, ke, 4.0 * ke)
        }
        ChartSeries("Remaining", Color(0xFF9575CD), pts)
    }

    ToolFrame("Half-life calculator", onBack) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(doseText, { doseText = it }, Modifier.weight(1f), label = { Text("Dose (mg)") }, singleLine = true)
            OutlinedTextField(hlHoursText, { hlHoursText = it }, Modifier.weight(1f), label = { Text("Half-life (h)") }, singleLine = true)
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MultiCurveChart(listOf(curve), Modifier.fillMaxWidth().height(150.dp))
                listOf(1, 2, 3, 5).forEach { n ->
                    val rem = dose * 0.5.pow(n.toDouble())
                    Text(
                        "After ${n}× t½ (${(hlH * n).doseFormatted()} h): ${rem.doseFormatted()} mg remaining",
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
    val series = ChartSeries("Body load", Color(0xFF4FC3F7), res.points.map { (it.first * 3_600_000.0).toLong() to (it.second / maxY) })

    ToolFrame("Steady state", onBack) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(doseText, { doseText = it }, Modifier.weight(1f), label = { Text("Dose (mg)") }, singleLine = true)
            OutlinedTextField(intervalText, { intervalText = it }, Modifier.weight(1f), label = { Text("Every (h)") }, singleLine = true)
            OutlinedTextField(hlText, { hlText = it }, Modifier.weight(1f), label = { Text("t½ (h)") }, singleLine = true)
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MultiCurveChart(listOf(series), Modifier.fillMaxWidth().height(160.dp))
                Text("Peak: ${res.peakMg.doseFormatted()} mg · Trough: ${res.troughMg.doseFormatted()} mg", style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"))
                Text("Accumulation ratio: ${"%.2f".format(res.accumulationRatio)}× · Steady state: ~${res.hoursToSteadyState.doseFormatted()} h", style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant)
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

    ToolFrame("Injection levels", onBack) {
        FlowRowCompat(esters) { e ->
            SpringFilterChip(selected.id == e.id, { selected = e; intervalText = e.typicalIntervalDays.toString() }, { Text(e.name) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(doseText, { doseText = it }, Modifier.weight(1f), label = { Text("Dose (mg)") }, singleLine = true)
            OutlinedTextField(intervalText, { intervalText = it }, Modifier.weight(1f), label = { Text("Every (days)") }, singleLine = true)
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MultiCurveChart(listOf(series.first), Modifier.fillMaxWidth().height(160.dp))
                Text(
                    "Peak ~${series.second.doseFormatted()} ${selected.canonicalUnit} · Trough ~${series.third.doseFormatted()} ${selected.canonicalUnit}",
                    style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"),
                )
                Text("${selected.source} · Population estimate only.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun BenzoEquivalenceScreen(entries: List<BenzoEquivalent>, onBack: () -> Unit) {
    var selected by remember { mutableStateOf(entries.firstOrNull { it.name == "Alprazolam" } ?: entries.firstOrNull()) }
    var amountText by remember { mutableStateOf("1") }
    val amt = amountText.toDoubleOrNull() ?: 1.0

    ToolFrame("Diazepam equivalence", onBack) {
        if (selected != null) {
            val eq = EquivalenceEngine.toDiazepamMg(amt, selected!!)
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${amt.doseFormatted()} mg ${selected!!.name}", style = MaterialTheme.typography.titleMediumEmphasized)
                    Text("≈ ${eq.doseFormatted()} mg Diazepam", style = MaterialTheme.typography.displaySmallEmphasized.copy(fontFeatureSettings = "tnum"))
                    Text(selected!!.source, style = MaterialTheme.typography.bodySmall)
                }
            }
            OutlinedTextField(amountText, { amountText = it }, Modifier.fillMaxWidth(), label = { Text("Dose (mg)") }, singleLine = true)
        }
        entries.forEachIndexed { idx, e ->
            Surface(Modifier.fillMaxWidth().cardAction { selected = e }, shape = groupShape(idx, entries.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name, style = MaterialTheme.typography.titleSmallEmphasized)
                        Text("t½ ${e.halfLifeHours ?: "—"} h · ${e.activeMetabolites ?: "—"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${e.rangeText ?: e.equivDoseMg.doseFormatted()} mg", style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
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

    ToolFrame("Opioid MME (CDC 2022)", onBack) {
        if (selected != null) {
            val res = EquivalenceEngine.toOralMme(amt, selected!!)
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = if (res is EquivalenceEngine.OpioidConversion.Linear) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${amt.doseFormatted()} mg ${selected!!.name}", style = MaterialTheme.typography.titleMediumEmphasized)
                    when (res) {
                        is EquivalenceEngine.OpioidConversion.Linear -> {
                            Text("≈ ${res.mme.doseFormatted()} MME", style = MaterialTheme.typography.displaySmallEmphasized.copy(fontFeatureSettings = "tnum"))
                            Text("Factor: ${res.factor}× · ${selected!!.note}", style = MaterialTheme.typography.bodySmall)
                        }
                        is EquivalenceEngine.OpioidConversion.Refused -> {
                            Text("No linear factor", style = MaterialTheme.typography.headlineSmallEmphasized)
                            Text(res.reason, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            OutlinedTextField(amountText, { amountText = it }, Modifier.fillMaxWidth(), label = { Text("Oral dose (mg)") }, singleLine = true)
        }
        entries.forEachIndexed { idx, e ->
            Surface(Modifier.fillMaxWidth().cardAction { selected = e }, shape = groupShape(idx, entries.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name, style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(e.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    Text(e.mmePerMg?.let { "${it}×" } ?: e.convertibility.name, style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"))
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

    ToolFrame("Solution calculator", onBack) {
        OutlinedTextField(powderMg, { powderMg = it }, Modifier.fillMaxWidth(), label = { Text("Compound mass (mg)") }, singleLine = true)
        OutlinedTextField(solventMl, { solventMl = it }, Modifier.fillMaxWidth(), label = { Text("Solvent volume (mL)") }, singleLine = true)
        OutlinedTextField(desiredMg, { desiredMg = it }, Modifier.fillMaxWidth(), label = { Text("Desired dose (mg)") }, singleLine = true)
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Concentration: ${conc.doseFormatted()} mg/mL", style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"))
                Text("Draw ${vol.doseFormatted()} mL", style = MaterialTheme.typography.displaySmallEmphasized.copy(fontFeatureSettings = "tnum"))
                Text("Total doses: ${count.doseFormatted()}", style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"))
            }
        }
    }
}

@Composable
fun PharmaTableScreen(summaries: List<SubstanceSummary>, onOpenSubstance: (String) -> Unit, onBack: () -> Unit) {
    val withHl = remember(summaries) { summaries.filter { it.halfLifeMinutes != null }.sortedBy { it.halfLifeMinutes } }
    LazyToolFrame("Pharmacology table", onBack) {
        item {
            Text("Sorted by elimination half-life (${withHl.size} substances).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        itemsIndexed(withHl, key = { _, s -> "${s.id}_${s.normName}" }) { idx, s ->
            Surface(Modifier.fillMaxWidth().cardAction { onOpenSubstance(s.canonicalName) }, shape = groupShape(idx, withHl.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.displayName, style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(s.category.displayName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    LazyToolFrame("Receptor target search", onBack) {
        item {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Target (e.g. 5-HT2A, DAT, MOR, GABA-A)") }, singleLine = true)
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
    LazyToolFrame("Drug classes", onBack) {
        items(classes, key = { it.slug }) { c ->
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleMediumEmphasized)
                    Text(c.mechanism, style = MaterialTheme.typography.bodySmall)
                    Text("PK: ${c.pkSummary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Cautions: ${c.cautions}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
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
    LazyToolFrame("Effect glossary", onBack) {
        item {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Filter effects…") }, singleLine = true)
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
    LazyToolFrame("Recovery guide", onBack) {
        item {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    "Hydration balance: ~250 mL/hour while physically active, less at rest, favoring electrolytes. More is not safer — excessive plain water causes hyponatremia.",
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
