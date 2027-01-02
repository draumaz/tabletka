package xyz.draumaz.tabletka.data.store

import android.content.Context
import android.database.sqlite.SQLiteException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import xyz.draumaz.tabletka.BuildConfig
import xyz.draumaz.tabletka.data.backup.BackupCrypto
import xyz.draumaz.tabletka.data.catalog.CatalogDatabase
import xyz.draumaz.tabletka.data.io.ImportExportEngine
import xyz.draumaz.tabletka.data.io.ImportFormat
import xyz.draumaz.tabletka.data.io.ParsedJournalBundle
import xyz.draumaz.tabletka.data.json.JsonCodec
import xyz.draumaz.tabletka.data.json.JsonValue
import xyz.draumaz.tabletka.data.notifications.ReminderScheduler
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.*
import xyz.draumaz.tabletka.sync.RemoteState
import xyz.draumaz.tabletka.sync.SyncBatch
import xyz.draumaz.tabletka.sync.SyncStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class JournalState(
    val catalogReady: Boolean = false,
    val activeProfile: ProfileMeta = ProfileMeta(ProfileManager.OWNER_ID, "Personal", isOwner = true),
    val profiles: List<ProfileMeta> = emptyList(),
    val isDecoyActive: Boolean = false,
    val doses: List<DoseEntry> = emptyList(),
    val sessions: List<Session> = emptyList(),
    /** Custom or route-specific catalog durations by dose ID, resolved off the UI thread. */
    val effectProfiles: Map<String, DurationProfile> = emptyMap(),
    val dailyItems: List<DailyDoseItem> = emptyList(),
    val inventoryStates: List<InventoryState> = emptyList(),
    val customSubstances: List<CustomSubstance> = emptyList(),
    val customUnits: List<CustomUnitPreset> = emptyList(),
    val labs: List<LabMeasurement> = emptyList(),
    val favorites: Set<String> = emptySet(),
    val profile: UserProfile = UserProfile(),
    val notificationPrefs: NotificationPrefs = NotificationPrefs(),
    val activeNow: List<ActiveSubstanceState> = emptyList(),
    val activeInteractions: List<InteractionFinding> = emptyList(),
    val toleranceSnapshots: List<ToleranceSnapshot> = emptyList(),
    val snapshots: List<SnapshotMetadata> = emptyList(),
    val summaries: List<SubstanceSummary> = emptyList(),
)

/**
 * Single authoritative application repository holding the active profile's SQLite store,
 * the read-only offline substance catalog, custom-substance overlays (`SubstanceLibrary`),
 * derived PK/interaction/tolerance snapshots, recovery backups, and batch cleanup tools.
 */
class TabletkaRepository(private val context: Context, private val onJournalChanged: () -> Unit = {}) {
    val catalog = CatalogDatabase(context)
    val profiles = ProfileManager(context, onJournalChanged)
    val reminders = ReminderScheduler(context)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessionEdits = Mutex()
    private var journalDb: JournalDatabase = JournalDatabase(context, profiles.activeProfileId())

    private val _state = MutableStateFlow(JournalState())
    val state: StateFlow<JournalState> = _state.asStateFlow()

    init {
        scope.launch {
            catalog.ensureLoaded()
            sessionEdits.withLock { reloadInternal() }
        }
    }

    // Sync and profile changes share the same edit lock as local writers. Never
    // run an edit queued for one journal against a different profile.
    private fun editAsync(block: suspend () -> Unit) {
        val profileId = state.value.activeProfile.id
        scope.launch {
            sessionEdits.withLock {
                if (journalDb.profileId == profileId) block()
            }
        }
    }

    private suspend fun <T> editJournal(block: suspend () -> T): T {
        val profileId = state.value.activeProfile.id
        return withContext(Dispatchers.IO) {
            sessionEdits.withLock {
                check(journalDb.profileId == profileId)
                block()
            }
        }
    }

    internal fun canSync(): Boolean {
        val current = state.value
        return current.catalogReady && !current.isDecoyActive && !current.activeProfile.isDecoy &&
            current.activeProfile.isOwner && current.activeProfile.id == ProfileManager.OWNER_ID
    }

    internal suspend fun <T> withSyncStore(block: suspend SyncStore.() -> T): T = editJournal {
        check(canSync() && journalDb.profileId == ProfileManager.OWNER_ID)
        SyncStore(journalDb).block()
    }

    internal suspend fun mergeAndStage(remote: RemoteState): SyncBatch = withSyncStore {
        if (pendingReload) reloadInternal()
        val result = merge(remote) { writeRecoverySnapshot("Before sync conflict") }
        if (result.changed || result.conflicts > 0) {
            pendingReload = true
            withContext(kotlinx.coroutines.NonCancellable) { reloadInternal() }
        }
        SyncBatch(state.value, stage(), result.conflicts)
    }

