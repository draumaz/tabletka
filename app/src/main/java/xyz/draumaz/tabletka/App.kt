package xyz.draumaz.tabletka

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.draumaz.tabletka.data.deeplink.DeepLinkCodec
import xyz.draumaz.tabletka.data.deeplink.DeepLinkTarget
import xyz.draumaz.tabletka.data.io.ImportExportEngine
import xyz.draumaz.tabletka.data.io.ImportFormat
import xyz.draumaz.tabletka.data.io.PdfReportWriter
import xyz.draumaz.tabletka.data.io.reportLabels
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.data.store.ProfileManager
import xyz.draumaz.tabletka.data.store.TabletkaRepository
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.BodyLevelsEngine
import xyz.draumaz.tabletka.features.insights.*
import xyz.draumaz.tabletka.features.journal.*
import xyz.draumaz.tabletka.features.library.*
import xyz.draumaz.tabletka.features.lock.AppLockScreen
import xyz.draumaz.tabletka.features.lock.OnboardingSheet
import xyz.draumaz.tabletka.features.quicklog.QuickLogSheet
import xyz.draumaz.tabletka.features.tools.*
import xyz.draumaz.tabletka.settings.DataStorageScreen
import xyz.draumaz.tabletka.settings.SettingsPage
import xyz.draumaz.tabletka.updates.UpdateModel
import xyz.draumaz.tabletka.updates.UpdatesSheet

private sealed class SubScreen {
    data class SessionView(val sessionId: String) : SubScreen()
    data class EntryView(val entryId: String) : SubScreen()
    data class SubstanceView(val name: String) : SubScreen()
    data class ToolView(val route: ToolRoute) : SubScreen()
    data class InsightView(val route: InsightRoute) : SubScreen()
    data object SearchView : SubScreen()
    data class LibraryClass(val family: String) : SubScreen()
    data object DataStorageView : SubScreen()
}

// Keep a deleted detail visible for the outgoing slide, scoped to this visit
// and profile. Navigation always follows the live journal.
@Composable
private fun <T : Any> retainDuringExit(screen: SubScreen, profileId: String, live: T?): T? {
    var last by remember(screen, profileId) { mutableStateOf(live) }
    if (live != null) SideEffect { last = live }
    return live ?: last
}

