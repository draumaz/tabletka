package xyz.draumaz.tabletka.features.journal

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.*
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale

enum class JournalViewMode(val label: String) {
    SESSIONS("Sessions"),
    TIMELINE("Timeline"),
    GROUPED("Grouped"),
}

@Composable
fun JournalScreen(
    state: JournalState,
    categoryFor: (String) -> SubstanceCategory,
    halfLifeFor: (String) -> Double?,
    onOpenQuickLog: (String?) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSession: (String) -> Unit,
    onOpenEntry: (String) -> Unit,
    onOpenInteractions: () -> Unit,
    onCheckOffMed: (DailyDoseItem, Int) -> Unit,
    onOpenMyMeds: () -> Unit,
    obscured: Boolean = false,
) {
    var mode by rememberSaveable { mutableStateOf(JournalViewMode.SESSIONS) }
    var filterSubstance by rememberSaveable { mutableStateOf<String?>(null) }
    var filterCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var filterTag by rememberSaveable { mutableStateOf<String?>(null) }
    var showFilterSheet by rememberSaveable { mutableStateOf(false) }

    val hasFilters = filterSubstance != null || filterCategory != null || filterTag != null
    // Resolve against the full journal. Filtering out the current session must not promote an older one.
    val activeSession = remember(state.activeNow, state.sessions) {
        val id = BodyLevelsEngine.activeSessionId(state.activeNow, state.sessions)
        state.sessions.firstOrNull { it.id == id }
    }
    // Some rows can still be active from an earlier session. Use each row's own
    // latest intake, including its route and duration, for the estimated phase.
    val activeDoses = state.activeNow.map { it.lastDose }
    val phasesByDose = remember(activeDoses, state.effectProfiles, state.summaries) {
        activeDoses.associate { dose ->
            dose.id to DoseProjection(
                dose, state.effectProfiles[dose.id], halfLifeFor(dose.substance), categoryFor(dose.substance),
            ).phases
        }
    }
    val latestDose = BodyLevelsEngine.latestActiveDose(state.activeNow)

    val filteredDoses = remember(state.doses, filterSubstance, filterCategory, filterTag) {
        if (!hasFilters) state.doses else state.doses.filter { d ->
            (filterSubstance == null || d.substance.equals(filterSubstance, true)) &&
                (filterCategory == null || categoryFor(d.substance).displayName == filterCategory) &&
                (filterTag == null || d.tags.any { it.equals(filterTag, true) })
        }
    }
    val filteredSessions = remember(state.sessions, filterSubstance, filterCategory, filterTag) {
        if (!hasFilters) state.sessions
        else state.sessions.filter { s ->
            s.doses.any { d ->
                (filterSubstance == null || d.substance.equals(filterSubstance, true)) &&
                    (filterCategory == null || categoryFor(d.substance).displayName == filterCategory) &&
                    (filterTag == null || d.tags.any { it.equals(filterTag, true) })
            }
        }
    }

    val nowMs = sessionClock(Long.MAX_VALUE, remember(phasesByDose) { phasesByDose.values.flatten() })
    val todayStart = remember(nowMs, state.profile.dayStartsAtHour) {
        AdherenceEngine.journalDayStartMs(nowMs, state.profile.dayStartsAtHour)
    }
    val todayAdherence = remember(state.dailyItems, state.doses, todayStart, nowMs) {
        AdherenceEngine.summarizeDay(state.dailyItems, state.doses, todayStart, nowMs, state.profile.dayStartsAtHour)
    }

    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            state = list,
            modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = NavClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "title") {
                PageTitle(stringResource(R.string.app_name)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpringIconButton(
                            onClick = { showFilterSheet = true },
                            modifier = Modifier.size(48.dp).background(
                                if (hasFilters) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                CircleShape,
                            ),
                        ) {
                            Icon(
                                Icons.Rounded.FilterList,
                                contentDescription = "Filter journal",
                                tint = if (hasFilters) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        SpringIconButton(
                            onClick = onOpenSearch,
                            modifier = Modifier.size(48.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.search))
                        }
                    }
                }
            }

            if (hasFilters) {
                item(key = "active_filters") {
                    val chips = buildList<Pair<String, () -> Unit>> {
                        filterSubstance?.let { add(it to { filterSubstance = null }) }
                        filterCategory?.let { add(it to { filterCategory = null }) }
                        filterTag?.let { add("#$it" to { filterTag = null }) }
                    }
                    FlowRowCompat(chips) { (label, clear) ->
                        val source = remember { MutableInteractionSource() }
                        val tap = rememberKeyTap()
                        InputChip(
                            selected = true,
                            interactionSource = source,
                            modifier = Modifier.pressScale(source, 0.92f),
                            onClick = { tap(); clear() },
                            label = { Text(label) },
                            trailingIcon = { Icon(Icons.Rounded.Close, "Remove filter", Modifier.size(16.dp)) },
                        )
                    }
                }
            }

            // Active interaction alert strip (if any)
            if (state.activeInteractions.isNotEmpty()) {
                item(key = "interactions_banner") {
                    val worst = state.activeInteractions.first()
                    val isSevere = worst.severity == InteractionSeverity.DANGEROUS
                    val bg = if (isSevere) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer
                    val fg = if (isSevere) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer
                    Surface(
                        Modifier.fillMaxWidth().cardAction { onOpenInteractions() },
                        shape = RoundedCornerShape(24.dp),
                        color = bg,
                        contentColor = fg,
                    ) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Rounded.Warning, null)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${worst.severity.label}: ${worst.substanceA} + ${worst.substanceB}",
                                    style = MaterialTheme.typography.titleSmallEmphasized,
                                )
                                Text(
                                    if (state.activeInteractions.size > 1) "${worst.summary.take(75)}… (+${state.activeInteractions.size - 1} more)"
                                    else worst.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(Icons.Rounded.ChevronRight, null)
                        }
                    }
                }
            }

            // Hero: Active Now or calm TabletkaArt CTA
            item(key = "hero") {
                if (state.activeNow.isEmpty()) {
                    Hero(
                        title = if (state.doses.isEmpty()) "Ready to log" else "All clear",
                        action = stringResource(R.string.log_dose),
                        icon = Icons.Rounded.Add,
                        onClick = { onOpenQuickLog(null) },
                    ) {
                        CompositionLocalProvider(LocalScrolling provides list.isScrollInProgress) {
                            TabletkaArt(stateKey = state.doses.size, running = !obscured && !showFilterSheet)
                        }
                    }
                } else {
                    ActiveNowHeroCard(
                        active = state.activeNow,
                        phasesByDose = phasesByDose,
                        nowMs = nowMs,
                        session = activeSession,
                        activeDoseId = latestDose?.id,
                        effectProfiles = state.effectProfiles,
                        mode = state.profile.timelineCurveMode,
                        categoryFor = categoryFor,
                        halfLifeFor = halfLifeFor,
                        onOpenSession = onOpenSession,
                        onLogDose = { onOpenQuickLog(null) },
                    )
                }
            }

            // Today's My Meds card (hidden when empty)
            if (todayAdherence.slots.isNotEmpty()) {
                item(key = "mymeds") {
                    Surface(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Today's meds", Modifier.weight(1f), style = MaterialTheme.typography.titleMediumEmphasized)
                                Text(
                                    "${todayAdherence.takenCount}/${todayAdherence.dueCount}",
                                    style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                SpringTextButton(onClick = onOpenMyMeds) { Text("Manage") }
                            }
                            todayAdherence.slots.forEach { slot ->
                                val fill by animateColorAsState(
                                    if (slot.isTaken) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    MaterialTheme.motionScheme.defaultEffectsSpec(), label = "medication status",
                                )
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(fill)
                                        .cardAction(enabled = !slot.isTaken) { onCheckOffMed(slot.item, slot.slotMinutes) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    val ink = if (slot.isTaken) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    CompositionLocalProvider(LocalContentColor provides ink) {
                                        StateIcon(if (slot.isTaken) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(slot.item.substance, style = MaterialTheme.typography.titleSmallEmphasized)
                                        Text(
                                            "${slot.item.amount.doseFormatted()} ${slot.item.unit} · ${AdherenceEngine.formatMinutes(slot.slotMinutes)}",
                                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (!slot.isTaken) {
                                        Text("Log", style = MaterialTheme.typography.labelLargeEmphasized, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // View mode strip
            item(key = "mode_strip") {
                ChoiceStrip(JournalViewMode.entries, mode, { it.label }) { mode = it }
            }

            val empty = if (mode == JournalViewMode.SESSIONS) filteredSessions.isEmpty() else filteredDoses.isEmpty()
            if (empty) {
                item(key = "empty") { EmptyJournal(mode, hasFilters, Modifier.animateItem()) }
            } else when (mode) {
                JournalViewMode.SESSIONS -> {
                    itemsIndexed(filteredSessions, key = { _, s -> s.id }) { idx, session ->
                        SessionRowCard(
                            session = session,
                            activeDose = if (session.id == activeSession?.id) latestDose else null,
                            nowMs = nowMs,
                            effectProfiles = state.effectProfiles,
                            shape = groupShape(idx, filteredSessions.size),
                            categoryFor = categoryFor,
                            halfLifeFor = halfLifeFor,
                            onClick = { onOpenSession(session.id) },
                        )
                    }
                }
                JournalViewMode.TIMELINE -> {
                    val recent = filteredDoses.take(40)
                    itemsIndexed(recent, key = { _, d -> "tl_${d.id}" }) { idx, dose ->
                        TimelineBubbleRow(dose, categoryFor(dose.substance), groupShape(idx, recent.size)) { onOpenEntry(dose.id) }
                    }
                }
                JournalViewMode.GROUPED -> {
                    val grouped = filteredDoses.groupBy { it.substance }.entries.sortedByDescending { it.value.size }
                    itemsIndexed(grouped, key = { _, e -> "grp_${e.key}" }) { idx, (name, list) ->
                        val latest = list.maxByOrNull { it.timestampMs }
                        Surface(
                            Modifier.animateItem().fillMaxWidth().cardAction { latest?.let { onOpenEntry(it.id) } },
                            shape = groupShape(idx, grouped.size),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            OptionRow(
                                title = name,
                                detail = "${list.size} ${if (list.size == 1) "entry" else "entries"} · Last ${latest?.let { formatRelativeTime(it.timestampMs, nowMs) } ?: ""}",
                                leading = {
                                    Box(Modifier.size(46.dp).background(Color(SubstanceColorEngine.argbFor(name, categoryFor(name))).copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                                        Box(Modifier.size(16.dp).background(Color(SubstanceColorEngine.argbFor(name, categoryFor(name))), CircleShape))
                                    }
                                },
                                trailing = {
                                    Text(
                                        latest?.let { if (it.isUnknownDose) "?" else "${it.amount.doseFormatted()} ${it.unit}" }.orEmpty(),
                                        style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                                    )
                                },
                            )
                        }
                    }
                }
            }

            item(key = "disclaimer") {
                Text(
                    stringResource(R.string.medical_disclaimer),
                    Modifier.animateItem().padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showFilterSheet) {
        val availableSubstances = remember(state.doses) { state.doses.map { it.substance }.distinct().sorted() }
        val availableCategories = remember(availableSubstances, state.summaries) { availableSubstances.map { categoryFor(it).displayName }.distinct().sorted() }
        val availableTags = remember(state.doses) { state.doses.flatMap { it.tags }.distinct().sorted() }
        DetailSheet("Filter journal", { showFilterSheet = false }) {
            if (availableSubstances.isEmpty()) {
                Text("Log entries first to filter by substance, class, or tag.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("Substance", style = MaterialTheme.typography.titleSmallEmphasized)
                FlowRowCompat(availableSubstances.take(24)) { sub ->
                    SpringFilterChip(filterSubstance == sub, { filterSubstance = if (filterSubstance == sub) null else sub }, { Text(sub) })
                }
                Text("Class", style = MaterialTheme.typography.titleSmallEmphasized)
                FlowRowCompat(availableCategories) { cat ->
                    SpringFilterChip(filterCategory == cat, { filterCategory = if (filterCategory == cat) null else cat }, { Text(cat) })
                }
                if (availableTags.isNotEmpty()) {
                    Text("Tag", style = MaterialTheme.typography.titleSmallEmphasized)
                    FlowRowCompat(availableTags.take(20)) { tag ->
                        SpringFilterChip(filterTag == tag, { filterTag = if (filterTag == tag) null else tag }, { Text("#$tag") })
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasFilters) {
                        SpringOutlinedButton({
                            filterSubstance = null; filterCategory = null; filterTag = null
                        }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text("Clear all")
                        }
                    }
                    SpringButton({ showFilterSheet = false }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text("Done")
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyJournal(mode: JournalViewMode, filtered: Boolean, modifier: Modifier) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        AnimatedContent(mode, modifier = Modifier.padding(24.dp), label = "empty journal") { view ->
            val (title, explanation) = when (view) {
                JournalViewMode.SESSIONS -> "No entries yet" to
                    "Tap Log dose to get started. Your journal stays on this device."
                JournalViewMode.TIMELINE -> "Timeline is empty" to
                    "Your entries will appear here in time order."
                JournalViewMode.GROUPED -> "No groups yet" to
                    "Entries for the same substance will appear together here."
            }
            Column(
                Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(if (filtered) "No matching entries" else title, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMediumEmphasized)
                Text(if (filtered) "Clear a filter chip to see more entries." else explanation,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    minLines = 2)
            }
        }
    }
}

@Composable
private fun ActiveNowHeroCard(
    active: List<ActiveSubstanceState>,
    phasesByDose: Map<String, List<PhaseWindow>>,
    nowMs: Long,
    session: Session?,
    activeDoseId: String?,
    effectProfiles: Map<String, DurationProfile>,
    mode: TimelineCurveMode,
    categoryFor: (String) -> SubstanceCategory,
    halfLifeFor: (String) -> Double?,
    onOpenSession: (String) -> Unit,
    onLogDose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().cardAction(enabled = session != null) { session?.let { onOpenSession(it.id) } },
        shape = RoundedCornerShape(40.dp),
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.active_now), Modifier.padding(end = 8.dp), style = MaterialTheme.typography.labelLargeEmphasized)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${active.size} modeled",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    )
                    if (session != null) {
                        Icon(Icons.Rounded.ChevronRight, "Open current session", Modifier.padding(start = 6.dp).size(20.dp))
                    }
                }
            }
            if (session != null && activeDoseId != null) {
                val projection = rememberSessionProjection(session, categoryFor, halfLifeFor, effectProfiles)
                ActiveSessionChart(session, projection, mode, nowMs, activeDoseId)
            }
            // Keep the amount bars on one scale even with different phase names.
            val phases = active.map { phasesByDose[it.lastDose.id].orEmpty().phaseAt(nowMs)?.phase }
            val amountOnly = stringResource(R.string.amount_only)
            val phaseStyle = MaterialTheme.typography.labelMediumEmphasized
            val measurer = rememberTextMeasurer()
            val labelWidth = with(LocalDensity.current) {
                phases.maxOf { measurer.measure(it?.label ?: amountOnly, phaseStyle).size.width }.toDp()
            }
            active.forEachIndexed { index, st ->
                val dot = colors.activeChartColor(Color(SubstanceColorEngine.argbFor(st.substance, categoryFor(st.substance))))
                val phase = phases[index]
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).background(dot, CircleShape))
                            Text(st.substance, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMediumEmphasized)
                        }
                        val bacSuffix = st.estimatedBac?.let { " · BAC %.3f".format(it) }.orEmpty()
                        Text(
                            "est. ${st.remainingAmount.doseFormatted()} ${st.unit}$bacSuffix",
                            style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                        )
                    }
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier.background(colors.onPrimaryContainer.copy(alpha = 0.10f), CircleShape)
                                .padding(horizontal = 9.dp, vertical = 4.dp).width(labelWidth + 21.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(phase?.icon ?: Icons.Rounded.Schedule, null, Modifier.size(16.dp))
                            Text(phase?.label ?: amountOnly, style = phaseStyle)
                        }
                        // Wrap below the label only if less than 72 dp is available for the bar.
                        Box(Modifier.weight(1f).widthIn(min = 72.dp).height(8.dp)) {
                            LinearProgressIndicator(
                                progress = { st.fractionRemaining.toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier.matchParentSize().clip(CircleShape),
                                color = colors.onPrimaryContainer,
                                trackColor = colors.onPrimaryContainer.copy(alpha = 0.18f),
                            )
                        }
                    }
                }
            }
            SpringButton(
                onClick = onLogDose,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                colors = ButtonDefaults.buttonColors(colors.onPrimaryContainer, colors.primaryContainer),
            ) {
                Icon(Icons.Rounded.Add, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.log_dose), style = MaterialTheme.typography.titleMediumEmphasized)
            }
        }
    }
}

@Composable
private fun ActiveSessionHeader(session: Session, dose: DoseEntry, category: SubstanceCategory) {
    val colors = MaterialTheme.colorScheme
    val label = MaterialTheme.typography.labelSmallEmphasized
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.padding(end = 8.dp).background(colors.primary, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(Icons.Rounded.GraphicEq, null, Modifier.size(16.dp), tint = colors.onPrimary)
            Text(stringResource(R.string.active_now), style = label, color = colors.onPrimary)
        }
        if (session.doses.size > 1) {
            val color = Color(SubstanceColorEngine.argbFor(dose.substance, category))
            val time = sessionTimeLabel(dose.timestampMs, session.startDateMs, ZoneId.systemDefault())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(8.dp).background(color, CircleShape))
                Text("${dose.substance} · $time", style = label.copy(fontFeatureSettings = "tnum"))
            }
        }
    }
}

@Composable
private fun LazyItemScope.SessionRowCard(
    session: Session,
    activeDose: DoseEntry?,
    nowMs: Long,
    effectProfiles: Map<String, DurationProfile>,
    shape: RoundedCornerShape,
    categoryFor: (String) -> SubstanceCategory,
    halfLifeFor: (String) -> Double?,
    onClick: () -> Unit,
) {
    val dateFmt = remember { SimpleDateFormat("EEE, MMM d · HH:mm", Locale.getDefault()) }
    val uniqueSubs = remember(session.doses) { session.doses.map { it.substance }.distinct() }
    val active = activeDose != null

    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.animateItem().fillMaxWidth().cardAction(onClick = onClick),
        shape = shape,
        color = colors.surfaceContainer,
        border = if (active) BorderStroke(1.5.dp, colors.primary) else null,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (activeDose != null) {
                ActiveSessionHeader(session, activeDose, categoryFor(activeDose.substance))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (session.isMaintenance) {
                    Icon(Icons.Rounded.Medication, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    session.title?.takeIf { it.isNotBlank() }
                        ?: if (session.isMaintenance) "Medications" else dateFmt.format(Date(session.startDateMs)),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${session.doses.size} ${if (session.doses.size == 1) "dose" else "doses"}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                uniqueSubs.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (active || !session.isMaintenance) {
                val projection = rememberSessionProjection(session, categoryFor, halfLifeFor, effectProfiles)
                SessionRowChart(projection, activeDose?.id, nowMs)
            }
        }
    }
}

@Composable
private fun LazyItemScope.TimelineBubbleRow(
    dose: DoseEntry,
    category: SubstanceCategory,
    shape: RoundedCornerShape,
    onClick: () -> Unit,
) {
    val timeFmt = remember { SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()) }
    val col = Color(SubstanceColorEngine.argbFor(dose.substance, category))
    Surface(Modifier.animateItem().fillMaxWidth().cardAction(onClick = onClick), shape = shape, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.width(78.dp), horizontalAlignment = Alignment.End) {
                Text(timeFmt.format(Date(dose.timestampMs)), style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(Modifier.size(12.dp).background(col, CircleShape))
            Column(Modifier.weight(1f)) {
                Text(dose.displayTitle, style = MaterialTheme.typography.titleSmallEmphasized)
                val amt = if (dose.isUnknownDose) "Unknown amount" else formatDose(dose.amount, dose.unit, dose.isApproximate, dose.amountDeviation)
                Text("$amt · ${dose.route.displayName}", style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

fun formatRelativeTime(timestampMs: Long, nowMs: Long): String {
    val diffMin = ((nowMs - timestampMs) / 60_000L).coerceAtLeast(0L)
    return when {
        diffMin < 1 -> "just now"
        diffMin < 60 -> "${diffMin}m ago"
        diffMin < 1440 -> "${diffMin / 60}h ago"
        else -> "${diffMin / 1440}d ago"
    }
}