    private var pendingReload = false

    fun switchProfile(profileId: String, asDecoy: Boolean = false) = scope.launch {
        state.first { it.catalogReady }
        sessionEdits.withLock {
            journalDb.close()
            if (!asDecoy) profiles.setActiveProfileId(profileId)
            journalDb = JournalDatabase(context, profileId)
            reloadInternal(isDecoyOverride = asDecoy)
        }
    }

    fun createLocalProfile(name: String) {
        profiles.createProfile(name, isDecoy = false)
        editAsync { reloadInternal() }
    }

    fun deleteLocalProfile(id: String) {
        if (id == ProfileManager.OWNER_ID) return
        editAsync {
            profiles.deleteProfile(id)
            if (journalDb.profileId == id) {
                journalDb.close()
                journalDb = JournalDatabase(context, ProfileManager.OWNER_ID)
            }
            reloadInternal(isDecoyOverride = false)
        }
    }

    /** Re-evaluate the card and its session without reloading the database or replacing a newer edit. */
    suspend fun refreshActiveNow() = withContext(Dispatchers.Default) {
        val snapshot = _state.value
        if (snapshot.doses.isEmpty()) return@withContext
        val summaries = snapshot.summaries.associateBy { it.normName }
        fun summary(name: String) = summaries[name.trim().lowercase(Locale.ROOT)]
        val active = BodyLevelsEngine.activeNow(
            snapshot.doses, System.currentTimeMillis(), snapshot.profile.bodyWeightKg,
            categoryFor = { summary(it)?.category ?: SubstanceCategory.OTHER },
            halfLifeMinFor = { summary(it)?.halfLifeMinutes },
        )
        if (active != snapshot.activeNow) _state.compareAndSet(snapshot, snapshot.copy(activeNow = active))
    }

