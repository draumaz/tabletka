package xyz.draumaz.tabletka

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.draumaz.tabletka.data.deeplink.DeepLinkCodec
import xyz.draumaz.tabletka.data.deeplink.DeepLinkTarget
import xyz.draumaz.tabletka.data.io.ImportExportEngine
import xyz.draumaz.tabletka.data.io.ImportFormat
import xyz.draumaz.tabletka.data.io.PdfReportWriter
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.data.store.ProfileManager
import xyz.draumaz.tabletka.data.store.TabletkaRepository
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.features.insights.*
import xyz.draumaz.tabletka.features.journal.*
import xyz.draumaz.tabletka.features.library.*
import xyz.draumaz.tabletka.features.lock.AppLockScreen
import xyz.draumaz.tabletka.features.lock.OnboardingSheet
import xyz.draumaz.tabletka.features.quicklog.QuickLogSheet
import xyz.draumaz.tabletka.features.tools.*
import xyz.draumaz.tabletka.settings.DataStorageScreen
import xyz.draumaz.tabletka.settings.SettingsPage

private sealed class SubScreen {
    data class SessionView(val sessionId: String) : SubScreen()
    data class EntryView(val entryId: String) : SubScreen()
    data class SubstanceView(val name: String) : SubScreen()
    data class ToolView(val route: ToolRoute) : SubScreen()
    data class InsightView(val route: InsightRoute) : SubScreen()
    data object SearchView : SubScreen()
    data object DataStorageView : SubScreen()
}

