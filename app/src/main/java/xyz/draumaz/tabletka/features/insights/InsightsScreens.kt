package xyz.draumaz.tabletka.features.insights

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class InsightRoute(val title: String) {
    USAGE("Usage statistics"),
    ADHERENCE("Adherence calendar"),
    IN_YOUR_BODY("In your body"),
    EFFECTS_7D("7-day effects"),
    TOLERANCE("Modeled tolerance"),
    HORMONES("Hormone levels"),
    PATTERNS("Patterns & notes"),
    REPORTS("Reports & exports"),
}

@Composable
fun PageScope.InsightsScreen(
    state: JournalState,
    onOpenInsight: (InsightRoute) -> Unit,
) {
    Panels(
        first = {
            PageTitle(stringResource(R.string.insights))
            SectionTitle("Live models")
            Group(
                {
                    ActionRow(
                        "In your body",
                        if (state.activeNow.isEmpty()) "Nothing modeled active right now"
                        else "${state.activeNow.size} active · ${state.activeNow.joinToString(", ") { it.substance }.take(40)}",
                        Icons.Rounded.Waves,
                        Tone.Primary,
                    ) { onOpenInsight(InsightRoute.IN_YOUR_BODY) }
                },
                {
                    ActionRow(
                        "7-day effects & sleep",
                        "Mood, focus, body load, and sleep horizon",
                        Icons.Rounded.AutoGraph,
                        Tone.Secondary,
                    ) { onOpenInsight(InsightRoute.EFFECTS_7D) }
                },
                {
                    ActionRow(
                        "Modeled tolerance",
                        if (state.toleranceSnapshots.isEmpty()) "No active shifts"
                        else "${state.toleranceSnapshots.size} receptor classes elevated",
                        Icons.AutoMirrored.Rounded.TrendingUp,
                        Tone.Tertiary,
                    ) { onOpenInsight(InsightRoute.TOLERANCE) }
                },
            )
        },
        second = {
            SectionTitle("History & reports")
            Group(
                { ActionRow("Usage statistics", "${state.doses.size} total entries", Icons.Rounded.BarChart, Tone.Primary) { onOpenInsight(InsightRoute.USAGE) } },
                { ActionRow("Adherence calendar", "Month view without streak pressure", Icons.Rounded.CalendarMonth, Tone.Secondary) { onOpenInsight(InsightRoute.ADHERENCE) } },
                { ActionRow("Hormone levels", "Depot curves & ${state.labs.size} lab points", Icons.Rounded.Biotech, Tone.Tertiary) { onOpenInsight(InsightRoute.HORMONES) } },
                { ActionRow("Patterns & worked ratings", "Co-exposure pairs and note feedback", Icons.Rounded.Insights, Tone.Primary) { onOpenInsight(InsightRoute.PATTERNS) } },
                { ActionRow("Clinical reports", "Export PDF, Markdown, or CSV", Icons.Rounded.Description, Tone.Secondary) { onOpenInsight(InsightRoute.REPORTS) } },
            )
            Text(
                stringResource(R.string.medical_disclaimer),
                Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}

@Composable
private fun InsightFrame(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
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
                }
            }
            item { Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content) }
        }
    }
}