    private suspend fun reloadInternal(isDecoyOverride: Boolean = _state.value.isDecoyActive) = withContext(Dispatchers.IO) {
        val allProfiles = profiles.loadProfiles()
        val activeMeta = allProfiles.firstOrNull { it.id == journalDb.profileId }
            ?: allProfiles.first()
        val doses = journalDb.loadDoses()
        val meta = journalDb.loadSessionMeta()
        val daily = journalDb.loadDailyItems()
        val inv = journalDb.loadInventory()
        val customs = journalDb.loadCustomSubstances()
        val units = journalDb.loadCustomUnits()
        val labs = journalDb.loadLabs()
        val favs = journalDb.loadFavorites()
        val userProfile = loadUserProfile()
        val notifPrefs = loadNotificationPrefs()

        // Overlay custom substances onto catalog projection (SubstanceLibrary facade)
        val customSummaries = customs.map { c ->
            val norm = c.name.trim().lowercase(Locale.ROOT)
            val existing = catalog.lookupSummary(c.name)
            SubstanceSummary(
                id = existing?.id ?: (-kotlin.math.abs(c.id.hashCode().toLong()).coerceAtLeast(1L)),
                slug = norm.replace(Regex("[^a-z0-9]+"), "-"),
                canonicalName = c.name,
                displayName = c.displayName?.takeIf { it.isNotBlank() } ?: c.name,
                normName = norm,
                psid = existing?.psid ?: Psid.generate(c.name),
                category = c.category,
                medicalCategory = existing?.medicalCategory,
                displayClass = existing?.displayClass ?: "recreational",
                regulatoryStatus = existing?.regulatoryStatus,
                isApprovedMedicine = existing?.isApprovedMedicine ?: false,
                whoEssential = existing?.whoEssential ?: false,
                atcPrimary = existing?.atcPrimary,
                defaultRoute = c.defaultRoute,
                popularity = 1000.0,
                aliases = existing?.aliases.orEmpty(),
                halfLifeMinutes = c.halfLifeMinutes ?: existing?.halfLifeMinutes,
                isCustom = true,
            )
        }
        val customNorms = customSummaries.map { it.normName }.toSet()
        val mergedSummaries = customSummaries + catalog.summaries.filterNot { it.normName in customNorms }
        val summaryMap = mergedSummaries.associateBy { it.normName }

        fun catFor(name: String): SubstanceCategory = summaryMap[name.trim().lowercase(Locale.ROOT)]?.category ?: SubstanceCategory.OTHER
        fun hlFor(name: String): Double? = summaryMap[name.trim().lowercase(Locale.ROOT)]?.halfLifeMinutes
        val effectProfiles = mutableMapOf<String, DurationProfile>()
        fun resolveDuration(d: DoseEntry): Double? {
            val s = summaryMap[d.substance.trim().lowercase(Locale.ROOT)] ?: return null
            val custom = customs.firstOrNull { it.name.equals(d.substance, true) }
            custom?.durationProfile?.let {
                effectProfiles[d.id] = it
                return it.estimatedTotalMinutes
            }
            if (s.id <= 0) return null
            val detail = catalog.resolveDetail(s.id)
            val profile = detail?.durationProfile(d.route, userProfile.sourcePriority)
            // Clustering accepts a different route as a rough duration. Don't label its phases on this dose.
            if (profile != null && d.route in detail.durations) effectProfiles[d.id] = profile
            return profile?.estimatedTotalMinutes ?: s.halfLifeMinutes?.let { it * 2.5 }
        }

        val minutes = doses.associate { it.id to resolveDuration(it) }
        val sessions = SessionClustering.cluster(doses, { minutes[it.id] }, meta)
        val nowMs = System.currentTimeMillis()
        val invStates = inv.map { InventoryEngine.replay(it, doses, inv, nowMs) }
            .sortedWith(compareBy<InventoryState>({ it.item.sortOrder }, { it.item.displayTitle }))
        val activeNow = BodyLevelsEngine.activeNow(doses, nowMs, userProfile.bodyWeightKg, ::catFor, ::hlFor)
        val activeEntries = InteractionEngine.activeEntries(doses, nowMs) { e ->
            val durMin = minutes[e.id] ?: hlFor(e.substance)?.times(5.0) ?: 1440.0
            (durMin * 60_000.0).toLong()
        }
        val activeInteractions = InteractionEngine.evaluatePairs(
            substances = activeEntries.map { it.substance to catFor(it.substance) },
            db = catalog.interactionDb,
            mutedPairs = userProfile.mutedInteractionPairs,
            concurrent = false,
            includeMild = userProfile.warnOnMildActive,
        )
        val tolerance = ToleranceEngine.replay(
            entries = doses,
            nowMs = nowMs,
            categoryFor = ::catFor,
            referenceDoseMgFor = { name ->
                val s = summaryMap[name.trim().lowercase(Locale.ROOT)]
                val det = s?.takeIf { it.id > 0 }?.let { catalog.resolveDetail(it.id) }
                det?.doseRange(RouteOfAdministration.ORAL, userProfile.sourcePriority)?.commonMidpoint
            },
            halfLifeMinFor = ::hlFor,
        )

        val visibleProfiles = if (isDecoyOverride) listOf(activeMeta) else allProfiles.filterNot { it.isDecoy }
        val snaps = if (isDecoyOverride) emptyList() else listSnapshots()

        val wasReady = _state.value.catalogReady
        _state.value = JournalState(
            catalogReady = catalog.isLoaded,
            activeProfile = activeMeta,
            profiles = visibleProfiles,
            isDecoyActive = isDecoyOverride,
            doses = doses,
            sessions = sessions,
            effectProfiles = effectProfiles,
            dailyItems = daily.sortedBy { it.sortOrder },
            inventoryStates = invStates,
            customSubstances = customs.sortedBy { it.name },
            customUnits = units,
            labs = labs,
            favorites = favs,
            profile = userProfile,
            notificationPrefs = notifPrefs,
            activeNow = activeNow,
            activeInteractions = activeInteractions,
            toleranceSnapshots = tolerance,
            snapshots = snaps,
            summaries = mergedSummaries,
        )
        pendingReload = false
        if (wasReady) onJournalChanged()
    }

