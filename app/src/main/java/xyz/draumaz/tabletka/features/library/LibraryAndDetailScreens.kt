package xyz.draumaz.tabletka.features.library

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.*
import xyz.draumaz.tabletka.features.journal.FlowRowCompat
import java.util.UUID

@Composable
fun LibraryScreen(
    state: JournalState,
    selectedFamily: String?,
    onOpenFamily: (String) -> Unit,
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
    var showCreateCustom by remember { mutableStateOf(false) }
    var showCustomUnits by remember { mutableStateOf(false) }

    val families = remember(state.summaries, state.profile.libraryMode, selectedFamily) {
        if (selectedFamily != null) return@remember emptyList()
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
            contentPadding = pageContentPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onBack != null) SpringIconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                    Text(
                        selectedFamily?.let { familyLabel(it) } ?: stringResource(R.string.library),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.displaySmallEmphasized,
                    )
                    SpringIconButton({ finishTyping(); showCreateCustom = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.add_custom)) }
                }
            }

            item {
                ItemSearchField(query, { query = it })
            }

            item {
                if (query.isNotBlank()) {
                    ChoiceStrip(listOf(0, 1), searchScope, { stringResource(if (it == 0) R.string.library else R.string.search_journal) }) {
                        searchScope = it
                    }
                } else {
                    ChoiceStrip(LibraryMode.entries, state.profile.libraryMode, { stringResource(it.labelRes) }) { onSetCatalogMode(it) }
                }
            }

            if (searchJournal) {
                if (journalMatches.isEmpty()) {
                    item {
                        Text(stringResource(R.string.no_journal_matches, query), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                detail = "${formatDose(d.amount, d.unit, d.isApproximate)} · ${stringResource(d.route.labelRes)}",
                                leading = { BadgeIcon(Icons.Rounded.History, Tone.Secondary) },
                                trailing = { Icon(Icons.Rounded.ChevronRight, null) },
                            )
                        }
                    }
                }
            } else if (query.isBlank() && selectedFamily == null) {
                if (state.favorites.isNotEmpty()) {
                    item {
                        SectionTitle(stringResource(R.string.favorites))
                        FlowRowCompat(state.favorites.toList()) { name ->
                            SpringAssistChip(onClick = { chooseSubstance(name) }, label = { Text(name) }, leadingIcon = { Icon(Icons.Rounded.Star, null, Modifier.size(16.dp)) })
                        }
                    }
                }
                if (state.customSubstances.isNotEmpty()) {
                    item {
                        SectionTitle(stringResource(R.string.custom_substances))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            state.customSubstances.forEachIndexed { idx, c ->
                                Surface(
                                    Modifier.fillMaxWidth().cardAction { chooseSubstance(c.name) },
                                    shape = groupShape(idx, state.customSubstances.size),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                ) {
                                    OptionRow(
                                        title = c.displayName ?: c.name,
                                        detail = "${stringResource(c.category.labelRes)} · ${c.unit}",
                                        leading = { BadgeIcon(Icons.Rounded.EditNote, Tone.Tertiary) },
                                        trailing = {
                                            SpringIconButton({ onDeleteCustom(c.id) }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.delete)) }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    SectionTitle(stringResource(R.string.custom_units))
                    Group({
                        ActionRow(
                            stringResource(R.string.manage_units),
                            if (state.customUnits.isEmpty()) stringResource(R.string.units_hint)
                            else pluralStringResource(R.plurals.units_saved, state.customUnits.size, state.customUnits.size),
                            Icons.Rounded.Straighten,
                            Tone.Secondary,
                        ) { showCustomUnits = true }
                    })
                }
                item { SectionTitle(stringResource(R.string.browse_class)) }
                itemsIndexed(families, key = { _, e -> e.key }) { idx, (fam, list) ->
                    Surface(
                        Modifier.fillMaxWidth().cardAction { finishTyping(); onOpenFamily(fam) },
                        shape = groupShape(idx, families.size),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        OptionRow(
                            title = familyLabel(fam),
                            detail = pluralStringResource(R.plurals.substances_count, list.size, list.size),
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
                        SpringTextButton({ finishTyping(); onBack?.invoke() }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.all_classes))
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
                                append(stringResource(s.category.labelRes))
                                if (s.isApprovedMedicine) append(" · ").append(stringResource(R.string.approved))
                                s.halfLifeMinutes?.let { append(" · t½ ${formatDurationShort(it)}") }
                            },
                            leading = {
                                val c = Color(SubstanceColorEngine.argbFor(s.canonicalName, s.category))
                                Box(Modifier.size(42.dp).background(c.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(14.dp).background(c, CircleShape))
                                }
                            },
                            trailing = {
                                if (s.isCustom) Text(stringResource(R.string.custom), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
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

    DetailSheet(stringResource(R.string.custom_units), dismiss) {
        Text(
            stringResource(R.string.define_units),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(substance, { substance = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.substance)) }, singleLine = true)
        OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.unit_name)) }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(amountText, { amountText = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.unit_quantity)) }, singleLine = true)
            OutlinedTextField(baseUnit, { baseUnit = it }, Modifier.width(100.dp), label = { Text(stringResource(R.string.base_unit)) }, singleLine = true)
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
        ) { Text(stringResource(R.string.add_unit)) }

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
                        SpringIconButton({ onDelete(u.id) }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.delete_unit)) }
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
            contentPadding = pageContentPadding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SpringIconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                    Text(detail.summary.displayName, Modifier.weight(1f), style = MaterialTheme.typography.headlineMediumEmphasized)
                    SpringIconButton(onToggleFavorite) {
                        StateIcon(if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, stringResource(R.string.favorite))
                    }
                    SpringIconButton({ showPersonalize = true }) { Icon(Icons.Rounded.Tune, stringResource(R.string.personalize)) }
                }
            }

            item {
                FlowRowCompat(buildList {
                    add(stringResource(detail.summary.category.labelRes))
                    if (detail.summary.isApprovedMedicine) add(stringResource(R.string.approved_medicine))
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
                    Text(stringResource(R.string.log_substance, detail.summary.displayName))
                }
            }

            if (dosesForSubstance.isNotEmpty()) {
                item {
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            Text(
                                stringResource(R.string.journal_entry_count, pluralStringResource(R.plurals.entries, dosesForSubstance.size, dosesForSubstance.size)),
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
                        SpringFilterChip(selectedRoute == r, { selectedRoute = r }, { Text(stringResource(r.labelRes)) })
                    }
                }
            }

            // Dose ladder
            if (preferredDose != null) {
                item {
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.dose_ranges, stringResource(selectedRoute.labelRes)), Modifier.weight(1f), style = MaterialTheme.typography.titleMediumEmphasized)
                                if (allRouteDoseSources.size > 1) {
                                    SpringTextButton({ showSourcesSheet = true }) { Text(stringResource(R.string.compare_count, allRouteDoseSources.size)) }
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
                            Text(stringResource(R.string.route_duration, stringResource(selectedRoute.labelRes)), style = MaterialTheme.typography.titleMediumEmphasized)
                            PhaseDurationBar(preferredDur.fillingMissingPhases(detail.summary.category))
                            Text(
                                stringResource(R.string.total_duration, formatDurationShort(preferredDur.estimatedTotalMinutes), preferredDur.sourceSlug),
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
                            Text(stringResource(R.string.overview), style = MaterialTheme.typography.titleMediumEmphasized)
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
                            Text(stringResource(R.string.interactions_enzymes), style = MaterialTheme.typography.titleMediumEmphasized)
                            if (detail.interactionClasses.isNotEmpty()) {
                                Text(stringResource(R.string.classes, detail.interactionClasses.joinToString(", ")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                Text(stringResource(R.string.pharmacology), Modifier.weight(1f), style = MaterialTheme.typography.titleMediumEmphasized)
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
                                    Text(stringResource(R.string.active_metabolites), style = MaterialTheme.typography.labelLargeEmphasized)
                                    detail.activeMetabolites.forEach { m ->
                                        Text(stringResource(R.string.metabolite_detail, m.name, m.formationPct.toInt(), m.potencyPct.toInt(), m.halfLifeMinutes?.let { ", t½ ${formatDurationShort(it)}" }.orEmpty()), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                if (detail.bindings.isNotEmpty()) {
                                    Text(stringResource(R.string.receptor_targets), style = MaterialTheme.typography.labelLargeEmphasized)
                                    detail.bindings.forEach { b ->
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text("${b.target} (${b.action ?: b.kind})", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                            Text("${b.kind} ${b.valueNm.doseFormatted()} nM · ${stringResource(b.strength.labelRes)}", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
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
                            Text(stringResource(R.string.reported_effects), style = MaterialTheme.typography.titleMediumEmphasized)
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
                                Text(stringResource(R.string.chemistry), Modifier.weight(1f), style = MaterialTheme.typography.titleMediumEmphasized)
                                DisclosureArrow(expandChem)
                            }
                            if (expandChem) {
                                detail.formula?.let { Text(stringResource(R.string.formula, it), style = MaterialTheme.typography.bodySmall) }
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
                            Text(stringResource(R.string.personal_notes), style = MaterialTheme.typography.titleSmallEmphasized)
                            Text(detail.personalNotes, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            item {
                Text(
                    stringResource(R.string.source_primary, detail.sourceSlug + detail.sourceUrl?.let { " · $it" }.orEmpty()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (showSourcesSheet) {
        DetailSheet(stringResource(R.string.compare_sources), { showSourcesSheet = false }) {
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

    DetailSheet(if (existing == null) stringResource(R.string.custom_substance) else stringResource(R.string.personalize_name, existing.name), dismiss) {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.name)) }, singleLine = true, enabled = existing == null)
        OutlinedTextField(displayName, { displayName = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.display_label)) }, singleLine = true)
        Text(stringResource(R.string.category), style = MaterialTheme.typography.labelLargeEmphasized)
        FlowRowCompat(SubstanceCategory.entries.take(12)) { c ->
            SpringFilterChip(category == c, { category = c }, { Text(stringResource(c.labelRes)) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(unit, { unit = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.default_unit)) }, singleLine = true)
            OutlinedTextField(hlHours, { hlHours = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.half_life_hours)) }, singleLine = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(commonMin, { commonMin = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.common_min)) }, singleLine = true)
            OutlinedTextField(commonMax, { commonMax = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.common_max)) }, singleLine = true)
        }
        OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.personal_notes)) }, minLines = 2)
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
        ) { Text(stringResource(R.string.save)) }
    }
}

@Composable
private fun DisclosureArrow(expanded: Boolean) {
    val angle by animateFloatAsState(if (expanded) 180f else 0f,
        MaterialTheme.motionScheme.fastSpatialSpec(), label = "disclosure")
    Icon(Icons.Rounded.ExpandMore, null, Modifier.graphicsLayer { rotationZ = angle })
}

@Composable
private fun familyLabel(family: String) = stringResource(when (family) {
    "Stimulants" -> R.string.family_stimulants
    "Empathogens" -> R.string.family_empathogens
    "Hallucinogens" -> R.string.family_hallucinogens
    "Opioids & Analgesics" -> R.string.family_opioids
    "Depressants" -> R.string.family_depressants
    "Cannabinoids" -> R.string.family_cannabinoids
    "Pharmaceuticals" -> R.string.family_medicines
    "Supplements" -> R.string.family_supplements
    else -> R.string.category_other
})