@Composable
fun UsageStatsScreen(state: JournalState, categoryFor: (String) -> SubstanceCategory, onBack: () -> Unit) {
    val ranges = listOf(7 to "7D", 30 to "30D", 90 to "90D", 365 to "1Y")
    var days by remember { mutableIntStateOf(30) }
    val nowMs = System.currentTimeMillis()
    val filtered = remember(state.doses, days) {
        val cut = nowMs - days * 86_400_000L
        state.doses.filter { it.timestampMs >= cut }
    }
    val byHour = remember(filtered) {
        val buckets = IntArray(12)
        val cal = Calendar.getInstance()
        filtered.forEach { d ->
            cal.timeInMillis = d.timestampMs
            buckets[cal.get(Calendar.HOUR_OF_DAY) / 2]++
        }
        buckets.mapIndexed { i, count -> "${i * 2}h" to count.toFloat() }
    }
    val byClass = remember(filtered) {
        filtered.groupBy { categoryFor(it.substance).displayName }.entries.sortedByDescending { it.value.size }
    }
    val topSubs = remember(filtered) {
        filtered.groupBy { it.substance }.entries.sortedByDescending { it.value.size }.take(10)
    }

    InsightFrame("Usage statistics", onBack) {
        ChoiceStrip(ranges, ranges.first { it.first == days }, { it.second }) { days = it.first }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Entries", filtered.size.toString(), Modifier.weight(1f))
            StatTile("Substances", topSubs.size.toString(), Modifier.weight(1f))
            StatTile("Sessions", state.sessions.count { it.startDateMs >= nowMs - days * 86_400_000L }.toString(), Modifier.weight(1f))
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Time of day", style = MaterialTheme.typography.titleMediumEmphasized)
                BarSeriesChart(byHour)
            }
        }
        if (byClass.isNotEmpty()) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Class mix", style = MaterialTheme.typography.titleMediumEmphasized)
                    byClass.forEach { (cls, list) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(cls, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text(list.size.toString(), style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val motion = MaterialTheme.motionScheme
            AnimatedContent(value, transitionSpec = {
                (slideInVertically(motion.fastSpatialSpec()) { it / 4 } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                    (slideOutVertically(motion.fastSpatialSpec()) { -it / 4 } + fadeOut(motion.fastEffectsSpec()))
            }, label = "statistic") { count ->
                Text(count, style = MaterialTheme.typography.headlineSmallEmphasized.copy(fontFeatureSettings = "tnum"))
            }
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun AdherenceScreen(state: JournalState, onCheckOffSlot: (DailyDoseItem, Int) -> Unit, onBack: () -> Unit) {
    val nowMs = System.currentTimeMillis()
    var monthOffset by remember { mutableIntStateOf(0) }
    val monthDays = remember(state.dailyItems, state.doses, monthOffset, state.profile.splitDaysAtNoon, state.profile.dayStartsAtHour) {
        val c = Calendar.getInstance().apply {
            add(Calendar.MONTH, monthOffset)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, state.profile.dayStartsAtHour)
            set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val maxDay = c.getActualMaximum(Calendar.DAY_OF_MONTH)
        List(maxDay) { d ->
            val startMs = c.timeInMillis
            c.add(Calendar.DAY_OF_MONTH, 1)
            AdherenceEngine.summarizeDay(
                state.dailyItems, state.doses, startMs, nowMs,
                boundaryHour = state.profile.dayStartsAtHour,
                splitAtNoon = state.profile.splitDaysAtNoon,
            )
        }
    }
    var selected by remember(monthDays) { mutableStateOf<DayAdherenceSummary?>(null) }
    val monthLabel = remember(monthOffset) {
        val c = Calendar.getInstance().apply { add(Calendar.MONTH, monthOffset) }
        SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(c.time)
    }
    val activeLocale = LocalLocale.current.platformLocale

    InsightFrame("Adherence calendar", onBack) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SpringIconButton({ monthOffset-- }) { Icon(Icons.Rounded.ChevronLeft, "Previous month") }
            Crossfade(monthLabel, Modifier.weight(1f), MaterialTheme.motionScheme.defaultEffectsSpec(),
                label = "month title") { title ->
                Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
            }
            SpringIconButton({ monthOffset++ }) { Icon(Icons.Rounded.ChevronRight, "Next month") }
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            val motion = MaterialTheme.motionScheme
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            AnimatedContent(
                targetState = monthDays,
                contentKey = { it.first().dayStartMs },
                transitionSpec = {
                    val forward = targetState.first().dayStartMs > initialState.first().dayStartMs
                    val sign = if (forward != rtl) 1 else -1
                    (slideInHorizontally(motion.defaultSpatialSpec()) { sign * it / 5 } +
                        fadeIn(motion.defaultEffectsSpec())) togetherWith
                        (slideOutHorizontally(motion.defaultSpatialSpec()) { -sign * it / 5 } +
                            fadeOut(motion.fastEffectsSpec()))
                },
                label = "calendar",
            ) { days ->
                AdherenceMonthGrid(days, selected?.dayStartMs, { selected = it },
                    Modifier.inactiveIf(days !== monthDays).padding(14.dp))
            }
        }
        selected?.let { day ->
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${SimpleDateFormat("EEE, MMM d", activeLocale).format(Date(day.dayStartMs))} · ${day.takenCount}/${day.dueCount}",
                        style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"),
                    )
                    if (day.slots.isEmpty()) Text("No scheduled items due.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    day.slots.forEach { slot ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${slot.item.substance} (${AdherenceEngine.formatMinutes(slot.slotMinutes)})",
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (slot.isTaken) Text("Logged", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLargeEmphasized)
                            else SpringTextButton({ onCheckOffSlot(slot.item, slot.slotMinutes) }) { Text("Log") }
                        }
                    }
                }
            }
        }
        Text(
            "No streaks or guilt counters — just an honest calendar of what you logged.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun InYourBodyScreen(state: JournalState, categoryFor: (String) -> SubstanceCategory, halfLifeFor: (String) -> Double?, onBack: () -> Unit) {
    val nowMs = System.currentTimeMillis()
    val startMs = nowMs - 7L * 86_400_000L
    val series = remember(state.doses) {
        BodyLevelsEngine.sampleHistory(state.doses, startMs, nowMs, categoryFor, halfLifeFor, 96).map { s ->
            ChartSeries(s.substance, Color(SubstanceColorEngine.argbFor(s.substance, categoryFor(s.substance))), s.normalizedPoints)
        }
    }
    val bedtimeMs = remember(state.profile.bedtimeMinutes) {
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, state.profile.bedtimeMinutes / 60)
            set(Calendar.MINUTE, state.profile.bedtimeMinutes % 60)
            if (timeInMillis < nowMs) add(Calendar.DAY_OF_YEAR, 1)
        }
        c.timeInMillis
    }
    val caffeineBed = remember(state.doses, bedtimeMs) { BodyLevelsEngine.caffeineAtBedtimeMg(state.doses, bedtimeMs) }
    val activeLocale = LocalLocale.current.platformLocale

    InsightFrame("In your body", onBack) {
        if (state.activeNow.isNotEmpty()) {
            SectionTitle("Currently modeled active")
            state.activeNow.forEach { st ->
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth()) {
                            Text(st.substance, Modifier.weight(1f), style = MaterialTheme.typography.titleMediumEmphasized)
                            Text("est. ${st.remainingAmount.doseFormatted()} ${st.unit}", style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
                        }
                        LinearProgressIndicator(
                            progress = { st.fractionRemaining.toFloat() },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                        )
                        val clearStr = SimpleDateFormat("EEE HH:mm", activeLocale).format(Date(st.estimatedClearMs))
                        Text(
                            "${(st.fractionRemaining * 100).toInt()}% of occasion · clears ~$clearStr${st.estimatedBac?.let { " · est. BAC %.3f g/dL".format(it) } ?: ""}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (caffeineBed >= 1.0) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    "Estimated caffeine at bedtime (${AdherenceEngine.formatMinutes(state.profile.bedtimeMinutes)}): ${caffeineBed.doseFormatted()} mg",
                    Modifier.padding(14.dp),
                    style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        if (series.isNotEmpty()) {
            SectionTitle("7-day relative body load")
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MultiCurveChart(series, Modifier.fillMaxWidth().height(180.dp), startMs, nowMs, nowMs)
                    Text("Normalized to each substance's own peak so different units share one axis.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun EffectInsightsScreen(state: JournalState, categoryFor: (String) -> SubstanceCategory, halfLifeFor: (String) -> Double?, onBack: () -> Unit) {
    val nowMs = System.currentTimeMillis()
    val startMs = nowMs - 3L * 86_400_000L
    val endMs = nowMs + 4L * 86_400_000L
    val bands = remember(state.doses, state.profile.bodyWeightKg) {
        val inputs = state.doses.filter { it.timestampMs >= startMs - 86_400_000L }.map { d ->
            val mg = DoseQuantity.parse(d.amount, d.unit, d.substance).toMilligrams() ?: d.amount
            EffectEngine.buildDrugInput(d.substance, categoryFor(d.substance), d.timestampMs, mg, halfLifeFor(d.substance), 75.0, 0.75, null)
        }
        EffectEngine.simulateWithBands(inputs, startMs, endMs, state.profile.bodyWeightKg, stepMinutes = 120.0)
    }

    InsightFrame("7-day effects & sleep", onBack) {
        Text("27-point quadrature projection (10th–90th percentile uncertainty bands). Population estimates only.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (bands.isNotEmpty()) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Mood axis", style = MaterialTheme.typography.titleSmallEmphasized)
                    BandAreaChart(bands.map { Triple(it.timestampMs, it.moodMedian, it.moodP10 to it.moodP90) }, -1.5, 1.5, Color(0xFFBA68C8), Modifier.fillMaxWidth().height(120.dp))
                }
            }
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Focus & fatigue axis", style = MaterialTheme.typography.titleSmallEmphasized)
                    BandAreaChart(bands.map { Triple(it.timestampMs, it.focusMedian, it.focusP10 to it.focusP90) }, -3.6, 3.6, Color(0xFF4FC3F7), Modifier.fillMaxWidth().height(120.dp))
                }
            }
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Body / autonomic load (%)", style = MaterialTheme.typography.titleSmallEmphasized)
                    BandAreaChart(bands.map { Triple(it.timestampMs, it.bodyMedian, it.bodyP10 to it.bodyP90) }, 0.0, 100.0, Color(0xFFFFB74D), Modifier.fillMaxWidth().height(120.dp))
                }
            }
        }
    }
}