@Composable
fun App(
    prefs: Preferences,
    messages: SnackbarHostState,
    update: (Preferences) -> Unit,
    repository: TabletkaRepository? = null,
    pendingDeepLink: String? = null,
    onConsumeDeepLink: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by repository?.state?.collectAsState() ?: remember { mutableStateOf(JournalState(catalogReady = true, profile = UserProfile(onboardingDone = true))) }

    var isLocked by remember { mutableStateOf(repository?.profiles?.isLockEnabled == true) }
    var selectedTab by rememberSaveable { mutableStateOf("journal") }
    var subScreen by remember { mutableStateOf<SubScreen?>(null) }

    // QuickLog sheet state
    var showQuickLog by remember { mutableStateOf(false) }
    var qlSubstance by remember { mutableStateOf<String?>(null) }
    var qlTimestampMs by remember { mutableStateOf<Long?>(null) }
    var qlAmount by remember { mutableStateOf<Double?>(null) }
    var qlUnit by remember { mutableStateOf<String?>(null) }
    var qlRoute by remember { mutableStateOf<RouteOfAdministration?>(null) }
    var showCustomFromQl by remember { mutableStateOf<String?>(null) }

    // Pending SAF export/import callbacks
    var pendingExportBytes by remember { mutableStateOf<Pair<String, (() -> ByteArray)>?>(null) }
    var pendingExportPdf by remember { mutableStateOf(false) }
    var pendingImportReplace by remember { mutableStateOf(false) }
    var encryptedImportDraft by remember { mutableStateOf<String?>(null) }

    val createDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val repo = repository ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    if (pendingExportPdf) {
                        val ix = state.activeInteractions.map { "${it.severity.label}: ${it.substanceA} + ${it.substanceB} — ${it.summary}" }
                        PdfReportWriter.write(out, "Tabletka Report", state.sessions, ix)
                    } else {
                        pendingExportBytes?.second?.invoke()?.let { out.write(it) }
                    }
                }
            }
            pendingExportPdf = false
            pendingExportBytes = null
            messages.showSnackbar("Export saved")
        }
    }

    val openDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val repo = repository ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val raw = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            } ?: return@launch
            if (ImportExportEngine.detectFormat(raw) == ImportFormat.ENCRYPTED_BACKUP) {
                encryptedImportDraft = raw
            } else {
                val res = repo.importRawText(raw, replace = pendingImportReplace)
                messages.showSnackbar(res.fold({ (fmt, n) -> "Imported $n entries (${fmt.label})" }, { "Import failed: ${it.message}" }))
            }
        }
    }

    // Consume deep links (tabletka:// or piru://) — QuickLog always stages for review!
    LaunchedEffect(pendingDeepLink) {
        val url = pendingDeepLink ?: return@LaunchedEffect
        val target = DeepLinkCodec.parse(url)
        onConsumeDeepLink()
        when (target) {
            is DeepLinkTarget.Tab -> { selectedTab = target.tabKey; subScreen = null }
            is DeepLinkTarget.Settings -> { selectedTab = "settings"; subScreen = null }
            is DeepLinkTarget.Substance -> subScreen = SubScreen.SubstanceView(target.name)
            is DeepLinkTarget.Session -> subScreen = SubScreen.SessionView(target.id)
            is DeepLinkTarget.Inventory -> subScreen = SubScreen.ToolView(ToolRoute.INVENTORY)
            is DeepLinkTarget.Tool -> ToolRoute.entries.firstOrNull { it.name.equals(target.id, true) }?.let { subScreen = SubScreen.ToolView(it) }
            is DeepLinkTarget.Insight -> InsightRoute.entries.firstOrNull { it.name.equals(target.id, true) }?.let { subScreen = SubScreen.InsightView(it) }
            is DeepLinkTarget.QuickLog -> {
                qlSubstance = target.substance
                qlTimestampMs = target.timestampMs
                qlAmount = target.amount
                qlUnit = target.unit
                qlRoute = target.route
                showQuickLog = true
            }
            null -> Unit
        }
    }

    if (isLocked && repository != null) {
        AppLockScreen(
            profiles = repository.profiles,
            onUnlockMain = {
                isLocked = false
                repository.switchProfile(repository.profiles.activeProfileId(), asDecoy = false)
            },
            onUnlockDecoy = {
                isLocked = false
                repository.switchProfile(ProfileManager.DECOY_ID, asDecoy = true)
            },
        )
        return
    }

    val allDestinations = mapOf(
        "journal" to Destination("journal", stringResource(R.string.journal), Icons.AutoMirrored.Outlined.MenuBook, Icons.AutoMirrored.Rounded.MenuBook),
        "library" to Destination("library", stringResource(R.string.library), Icons.Outlined.Biotech, Icons.Rounded.Biotech),
        "tools" to Destination("tools", stringResource(R.string.tools), Icons.Outlined.Build, Icons.Rounded.Build),
        "insights" to Destination("insights", stringResource(R.string.insights), Icons.Outlined.Insights, Icons.Rounded.Insights),
        "settings" to Destination("settings", stringResource(R.string.settings), Icons.Outlined.Settings, Icons.Rounded.Settings),
    )
    val tabs = state.profile.pinnedTabs.mapNotNull { allDestinations[it] }.ifEmpty {
        listOf("journal", "tools", "insights", "settings").mapNotNull { allDestinations[it] }
    }

    fun openQuickLog(substance: String? = null, route: RouteOfAdministration? = null) {
        qlSubstance = substance
        qlTimestampMs = null
        qlAmount = null
        qlUnit = null
        qlRoute = route
        showQuickLog = true
    }

    fun startExport(filename: String, pdf: Boolean = false, bytesProvider: () -> ByteArray) {
        pendingExportPdf = pdf
        pendingExportBytes = filename to bytesProvider
        createDocLauncher.launch(filename)
    }

    val categoryFor: (String) -> SubstanceCategory = { name -> repository?.categoryFor(name) ?: SubstanceCategory.OTHER }
    val halfLifeFor: (String) -> Double? = { name -> repository?.halfLifeFor(name) }

    val visibleTab = tabs.firstOrNull { it.key == selectedTab }?.key ?: tabs.first().key
    val onboarding = repository != null && state.catalogReady && !state.profile.onboardingDone && !state.isDecoyActive
    RoutedShell(
        destinations = tabs,
        selectedTab = visibleTab,
        onSelectTab = { selectedTab = it; subScreen = null },
        messages = messages,
        detail = subScreen,
    ) { key, activeSub ->
        if (activeSub != null && repository != null) {
            when (activeSub) {
                is SubScreen.SearchView -> LibraryScreen(
                    state = state,
                    initialSearchFocus = true,
                    onBack = { subScreen = null },
                    onOpenSubstance = { subScreen = SubScreen.SubstanceView(it) },
                    onOpenEntry = { subScreen = SubScreen.EntryView(it) },
                    onSetCatalogMode = { repository.updateProfile(state.profile.copy(libraryMode = it)) },
                    onAddRecentSearch = repository::addRecentSearch,
                    onSaveCustom = repository::saveCustomSubstance,
                    onDeleteCustom = repository::deleteCustomSubstance,
                    onSaveCustomUnit = repository::saveCustomUnit,
                    onDeleteCustomUnit = repository::deleteCustomUnit,
                )
                is SubScreen.SessionView -> {
                    val session = state.sessions.firstOrNull { it.id == activeSub.sessionId }
                    if (session != null) {
                        SessionDetailScreen(
                            session = session,
                            state = state,
                            interactionDb = repository.catalog.interactionDb,
                            categoryFor = categoryFor,
                            halfLifeFor = halfLifeFor,
                            onBack = { subScreen = null },
                            onOpenEntry = { subScreen = SubScreen.EntryView(it) },
                            onSaveSessionMeta = repository::updateSessionMeta,
                            onSaveNote = repository::saveSessionNote,
                            onDeleteNote = repository::deleteSessionNote,
                            onScheduleCheckIn = { mins ->
                                repository.reminders.scheduleCheckIn(session.id, mins, state.notificationPrefs)
                                scope.launch { messages.showSnackbar("Check-in scheduled in ${mins}m") }
                            },
                            onOpenRecovery = { subScreen = SubScreen.ToolView(ToolRoute.RECOVERY) },
                            onMuteInteraction = { pairKey ->
                                repository.updateProfile(
                                    state.profile.copy(mutedInteractionPairs = state.profile.mutedInteractionPairs + pairKey)
                                )
                                scope.launch { messages.showSnackbar("Muted warning (manage in Settings)") }
                            },
                            onExportSession = { s ->
                                val ix = state.activeInteractions
                                    .filter { f -> s.doses.any { it.substance.equals(f.substanceA, true) } || s.doses.any { it.substance.equals(f.substanceB, true) } }
                                    .map { "${it.severity.label}: ${it.substanceA} + ${it.substanceB}" }
                                val md = ImportExportEngine.exportMarkdownReport(s.title ?: "Tabletka Session", listOf(s), ix)
                                startExport("tabletka-session.md") { md.toByteArray(Charsets.UTF_8) }
                            },
                        )
                    } else {
                        LaunchedEffect(activeSub) {
                            if (subScreen == activeSub) subScreen = null
                        }
                    }
                }
                is SubScreen.EntryView -> {
                    val entry = state.doses.firstOrNull { it.id == activeSub.entryId }
                    if (entry != null) {
                        EntryDetailScreen(
                            entry = entry,
                            onBack = { subScreen = null },
                            onSave = repository::updateDose,
                            onDelete = repository::deleteDose,
                            onOpenSubstance = { subScreen = SubScreen.SubstanceView(it) },
                        )
                    } else {
                        LaunchedEffect(activeSub) {
                            if (subScreen == activeSub) subScreen = null
                        }
                    }
                }
                is SubScreen.SubstanceView -> {
                    // Cold detail lookups read several SQLite tables. Keep them off the entry animation.
                    val profileId = state.activeProfile.id
                    var loading by remember(profileId) { mutableStateOf(true) }
                    var result by remember(profileId) { mutableStateOf<SubstanceDetail?>(null) }
                    LaunchedEffect(activeSub.name, profileId, state.catalogReady, state.customSubstances) {
                        if (!state.catalogReady) return@LaunchedEffect
                        result = withContext(Dispatchers.IO) { repository.resolveSubstanceDetail(activeSub.name) }
                        loading = false
                    }
                    val detail = result
                    if (loading) {
                        ToolFrame(activeSub.name, { subScreen = null }) { LinearProgressIndicator() }
                    } else if (detail != null) {
                        SubstanceDetailScreen(
                            detail = detail,
                            isFavorite = detail.summary.canonicalName in state.favorites,
                            sourcePriority = state.profile.sourcePriority,
                            disclosureTier = state.profile.disclosureTier,
                            dosesForSubstance = state.doses.filter { it.substance.equals(detail.summary.canonicalName, true) },
                            onBack = { subScreen = null },
                            onToggleFavorite = { repository.toggleFavorite(detail.summary.canonicalName) },
                            onLogSubstance = { name, route -> openQuickLog(name, route) },
                            onSaveCustomOverride = repository::saveCustomSubstance,
                        )
                    } else {
                        ToolFrame("Not found", { subScreen = null }) {
                            Text("No catalog entry found for \"${activeSub.name}\".")
                        }
                    }
                }
                is SubScreen.DataStorageView -> DataStorageScreen(
                    state = state,
                    onExportJson = { startExport("tabletka-backup.json") { repository.exportJsonV2().toByteArray(Charsets.UTF_8) } },
                    onExportEncrypted = { pass -> startExport("tabletka-backup.tabletkaenc") { repository.exportEncrypted(pass).toByteArray(Charsets.UTF_8) } },
                    onExportPsyLog = { startExport("psychonautwiki-journal.json") { ImportExportEngine.exportPsychonautWikiJson(state.sessions, state.customSubstances).toByteArray(Charsets.UTF_8) } },
                    onExportCsv = { startExport("tabletka-doses.csv") { ImportExportEngine.exportCsv(state.doses).toByteArray(Charsets.UTF_8) } },
                    onImportFile = { replace ->
                        pendingImportReplace = replace
                        openDocLauncher.launch(arrayOf("*/*"))
                    },
                    onCreateSnapshot = {
                        repository.createRecoverySnapshot("Manual backup")
                        scope.launch { messages.showSnackbar("Recovery snapshot saved") }
                    },
                    onRestoreSnapshot = { fn ->
                        repository.restoreSnapshot(fn)
                        scope.launch { messages.showSnackbar("Restored snapshot") }
                    },
                    onRemoveDuplicates = {
                        scope.launch {
                            val n = repository.removeDuplicates()
                            messages.showSnackbar("Removed $n duplicates")
                        }
                    },
                    onShiftTimes = { mins ->
                        scope.launch {
                            val n = repository.shiftTimestampsInJournal(mins)
                            messages.showSnackbar("Shifted $n entries by ${mins}m")
                        }
                    },
                    onRenameSubstance = { from, to ->
                        scope.launch {
                            val n = repository.renameSubstanceInJournal(from, to)
                            messages.showSnackbar("Updated $n entries")
                        }
                    },
                    onConvertUnits = { sub, unit ->
                        scope.launch {
                            val n = repository.convertUnitsInJournal(sub, unit)
                            messages.showSnackbar("Converted $n entries to $unit")
                        }
                    },
                    onWipeAll = {
                        repository.wipeEverything()
                        scope.launch { messages.showSnackbar("Journal cleared (snapshot saved)") }
                    },
                    onBack = { subScreen = null },
                )
                is SubScreen.ToolView -> when (activeSub.route) {
                    ToolRoute.LIBRARY -> LibraryScreen(
                        state = state,
                        onBack = { subScreen = null },
                        onOpenSubstance = { subScreen = SubScreen.SubstanceView(it) },
                        onOpenEntry = { subScreen = SubScreen.EntryView(it) },
                        onSetCatalogMode = { repository.updateProfile(state.profile.copy(libraryMode = it)) },
                        onAddRecentSearch = repository::addRecentSearch,
                        onSaveCustom = repository::saveCustomSubstance,
                        onDeleteCustom = repository::deleteCustomSubstance,
                        onSaveCustomUnit = repository::saveCustomUnit,
                        onDeleteCustomUnit = repository::deleteCustomUnit,
                    )
                    ToolRoute.MY_MEDS -> MyMedsScreen(state, repository::saveDailyItem, repository::deleteDailyItem, repository::checkOffMedSlot) { subScreen = null }
                    ToolRoute.INVENTORY -> InventoryScreen(state, repository::saveInventoryItem, repository::addStockEvent, repository::deleteInventoryItem) { subScreen = null }
                    ToolRoute.INTERACTIONS -> InteractionCheckerScreen(state, repository.catalog, categoryFor) { subScreen = null }
                    ToolRoute.HALF_LIFE -> HalfLifeCalculatorScreen { subScreen = null }
                    ToolRoute.STEADY_STATE -> SteadyStateCalculatorScreen { subScreen = null }
                    ToolRoute.INJECTION_LEVELS -> InjectionLevelsCalculatorScreen(repository.catalog.esterProfiles) { subScreen = null }
                    ToolRoute.BENZO_EQ -> BenzoEquivalenceScreen(repository.catalog.benzoEquivalents) { subScreen = null }
                    ToolRoute.OPIOID_MME -> OpioidMmeScreen(repository.catalog.opioidMme) { subScreen = null }
                    ToolRoute.SOLUTION_MATH -> SolutionMathScreen { subScreen = null }
                    ToolRoute.PHARMA_TABLE -> PharmaTableScreen(state.summaries, { subScreen = SubScreen.SubstanceView(it) }) { subScreen = null }
                    ToolRoute.RECEPTOR_SEARCH -> ReceptorSearchScreen(repository.catalog, { subScreen = SubScreen.SubstanceView(it) }) { subScreen = null }
                    ToolRoute.DRUG_CLASSES -> DrugClassesScreen(repository.catalog.drugClasses) { subScreen = null }
                    ToolRoute.EFFECT_GLOSSARY -> EffectGlossaryScreen(repository.catalog.effectGlossary) { subScreen = null }
                    ToolRoute.RECOVERY -> RecoveryGuideScreen(repository.catalog.drugClasses) { subScreen = null }
                }
                is SubScreen.InsightView -> when (activeSub.route) {
                    InsightRoute.USAGE -> UsageStatsScreen(state, categoryFor) { subScreen = null }
                    InsightRoute.ADHERENCE -> AdherenceScreen(state, repository::checkOffMedSlot) { subScreen = null }
                    InsightRoute.IN_YOUR_BODY -> InYourBodyScreen(state, categoryFor, halfLifeFor) { subScreen = null }
                    InsightRoute.EFFECTS_7D -> EffectInsightsScreen(state, categoryFor, halfLifeFor) { subScreen = null }
                    InsightRoute.TOLERANCE -> ToleranceScreen(state) { subScreen = null }
                    InsightRoute.HORMONES -> HormoneLevelsScreen(state, repository.catalog.esterProfiles, repository::saveLabMeasurement, repository::deleteLabMeasurement) { subScreen = null }
                    InsightRoute.PATTERNS -> PatternsScreen(state) { subScreen = null }
                    InsightRoute.REPORTS -> ReportsScreen(
                        state = state,
                        onExportPdf = { startExport("tabletka-report.pdf", pdf = true) { ByteArray(0) } },
                        onExportMarkdown = {
                            val ix = state.activeInteractions.map { "${it.severity.label}: ${it.substanceA} + ${it.substanceB}" }
                            val md = ImportExportEngine.exportMarkdownReport("Tabletka Report", state.sessions, ix)
                            startExport("tabletka-report.md") { md.toByteArray(Charsets.UTF_8) }
                        },
                        onExportCsv = { startExport("tabletka-doses.csv") { ImportExportEngine.exportCsv(state.doses).toByteArray(Charsets.UTF_8) } },
                        onBack = { subScreen = null },
                    )
                }
            }
        } else {
            when (key) {
                "journal" -> JournalScreen(
                    state = state,
                    categoryFor = categoryFor,
                    halfLifeFor = halfLifeFor,
                    onOpenQuickLog = { openQuickLog(it) },
                    onOpenSearch = { subScreen = SubScreen.SearchView },
                    onOpenSession = { subScreen = SubScreen.SessionView(it) },
                    onOpenEntry = { subScreen = SubScreen.EntryView(it) },
                    onOpenInteractions = { subScreen = SubScreen.ToolView(ToolRoute.INTERACTIONS) },
                    onCheckOffMed = { item, slot -> repository?.checkOffMedSlot(item, slot) },
                    obscured = visibleTab != key || subScreen != null || showQuickLog ||
                        showCustomFromQl != null || encryptedImportDraft != null || onboarding,
                    onOpenMyMeds = { subScreen = SubScreen.ToolView(ToolRoute.MY_MEDS) },
                )
                "library" -> if (repository != null) {
                    LibraryScreen(
                        state = state,
                        onOpenSubstance = { subScreen = SubScreen.SubstanceView(it) },
                        onOpenEntry = { subScreen = SubScreen.EntryView(it) },
                        onSetCatalogMode = { repository.updateProfile(state.profile.copy(libraryMode = it)) },
                        onAddRecentSearch = repository::addRecentSearch,
                        onSaveCustom = repository::saveCustomSubstance,
                        onDeleteCustom = repository::deleteCustomSubstance,
                        onSaveCustomUnit = repository::saveCustomUnit,
                        onDeleteCustomUnit = repository::deleteCustomUnit,
                    )
                }
                "tools" -> ToolsScreen(
                    state = state,
                    onOpenTool = { subScreen = SubScreen.ToolView(it) },
                    onOpenBackup = { subScreen = SubScreen.DataStorageView },
                )
                "insights" -> InsightsScreen(
                    state = state,
                    onOpenInsight = { subScreen = SubScreen.InsightView(it) },
                )
                "settings" -> SettingsPage(
                    prefs = prefs,
                    messages = messages,
                    update = update,
                    journalState = if (repository != null) state else null,
                    profileManager = repository?.profiles,
                    onUpdateProfile = repository?.let { r -> r::updateProfile },
                    onUpdateNotifications = repository?.let { r -> r::updateNotificationPrefs },
                    onOpenDataStorage = { subScreen = SubScreen.DataStorageView },
                    onSwitchProfile = repository?.let { r -> { id -> r.switchProfile(id, asDecoy = false) } },
                    onCreateProfile = repository?.let { r -> r::createLocalProfile },
                    onLockNow = { isLocked = true },
                )
            }
        }
    }

    if (showQuickLog && repository != null) {
        QuickLogSheet(
            state = state,
            prefillSubstance = qlSubstance,
            prefillTimestampMs = qlTimestampMs,
            prefillAmount = qlAmount,
            prefillUnit = qlUnit,
            prefillRoute = qlRoute,
            interactionDb = repository.catalog.interactionDb,
            drinkPresets = repository.catalog.drinkPresets,
            combinationProducts = repository.catalog.combinationProducts,
            customUnits = state.customUnits,
            categoryFor = categoryFor,
            detailFor = repository::resolveSubstanceDetail,
            onCommit = { entries ->
                repository.logDoses(entries)
                scope.launch { messages.showSnackbar("Logged ${entries.size} ${if (entries.size == 1) "entry" else "entries"}") }
            },
            onCreateCustom = { name -> showCustomFromQl = name },
            dismiss = { showQuickLog = false },
        )
    }

    showCustomFromQl?.let { draftName ->
        if (repository != null) {
            CustomSubstanceSheet(
                existing = CustomSubstance(name = draftName),
                dismiss = { showCustomFromQl = null },
                onSave = {
                    repository.saveCustomSubstance(it)
                    showCustomFromQl = null
                },
            )
        }
    }

    encryptedImportDraft?.let { raw ->
        if (repository != null) {
            var pass by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { encryptedImportDraft = null },
                title = { Text("Decrypt backup") },
                text = { OutlinedTextField(pass, { pass = it }, label = { Text("Backup passphrase") }, singleLine = true) },
                confirmButton = {
                    SpringTextButton({
                        scope.launch {
                            val res = repository.importRawText(raw, replace = pendingImportReplace, passphrase = pass)
                            encryptedImportDraft = null
                            messages.showSnackbar(res.fold({ (fmt, n) -> "Imported $n entries (${fmt.label})" }, { "Failed: ${it.message}" }))
                        }
                    }) { Text("Unlock & import") }
                },
                dismissButton = { SpringTextButton({ encryptedImportDraft = null }) { Text("Cancel") } },
            )
        }
    }

    if (onboarding) {
        OnboardingSheet(
            profile = state.profile,
            onComplete = repository::updateProfile,
            onImportNow = {
                pendingImportReplace = false
                openDocLauncher.launch(arrayOf("*/*"))
            },
        )
    }
}
