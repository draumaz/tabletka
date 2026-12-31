package xyz.draumaz.tabletka.features.journal

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
    var showBodyMode by rememberSaveable(session.id) { mutableStateOf(state.profile.timelineCurveMode) }
    var selection by rememberSaveable(session.id, session.doses) { mutableStateOf(emptySet<String>()) }
    val selecting = selection.isNotEmpty()
    var confirmDelete by remember(selection) { mutableStateOf(false) }
    fun clearSelection() { selection = emptySet() }
    fun toggleDose(id: String) {
        selection = if (id in selection) selection - id else selection + id
    }
    BackHandler(enabled = selecting, onBack = ::clearSelection)

    val dateFmt = remember { SimpleDateFormat("EEE, MMM d · HH:mm", Locale.getDefault()) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val previous = remember(session, state.sessions) { SessionEditing.previousFor(session, state.sessions) }
    val previousLabel = previous?.let {
        listOfNotNull(it.title?.takeIf(String::isNotBlank), dateFmt.format(Date(it.startDateMs))).joinToString(" · ")
    }
    var confirmCombine by remember(session, previous) { mutableStateOf(false) }
    val startMs = session.startDateMs
    val endMs = maxOf(session.lastDoseDateMs + 6L * 3_600_000L, startMs + 8L * 3_600_000L)

    val series = remember(session.id, session.doses, showBodyMode) {
        if (showBodyMode == TimelineCurveMode.BODY_AMOUNT) {
            BodyLevelsEngine.sampleHistory(session.doses, startMs, endMs, categoryFor, halfLifeFor, 72).map { s ->
                ChartSeries(s.substance, Color(SubstanceColorEngine.argbFor(s.substance, categoryFor(s.substance))), s.normalizedPoints)
            }
        } else {
            session.doses.groupBy { it.substance }.entries.map { (sub, list) ->
                val cat = categoryFor(sub)
                val hl = halfLifeFor(sub) ?: 240.0
                val dur = DurationProfile(total = DurationRange(hl * 1.8, hl * 2.4)).fillingMissingPhases(cat)
                val shp = TimelineCurveEngine.shapeParams(dur, cat)
                val inputs = list.map { d -> TimelineCurveEngine.DoseCurveInput(d.timestampMs, d.effectiveEndMs, 0.7, shp) }
                val pts = TimelineCurveEngine.sampleCombinedCurve(inputs, startMs, endMs, steps = 80)
                ChartSeries(sub, Color(SubstanceColorEngine.argbFor(sub, cat)), pts.map { it.timestampMs to it.value })
            }
        }
    }

    val effectPreview = remember(session.id, session.doses) {
        val inputs = session.doses.map { d ->
            val mg = DoseQuantity.parse(d.amount, d.unit, d.substance).toMilligrams() ?: d.amount
            EffectEngine.buildDrugInput(d.substance, categoryFor(d.substance), d.timestampMs, mg, halfLifeFor(d.substance), 75.0, 0.75, null)
        }
        EffectEngine.simulate(inputs, startMs, endMs, state.profile.bodyWeightKg, stepMinutes = 30.0)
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
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = NavClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpringIconButton(if (selecting) ::clearSelection else onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                    Text(
                        session.title?.takeIf { it.isNotBlank() } ?: dateFmt.format(Date(session.startDateMs)),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                    )
                    SpringIconButton({ onExportSession(session) }) { Icon(Icons.Rounded.Share, "Export session") }
                    SpringIconButton({ showRename = true }) { Icon(Icons.Rounded.Edit, "Rename") }
                }
            }

            item {
                ChoiceStrip(TimelineCurveMode.entries, showBodyMode, { it.label }) { showBodyMode = it }
            }

            item {
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Crossfade(series, animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                            label = "timeline model") { curves ->
                            MultiCurveChart(
                                series = curves,
                                startMs = startMs,
                                endMs = endMs,
                                nowMs = System.currentTimeMillis(),
                                noteMarkersMs = session.notes.map { it.timestampMs },
                                modifier = Modifier.fillMaxWidth().height(170.dp),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            series.take(4).forEach { s ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(Modifier.size(8.dp).background(s.color, CircleShape))
                                    Text(s.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            if (effectPreview.isNotEmpty()) {
                item {
                    val peakMood = effectPreview.maxByOrNull { kotlin.math.abs(it.mood) } ?: effectPreview.first()
                    val peakFocus = effectPreview.maxByOrNull { kotlin.math.abs(it.focus) } ?: effectPreview.first()
                    val peakBody = effectPreview.maxByOrNull { it.bodyPct } ?: effectPreview.first()
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Modeled effect estimates", style = MaterialTheme.typography.titleMediumEmphasized)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text("Mood", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(peakMood.moodWord, style = MaterialTheme.typography.titleSmallEmphasized)
                                }
                                Column {
                                    Text("Focus", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(peakFocus.focusWord, style = MaterialTheme.typography.titleSmallEmphasized)
                                }
                                Column {
                                    Text("Body", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${peakBody.bodyWord} (${peakBody.bodyPct.toInt()}%)", style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"))
                                }
                            }
                            if (peakBody.deltaHr >= 2.0) {
                                Text(
                                    "Peak modeled HR shift: +${peakBody.deltaHr.toInt()} bpm · Population estimate",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (interactions.isNotEmpty()) {
                item {
                    SectionTitle("Safety & interactions")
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
                                        Text("${f.severity.label}: ${f.substanceA} + ${f.substanceB}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                                        SpringTextButton({ onMuteInteraction(f.pairKey) }) { Text("Mute") }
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
                        Text("Add note")
                    }
                    SpringFilledTonalButton(
                        onClick = { onScheduleCheckIn(60) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.NotificationsActive, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Check-in 1h")
                    }
                }
            }

            item { SectionTitle("Doses") }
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
                            onLongClickLabel = if (isSelected) "Deselect dose" else "Select dose",
                            onLongClick = { toggleDose(d.id) },
                        ) { if (selecting) toggleDose(d.id) else onOpenEntry(d.id) },
                    shape = groupShape(idx, session.doses.size),
                    color = rowColor,
                ) {
                    OptionRow(
                        title = d.displayTitle,
                        detail = "${timeFmt.format(Date(d.timestampMs))} · ${if (d.isUnknownDose) "Unknown" else formatDose(d.amount, d.unit, d.isApproximate, d.amountDeviation)} · ${d.route.displayName}",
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
                item { SectionTitle("Notes & check-ins") }
                itemsIndexed(session.notes.sortedBy { it.timestampMs }, key = { _, n -> n.id }) { idx, n ->
                    Surface(
                        Modifier.fillMaxWidth().cardAction { editingNote = n },
                        shape = groupShape(idx, session.notes.size),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${n.kind.label} · ${timeFmt.format(Date(n.timestampMs))}",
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
                                n.mood?.let { add("Mood $it") }
                                n.energy?.let { add("Energy $it") }
                                n.social?.let { add("Social $it") }
                                n.heartRate?.let { add("${it.toInt()} bpm") }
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
                        ActionRow("Combine with previous session", previousLabel, Icons.Rounded.Merge) {
                            clearSelection()
                            confirmCombine = true
                        }
                    })
                }
            }

            item {
                Group({
                    ActionRow("Recovery & aftercare", "Category-specific hydration, rest, and sleep guidance", Icons.Rounded.Spa, Tone.Secondary, onOpenRecovery)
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
        SessionNoteSheet(
            sessionId = session.id,
            existing = editingNote,
            dismiss = { showNewNote = false; editingNote = null },
            onSave = {
                onSaveNote(it)
                showNewNote = false
                editingNote = null
            },
            onDelete = editingNote?.let { n ->
                { onDeleteNote(n.id); editingNote = null }
            },
        )
    }

    if (showRename) {
        var titleDraft by remember { mutableStateOf(session.title.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("Rename session") },
            text = {
                OutlinedTextField(titleDraft, { titleDraft = it }, label = { Text("Title") }, singleLine = true)
            },
            confirmButton = {
                SpringTextButton({
                    onRename(titleDraft.trim().ifBlank { null })
                    showRename = false
                }) { Text("Save") }
            },
            dismissButton = { SpringTextButton({ showRename = false }) { Text("Cancel") } },
        )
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

    DetailSheet(if (existing == null) "Add session note" else "Edit note", dismiss) {
        ChoiceStrip(SessionNoteKind.entries, kind, { it.label }) { kind = it }
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Note") }, minLines = 3)
        Text("Intensity (Shulgin)", style = MaterialTheme.typography.labelLargeEmphasized)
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
        RatingSlider("Mood", mood) { mood = it }
        RatingSlider("Energy", energy) { energy = it }
        RatingSlider("Social", social) { social = it }
        Text("Did it work?", style = MaterialTheme.typography.labelLargeEmphasized)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(-1 to "Less", 0 to "About right", 1 to "More").forEach { (v, lbl) ->
                SpringFilterChip(worked == v, { worked = if (worked == v) null else v }, { Text(lbl) })
            }
        }
        OutlinedTextField(hrText, { hrText = it.filter { c -> c.isDigit() } }, Modifier.fillMaxWidth(), label = { Text("Heart rate (bpm, optional)") }, singleLine = true)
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
        ) { Text("Save note") }
        if (onDelete != null) {
            SpringTextButton(onDelete, modifier = Modifier.fillMaxWidth()) {
                Text("Delete note", color = MaterialTheme.colorScheme.error)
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
    var timestampMs by rememberSaveable(entry.id, entry.timestampMs) { mutableLongStateOf(entry.timestampMs) }
    val amount = if (isUnknown) 0.0 else parseDraftAmount(amountText)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = NavClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SpringIconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    Text(entry.displayTitle, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmallEmphasized)
                    SpringTextButton({ onOpenSubstance(entry.substance) }) { Text("Info") }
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
                        label = { Text("Amount") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Unit") },
                        singleLine = true,
                        modifier = Modifier.width(100.dp),
                    )
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpringFilterChip(isApprox, { isApprox = !isApprox }, { Text("Approximate") })
                    SpringFilterChip(isUnknown, { isUnknown = !isUnknown }, { Text("Unknown amount") })
                }
            }
            item {
                Text("Route", style = MaterialTheme.typography.titleSmallEmphasized)
                FlowRowCompat(RouteOfAdministration.entries) { r ->
                    SpringFilterChip(route == r, { route = r }, { Text(r.shortName) })
                }
            }
            if (route == RouteOfAdministration.ORAL) {
                item {
                    Text("Meal state", style = MaterialTheme.typography.titleSmallEmphasized)
                    MealChips(meal) { meal = it }
                }
            }
            item {
                OutlinedTextField(tagsText, { tagsText = it }, Modifier.fillMaxWidth(), label = { Text("Tags (comma separated)") }, singleLine = true)
            }
            item {
                OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Notes") }, minLines = 2)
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
                ) { Text("Save changes") }
            }
            item {
                SpringTextButton({ confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Delete entry", color = MaterialTheme.colorScheme.error)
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
        SpringFilterChip(selected, { onChange(if (selected) null else choice) }, { Text(choice.displayName) })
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