@Composable
internal fun App(
    prefs: Preferences,
    messages: SnackbarHostState,
    update: (Preferences) -> Unit,
    repository: TabletkaRepository? = null,
    updater: UpdateModel? = null,
    pendingDeepLink: String? = null,
    onConsumeDeepLink: () -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val state by repository?.state?.collectAsState() ?: remember { mutableStateOf(JournalState(catalogReady = true, profile = UserProfile(onboardingDone = true))) }

    var isLocked by remember { mutableStateOf(repository?.profiles?.isLockEnabled == true) }
    var selectedTab by rememberSaveable { mutableStateOf("journal") }
    var detail by remember { mutableStateOf<DetailPage<SubScreen>?>(null) }
    fun open(screen: SubScreen) {
        detail = DetailPage(screen, detail)
    }
    fun navigateUp() {
        detail = detail?.parent
    }
    fun editSession(operation: suspend () -> Boolean) {
        scope.launch {
            if (!operation()) messages.showSnackbar(resources.getString(R.string.session_failed))
        }
    }

    // QuickLog sheet state
    var showQuickLog by remember { mutableStateOf(false) }
    var qlSubstance by remember { mutableStateOf<String?>(null) }
    var qlTimestampMs by remember { mutableStateOf<Long?>(null) }
    var qlAmount by remember { mutableStateOf<Double?>(null) }
    var qlUnit by remember { mutableStateOf<String?>(null) }
    var qlRoute by remember { mutableStateOf<RouteOfAdministration?>(null) }
    var showCustomFromQl by remember { mutableStateOf<String?>(null) }

    fun importMessage(fmt: ImportFormat, n: Int): String {
        val label = when (fmt) {
            ImportFormat.ENCRYPTED_BACKUP -> resources.getString(R.string.format_encrypted)
            ImportFormat.PSYCHONAUT_WIKI -> resources.getString(R.string.format_psy)
            ImportFormat.LEGACY_PIRU -> resources.getString(R.string.format_legacy)
            ImportFormat.DELIMITED_TABLE -> resources.getString(R.string.format_table)
            ImportFormat.UNKNOWN -> resources.getString(R.string.format_unknown)
            ImportFormat.TABLETKA_V2, ImportFormat.DRUGS_PRO, ImportFormat.PSYLOGS_WEB -> fmt.label
        }
        return resources.getQuantityString(R.plurals.imported, n, n, label)
    }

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
                        val ix = state.activeInteractions.map { "${resources.getString(it.severity.labelRes)}: ${it.substanceA} + ${it.substanceB} — ${it.summary}" }
                        PdfReportWriter.write(out, resources, state.sessions, ix)
                    } else {
                        pendingExportBytes?.second?.invoke()?.let { out.write(it) }
                    }
                }
            }
            pendingExportPdf = false
            pendingExportBytes = null
            messages.showSnackbar(resources.getString(R.string.export_saved))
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
                messages.showSnackbar(res.fold({ (fmt, n) -> importMessage(fmt, n) }, { resources.getString(R.string.import_failed) }))
            }
        }
    }

    // Consume deep links (tabletka:// or piru://) — QuickLog always stages for review!
    LaunchedEffect(pendingDeepLink, isLocked, state.catalogReady) {
        val url = pendingDeepLink ?: return@LaunchedEffect
        if (isLocked || !state.catalogReady) return@LaunchedEffect
        val target = DeepLinkCodec.parse(url)
        if (target == DeepLinkTarget.ActiveNow) repository?.refreshActiveNow()
        onConsumeDeepLink()
        when (target) {
            DeepLinkTarget.ActiveNow -> {
                // Resolve at tap time. No entry or profile identifier leaves the journal.
                selectedTab = "journal"
                val current = repository?.state?.value ?: state
                val id = BodyLevelsEngine.activeSessionId(current.activeNow, current.sessions)
                detail = id?.let { DetailPage(SubScreen.SessionView(it)) }
            }
            is DeepLinkTarget.Tab -> { selectedTab = target.tabKey; detail = null }
            is DeepLinkTarget.Settings -> { selectedTab = "settings"; detail = null }
            is DeepLinkTarget.Substance -> detail = DetailPage(SubScreen.SubstanceView(target.name))
            is DeepLinkTarget.Session -> detail = DetailPage(SubScreen.SessionView(target.id))
            is DeepLinkTarget.Inventory -> detail = DetailPage(SubScreen.ToolView(ToolRoute.INVENTORY))
            is DeepLinkTarget.Tool -> ToolRoute.entries.firstOrNull { it.name.equals(target.id, true) }?.let { detail = DetailPage(SubScreen.ToolView(it)) }
            is DeepLinkTarget.Insight -> InsightRoute.entries.firstOrNull { it.name.equals(target.id, true) }?.let { detail = DetailPage(SubScreen.InsightView(it)) }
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
        fun unlock(profileId: String, decoy: Boolean) {
            scope.launch {
                val switch = repository.switchProfile(profileId, asDecoy = decoy)
                switch.join()
                if (!switch.isCancelled) isLocked = false
            }
        }
        AppLockScreen(
            profiles = repository.profiles,
            onUnlockMain = { unlock(repository.profiles.activeProfileId(), decoy = false) },
            onUnlockDecoy = { unlock(ProfileManager.DECOY_ID, decoy = true) },
        )
        return
    }

    if (repository != null && selectedTab == "journal") {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(repository, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    repository.refreshActiveNow()
                    delay(60_000L - System.currentTimeMillis() % 60_000L)
                }
            }
        }
    }

    val allDestinations = mapOf(
        "journal" to Destination("journal", stringResource(R.string.app_name), TabletkaIcon, TabletkaActiveIcon),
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

    @Composable
    fun LibraryPage(family: String? = null, isTab: Boolean = false) {
        val repo = repository ?: return
        LibraryScreen(
            state = state,
            selectedFamily = family,
            onOpenFamily = { open(SubScreen.LibraryClass(it)) },
            onBack = if (isTab) null else ::navigateUp,
            onOpenSubstance = { open(SubScreen.SubstanceView(it)) },
            onOpenEntry = { open(SubScreen.EntryView(it)) },
            onSetCatalogMode = { repo.updateProfile(state.profile.copy(libraryMode = it)) },
            onAddRecentSearch = repo::addRecentSearch,
            onSaveCustom = repo::saveCustomSubstance,
            onDeleteCustom = repo::deleteCustomSubstance,
            onSaveCustomUnit = repo::saveCustomUnit,
            onDeleteCustomUnit = repo::deleteCustomUnit,
        )
    }

    val visibleTab = tabs.firstOrNull { it.key == selectedTab }?.key ?: tabs.first().key
    val onboarding = repository != null && state.catalogReady && !state.profile.onboardingDone && !state.isDecoyActive
    val updates = updater?.takeIf { state.catalogReady && !state.isDecoyActive && !onboarding }
    if (updates != null) {
        LifecycleResumeEffect(updates) {
            updates.onForeground()
            onPauseOrDispose {}
        }
    }
    RoutedShell(
        destinations = tabs,
        selectedTab = visibleTab,
        onSelectTab = { selectedTab = it; detail = null },
        messages = messages,
        detail = detail,
        onPopDetail = ::navigateUp,
    ) { key, activeSub ->
        if (activeSub != null && repository != null) {
            when (activeSub) {
                is SubScreen.SearchView -> LibraryPage()
                is SubScreen.LibraryClass -> LibraryPage(family = activeSub.family)
                is SubScreen.SessionView -> {
                    val live = state.sessions.firstOrNull { it.id == activeSub.sessionId }
                    val session = retainDuringExit(activeSub, state.activeProfile.id, live)
                    if (session != null) {
                        SessionDetailScreen(
                            session = session,
                            state = state,
                            interactionDb = repository.catalog.interactionDb,
                            categoryFor = categoryFor,
                            halfLifeFor = halfLifeFor,
                            onBack = ::navigateUp,
                            onOpenEntry = { open(SubScreen.EntryView(it)) },
                            onRename = { editSession { repository.renameSession(session, it) } },
                            onCombine = { editSession { repository.combineSessions(session, it) } },
                            onDeleteDoses = { editSession { repository.deleteDoses(session, it) } },
                            onSaveNote = { editSession { repository.saveSessionNote(session, it) } },
                            onDeleteNote = { editSession { repository.deleteSessionNote(session, it) } },
                            onScheduleCheckIn = { mins ->
                                repository.reminders.scheduleCheckIn(session.id, mins, state.notificationPrefs)
                                scope.launch { messages.showSnackbar(resources.getString(R.string.checkin_scheduled, mins)) }
                            },
                            onOpenRecovery = { open(SubScreen.ToolView(ToolRoute.RECOVERY)) },
                            onMuteInteraction = { pairKey ->
                                repository.updateProfile(
                                    state.profile.copy(mutedInteractionPairs = state.profile.mutedInteractionPairs + pairKey)
                                )
                                scope.launch { messages.showSnackbar(resources.getString(R.string.muted_warning)) }
                            },
                            onExportSession = { s ->
                                val ix = state.activeInteractions
                                    .filter { f -> s.doses.any { it.substance.equals(f.substanceA, true) } || s.doses.any { it.substance.equals(f.substanceB, true) } }
                                    .map { "${resources.getString(it.severity.labelRes)}: ${it.substanceA} + ${it.substanceB}" }
                                val md = ImportExportEngine.exportMarkdownReport(s.title ?: resources.getString(R.string.session_title), listOf(s), ix, resources.reportLabels())
                                startExport("tabletka-session.md") { md.toByteArray(Charsets.UTF_8) }
                            },
                        )
                    }
                    if (live == null) {
                        LaunchedEffect(activeSub) {
                            if (detail?.screen == activeSub) navigateUp()
                        }
                    }
                }
                is SubScreen.EntryView -> {
                    val live = state.doses.firstOrNull { it.id == activeSub.entryId }
                    val entry = retainDuringExit(activeSub, state.activeProfile.id, live)
                    val owner = remember(activeSub, state.sessions) {
                        state.sessions.firstOrNull { s -> s.doses.any { it.id == activeSub.entryId } }
                    }
                    val session = retainDuringExit(activeSub, state.activeProfile.id, owner)
                    if (entry != null && session != null) {
                        SyncedEditor(entry.copy(sessionId = null), visible = detail?.screen == activeSub) {
                            EntryDetailScreen(
                                entry = entry,
                                session = session,
                                onBack = ::navigateUp,
                                onSave = { updated -> editSession { repository.updateDose(session, updated) } },
                                onDelete = { editSession { repository.deleteDoses(session, setOf(entry.id)) } },
                                onOpenSubstance = { open(SubScreen.SubstanceView(it)) },
                            )
                        }
                    }
                    if (live == null) {
                        LaunchedEffect(activeSub) {
                            if (detail?.screen == activeSub) {
                                val parent = detail?.parent
                                val sessionPage = parent?.screen as? SubScreen.SessionView
                                detail = if (sessionPage != null && state.sessions.none { it.id == sessionPage.sessionId }) {
                                    parent.parent
                                } else parent
                            }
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
                    val substance = result
                    if (loading) {
                        ToolFrame(activeSub.name, ::navigateUp) { LinearProgressIndicator() }
                    } else if (substance != null) {
                        SubstanceDetailScreen(
                            detail = substance,
                            isFavorite = substance.summary.canonicalName in state.favorites,
                            sourcePriority = state.profile.sourcePriority,
                            disclosureTier = state.profile.disclosureTier,
                            dosesForSubstance = state.doses.filter { it.substance.equals(substance.summary.canonicalName, true) },
                            onBack = ::navigateUp,
                            onToggleFavorite = { repository.toggleFavorite(substance.summary.canonicalName) },
                            onLogSubstance = { name, route -> openQuickLog(name, route) },
                            onSaveCustomOverride = repository::saveCustomSubstance,
                        )
                    } else {
                        ToolFrame(stringResource(R.string.not_found), ::navigateUp) {
                            Text(stringResource(R.string.no_substance, activeSub.name))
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
                        scope.launch { messages.showSnackbar(resources.getString(R.string.snapshot_saved)) }
                    },
                    onRestoreSnapshot = { fn ->
                        repository.restoreSnapshot(fn)
                        scope.launch { messages.showSnackbar(resources.getString(R.string.snapshot_restored)) }
                    },
                    onRemoveDuplicates = {
                        scope.launch {
                            val n = repository.removeDuplicates()
                            messages.showSnackbar(resources.getQuantityString(R.plurals.duplicates_removed, n, n))
                        }
                    },
                    onShiftTimes = { mins ->
                        scope.launch {
                            val n = repository.shiftTimestampsInJournal(mins)
                            messages.showSnackbar(resources.getQuantityString(R.plurals.entries_shifted, n, n, mins))
                        }
                    },
                    onRenameSubstance = { from, to ->
                        scope.launch {
                            val n = repository.renameSubstanceInJournal(from, to)
                            messages.showSnackbar(resources.getQuantityString(R.plurals.entries_updated, n, n))
                        }
                    },
                    onConvertUnits = { sub, unit ->
                        scope.launch {
                            val n = repository.convertUnitsInJournal(sub, unit)
                            messages.showSnackbar(resources.getQuantityString(R.plurals.entries_converted, n, n, unit))
                        }
                    },
                    onWipeAll = {
                        repository.wipeEverything()
                        scope.launch { messages.showSnackbar(resources.getString(R.string.journal_cleared)) }
                    },
                    onBack = ::navigateUp,
                )
                is SubScreen.ToolView -> when (activeSub.route) {
                    ToolRoute.LIBRARY -> LibraryPage()
                    ToolRoute.MY_MEDS -> MyMedsScreen(state, repository::saveDailyItem, repository::deleteDailyItem, repository::checkOffMedSlot) { navigateUp() }
                    ToolRoute.INVENTORY -> InventoryScreen(state, repository::saveInventoryItem, repository::addStockEvent, repository::deleteInventoryItem) { navigateUp() }
                    ToolRoute.INTERACTIONS -> InteractionCheckerScreen(state, repository.catalog, categoryFor) { navigateUp() }
                    ToolRoute.HALF_LIFE -> HalfLifeCalculatorScreen { navigateUp() }
                    ToolRoute.STEADY_STATE -> SteadyStateCalculatorScreen { navigateUp() }
                    ToolRoute.INJECTION_LEVELS -> InjectionLevelsCalculatorScreen(repository.catalog.esterProfiles) { navigateUp() }
                    ToolRoute.BENZO_EQ -> BenzoEquivalenceScreen(repository.catalog.benzoEquivalents) { navigateUp() }
                    ToolRoute.OPIOID_MME -> OpioidMmeScreen(repository.catalog.opioidMme) { navigateUp() }
                    ToolRoute.SOLUTION_MATH -> SolutionMathScreen { navigateUp() }
                    ToolRoute.PHARMA_TABLE -> PharmaTableScreen(state.summaries, { open(SubScreen.SubstanceView(it)) }) { navigateUp() }
                    ToolRoute.RECEPTOR_SEARCH -> ReceptorSearchScreen(repository.catalog, { open(SubScreen.SubstanceView(it)) }) { navigateUp() }
                    ToolRoute.DRUG_CLASSES -> DrugClassesScreen(repository.catalog.drugClasses) { navigateUp() }
                    ToolRoute.EFFECT_GLOSSARY -> EffectGlossaryScreen(repository.catalog.effectGlossary) { navigateUp() }
                    ToolRoute.RECOVERY -> RecoveryGuideScreen(repository.catalog.drugClasses) { navigateUp() }
                }
                is SubScreen.InsightView -> when (activeSub.route) {
                    InsightRoute.USAGE -> UsageStatsScreen(state, categoryFor) { navigateUp() }
                    InsightRoute.ADHERENCE -> AdherenceScreen(state, repository::checkOffMedSlot) { navigateUp() }
                    InsightRoute.IN_YOUR_BODY -> InYourBodyScreen(state, categoryFor, halfLifeFor) { navigateUp() }
                    InsightRoute.EFFECTS_7D -> EffectInsightsScreen(state, categoryFor, halfLifeFor) { navigateUp() }
                    InsightRoute.TOLERANCE -> ToleranceScreen(state) { navigateUp() }
                    InsightRoute.HORMONES -> HormoneLevelsScreen(state, repository.catalog.esterProfiles, repository::saveLabMeasurement, repository::deleteLabMeasurement) { navigateUp() }
                    InsightRoute.PATTERNS -> PatternsScreen(state) { navigateUp() }
                    InsightRoute.REPORTS -> ReportsScreen(
                        state = state,
                        onExportPdf = { startExport("tabletka-report.pdf", pdf = true) { ByteArray(0) } },
                        onExportMarkdown = {
                            val ix = state.activeInteractions.map { "${resources.getString(it.severity.labelRes)}: ${it.substanceA} + ${it.substanceB}" }
                            val md = ImportExportEngine.exportMarkdownReport(resources.getString(R.string.report_title), state.sessions, ix, resources.reportLabels())
                            startExport("tabletka-report.md") { md.toByteArray(Charsets.UTF_8) }
                        },
                        onExportCsv = { startExport("tabletka-doses.csv") { ImportExportEngine.exportCsv(state.doses).toByteArray(Charsets.UTF_8) } },
                        onBack = ::navigateUp,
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
                    onOpenSearch = { open(SubScreen.SearchView) },
                    onOpenSession = { open(SubScreen.SessionView(it)) },
                    onOpenEntry = { open(SubScreen.EntryView(it)) },
                    onOpenInteractions = { open(SubScreen.ToolView(ToolRoute.INTERACTIONS)) },
                    onCheckOffMed = { item, slot -> repository?.checkOffMedSlot(item, slot) },
                    obscured = visibleTab != key || detail != null || showQuickLog ||
                        showCustomFromQl != null || encryptedImportDraft != null || onboarding || updates?.open == true,
                    onOpenMyMeds = { open(SubScreen.ToolView(ToolRoute.MY_MEDS)) },
                )
                "library" -> LibraryPage(isTab = true)
                "tools" -> ToolsScreen(
                    state = state,
                    onOpenTool = { open(SubScreen.ToolView(it)) },
                    onOpenBackup = { open(SubScreen.DataStorageView) },
                )
                "insights" -> InsightsScreen(
                    state = state,
                    onOpenInsight = { open(SubScreen.InsightView(it)) },
                )
                "settings" -> SettingsPage(
                    prefs = prefs,
                    tabLabels = allDestinations.mapValues { it.value.label },
                    messages = messages,
                    update = update,
                    journalState = if (repository != null) state else null,
                    profileManager = repository?.profiles,
                    onUpdateProfile = repository?.let { r -> r::updateProfile },
                    onUpdateNotifications = repository?.let { r -> r::updateNotificationPrefs },
                    onOpenDataStorage = { open(SubScreen.DataStorageView) },
                    onSwitchProfile = repository?.let { r -> { id -> r.switchProfile(id, asDecoy = false) } },
                    onCreateProfile = repository?.let { r -> r::createLocalProfile },
                    onLockNow = { isLocked = true },
                    updates = updates,
                )
            }
        }
    }

    if (updates?.open == true && !showQuickLog && showCustomFromQl == null && encryptedImportDraft == null) {
        UpdatesSheet(updates)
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
                scope.launch { messages.showSnackbar(resources.getString(R.string.logged, resources.getQuantityString(R.plurals.entries, entries.size, entries.size))) }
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
                title = { Text(stringResource(R.string.decrypt_backup)) },
                text = { OutlinedTextField(pass, { pass = it }, label = { Text(stringResource(R.string.backup_passphrase)) }, singleLine = true) },
                confirmButton = {
                    SpringTextButton({
                        scope.launch {
                            val res = repository.importRawText(raw, replace = pendingImportReplace, passphrase = pass)
                            encryptedImportDraft = null
                            messages.showSnackbar(res.fold({ (fmt, n) -> importMessage(fmt, n) }, { resources.getString(R.string.decrypt_failed) }))
                        }
                    }) { Text(stringResource(R.string.unlock_import)) }
                },
                dismissButton = { SpringTextButton({ encryptedImportDraft = null }) { Text(stringResource(R.string.cancel)) } },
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