    /** Overlay-aware substance detail resolver (SubstanceLibrary facade). */
    fun resolveSubstanceDetail(nameOrId: String): SubstanceDetail? {
        val norm = nameOrId.trim().lowercase(Locale.ROOT)
        val custom = _state.value.customSubstances.firstOrNull { it.name.equals(nameOrId, true) }
        val catalogSummary = catalog.lookupSummary(norm)
        val base = catalogSummary?.let { catalog.resolveDetail(it.id) }
        if (base == null && custom == null) return null
        if (custom == null) return base
        val mergedSummary = (base?.summary ?: SubstanceSummary(
            id = -kotlin.math.abs(custom.id.hashCode().toLong()).coerceAtLeast(1L),
            slug = norm.replace(Regex("[^a-z0-9]+"), "-"),
            canonicalName = custom.name,
            displayName = custom.displayName?.takeIf { it.isNotBlank() } ?: custom.name,
            normName = norm,
            psid = Psid.generate(custom.name),
            category = custom.category,
            medicalCategory = null,
            displayClass = "recreational",
            regulatoryStatus = null,
            isApprovedMedicine = false,
            whoEssential = false,
            atcPrimary = null,
            defaultRoute = custom.defaultRoute,
            popularity = 1000.0,
            halfLifeMinutes = custom.halfLifeMinutes,
            isCustom = true,
        )).copy(
            displayName = custom.displayName?.takeIf { it.isNotBlank() } ?: custom.name,
            category = custom.category,
            defaultRoute = custom.defaultRoute,
            halfLifeMinutes = custom.halfLifeMinutes ?: base?.summary?.halfLifeMinutes,
            isCustom = true,
        )
        val doseMap = base?.doseRanges?.toMutableMap() ?: mutableMapOf()
        custom.doseRange?.let { dr ->
            val list = doseMap[custom.defaultRoute]?.toMutableList() ?: mutableListOf()
            list.add(0, dr.copy(sourceSlug = "custom"))
            doseMap[custom.defaultRoute] = list
        }
        val durMap = base?.durations?.toMutableMap() ?: mutableMapOf()
        custom.durationProfile?.let { dp ->
            val list = durMap[custom.defaultRoute]?.toMutableList() ?: mutableListOf()
            list.add(0, dp.copy(sourceSlug = "custom"))
            durMap[custom.defaultRoute] = list
        }
        return (base ?: SubstanceDetail(mergedSummary, null, "custom", null, null, null, null, null, null, null, null, null, null, null, null, null)).copy(
            summary = mergedSummary,
            doseRanges = doseMap,
            durations = durMap,
            halfLife = custom.halfLifeMinutes?.let { HalfLife(it, sourceSlug = "custom") } ?: base?.halfLife,
            interactionClasses = (custom.interactionClasses + base?.interactionClasses.orEmpty()).distinct(),
            personalNotes = custom.notes,
        )
    }

    fun categoryFor(substanceName: String): SubstanceCategory {
        val norm = substanceName.trim().lowercase(Locale.ROOT)
        return _state.value.summaries.firstOrNull { it.normName == norm }?.category ?: SubstanceCategory.OTHER
    }

    fun halfLifeFor(substanceName: String): Double? {
        val norm = substanceName.trim().lowercase(Locale.ROOT)
        return _state.value.summaries.firstOrNull { it.normName == norm }?.halfLifeMinutes
    }

    // --- Dose & Session CRUD ---
    /** Called on a provider thread. Serialize with profile changes and acknowledge only a committed dose. */
    internal suspend fun importCaffeine(entry: DoseEntry): Boolean {
        state.first { it.catalogReady }
        return sessionEdits.withLock {
            val current = state.value
            if (current.isDecoyActive || current.activeProfile.isDecoy ||
                current.activeProfile.id != journalDb.profileId) return@withLock false
            if (!journalDb.insertNewDose(entry)) return@withLock false
            pendingReload = true
            scope.launch {
                sessionEdits.withLock { reloadInternal() }
            }
            val prefs = current.notificationPrefs
            reminders.notifyCaffeine(entry, if (profiles.isLockEnabled) prefs.copy(hideDetails = true) else prefs)
            true
        }
    }

    fun logDoses(entries: List<DoseEntry>) {
        if (entries.isEmpty()) return
        editAsync {
            entries.forEach { journalDb.upsertDose(it) }
            reloadInternal()
            checkLowStockAlerts()
        }
    }

    // Serialize confirmations with their reload. A second tap or a stale dialog must
    // never apply an old selection to a different session.
    private suspend fun editSession(
        expected: Session, edit: (JournalDatabase, JournalState) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        sessionEdits.withLock {
            val snapshot = _state.value
            val db = journalDb
            if (snapshot.activeProfile.id != db.profileId || expected !in snapshot.sessions) return@withLock false
            try {
                edit(db, snapshot)
                if (db === journalDb) reloadInternal()
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SQLiteException) {
                false
            } catch (_: IllegalStateException) {
                false
            }
        }
    }

    suspend fun updateDose(session: Session, entry: DoseEntry) = editSession(session) { db, _ ->
        check(session.doses.any { it.id == entry.id })
        db.upsertDose(entry)
    }

    suspend fun deleteDoses(session: Session, ids: Set<String>) = editSession(session) { db, _ ->
        check(ids.isNotEmpty() && session.doses.count { it.id in ids } == ids.size)
        db.deleteDoses(session, ids)
    }

    suspend fun combineSessions(current: Session, previous: Session) = editSession(current) { db, snapshot ->
        check(SessionEditing.previousFor(current, snapshot.sessions) == previous)
        db.combineSessions(SessionEditing.combine(current, previous), previous.id)
    }

    suspend fun renameSession(session: Session, title: String?) = editSession(session) { db, _ ->
        db.renameSession(session.copy(title = title))
    }

