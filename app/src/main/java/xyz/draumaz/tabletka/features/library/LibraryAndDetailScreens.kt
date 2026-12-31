package xyz.draumaz.tabletka.features.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.UUID
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.*
import xyz.draumaz.tabletka.features.journal.FlowRowCompat

@Composable
fun LibraryScreen(
    state: JournalState,
    initialSearchFocus: Boolean = false,
    onBack: (() -> Unit)? = null,
    onOpenSubstance: (String) -> Unit,
    onOpenEntry: (String) -> Unit,
    onSetCatalogMode: (LibraryMode) -> Unit,
    onAddRecentSearch: (String) -> Unit,
    onSaveCustom: (CustomSubstance) -> Unit,
    onDeleteCustom: (String) -> Unit,
    onSaveCustomUnit: (CustomUnitPreset) -> Unit = {},
    onDeleteCustomUnit: (String) -> Unit = {},
) {
    var query by rememberSaveable { mutableStateOf("") }
    val finishTyping = rememberFinishTyping()
    fun chooseSubstance(name: String) {
        finishTyping()
        onOpenSubstance(name)
    }
    var searchScope by rememberSaveable { mutableIntStateOf(0) } // 0=Library, 1=Journal
    var selectedFamily by rememberSaveable { mutableStateOf<String?>(null) }
    var showCreateCustom by remember { mutableStateOf(false) }
    var showCustomUnits by remember { mutableStateOf(false) }

    val families = remember(state.summaries, state.profile.libraryMode) {
        val base = if (state.profile.libraryMode == LibraryMode.MEDICAL) {
            state.summaries.filter { it.isApprovedMedicine || it.isCustom || it.category == SubstanceCategory.SUPPLEMENT }
        } else state.summaries
        base.groupBy { it.category.familyGroup }.entries.sortedByDescending { it.value.size }
    }

    val searchJournal = query.isNotBlank() && searchScope == 1
    val results = remember(query, selectedFamily, searchJournal, state.summaries, state.profile.libraryMode) {
        if (searchJournal || (query.isBlank() && selectedFamily == null)) return@remember emptyList()
        val source = if (selectedFamily != null) {
            state.summaries.filter { it.category.familyGroup == selectedFamily }
        } else state.summaries
        SearchEngine.search(query, source, state.profile.libraryMode, limit = 80)
    }

    val journalMatches = remember(query, searchJournal, state.doses) {
        if (!searchJournal) emptyList()
        else state.doses.filter {
            it.substance.contains(query, true) ||
                it.notes.orEmpty().contains(query, true) ||
                it.tags.any { t -> t.contains(query, true) }
        }.take(40)
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = NavClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onBack != null) SpringIconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    Text(
                        if (selectedFamily != null) selectedFamily!! else stringResource(R.string.library),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.displaySmallEmphasized,
                    )
                    SpringIconButton({ finishTyping(); showCreateCustom = true }) { Icon(Icons.Rounded.Add, "Add custom") }
                }
            }

            item {
                ItemSearchField(query, { query = it }, "Search ${state.summaries.size} substances, brands, aliases…")
            }

            item {
                if (query.isNotBlank()) {
                    ChoiceStrip(listOf("Library", "Journal"), if (searchScope == 0) "Library" else "Journal", { it }) {
                        searchScope = if (it == "Library") 0 else 1
                    }
                } else {
                    ChoiceStrip(LibraryMode.entries, state.profile.libraryMode, { it.label }) { onSetCatalogMode(it) }
                }
            }

            if (searchJournal) {
                if (journalMatches.isEmpty()) {
                    item {
                        Text("No journal entries match \"$query\".", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    itemsIndexed(journalMatches, key = { _, d -> d.id }) { idx, d ->
                        Surface(
                            Modifier.animateItem().fillMaxWidth().cardAction { finishTyping(); onOpenEntry(d.id) },
                            shape = groupShape(idx, journalMatches.size),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            OptionRow(
                                title = d.displayTitle,
                                detail = "${formatDose(d.amount, d.unit, d.isApproximate)} · ${d.route.displayName}",
                                leading = { BadgeIcon(Icons.Rounded.History, Tone.Secondary) },
                                trailing = { Icon(Icons.Rounded.ChevronRight, null) },
                            )
                        }
                    }
                }
            } else if (query.isBlank() && selectedFamily == null) {
                if (state.favorites.isNotEmpty()) {
                    item {
                        SectionTitle("Favorites")
                        FlowRowCompat(state.favorites.toList()) { name ->
                            SpringAssistChip(onClick = { chooseSubstance(name) }, label = { Text(name) }, leadingIcon = { Icon(Icons.Rounded.Star, null, Modifier.size(16.dp)) })
                        }
                    }
                }
                if (state.customSubstances.isNotEmpty()) {
                    item {
                        SectionTitle("Custom substances")
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            state.customSubstances.forEachIndexed { idx, c ->
                                Surface(
                                    Modifier.fillMaxWidth().cardAction { chooseSubstance(c.name) },
                                    shape = groupShape(idx, state.customSubstances.size),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                ) {
                                    OptionRow(
                                        title = c.displayName ?: c.name,
                                        detail = "${c.category.displayName} · ${c.unit}",
                                        leading = { BadgeIcon(Icons.Rounded.EditNote, Tone.Tertiary) },
                                        trailing = {
                                            SpringIconButton({ onDeleteCustom(c.id) }) { Icon(Icons.Rounded.DeleteOutline, "Delete") }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    SectionTitle("Custom units")
                    Group({
                        ActionRow(
                            "Manage custom units",
                            if (state.customUnits.isEmpty()) "Define shortcuts like 1 scoop = 5 g"
                            else "${state.customUnits.size} saved unit presets",
                            Icons.Rounded.Straighten,
                            Tone.Secondary,
                        ) { showCustomUnits = true }
                    })
                }
                item { SectionTitle("Browse by class") }
                itemsIndexed(families, key = { _, e -> e.key }) { idx, (fam, list) ->
                    Surface(
                        Modifier.fillMaxWidth().cardAction { selectedFamily = fam },
                        shape = groupShape(idx, families.size),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        OptionRow(
                            title = fam,
                            detail = "${list.size} substances",
                            leading = {
                                val c = Color(SubstanceColorEngine.argbFor(fam, list.first().category))
                                Box(Modifier.size(46.dp).background(c.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(18.dp).background(c, CircleShape))
                                }
                            },
                            trailing = { Icon(Icons.Rounded.ChevronRight, null) },
                        )
                    }
                }
            } else {
                if (selectedFamily != null && query.isBlank()) {
                    item {
                        SpringTextButton({ selectedFamily = null }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("All classes")
                        }
                    }
                }
                itemsIndexed(results, key = { _, s -> "${s.id}_${s.normName}" }) { idx, s ->
                    Surface(
                        Modifier.animateItem().fillMaxWidth().cardAction {
                            if (query.isNotBlank()) onAddRecentSearch(query)
                            chooseSubstance(s.canonicalName)
                        },
                        shape = groupShape(idx, results.size),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        OptionRow(
                            title = s.displayName,
                            detail = buildString {
                                append(s.category.displayName)
                                if (s.isApprovedMedicine) append(" · Approved")
                                s.halfLifeMinutes?.let { append(" · t½ ${formatDurationShort(it)}") }
                            },
                            leading = {
                                val c = Color(SubstanceColorEngine.argbFor(s.canonicalName, s.category))
                                Box(Modifier.size(42.dp).background(c.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(14.dp).background(c, CircleShape))
                                }
                            },
                            trailing = {
                                if (s.isCustom) Text("Custom", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                else Icon(Icons.Rounded.ChevronRight, null)
                            },
                        )
                    }
                }
            }
        }
    }

    if (showCreateCustom) {
        CustomSubstanceSheet(null, { showCreateCustom = false }) { c ->
            onSaveCustom(c)
            showCreateCustom = false
        }
    }

    if (showCustomUnits) {
        CustomUnitsSheet(
            units = state.customUnits,
            onSave = onSaveCustomUnit,
            onDelete = onDeleteCustomUnit,
            dismiss = { showCustomUnits = false },
        )
    }
}

@Composable
fun CustomUnitsSheet(
    units: List<CustomUnitPreset>,
    onSave: (CustomUnitPreset) -> Unit,
    onDelete: (String) -> Unit,
    dismiss: () -> Unit,
) {
    var substance by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var baseUnit by remember { mutableStateOf("mg") }

    DetailSheet("Custom units", dismiss) {
        Text(
            "Define reusable unit conversions (for example, 1 scoop of Creatine = 5 g).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(substance, { substance = it }, Modifier.fillMaxWidth(), label = { Text("Substance") }, singleLine = true)
        OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Unit label (e.g. scoop, dropper)") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(amountText, { amountText = it }, Modifier.weight(1f), label = { Text("Amount per unit") }, singleLine = true)
            OutlinedTextField(baseUnit, { baseUnit = it }, Modifier.width(100.dp), label = { Text("Base unit") }, singleLine = true)
        }
        SpringButton(
            onClick = {
                val amt = amountText.toDoubleOrNull() ?: return@SpringButton
                if (substance.isBlank() || label.isBlank() || amt <= 0.0) return@SpringButton
                onSave(
                    CustomUnitPreset(
                        substanceName = substance.trim(),
                        label = label.trim(),
                        amountPerUnit = amt,
                        unit = DoseQuantity.normalizeUnit(baseUnit),
                    )
                )
                substance = ""; label = ""; amountText = ""
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text("Add custom unit") }

        if (units.isNotEmpty()) {
            HorizontalDivider()
            units.forEachIndexed { idx, u ->
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = groupShape(idx, units.size),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("1 ${u.label} = ${u.amountPerUnit.doseFormatted()} ${u.unit}", style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"))
                            Text(u.substanceName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        SpringIconButton({ onDelete(u.id) }) { Icon(Icons.Rounded.DeleteOutline, "Delete unit") }
                    }
                }
            }
        }
    }
}

@Composable
fun SubstanceDetailScreen(
    detail: SubstanceDetail,
    isFavorite: Boolean,
    sourcePriority: List<String>,
    disclosureTier: DisclosureTier,
    dosesForSubstance: List<DoseEntry>,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onLogSubstance: (String, RouteOfAdministration) -> Unit,
    onSaveCustomOverride: (CustomSubstance) -> Unit,
) {
    val routes = remember(detail) {
        (detail.doseRanges.keys + detail.durations.keys + detail.summary.defaultRoute).distinct()
    }
    var selectedRoute by remember(detail) { mutableStateOf(detail.summary.defaultRoute) }
    var showSourcesSheet by remember { mutableStateOf(false) }
    var showPersonalize by remember { mutableStateOf(false) }
    var expandPk by remember { mutableStateOf(disclosureTier == DisclosureTier.DETAILED) }
    var expandChem by remember { mutableStateOf(false) }

    val preferredDose = detail.doseRange(selectedRoute, sourcePriority)
    val preferredDur = detail.durationProfile(selectedRoute, sourcePriority)
    val allRouteDoseSources = detail.doseRanges[selectedRoute].orEmpty()
    val pk = detail.pkRoute(selectedRoute)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = NavClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SpringIconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    Text(detail.summary.displayName, Modifier.weight(1f), style = MaterialTheme.typography.headlineMediumEmphasized)
                    SpringIconButton(onToggleFavorite) {
                        StateIcon(if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, "Favorite")
                    }
                    SpringIconButton({ showPersonalize = true }) { Icon(Icons.Rounded.Tune, "Personalize") }
                }
            }

            item {
                FlowRowCompat(buildList {
                    add(detail.summary.category.displayName)
                    if (detail.summary.isApprovedMedicine) add("Approved medicine")
                    detail.summary.regulatoryStatus?.uppercase()?.let { add(it) }
                    detail.summary.atcPrimary?.let { add("ATC $it") }
                }) { chip ->
                    SuggestionChip(onClick = {}, label = { Text(chip) })
                }
                if (detail.summary.aliases.isNotEmpty()) {
                    Text(
                        detail.summary.aliases.take(8).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SpringButton(
                    onClick = { onLogSubstance(detail.summary.canonicalName, selectedRoute) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                ) {
                    Icon(Icons.Rounded.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Log ${detail.summary.displayName}")
                }
            }

            if (dosesForSubstance.isNotEmpty()) {
                item {
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            Text(
                                "${dosesForSubstance.size} logged ${if (dosesForSubstance.size == 1) "entry" else "entries"} in this journal",
                                style = MaterialTheme.typography.titleSmallEmphasized,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }

            // Route selector
            if (routes.size > 1) {
                item {
                    FlowRowCompat(routes) { r ->
                        SpringFilterChip(selectedRoute == r, { selectedRoute = r }, { Text(r.displayName) })
                    }
                }
            }

            // Dose ladder
            if (preferredDose != null) {
                item {
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Dose ranges (${selectedRoute.displayName})", Modifier.weight(1f), style = MaterialTheme.typography.titleMediumEmphasized)
                                if (allRouteDoseSources.size > 1) {
                                    SpringTextButton({ showSourcesSheet = true }) { Text("Compare (${allRouteDoseSources.size})") }
                                }
                            }
                            DoseLadderBar(preferredDose)
                            preferredDose.note?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // Duration phases
            if (preferredDur != null) {
                item {
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Duration (${selectedRoute.displayName})", style = MaterialTheme.typography.titleMediumEmphasized)
                            PhaseDurationBar(preferredDur.fillingMissingPhases(detail.summary.category))
                            Text(
                                "Total ~${formatDurationShort(preferredDur.estimatedTotalMinutes)} · Source: ${preferredDur.sourceSlug}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Overview
            if (!detail.description.isNullOrBlank()) {
                item {
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Overview", style = MaterialTheme.typography.titleMediumEmphasized)
                            Text(detail.description, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            // CYP & Interaction classes
            if (detail.interactionClasses.isNotEmpty() || detail.cypRoles.isNotEmpty()) {
                item {
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Interactions & enzymes", style = MaterialTheme.typography.titleMediumEmphasized)
                            if (detail.interactionClasses.isNotEmpty()) {
                                Text("Classes: ${detail.interactionClasses.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            detail.cypRoles.forEach { role ->
                                Text("• ${role.pathway} ${role.role} (${role.strength})${role.note?.let { " — $it" } ?: ""}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            // Pharmacology / PK / Bindings (foldable for Simple tier)
            if (detail.halfLife != null || pk != null || detail.bindings.isNotEmpty() || detail.activeMetabolites.isNotEmpty()) {
                item {
                    Surface(Modifier.fillMaxWidth().cardAction { expandPk = !expandPk }, shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Pharmacology & kinetics", Modifier.weight(1f), style = MaterialTheme.typography.titleMediumEmphasized)
                                DisclosureArrow(expandPk)
                            }
                            if (expandPk) {
                                val pkStats = buildList {
                                    detail.halfLife?.representativeMinutes?.let { add("t½ ~${formatDurationShort(it)}") }
                                    pk?.tmaxMinutes?.let { add("Tmax ~${formatDurationShort(it)}") }
                                    pk?.bioavailability?.let { add("F ${(it * 100).toInt()}%") }
                                    pk?.vdLPerKg?.let { add("Vd ${it.doseFormatted()} L/kg") }
                                    pk?.fu?.let { add("fu ${(it * 100).toInt()}%") }
                                }
                                if (pkStats.isNotEmpty()) {
                                    Text(pkStats.joinToString(" · "), style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"))
                                }
                                if (detail.activeMetabolites.isNotEmpty()) {
                                    Text("Active metabolites", style = MaterialTheme.typography.labelLargeEmphasized)
                                    detail.activeMetabolites.forEach { m ->
                                        Text("• ${m.name} (${m.formationPct.toInt()}% formed, ${m.potencyPct.toInt()}% potency${m.halfLifeMinutes?.let { ", t½ ${formatDurationShort(it)}" } ?: ""})", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                if (detail.bindings.isNotEmpty()) {
                                    Text("Receptor targets", style = MaterialTheme.typography.labelLargeEmphasized)
                                    detail.bindings.forEach { b ->
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text("${b.target} (${b.action ?: b.kind})", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                            Text("${b.kind} ${b.valueNm.doseFormatted()} nM · ${b.strength.label}", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Effects list
            if (detail.effects.isNotEmpty()) {
                item {
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Reported effects", style = MaterialTheme.typography.titleMediumEmphasized)
                            Text(detail.effects.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Chemistry (foldable)
            if (detail.formula != null || detail.molecularWeight != null || detail.cas != null || detail.pubchemCid != null) {
                item {
                    Surface(Modifier.fillMaxWidth().cardAction { expandChem = !expandChem }, shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Chemistry & identifiers", Modifier.weight(1f), style = MaterialTheme.typography.titleMediumEmphasized)
                                DisclosureArrow(expandChem)
                            }
                            if (expandChem) {
                                detail.formula?.let { Text("Formula: $it", style = MaterialTheme.typography.bodySmall) }
                                detail.molecularWeight?.let { Text("MW: ${it.doseFormatted()} g/mol", style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")) }
                                detail.xlogp?.let { Text("XLogP: $it", style = MaterialTheme.typography.bodySmall) }
                                detail.tpsa?.let { Text("TPSA: $it Å²", style = MaterialTheme.typography.bodySmall) }
                                detail.cas?.let { Text("CAS: $it", style = MaterialTheme.typography.bodySmall) }
                                detail.unii?.let { Text("UNII: $it", style = MaterialTheme.typography.bodySmall) }
                                detail.pubchemCid?.let { Text("PubChem CID: $it", style = MaterialTheme.typography.bodySmall) }
                                Text("PSID: ${detail.summary.psid}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            if (detail.personalNotes.isNotBlank()) {
                item {
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                        Column(Modifier.padding(14.dp)) {
                            Text("Personal notes", style = MaterialTheme.typography.titleSmallEmphasized)
                            Text(detail.personalNotes, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            item {
                Text(
                    "Primary source: ${detail.sourceSlug}${detail.sourceUrl?.let { " · $it" } ?: ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (showSourcesSheet) {
        DetailSheet("Compare dose sources", { showSourcesSheet = false }) {
            allRouteDoseSources.forEach { dr ->
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(dr.sourceSlug, style = MaterialTheme.typography.titleMediumEmphasized)
                        DoseLadderBar(dr)
                    }
                }
            }
        }
    }

    if (showPersonalize) {
        CustomSubstanceSheet(
            existing = CustomSubstance(
                name = detail.summary.canonicalName,
                displayName = detail.summary.displayName,
                category = detail.summary.category,
                defaultRoute = detail.summary.defaultRoute,
                unit = preferredDose?.unit ?: "mg",
                notes = detail.personalNotes,
                doseRange = preferredDose,
                halfLifeMinutes = detail.halfLife?.representativeMinutes,
            ),
            dismiss = { showPersonalize = false },
            onSave = {
                onSaveCustomOverride(it)
                showPersonalize = false
            },
        )
    }
}

@Composable
fun CustomSubstanceSheet(
    existing: CustomSubstance?,
    dismiss: () -> Unit,
    onSave: (CustomSubstance) -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var displayName by remember { mutableStateOf(existing?.displayName.orEmpty()) }
    var category by remember { mutableStateOf(existing?.category ?: SubstanceCategory.OTHER) }
    var route by remember { mutableStateOf(existing?.defaultRoute ?: RouteOfAdministration.ORAL) }
    var unit by remember { mutableStateOf(existing?.unit ?: "mg") }
    var hlHours by remember { mutableStateOf(existing?.halfLifeMinutes?.let { (it / 60.0).doseFormatted() }.orEmpty()) }
    var commonMin by remember { mutableStateOf(existing?.doseRange?.commonMin?.doseFormatted().orEmpty()) }
    var commonMax by remember { mutableStateOf(existing?.doseRange?.commonMax?.doseFormatted().orEmpty()) }
    var notes by remember { mutableStateOf(existing?.notes.orEmpty()) }

    DetailSheet(if (existing == null) "Custom substance" else "Personalize ${existing.name}", dismiss) {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, enabled = existing == null)
        OutlinedTextField(displayName, { displayName = it }, Modifier.fillMaxWidth(), label = { Text("Display label (optional)") }, singleLine = true)
        Text("Category", style = MaterialTheme.typography.labelLargeEmphasized)
        FlowRowCompat(SubstanceCategory.entries.take(12)) { c ->
            SpringFilterChip(category == c, { category = c }, { Text(c.displayName) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(unit, { unit = it }, Modifier.weight(1f), label = { Text("Default unit") }, singleLine = true)
            OutlinedTextField(hlHours, { hlHours = it }, Modifier.weight(1f), label = { Text("Half-life (h)") }, singleLine = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(commonMin, { commonMin = it }, Modifier.weight(1f), label = { Text("Common min") }, singleLine = true)
            OutlinedTextField(commonMax, { commonMax = it }, Modifier.weight(1f), label = { Text("Common max") }, singleLine = true)
        }
        OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Personal notes") }, minLines = 2)
        SpringButton(
            onClick = {
                if (name.isBlank()) return@SpringButton
                val dr = if (commonMin.toDoubleOrNull() != null || commonMax.toDoubleOrNull() != null) {
                    DoseRange(unit = unit, commonMin = commonMin.toDoubleOrNull(), commonMax = commonMax.toDoubleOrNull(), sourceSlug = "custom")
                } else existing?.doseRange
                onSave(
                    CustomSubstance(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        name = name.trim(),
                        displayName = displayName.trim().ifBlank { null },
                        category = category,
                        defaultRoute = route,
                        unit = unit.trim().ifBlank { "mg" },
                        notes = notes.trim(),
                        doseRange = dr,
                        halfLifeMinutes = hlHours.toDoubleOrNull()?.times(60.0),
                    )
                )
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) { Text("Save") }
    }
}

@Composable
private fun DisclosureArrow(expanded: Boolean) {
    val angle by animateFloatAsState(if (expanded) 180f else 0f,
        MaterialTheme.motionScheme.fastSpatialSpec(), label = "disclosure")
    Icon(Icons.Rounded.ExpandMore, null, Modifier.graphicsLayer { rotationZ = angle })
}
