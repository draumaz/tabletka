package xyz.draumaz.tabletka.features.journal

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.*
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import kotlin.math.roundToInt

@Composable
fun SessionDetailScreen(
    session: Session,
    state: JournalState,
    interactionDb: InteractionDatabase,
    categoryFor: (String) -> SubstanceCategory,
    halfLifeFor: (String) -> Double?,
    onBack: () -> Unit,
    onOpenEntry: (String) -> Unit,
    onRename: (String?) -> Unit,
    onCombine: (Session) -> Unit,
    onDeleteDoses: (Set<String>) -> Unit,
    onSaveNote: (SessionNote) -> Unit,
    onDeleteNote: (String) -> Unit,
    onScheduleCheckIn: (Int) -> Unit,
    onOpenRecovery: () -> Unit,
    onMuteInteraction: (String) -> Unit = {},
    onExportSession: (Session) -> Unit = {},
) {
    var editingNote by remember { mutableStateOf<SessionNote?>(null) }
    var showNewNote by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var selection by rememberSaveable(session.id, session.doses) { mutableStateOf(emptySet<String>()) }
    val selecting = selection.isNotEmpty()
    var confirmDelete by remember(selection) { mutableStateOf(false) }
    fun clearSelection() { selection = emptySet() }
    fun toggleDose(id: String) {
        selection = if (id in selection) selection - id else selection + id
    }
    BackHandler(enabled = selecting, onBack = ::clearSelection)

    val locale = LocalLocale.current.platformLocale
    val dateFmt = rememberJournalDateFormat()
    val timeFmt = remember(locale) { SimpleDateFormat("HH:mm", locale) }
    val previous = remember(session, state.sessions) { SessionEditing.previousFor(session, state.sessions) }
    val previousLabel = previous?.let {
        listOfNotNull(it.title?.takeIf(String::isNotBlank), dateFmt.format(Date(it.startDateMs))).joinToString(" · ")
    }
    var confirmCombine by remember(session, previous) { mutableStateOf(false) }
    val startMs = session.startDateMs
    val projection = rememberSessionProjection(session, categoryFor, halfLifeFor, state.effectProfiles)
    val endMs = projection.amountEndMs
    var mode by rememberSaveable(session.id) {
        mutableStateOf(projection.initialMode(state.profile.timelineCurveMode, System.currentTimeMillis()))
    }
    var selectedMs by rememberSaveable(session.id, startMs, endMs) { mutableStateOf<Long?>(null) }
    var extended by rememberSaveable(session.id, startMs, endMs) { mutableStateOf(false) }
    val chart = rememberSessionChart(projection, mode, extended = extended)

    val resources = LocalResources.current
    val effects = remember(locale, session.id, session.doses, startMs, endMs, state.profile.bodyWeightKg, state.customUnits) {
        SessionEffects(session, endMs, state.profile.bodyWeightKg, state.customUnits, categoryFor, halfLifeFor,
            resources::effectWord) { resources.getString(R.string.bpm, it) }
    }
    val zone = ZoneId.systemDefault()
    val cursor by remember(effects, zone, projection.showSeconds) {
        derivedStateOf { effects.cursorAt(selectedMs, zone, projection.showSeconds) }
    }

    val interactions = remember(session.doses) {
        InteractionEngine.evaluatePairs(
            substances = session.doses.map { it.substance to categoryFor(it.substance) },
            db = interactionDb,
            mutedPairs = state.profile.mutedInteractionPairs,
            concurrent = true,
        )
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
            contentPadding = pageContentPadding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpringIconButton(if (selecting) ::clearSelection else onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                    }
                    Text(
                        session.title?.takeIf { it.isNotBlank() } ?: dateFmt.format(Date(session.startDateMs)),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                    )
                    SpringIconButton({ onExportSession(session) }) { Icon(Icons.Rounded.Share, stringResource(R.string.export_session)) }
                    SpringIconButton({ showRename = true }) { Icon(Icons.Rounded.Edit, stringResource(R.string.rename)) }
                }
            }

            item {
                ChoiceStrip(TimelineCurveMode.entries, mode, { stringResource(it.labelRes) }) { next ->
                    // Keep a late marker visible when switching back to the shorter effect curve.
                    // Hold this range throughout the drag so it never resizes under the finger.
                    extended = next == TimelineCurveMode.EFFECT && (selectedMs ?: startMs) > projection.effectEndMs
                    mode = next
                }
            }

            item {
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    SessionTimelineChart(
                        session, chart, cursor,
                        onSelect = {
                            selectedMs = it
                            if (it == null) extended = false
                        },
                        // Animate outside the inset so the first/last symbols have room past the plot edges.
                        modifier = Modifier.animateContentSize(MaterialTheme.motionScheme.fastSpatialSpec()).padding(16.dp),
                    )
                }
            }

            item {
                SessionEffectEstimates(cursor.reading, cursor.label, effects.excludedCount)
            }

            if (interactions.isNotEmpty()) {
                item {
                    SectionTitle(stringResource(R.string.safety_interactions))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        interactions.forEach { f ->
                            val bg = when (f.severity) {
                                InteractionSeverity.DANGEROUS -> MaterialTheme.colorScheme.errorContainer
                                InteractionSeverity.UNSAFE -> MaterialTheme.colorScheme.tertiaryContainer
                                InteractionSeverity.CAUTION -> MaterialTheme.colorScheme.secondaryContainer
                            }
                            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = bg) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("${stringResource(f.severity.labelRes)}: ${f.substanceA} + ${f.substanceB}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                                        SpringTextButton({ onMuteInteraction(f.pairKey) }) { Text(stringResource(R.string.mute)) }
                                    }
                                    Text(f.summary, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpringButton(
                        onClick = { showNewNote = true },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.NoteAdd, null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.add_note))
                    }
                    SpringFilledTonalButton(
                        onClick = { onScheduleCheckIn(60) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.NotificationsActive, null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.check_in_hour))
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.doses)) }
            itemsIndexed(session.doses, key = { _, d -> "dose:${d.id}" }) { idx, d ->
                val isSelected = d.id in selection
                val rowColor by animateColorAsState(
                    if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    MaterialTheme.motionScheme.fastEffectsSpec(), label = "dose selection",
                )
                Surface(
                    Modifier.animateItem().fillMaxWidth()
                        .semantics { if (selecting) selected = isSelected }
                        .cardAction(
                            onLongClickLabel = if (isSelected) stringResource(R.string.deselect_dose) else stringResource(R.string.select_dose),
                            onLongClick = { toggleDose(d.id) },
                        ) { if (selecting) toggleDose(d.id) else onOpenEntry(d.id) },
                    shape = groupShape(idx, session.doses.size),
                    color = rowColor,
                ) {
                    OptionRow(
                        title = d.displayTitle,
                        detail = "${timeFmt.format(Date(d.timestampMs))} · ${if (d.isUnknownDose) stringResource(R.string.unknown) else formatDose(d.amount, d.unit, d.isApproximate, d.amountDeviation)} · ${stringResource(d.route.labelRes)}",
                        leading = {
                            val col = Color(SubstanceColorEngine.argbFor(d.substance, categoryFor(d.substance)))
                            Box(Modifier.size(40.dp).background(col.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(14.dp).background(col, CircleShape))
                            }
                        },
                        trailing = {
                            if (selecting) Checkbox(checked = isSelected, onCheckedChange = null)
                            else Icon(Icons.Rounded.ChevronRight, null)
                        },
                    )
                }
            }

            if (session.notes.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.notes_and_checkins)) }
                itemsIndexed(session.notes.sortedBy { it.timestampMs }, key = { _, n -> n.id }) { idx, n ->
                    Surface(
                        Modifier.fillMaxWidth().cardAction { editingNote = n },
                        shape = groupShape(idx, session.notes.size),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${stringResource(n.kind.labelRes)} · ${timeFmt.format(Date(n.timestampMs))}",
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                n.shulgin?.let {
                                    Text(listOf("±", "+", "++", "+++", "++++").getOrElse(it) { "" }, style = MaterialTheme.typography.labelLargeEmphasized)
                                }
                            }
                            if (n.text.isNotBlank()) Text(n.text, style = MaterialTheme.typography.bodyMedium)
                            val chips = buildList {
                                n.mood?.let { add(stringResource(R.string.mood_rating, it)) }
                                n.energy?.let { add(stringResource(R.string.energy_rating, it)) }
                                n.social?.let { add(stringResource(R.string.social_rating, it)) }
                                n.heartRate?.let { add(stringResource(R.string.bpm, it.toInt())) }
                            }
                            if (chips.isNotEmpty()) {
                                Text(chips.joinToString(" · "), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            if (previousLabel != null) {
                item(key = "combine") {
                    Group({
                        ActionRow(stringResource(R.string.combine_previous), previousLabel, Icons.Rounded.Merge) {
                            clearSelection()
                            confirmCombine = true
                        }
                    })
                }
            }

            item {
                Group({
                    ActionRow(stringResource(R.string.recovery), stringResource(R.string.recovery_detail), Icons.Rounded.Spa, Tone.Secondary, onOpenRecovery)
                })
            }
        }
        DoseSelectionBar(
            count = selection.size, total = session.doses.size,
            onClear = ::clearSelection,
            onSelectAll = { selection = session.doses.mapTo(mutableSetOf()) { it.id } },
            onDelete = { confirmDelete = true },
        )
    }

    if (confirmDelete && selecting) {
        DeleteDosesDialog(session, selection, dismiss = { confirmDelete = false }) {
            onDeleteDoses(selection)
            confirmDelete = false
        }
    }
    if (confirmCombine && previous != null && previousLabel != null) {
        CombineSessionsDialog(previousLabel, previous.doses.size + session.doses.size, dismiss = { confirmCombine = false }) {
            onCombine(previous)
            confirmCombine = false
        }
    }

    if (showNewNote || editingNote != null) {
        val latest = editingNote?.let { original -> session.notes.firstOrNull { it.id == original.id } }
        SyncedEditor(latest, onRemoved = { editingNote = null }) {
            SessionNoteSheet(
                sessionId = session.id,
                existing = latest,
                dismiss = { showNewNote = false; editingNote = null },
                onSave = {
                    onSaveNote(it)
                    showNewNote = false
                    editingNote = null
                },
                onDelete = latest?.let { n ->
                    { onDeleteNote(n.id); editingNote = null }
                },
            )
        }
    }

    if (showRename) {
        SyncedEditor(session.title) {
            var titleDraft by remember { mutableStateOf(session.title.orEmpty()) }
            AlertDialog(
                onDismissRequest = { showRename = false },
                title = { Text(stringResource(R.string.rename_session)) },
                text = {
                    OutlinedTextField(titleDraft, { titleDraft = it }, label = { Text(stringResource(R.string.title)) }, singleLine = true)
                },
                confirmButton = {
                    SpringTextButton({
                        onRename(titleDraft.trim().ifBlank { null })
                        showRename = false
                    }) { Text(stringResource(R.string.save)) }
                },
                dismissButton = { SpringTextButton({ showRename = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }
}

@Composable
fun SessionNoteSheet(
    sessionId: String,
    existing: SessionNote?,
    dismiss: () -> Unit,
    onSave: (SessionNote) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var text by remember { mutableStateOf(existing?.text.orEmpty()) }
    var kind by remember { mutableStateOf(existing?.kind ?: SessionNoteKind.CHECK_IN) }
    var shulgin by remember { mutableStateOf(existing?.shulgin) }
    var mood by remember { mutableIntStateOf(existing?.mood ?: 0) }
    var energy by remember { mutableIntStateOf(existing?.energy ?: 0) }
    var social by remember { mutableIntStateOf(existing?.social ?: 0) }
    var worked by remember { mutableStateOf(existing?.worked) }
    var hrText by remember { mutableStateOf(existing?.heartRate?.toInt()?.toString().orEmpty()) }

    DetailSheet(if (existing == null) stringResource(R.string.add_session_note) else stringResource(R.string.edit_note), dismiss) {
        ChoiceStrip(SessionNoteKind.entries, kind, { stringResource(it.labelRes) }) { kind = it }
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.note)) }, minLines = 3)
        Text(stringResource(R.string.intensity_shulgin), style = MaterialTheme.typography.labelLargeEmphasized)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("±", "+", "++", "+++", "++++").forEachIndexed { idx, lbl ->
                SpringFilterChip(
                    selected = shulgin == idx,
                    onClick = { shulgin = if (shulgin == idx) null else idx },
                    label = { Text(lbl) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        RatingSlider(stringResource(R.string.mood), mood) { mood = it }
        RatingSlider(stringResource(R.string.energy), energy) { energy = it }
        RatingSlider(stringResource(R.string.social), social) { social = it }
        Text(stringResource(R.string.did_work), style = MaterialTheme.typography.labelLargeEmphasized)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(-1 to stringResource(R.string.less), 0 to stringResource(R.string.about_right), 1 to stringResource(R.string.more)).forEach { (v, lbl) ->
                SpringFilterChip(worked == v, { worked = if (worked == v) null else v }, { Text(lbl) })
            }
        }
        OutlinedTextField(hrText, { hrText = it.filter { c -> c.isDigit() } }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.heart_rate_optional)) }, singleLine = true)
        SpringButton(
            onClick = {
                onSave(
                    SessionNote(
                        id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                        sessionId = sessionId,
                        timestampMs = existing?.timestampMs ?: System.currentTimeMillis(),
                        text = text.trim(),
                        kind = kind,
                        shulgin = shulgin,
                        mood = mood,
                        energy = energy,
                        social = social,
                        worked = worked,
                        descriptors = existing?.descriptors.orEmpty(),
                        heartRate = hrText.toDoubleOrNull(),
                    )
                )
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) { Text(stringResource(R.string.save_note)) }
        if (onDelete != null) {
            SpringTextButton(onDelete, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.delete_note), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun EntryDetailScreen(
    entry: DoseEntry,
    session: Session,
    onBack: () -> Unit,
    onSave: (DoseEntry) -> Unit,
    onDelete: () -> Unit,
    onOpenSubstance: (String) -> Unit,
) {
    var amountText by rememberSaveable(entry.id) { mutableStateOf(if (entry.isUnknownDose) "" else entry.amount.editableAmount()) }
    var unit by rememberSaveable(entry.id) { mutableStateOf(entry.unit) }
    var route by rememberSaveable(entry.id) { mutableStateOf(entry.route) }
    var notes by rememberSaveable(entry.id) { mutableStateOf(entry.notes.orEmpty()) }
    var tagsText by rememberSaveable(entry.id) { mutableStateOf(entry.tags.joinToString(", ")) }
    var isApprox by rememberSaveable(entry.id) { mutableStateOf(entry.isApproximate) }
    var isUnknown by rememberSaveable(entry.id) { mutableStateOf(entry.isUnknownDose) }
    var meal by rememberSaveable(entry.id) { mutableStateOf(entry.meal) }
    var confirmDelete by remember { mutableStateOf(false) }
    var timestampMs by rememberSaveable(entry.id) { mutableLongStateOf(entry.timestampMs) }
    val amount = if (isUnknown) 0.0 else parseDraftAmount(amountText)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
            contentPadding = pageContentPadding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SpringIconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                    Text(entry.displayTitle, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmallEmphasized)
                    SpringTextButton({ onOpenSubstance(entry.substance) }) { Text(stringResource(R.string.info)) }
                }
                if (entry.isSustenanceCaffeine && !entry.productName.isNullOrBlank()) {
                    Text(entry.productName, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                EntryTimeButton(EntryTime.Exact(timestampMs)) { timestampMs = it.timestampMs }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        enabled = !isUnknown,
                        isError = amount == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        label = { Text(stringResource(R.string.amount)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text(stringResource(R.string.unit)) },
                        singleLine = true,
                        modifier = Modifier.width(100.dp),
                    )
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpringFilterChip(isApprox, { isApprox = !isApprox }, { Text(stringResource(R.string.approximate)) })
                    SpringFilterChip(isUnknown, { isUnknown = !isUnknown }, { Text(stringResource(R.string.unknown_amount)) })
                }
            }
            item {
                Text(stringResource(R.string.route), style = MaterialTheme.typography.titleSmallEmphasized)
                FlowRowCompat(RouteOfAdministration.entries) { r ->
                    SpringFilterChip(route == r, { route = r }, { Text(stringResource(r.labelRes)) })
                }
            }
            if (route == RouteOfAdministration.ORAL) {
                item {
                    Text(stringResource(R.string.meal_state), style = MaterialTheme.typography.titleSmallEmphasized)
                    MealChips(meal) { meal = it }
                }
            }
            item {
                OutlinedTextField(tagsText, { tagsText = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.tags_hint)) }, singleLine = true)
            }
            item {
                OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.notes)) }, minLines = 2)
            }
            item {
                SpringButton(
                    onClick = {
                        if (amount == null) return@SpringButton
                        onSave(
                            entry.movedTo(timestampMs).copy(
                                amount = amount,
                                unit = DoseQuantity.normalizeUnit(unit),
                                route = route,
                                isApproximate = isApprox && !isUnknown,
                                isUnknownDose = isUnknown,
                                meal = meal,
                                notes = notes.trim().ifBlank { null },
                                tags = tagsText.split(',').map { it.trim() }.filter { it.isNotEmpty() },
                            )
                        )
                        onBack()
                    },
                    enabled = amount != null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                ) { Text(stringResource(R.string.save_changes)) }
            }
            item {
                SpringTextButton({ confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.delete_entry), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (confirmDelete) {
        DeleteDosesDialog(session, setOf(entry.id), dismiss = { confirmDelete = false }) {
            confirmDelete = false
            onDelete()
        }
    }
}

@Composable
internal fun MealChips(meal: MealState?, onChange: (MealState?) -> Unit) {
    FlowRowCompat(MealState.entries) { choice ->
        val selected = meal == choice
        SpringFilterChip(selected, { onChange(if (selected) null else choice) }, { Text(stringResource(choice.labelRes)) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> FlowRowCompat(items: List<T>, content: @Composable (T) -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items.forEach { content(it) }
    }
}

@Composable
private fun RatingSlider(label: String, value: Int, update: (Int) -> Unit) {
    val slider = remember { SliderState(value = value.toFloat(), steps = 5, trackRange = -3f..3f) }
    val tap = rememberKeyTap()
    Text("$label: $value", style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"))
    Slider(state = slider, onValueChange = { next ->
        val oldStep = slider.value.roundToInt()
        slider.value = next
        if (next.roundToInt() != oldStep) tap()
        update(next.roundToInt())
    })
}