    suspend fun saveSessionNote(session: Session, note: SessionNote) = editSession(session) { db, _ ->
        check(note.sessionId == session.id)
        db.saveSessionNote(session, note)
    }

    suspend fun deleteSessionNote(session: Session, id: String) = editSession(session) { db, _ ->
        check(session.notes.any { it.id == id })
        db.deleteSessionNote(session, id)
    }

    // --- Daily Meds / Routines ---
    fun saveDailyItem(item: DailyDoseItem) {
        editAsync {
            journalDb.upsertDailyItem(item)
            reloadInternal()
            rescheduleReminders()
        }
    }

    fun deleteDailyItem(id: String) {
        editAsync {
            journalDb.deleteDailyItem(id)
            reloadInternal()
            rescheduleReminders()
        }
    }

    fun checkOffMedSlot(item: DailyDoseItem, slotMinutes: Int) {
        val entry = DoseEntry(
            substance = item.substance,
            amount = item.amount,
            unit = item.unit,
            route = item.route,
            timestampMs = System.currentTimeMillis(),
            medSlotMinutes = slotMinutes,
            substanceUid = item.substanceUid,
            isomer = item.isomer,
            releaseForm = item.releaseForm,
            saltForm = item.saltForm,
            productName = item.productName,
            isBackgroundMed = item.isBackgroundMed,
        )
        logDoses(listOf(entry))
    }

    // --- Inventory ---
    fun saveInventoryItem(item: InventoryItem) {
        editAsync {
            journalDb.upsertInventory(item)
            reloadInternal()
        }
    }

    fun addStockEvent(itemId: String, event: ManualStockEvent) {
        editAsync {
            val item = journalDb.loadInventory().firstOrNull { it.id == itemId } ?: return@editAsync
            val updated = item.copy(restocks = item.restocks + event, lowStockNotified = false)
            journalDb.upsertInventory(updated)
            reloadInternal()
        }
    }

    fun deleteInventoryItem(id: String) {
        editAsync {
            journalDb.deleteInventory(id)
            reloadInternal()
        }
    }

    private fun checkLowStockAlerts() {
        val st = _state.value
        if (!st.notificationPrefs.masterEnabled || !st.notificationPrefs.inventoryEnabled) return
        for (invState in st.inventoryStates) {
            if (invState.status == StockStatus.LOW && !invState.item.lowStockNotified) {
                reminders.notifyLowStock(invState.item.displayTitle, invState.currentQuantity, invState.item.unit, st.notificationPrefs)
                journalDb.upsertInventory(invState.item.copy(lowStockNotified = true))
            }
        }
    }

    // --- Custom Substances, Units, Labs, Favorites ---
    fun saveCustomSubstance(custom: CustomSubstance) {
        editAsync {
            journalDb.upsertCustomSubstance(custom)
            reloadInternal()
        }
    }

    fun deleteCustomSubstance(id: String) {
        editAsync {
            journalDb.deleteCustomSubstance(id)
            reloadInternal()
        }
    }

    fun saveCustomUnit(preset: CustomUnitPreset) {
        editAsync {
            journalDb.upsertCustomUnit(preset)
            reloadInternal()
        }
    }

    fun deleteCustomUnit(id: String) {
        editAsync {
            journalDb.deleteCustomUnit(id)
            reloadInternal()
        }
    }

    fun saveLabMeasurement(lab: LabMeasurement) {
        editAsync {
            journalDb.upsertLab(lab)
            reloadInternal()
        }
    }

    fun deleteLabMeasurement(id: String) {
        editAsync {
            journalDb.deleteLab(id)
            reloadInternal()
        }
    }

    fun toggleFavorite(substance: String) {
        editAsync {
            val isFav = substance in journalDb.loadFavorites()
            journalDb.setFavorite(substance, !isFav)
            reloadInternal()
        }
    }

    // --- User Profile & Notification Prefs ---
    fun updateProfile(next: UserProfile) {
        editAsync {
            saveUserProfile(next)
            reloadInternal()
        }
    }