@Composable
fun ToleranceScreen(state: JournalState, onBack: () -> Unit) {
    val nowMs = System.currentTimeMillis()
    InsightFrame("Modeled tolerance", onBack) {
        Text("Estimated receptor right-shifts from up to 365 days of logged doses. Individual kinetics vary widely.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.toleranceSnapshots.isEmpty()) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Text("No elevated tolerance shifts modeled right now.", Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            val primaryColor = MaterialTheme.colorScheme.primary
            state.toleranceSnapshots.forEach { snap ->
                val proj = remember(snap, primaryColor) {
                    val pts = ToleranceEngine.projectRecovery(snap, nowMs, horizonDays = 14, steps = 40)
                    val maxS = (pts.maxOfOrNull { it.shift } ?: 2.0).coerceAtLeast(1.5)
                    ChartSeries(snap.receptorClass.displayName, primaryColor, pts.map { it.timestampMs to ((it.shift - 1.0) / (maxS - 1.0)).coerceIn(0.0, 1.0) })
                }
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth()) {
                            Text(snap.receptorClass.displayName, Modifier.weight(1f), style = MaterialTheme.typography.titleMediumEmphasized)
                            Text("×${"%.2f".format(snap.shift)}", style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
                        }
                        Text(
                            "Est. sensitivity ${snap.sensitivityPct}% · Band ×${"%.2f".format(snap.shiftLow)}–×${"%.2f".format(snap.shiftHigh)} · Confidence: ${snap.receptorClass.confidence.label}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (snap.recoveryHours > 0.5) {
                            Text(
                                "Modeled decay toward baseline: ~${formatDurationShort(snap.recoveryHours * 60.0)}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            )
                        }
                        MultiCurveChart(listOf(proj), Modifier.fillMaxWidth().height(72.dp))
                        if (snap.contributors.isNotEmpty()) {
                            Text("Contributors: ${snap.contributors.joinToString(", ") { it.substance }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HormoneLevelsScreen(
    state: JournalState,
    esters: List<EsterPkProfile>,
    onSaveLab: (LabMeasurement) -> Unit,
    onDeleteLab: (String) -> Unit,
    onBack: () -> Unit,
) {
    var showAddLab by remember { mutableStateOf(false) }
    var analyte by remember { mutableStateOf("estradiol") }
    val activeLocale = LocalLocale.current.platformLocale
    val selectedEsters = esters.filter { it.analyte == analyte }
    val unitLabel = selectedEsters.firstOrNull()?.canonicalUnit ?: if (analyte == "estradiol") "pg/mL" else "ng/dL"

    val matchingDoses = remember(state.doses, selectedEsters) {
        state.doses.mapNotNull { d ->
            val ester = selectedEsters.firstOrNull { d.substance.contains(it.name, true) || d.productName?.contains(it.name, true) == true } ?: return@mapNotNull null
            val mg = DoseQuantity.parse(d.amount, d.unit, d.substance).toMilligrams() ?: return@mapNotNull null
            Triple(d.timestampMs, mg, ester)
        }
    }
    val nowMs = System.currentTimeMillis()
    val startMs = nowMs - 28L * 86_400_000L
    val curve = remember(matchingDoses) {
        val raw = List(64) { i ->
            val ts = startMs + ((nowMs - startMs) * i) / 63
            ts to PkModel.depotCourseConcentration(ts, matchingDoses)
        }
        val peak = raw.maxOfOrNull { it.second }?.coerceAtLeast(1.0) ?: 1.0
        ChartSeries(analyte, Color(0xFFBA68C8), raw.map { it.first to (it.second / peak) })
    }

    InsightFrame("Hormone levels & labs", onBack) {
        ChoiceStrip(listOf("estradiol", "testosterone"), analyte, { it.replaceFirstChar { c -> c.uppercase() } }) { analyte = it }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Modeled serum $analyte ($unitLabel)", style = MaterialTheme.typography.titleMediumEmphasized)
                if (matchingDoses.isEmpty()) {
                    Text("No logged ${selectedEsters.joinToString("/") { it.name }} injections found yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val cur = PkModel.depotCourseConcentration(nowMs, matchingDoses)
                    Text("Est. now: ${cur.doseFormatted()} $unitLabel", style = MaterialTheme.typography.headlineSmallEmphasized.copy(fontFeatureSettings = "tnum"))
                    MultiCurveChart(listOf(curve), Modifier.fillMaxWidth().height(140.dp))
                }
            }
        }
        SpringButton({ showAddLab = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Icons.Rounded.Add, null)
            Spacer(Modifier.width(6.dp))
            Text("Add lab measurement")
        }
        val labsFor = state.labs.filter { it.analyteKey == analyte }
        labsFor.forEach { lab ->
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${lab.valueCanonical.doseFormatted()} $unitLabel", style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"))
                        Text(SimpleDateFormat("MMM d, yyyy", activeLocale).format(Date(lab.dateMs)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SpringIconButton({ onDeleteLab(lab.id) }) { Icon(Icons.Rounded.DeleteOutline, "Delete") }
                }
            }
        }
    }

    if (showAddLab) {
        var valText by remember { mutableStateOf("") }
        var noteText by remember { mutableStateOf("") }
        DetailSheet("Add lab result", { showAddLab = false }) {
            OutlinedTextField(valText, { valText = it }, Modifier.fillMaxWidth(), label = { Text("Value ($unitLabel)") }, singleLine = true)
            OutlinedTextField(noteText, { noteText = it }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") }, singleLine = true)
            SpringButton(
                onClick = {
                    val v = valText.toDoubleOrNull() ?: return@SpringButton
                    onSaveLab(LabMeasurement(dateMs = System.currentTimeMillis(), analyteKey = analyte, valueCanonical = v, inputUnit = unitLabel, note = noteText.trim().ifBlank { null }))
                    showAddLab = false
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) { Text("Save lab") }
        }
    }
}

@Composable
fun PatternsScreen(state: JournalState, onBack: () -> Unit) {
    val coPairs = remember(state.sessions) {
        val counts = mutableMapOf<String, Int>()
        state.sessions.forEach { s ->
            val subs = s.doses.map { it.substance }.distinct().sorted()
            for (i in subs.indices) for (j in i + 1 until subs.size) {
                val key = "${subs[i]} + ${subs[j]}"
                counts[key] = (counts[key] ?: 0) + 1
            }
        }
        counts.entries.sortedByDescending { it.value }.take(12)
    }
    InsightFrame("Patterns & notes", onBack) {
        if (coPairs.isEmpty()) {
            Text("Log multi-substance sessions to see co-exposure patterns.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            SectionTitle("Common pairings")
            coPairs.forEachIndexed { idx, (pair, count) ->
                Surface(Modifier.fillMaxWidth(), shape = groupShape(idx, coPairs.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.padding(14.dp)) {
                        Text(pair, Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                        Text("${count}×", style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
fun ReportsScreen(
    state: JournalState,
    onExportPdf: () -> Unit,
    onExportMarkdown: () -> Unit,
    onExportCsv: () -> Unit,
    onBack: () -> Unit,
) {
    InsightFrame("Reports & exports", onBack) {
        Text(
            "Generate offline summaries of your ${state.sessions.size} sessions (${state.doses.size} entries) to keep or share with a clinician.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Group(
            { ActionRow("Export PDF report", "Paginated summary with interactions and logs", Icons.Rounded.PictureAsPdf, Tone.Primary, onExportPdf) },
            { ActionRow("Export Markdown report", "Plain-text summary ready for notes", Icons.Rounded.Description, Tone.Secondary, onExportMarkdown) },
            { ActionRow("Export CSV spreadsheet", "RFC-4180 table with formula neutralization", Icons.Rounded.TableChart, Tone.Tertiary, onExportCsv) },
        )
    }
}