    fun addRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        val cur = _state.value.profile
        val next = (listOf(clean) + cur.recentSearches.filterNot { it.equals(clean, true) }).take(10)
        updateProfile(cur.copy(recentSearches = next))
    }

    fun updateNotificationPrefs(next: NotificationPrefs) {
        editAsync {
            saveNotificationPrefs(next)
            reloadInternal()
            rescheduleReminders()
        }
    }

    fun rescheduleReminders() {
        val st = _state.value
        reminders.rescheduleAll(st.dailyItems, st.notificationPrefs)
    }

    // --- Export / Import / Recovery Snapshots ---
    fun exportJsonV2(): String {
        val st = _state.value
        return ImportExportEngine.exportTabletkaV2(
            appVersion = BuildConfig.VERSION_NAME,
            sessions = st.sessions,
            allDoses = st.doses,
            dailyItems = st.dailyItems,
            inventory = st.inventoryStates.map { it.item },
            customSubstances = st.customSubstances,
            customUnits = st.customUnits,
            labs = st.labs,
            favorites = st.favorites.toList(),
            profile = st.profile,
        )
    }

    fun exportEncrypted(passphrase: String): String {
        val json = exportJsonV2()
        return BackupCrypto.sealWithPassphrase(json.toByteArray(Charsets.UTF_8), passphrase, BuildConfig.VERSION_NAME)
    }

    suspend fun importRawText(rawText: String, replace: Boolean, passphrase: String? = null): Result<Pair<ImportFormat, Int>> =
        editJournal {
            try {
                val format = ImportExportEngine.detectFormat(rawText)
                val textToParse = if (format == ImportFormat.ENCRYPTED_BACKUP) {
                    if (passphrase.isNullOrBlank()) return@editJournal Result.failure(IllegalArgumentException("Passphrase required"))
                    String(BackupCrypto.openWithPassphrase(rawText, passphrase), Charsets.UTF_8)
                } else rawText
                val bundle = ImportExportEngine.parseImport(textToParse)
                if (bundle.format == ImportFormat.UNKNOWN) {
                    return@editJournal Result.failure(IllegalArgumentException("Unrecognized file format"))
                }
                if (replace) {
                    writeRecoverySnapshot("Before import")
                    journalDb.wipeAll()
                }
                applyBundle(bundle, merge = !replace)
                reloadInternal()
                Result.success(bundle.format to bundle.doses.size)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun applyBundle(bundle: ParsedJournalBundle, merge: Boolean) {
        val existingDedup = if (merge) journalDb.loadDoses().map { it.dedupKey }.toHashSet() else hashSetOf()
        for (d in bundle.doses) {
            if (merge && d.dedupKey in existingDedup) continue
            journalDb.upsertDose(d)
            existingDedup.add(d.dedupKey)
        }
        for (s in bundle.sessions) {
            if (!s.title.isNullOrBlank() || !s.note.isNullOrBlank() || s.checkInIntervalMinutes != null ||
                s.checkInOffsetsMinutes.isNotEmpty() || s.checkInOffered
            ) journalDb.upsertSessionMeta(s)
            for (n in s.notes) journalDb.upsertSessionNote(n)
        }
        for (item in bundle.dailyItems) journalDb.upsertDailyItem(item)
        for (inv in bundle.inventory) journalDb.upsertInventory(inv)
        for (c in bundle.customSubstances) journalDb.upsertCustomSubstance(c)
        for (u in bundle.customUnits) journalDb.upsertCustomUnit(u)
        for (l in bundle.labs) journalDb.upsertLab(l)
        for (f in bundle.favorites) journalDb.setFavorite(f, true)
    }

    // --- Local Recovery Snapshots ---
    private fun snapshotsDir(): File = File(context.filesDir, "snapshots_${journalDb.profileId}").apply { mkdirs() }

    private fun writeRecoverySnapshot(label: String) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmssSSS", Locale.US).format(Date())
        val file = File(snapshotsDir(), "snap_${stamp}_${label.replace(Regex("[^a-zA-Z0-9]+"), "_")}.json")
        file.writeText(exportJsonV2(), Charsets.UTF_8)
    }

    fun createRecoverySnapshot(label: String) = editAsync {
        writeRecoverySnapshot(label)
        reloadInternal()
    }

    private fun listSnapshots(): List<SnapshotMetadata> {
        val dir = snapshotsDir()
        return dir.listFiles { f -> f.extension == "json" }.orEmpty()
            .sortedByDescending { it.lastModified() }
            .take(15)
            .map { f ->
                val lbl = f.nameWithoutExtension.split('_').drop(3).joinToString(" ").ifBlank { "Snapshot" }
                SnapshotMetadata(f.name, f.lastModified(), f.length(), lbl)
            }
    }

    fun restoreSnapshot(filename: String) {
        val profile = state.value.activeProfile.id
        scope.launch {
            val file = File(context.filesDir, "snapshots_$profile/$filename")
            if (!file.isFile) return@launch
            val text = file.readText(Charsets.UTF_8)
            if (state.value.activeProfile.id == profile) importRawText(text, replace = true)
        }
    }

    // --- Journal Cleanup Tools ---
    suspend fun removeDuplicates(): Int = editJournal {
        val seen = HashSet<String>()
        var removed = 0
        for (d in journalDb.loadDoses().sortedBy { it.timestampMs }) {
            if (!seen.add(d.dedupKey)) {
                journalDb.deleteDose(d.id)
                removed++
            }
        }
        reloadInternal()
        removed
    }

    suspend fun renameSubstanceInJournal(fromName: String, toName: String): Int = editJournal {
        val toClean = toName.trim()
        if (toClean.isEmpty()) return@editJournal 0
        var count = 0
        for (d in journalDb.loadDoses()) {
            if (d.substance.equals(fromName.trim(), true)) {
                journalDb.upsertDose(d.copy(substance = toClean))
                count++
            }
        }
        reloadInternal()
        count
    }

    suspend fun convertUnitsInJournal(substanceName: String, toUnit: String): Int = editJournal {
        var count = 0
        for (d in journalDb.loadDoses()) {
            if (!d.substance.equals(substanceName.trim(), true) || d.isUnknownDose) continue
            val converted = DoseQuantity.parse(d.amount, d.unit, d.substance).convertTo(toUnit) ?: continue
            journalDb.upsertDose(d.copy(amount = converted, unit = DoseQuantity.normalizeUnit(toUnit)))
            count++
        }
        reloadInternal()
        count
    }

    suspend fun shiftTimestampsInJournal(deltaMinutes: Long): Int = editJournal {
        val deltaMs = deltaMinutes * 60_000L
        val doses = journalDb.loadDoses()
        for (d in doses) {
            journalDb.upsertDose(d.copy(timestampMs = d.timestampMs + deltaMs, endTimeMs = d.endTimeMs?.plus(deltaMs)))
        }
        reloadInternal()
        doses.size
    }

    fun wipeEverything() {
        editAsync {
            writeRecoverySnapshot("Before delete all")
            journalDb.wipeAll()
            reloadInternal()
        }
    }

    // --- Profile KV persistence ---
    private fun loadUserProfile(): UserProfile {
        val raw = journalDb.getKv("user_profile") ?: return UserProfile()
        val o = try { JsonCodec.parse(raw) as? JsonValue.Obj } catch (_: Exception) { null } ?: return UserProfile()
        return UserProfile(
            disclosureTier = DisclosureTier.parse(o.str("disclosureTier")),
            libraryMode = LibraryMode.parse(o.str("libraryMode")),
            bodyWeightKg = (o.num("bodyWeightKg") ?: 60.0).coerceIn(25.0, 250.0),
            bedtimeMinutes = (o.int("bedtimeMinutes") ?: 1380).coerceIn(0, 1439),
            wakeMinutes = (o.int("wakeMinutes") ?: 420).coerceIn(0, 1439),
            dayStartsAtHour = (o.int("dayStartsAtHour") ?: 4).coerceIn(0, 12),
            grapefruitLoggingEnabled = o.bool("grapefruitLoggingEnabled") ?: false,
            aldh2Deficient = o.bool("aldh2Deficient") ?: false,
            cyp2d6 = CypPhenotype.parse(o.str("cyp2d6")),
            cyp2c19 = CypPhenotype.parse(o.str("cyp2c19")),
            cyp2c9 = CypPhenotype.parse(o.str("cyp2c9")),
            timelineCurveMode = if (o.str("timelineCurveMode") == "body") TimelineCurveMode.BODY_AMOUNT else TimelineCurveMode.EFFECT,
            stackBusySessions = o.bool("stackBusySessions") ?: true,
            splitDaysAtNoon = o.bool("splitDaysAtNoon") ?: false,
            warnOnMildActive = o.bool("warnOnMildActive") ?: true,
            onboardingDone = o.bool("onboardingDone") ?: false,
            sourcePriority = o.arr("sourcePriority")?.items?.mapNotNull { (it as? JsonValue.Str)?.value }
                ?.takeIf { it.isNotEmpty() } ?: UserProfile.DEFAULT_SOURCE_PRIORITY,
            mutedInteractionPairs = o.arr("mutedPairs")?.items?.mapNotNull { (it as? JsonValue.Str)?.value }?.toSet().orEmpty(),
            pinnedTabs = o.arr("pinnedTabs")?.items?.mapNotNull { (it as? JsonValue.Str)?.value }
                ?.takeIf { it.size in 2..5 } ?: UserProfile.DEFAULT_TABS,
            quickOffsetsMinutes = o.arr("quickOffsets")?.items?.mapNotNull { (it as? JsonValue.Num)?.value?.toInt() }
                ?.takeIf { it.isNotEmpty() } ?: listOf(0, 15, 30, 60),
            recentSearches = o.arr("recentSearches")?.items?.mapNotNull { (it as? JsonValue.Str)?.value }.orEmpty(),
        )
    }

    private fun saveUserProfile(p: UserProfile) {
        val o = JsonCodec.objOf(
            "disclosureTier" to JsonCodec.str(p.disclosureTier.wireValue),
            "libraryMode" to JsonCodec.str(p.libraryMode.wireValue),
            "bodyWeightKg" to JsonCodec.num(p.bodyWeightKg),
            "bedtimeMinutes" to JsonCodec.num(p.bedtimeMinutes),
            "wakeMinutes" to JsonCodec.num(p.wakeMinutes),
            "dayStartsAtHour" to JsonCodec.num(p.dayStartsAtHour),
            "grapefruitLoggingEnabled" to JsonCodec.bool(p.grapefruitLoggingEnabled),
            "aldh2Deficient" to JsonCodec.bool(p.aldh2Deficient),
            "cyp2d6" to JsonCodec.str(p.cyp2d6.wireValue),
            "cyp2c19" to JsonCodec.str(p.cyp2c19.wireValue),
            "cyp2c9" to JsonCodec.str(p.cyp2c9.wireValue),
            "timelineCurveMode" to JsonCodec.str(p.timelineCurveMode.wireValue),
            "stackBusySessions" to JsonCodec.bool(p.stackBusySessions),
            "splitDaysAtNoon" to JsonCodec.bool(p.splitDaysAtNoon),
            "warnOnMildActive" to JsonCodec.bool(p.warnOnMildActive),
            "onboardingDone" to JsonCodec.bool(p.onboardingDone),
            "sourcePriority" to JsonCodec.arr(p.sourcePriority.map { JsonCodec.str(it) }),
            "mutedPairs" to JsonCodec.arr(p.mutedInteractionPairs.sorted().map { JsonCodec.str(it) }),
            "pinnedTabs" to JsonCodec.arr(p.pinnedTabs.map { JsonCodec.str(it) }),
            "quickOffsets" to JsonCodec.arr(p.quickOffsetsMinutes.map { JsonCodec.num(it) }),
            "recentSearches" to JsonCodec.arr(p.recentSearches.map { JsonCodec.str(it) }),
        )
        journalDb.putKv("user_profile", JsonCodec.stringify(o))
    }

    private fun loadNotificationPrefs(): NotificationPrefs {
        val raw = journalDb.getKv("notification_prefs") ?: return NotificationPrefs()
        val o = try { JsonCodec.parse(raw) as? JsonValue.Obj } catch (_: Exception) { null } ?: return NotificationPrefs()
        return NotificationPrefs(
            masterEnabled = o.bool("masterEnabled") ?: true,
            routineEnabled = o.bool("routineEnabled") ?: true,
            routineFollowUpEnabled = o.bool("routineFollowUpEnabled") ?: true,
            checkInEnabled = o.bool("checkInEnabled") ?: true,
            inventoryEnabled = o.bool("inventoryEnabled") ?: true,
            hydrationEnabled = o.bool("hydrationEnabled") ?: false,
            sleepEnabled = o.bool("sleepEnabled") ?: false,
            quietHoursEnabled = o.bool("quietHoursEnabled") ?: false,
            quietHoursStartMinutes = o.int("quietStart") ?: 1380,
            quietHoursEndMinutes = o.int("quietEnd") ?: 420,
            hideReminderNames = o.bool("hideReminderNames") ?: false,
            hideDetails = o.bool("hideDetails") ?: false,
        )
    }

    private fun saveNotificationPrefs(n: NotificationPrefs) {
        val o = JsonCodec.objOf(
            "masterEnabled" to JsonCodec.bool(n.masterEnabled),
            "routineEnabled" to JsonCodec.bool(n.routineEnabled),
            "routineFollowUpEnabled" to JsonCodec.bool(n.routineFollowUpEnabled),
            "checkInEnabled" to JsonCodec.bool(n.checkInEnabled),
            "inventoryEnabled" to JsonCodec.bool(n.inventoryEnabled),
            "hydrationEnabled" to JsonCodec.bool(n.hydrationEnabled),
            "sleepEnabled" to JsonCodec.bool(n.sleepEnabled),
            "quietHoursEnabled" to JsonCodec.bool(n.quietHoursEnabled),
            "quietStart" to JsonCodec.num(n.quietHoursStartMinutes),
            "quietEnd" to JsonCodec.num(n.quietHoursEndMinutes),
            "hideReminderNames" to JsonCodec.bool(n.hideReminderNames),
            "hideDetails" to JsonCodec.bool(n.hideDetails),
        )
        journalDb.putKv("notification_prefs", JsonCodec.stringify(o))
    }
}
