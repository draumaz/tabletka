package xyz.draumaz.tabletka.settings

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.draumaz.tabletka.BuildConfig
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.data.store.ProfileManager
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.features.journal.FlowRowCompat
import xyz.draumaz.tabletka.features.tools.ToolFrame

@Composable
fun PaletteSheet(selected: Palette, dismiss: () -> Unit, choose: (Palette) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val options = Palette.entries.filter { it != Palette.Wallpaper || Build.VERSION.SDK_INT >= 31 }
    DetailSheet(stringResource(R.string.palette), dismiss) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            options.forEachIndexed { index, option ->
                val palette = paletteScheme(option, dark)
                Surface(shape = groupShape(index, options.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                    OptionRow(
                        stringResource(option.label), null,
                        Modifier.selectable(option == selected, role = Role.RadioButton) {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            choose(option)
                            dismiss()
                        },
                        leading = {
                            Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
                                listOf(palette.primaryContainer, palette.secondaryContainer, palette.tertiaryContainer)
                                    .forEach { Box(Modifier.size(30.dp).background(it, CircleShape)) }
                            }
                        },
                        trailing = { RadioButton(option == selected, onClick = null) },
                    )
                }
            }
        }
    }
}

@Composable
fun PageScope.SettingsPage(
    prefs: Preferences,
    messages: SnackbarHostState,
    update: (Preferences) -> Unit,
    journalState: JournalState? = null,
    profileManager: ProfileManager? = null,
    onUpdateProfile: ((UserProfile) -> Unit)? = null,
    onUpdateNotifications: ((NotificationPrefs) -> Unit)? = null,
    onOpenDataStorage: (() -> Unit)? = null,
    onSwitchProfile: ((String) -> Unit)? = null,
    onCreateProfile: ((String) -> Unit)? = null,
    onLockNow: (() -> Unit)? = null,
) {
    var paletteOpen by rememberSaveable { mutableStateOf(false) }
    var creditsOpen by rememberSaveable { mutableStateOf(false) }
    var bodyOpen by rememberSaveable { mutableStateOf(false) }
    var sourcesOpen by rememberSaveable { mutableStateOf(false) }
    var notifOpen by rememberSaveable { mutableStateOf(false) }
    var privacyOpen by rememberSaveable { mutableStateOf(false) }
    var tabsOpen by rememberSaveable { mutableStateOf(false) }
    var mutedOpen by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val restored = stringResource(R.string.restored)
    val undo = stringResource(R.string.undo)

    fun change(next: Preferences) {
        messages.currentSnackbarData?.dismiss()
        update(next)
    }

    Panels(
        first = {
            PageTitle(stringResource(R.string.settings))
            SectionTitle(stringResource(R.string.appearance))
            ChoiceStrip(Mode.entries, prefs.mode, { stringResource(it.label) }) { change(prefs.copy(mode = it)) }
            Group({
                ActionRow(stringResource(R.string.palette), stringResource(prefs.palette.label), Icons.Rounded.Palette) {
                    paletteOpen = true
                }
            })
            SectionTitle(stringResource(R.string.feedback))
            Group(
                { SwitchRow(stringResource(R.string.motion), stringResource(R.string.motion_hint), Icons.Rounded.Animation, prefs.ambient, Tone.Secondary) { change(prefs.copy(ambient = it)) } },
                { SwitchRow(stringResource(R.string.haptics), stringResource(R.string.haptics_hint), Icons.Rounded.Vibration, prefs.haptics, Tone.Tertiary) { change(prefs.copy(haptics = it)) } },
            )
            if (journalState != null && onUpdateProfile != null) {
                SectionTitle("Catalog & display")
                val p = journalState.profile
                ChoiceStrip(LibraryMode.entries, p.libraryMode, { it.label }) { onUpdateProfile(p.copy(libraryMode = it)) }
                Group(
                    { SwitchRow("Detailed pharmacology", "Expand PK & binding sections by default", Icons.Rounded.Science, p.disclosureTier == DisclosureTier.DETAILED, Tone.Primary) { onUpdateProfile(p.copy(disclosureTier = if (it) DisclosureTier.DETAILED else DisclosureTier.SIMPLE)) } },
                    { ActionRow("Source priority", p.sourcePriority.take(3).joinToString(" › "), Icons.AutoMirrored.Rounded.Sort, Tone.Secondary) { sourcesOpen = true } },
                    { ActionRow("Navigation tabs", p.pinnedTabs.joinToString(", ") { it.replaceFirstChar(Char::uppercase) }, Icons.Rounded.ViewCarousel, Tone.Tertiary) { tabsOpen = true } },
                )
            }
        },
        second = {
            if (journalState != null && onUpdateProfile != null) {
                val p = journalState.profile
                SectionTitle("Journal & models")
                Group(
                    { ActionRow("Your body", "${p.bodyWeightKg.doseFormatted()} kg · Sleep ${"%02d:00".format(p.bedtimeMinutes / 60)}", Icons.Rounded.AccessibilityNew, Tone.Primary) { bodyOpen = true } },
                    { SwitchRow("Split days at noon", "Show AM/PM halves in adherence calendar", Icons.Rounded.CalendarViewDay, p.splitDaysAtNoon, Tone.Secondary) { onUpdateProfile(p.copy(splitDaysAtNoon = it)) } },
                    { SwitchRow("Mild interaction alerts", "Show caution-level warnings in Quick Log", Icons.Rounded.Info, p.warnOnMildActive, Tone.Tertiary) { onUpdateProfile(p.copy(warnOnMildActive = it)) } },
                    *if (p.mutedInteractionPairs.isNotEmpty()) {
                        arrayOf<@Composable () -> Unit>({
                            ActionRow(
                                "Muted interaction warnings",
                                "${p.mutedInteractionPairs.size} muted ${if (p.mutedInteractionPairs.size == 1) "pair" else "pairs"}",
                                Icons.Rounded.NotificationsOff,
                                Tone.Primary,
                            ) { mutedOpen = true }
                        })
                    } else emptyArray(),
                )
                SectionTitle("Data & privacy")
                Group(
                    { ActionRow("Notifications", if (journalState.notificationPrefs.masterEnabled) "Enabled" else "Paused", Icons.Rounded.Notifications, Tone.Primary) { notifOpen = true } },
                    { ActionRow("Privacy, lock & profiles", if (profileManager?.isLockEnabled == true) "Passcode enabled" else "Unlocked", Icons.Rounded.Lock, Tone.Secondary) { privacyOpen = true } },
                    { ActionRow("Backup, import & cleanup", "${journalState.doses.size} entries on device", Icons.Rounded.Storage, Tone.Tertiary) { onOpenDataStorage?.invoke() } },
                )
            }
            FilledTonalButton(
                onClick = {
                    val previous = prefs
                    change(Preferences())
                    scope.launch {
                        if (messages.showSnackbar(restored, undo, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                            update(previous)
                        }
                    }
                },
                enabled = prefs != Preferences(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                shapes = ButtonDefaults.shapes(),
            ) {
                Icon(Icons.Rounded.Restore, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.reset))
            }
            Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    painterResource(R.drawable.mark), null,
                    Modifier.size(84.dp).background(paletteScheme(Palette.Lilac, false).primaryContainer, CircleShape),
                )
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMediumEmphasized, textAlign = TextAlign.Center)
                Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    stringResource(R.string.medical_disclaimer),
                    Modifier.padding(top = 6.dp, start = 16.dp, end = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                TextButton({ creditsOpen = true }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.licenses))
                }
            }
        },
    )

    if (paletteOpen) PaletteSheet(prefs.palette, { paletteOpen = false }) { change(prefs.copy(palette = it)) }
    if (creditsOpen) CreditsSheet { creditsOpen = false }

    if (bodyOpen && journalState != null && onUpdateProfile != null) {
        val p = journalState.profile
        var wt by remember { mutableStateOf(p.bodyWeightKg.doseFormatted()) }
        var bedH by remember { mutableStateOf((p.bedtimeMinutes / 60).toString()) }
        var wakeH by remember { mutableStateOf((p.wakeMinutes / 60).toString()) }
        var dayStart by remember { mutableStateOf(p.dayStartsAtHour.toString()) }
        var grapefruit by remember { mutableStateOf(p.grapefruitLoggingEnabled) }
        var aldh2 by remember { mutableStateOf(p.aldh2Deficient) }
        var cyp2d6 by remember { mutableStateOf(p.cyp2d6) }
        DetailSheet("Your body & clock", { bodyOpen = false }) {
            OutlinedTextField(wt, { wt = it }, Modifier.fillMaxWidth(), label = { Text("Body weight (kg)") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(bedH, { bedH = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("Bedtime hour") }, singleLine = true)
                OutlinedTextField(wakeH, { wakeH = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("Wake hour") }, singleLine = true)
                OutlinedTextField(dayStart, { dayStart = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("Day starts") }, singleLine = true)
            }
            FilterChip(grapefruit, { grapefruit = !grapefruit }, { Text("Show grapefruit toggle") })
            FilterChip(aldh2, { aldh2 = !aldh2 }, { Text("ALDH2 deficiency") })
            Text("CYP2D6 phenotype (display only)", style = MaterialTheme.typography.labelLargeEmphasized)
            FlowRowCompat(CypPhenotype.entries) { ph ->
                FilterChip(cyp2d6 == ph, { cyp2d6 = ph }, { Text(ph.label) })
            }
            Button({
                onUpdateProfile(
                    p.copy(
                        bodyWeightKg = (wt.toDoubleOrNull() ?: p.bodyWeightKg).coerceIn(25.0, 250.0),
                        bedtimeMinutes = (bedH.toIntOrNull() ?: 23).coerceIn(0, 23) * 60,
                        wakeMinutes = (wakeH.toIntOrNull() ?: 7).coerceIn(0, 23) * 60,
                        dayStartsAtHour = (dayStart.toIntOrNull() ?: 4).coerceIn(0, 12),
                        grapefruitLoggingEnabled = grapefruit,
                        aldh2Deficient = aldh2,
                        cyp2d6 = cyp2d6,
                    )
                )
                bodyOpen = false
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shapes = ButtonDefaults.shapes()) { Text("Save") }
        }
    }

    if (sourcesOpen && journalState != null && onUpdateProfile != null) {
        val order = remember { mutableStateListOf(*journalState.profile.sourcePriority.toTypedArray()) }
        DetailSheet("Source priority", { sourcesOpen = false }) {
            Text("First source with a value wins dose ranges and durations.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            order.forEachIndexed { idx, src ->
                Surface(Modifier.fillMaxWidth(), shape = groupShape(idx, order.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${idx + 1}. $src", Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                        IconButton({ if (idx > 0) { val tmp = order[idx - 1]; order[idx - 1] = order[idx]; order[idx] = tmp } }, enabled = idx > 0) {
                            Icon(Icons.Rounded.KeyboardArrowUp, "Move up")
                        }
                        IconButton({ if (idx < order.lastIndex) { val tmp = order[idx + 1]; order[idx + 1] = order[idx]; order[idx] = tmp } }, enabled = idx < order.lastIndex) {
                            Icon(Icons.Rounded.KeyboardArrowDown, "Move down")
                        }
                    }
                }
            }
            Button({
                onUpdateProfile(journalState.profile.copy(sourcePriority = order.toList()))
                sourcesOpen = false
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shapes = ButtonDefaults.shapes()) { Text("Save order") }
        }
    }

    if (tabsOpen && journalState != null && onUpdateProfile != null) {
        val allTabs = listOf("journal" to "Journal", "library" to "Library", "tools" to "Tools", "insights" to "Insights", "settings" to "Settings")
        val selected = remember { mutableStateListOf(*journalState.profile.pinnedTabs.toTypedArray()) }
        DetailSheet("Navigation tabs", { tabsOpen = false }) {
            Text("Choose 2 to 5 tabs for the floating pill.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            allTabs.forEach { (key, lbl) ->
                val isOn = key in selected
                FilterChip(
                    selected = isOn,
                    onClick = {
                        if (isOn && selected.size > 2 && key != "journal") selected.remove(key)
                        else if (!isOn && selected.size < 5) selected.add(key)
                    },
                    label = { Text(lbl) },
                )
            }
            Button({
                onUpdateProfile(journalState.profile.copy(pinnedTabs = selected.toList()))
                tabsOpen = false
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shapes = ButtonDefaults.shapes()) { Text("Apply tabs") }
        }
    }

    if (mutedOpen && journalState != null && onUpdateProfile != null) {
        val p = journalState.profile
        val pairs = p.mutedInteractionPairs.sorted()
        DetailSheet("Muted interaction warnings", { mutedOpen = false }) {
            if (pairs.isEmpty()) {
                Text("No muted interaction pairs.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                pairs.forEachIndexed { idx, key ->
                    Surface(Modifier.fillMaxWidth(), shape = groupShape(idx, pairs.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(key.replace("|", " + "), Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                            TextButton({ onUpdateProfile(p.copy(mutedInteractionPairs = p.mutedInteractionPairs - key)) }) {
                                Text("Unmute")
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = { onUpdateProfile(p.copy(mutedInteractionPairs = emptySet())); mutedOpen = false },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shapes = ButtonDefaults.shapes(),
                ) { Text("Unmute all") }
            }
        }
    }

    if (notifOpen && journalState != null && onUpdateNotifications != null) {
        val n = journalState.notificationPrefs
        DetailSheet("Notifications", { notifOpen = false }) {
            Group(
                { SwitchRow("Enable notifications", "Master switch for all alerts", Icons.Rounded.Notifications, n.masterEnabled, Tone.Primary) { onUpdateNotifications(n.copy(masterEnabled = it)) } },
                { SwitchRow("Medication reminders", "Daily routine alerts", Icons.Rounded.Medication, n.routineEnabled, Tone.Secondary) { onUpdateNotifications(n.copy(routineEnabled = it)) } },
                { SwitchRow("Session check-ins", "Prompt for observations", Icons.AutoMirrored.Rounded.NoteAdd, n.checkInEnabled, Tone.Tertiary) { onUpdateNotifications(n.copy(checkInEnabled = it)) } },
                { SwitchRow("Low stock alerts", "Notify once when below threshold", Icons.Rounded.Inventory2, n.inventoryEnabled, Tone.Primary) { onUpdateNotifications(n.copy(inventoryEnabled = it)) } },
                { SwitchRow("Quiet hours (23:00–07:00)", "Silence check-ins overnight", Icons.Rounded.Bedtime, n.quietHoursEnabled, Tone.Secondary) { onUpdateNotifications(n.copy(quietHoursEnabled = it)) } },
                { SwitchRow("Hide names in reminders", "Generic \"Time for your dose\" text", Icons.Rounded.VisibilityOff, n.hideReminderNames, Tone.Tertiary) { onUpdateNotifications(n.copy(hideReminderNames = it)) } },
                { SwitchRow("Hide all details", "Show only \"Tabletka · Reminder\"", Icons.Rounded.PrivacyTip, n.hideDetails, Tone.Primary) { onUpdateNotifications(n.copy(hideDetails = it)) } },
            )
        }
    }

    if (privacyOpen && journalState != null && profileManager != null) {
        var newPin by remember { mutableStateOf("") }
        var decoyPin by remember { mutableStateOf("") }
        var newProfileName by remember { mutableStateOf("") }
        DetailSheet("Privacy, lock & profiles", { privacyOpen = false }) {
            if (!journalState.isDecoyActive) {
                Text("App Lock passcode (4 digits)", style = MaterialTheme.typography.labelLargeEmphasized)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newPin, { if (it.length <= 4) newPin = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("Main PIN") }, singleLine = true)
                    Button({ if (newPin.length == 4) { profileManager.setMainPin(newPin); newPin = ""; privacyOpen = false } }) { Text("Set") }
                }
                if (profileManager.isLockEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(decoyPin, { if (it.length <= 4) decoyPin = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("Decoy PIN (optional)") }, singleLine = true)
                        Button({ if (decoyPin.length == 4) { profileManager.setDecoyPin(decoyPin); decoyPin = "" } }) { Text("Set") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton({ onLockNow?.invoke(); privacyOpen = false }) { Text("Lock now") }
                        TextButton({ profileManager.setMainPin(null); privacyOpen = false }) { Text("Disable lock", color = MaterialTheme.colorScheme.error) }
                    }
                }
                HorizontalDivider()
                Text("Local profiles", style = MaterialTheme.typography.labelLargeEmphasized)
                journalState.profiles.forEach { pm ->
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(pm.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                            if (pm.id == journalState.activeProfile.id) Text("Active", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLargeEmphasized)
                            else TextButton({ onSwitchProfile?.invoke(pm.id); privacyOpen = false }) { Text("Switch") }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newProfileName, { newProfileName = it }, Modifier.weight(1f), label = { Text("New profile name") }, singleLine = true)
                    Button({ if (newProfileName.isNotBlank()) { onCreateProfile?.invoke(newProfileName); newProfileName = "" } }) { Text("Add") }
                }
            } else {
                Text("Passcode protection is active.", style = MaterialTheme.typography.bodyMedium)
                FilledTonalButton({ onLockNow?.invoke(); privacyOpen = false }) { Text("Lock now") }
            }
        }
    }
}

@Composable
fun DataStorageScreen(
    state: JournalState,
    onExportJson: () -> Unit,
    onExportEncrypted: (String) -> Unit,
    onExportPsyLog: () -> Unit,
    onExportCsv: () -> Unit,
    onImportFile: (replace: Boolean) -> Unit,
    onCreateSnapshot: () -> Unit,
    onRestoreSnapshot: (String) -> Unit,
    onRemoveDuplicates: () -> Unit,
    onShiftTimes: (Long) -> Unit,
    onRenameSubstance: (String, String) -> Unit = { _, _ -> },
    onConvertUnits: (String, String) -> Unit = { _, _ -> },
    onWipeAll: () -> Unit,
    onBack: () -> Unit,
) {
    var showEncryptDialog by remember { mutableStateOf(false) }
    var showShiftDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showConvertDialog by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }

    ToolFrame("Backup, import & cleanup", onBack) {
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
            Text(
                "${state.doses.size} doses · ${state.sessions.size} sessions · ${state.dailyItems.size} meds · ${state.inventoryStates.size} supplies · ${state.customSubstances.size} custom",
                Modifier.padding(14.dp),
                style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        SectionTitle("Export")
        Group(
            { ActionRow("Tabletka / Piru JSON v2", "Full unencrypted journal & settings", Icons.Rounded.Download, Tone.Primary, onExportJson) },
            { ActionRow("Encrypted backup", "AES-256-GCM + PBKDF2 600k rounds", Icons.Rounded.EnhancedEncryption, Tone.Secondary) { showEncryptDialog = true } },
            { ActionRow("PsychonautWiki JSON", "Compatible with PW Journal", Icons.Rounded.SwapHoriz, Tone.Tertiary, onExportPsyLog) },
            { ActionRow("CSV spreadsheet", "RFC-4180 with formula neutralization", Icons.Rounded.TableChart, Tone.Primary, onExportCsv) },
        )
        SectionTitle("Import")
        Group(
            { ActionRow("Merge from file", "Detects JSON v2, PW, DrugsPRO, psylogs, CSV", Icons.Rounded.FileOpen, Tone.Primary) { onImportFile(false) } },
            { ActionRow("Replace from file", "Creates recovery snapshot first", Icons.Rounded.UploadFile, Tone.Secondary) { onImportFile(true) } },
        )
        SectionTitle("Journal cleanup tools")
        Group(
            { ActionRow("Remove duplicates", "Deletes exact substance/time/dose dupes", Icons.Rounded.CleaningServices, Tone.Primary, onRemoveDuplicates) },
            { ActionRow("Move / rename substance", "Bulk-rename an existing substance name", Icons.Rounded.DriveFileRenameOutline, Tone.Secondary) { showRenameDialog = true } },
            { ActionRow("Convert / fix units", "Convert µg, mg, or g across matching entries", Icons.Rounded.Straighten, Tone.Tertiary) { showConvertDialog = true } },
            { ActionRow("Shift timestamps", "Adjust all entry times by offset", Icons.Rounded.Schedule, Tone.Primary) { showShiftDialog = true } },
        )
        if (!state.isDecoyActive) {
            SectionTitle("Recovery snapshots")
            FilledTonalButton(onCreateSnapshot, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shapes = ButtonDefaults.shapes()) {
                Icon(Icons.Rounded.Save, null)
                Spacer(Modifier.width(8.dp))
                Text("Save snapshot now")
            }
            state.snapshots.take(5).forEachIndexed { idx, snap ->
                Surface(Modifier.fillMaxWidth(), shape = groupShape(idx, state.snapshots.take(5).size), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(snap.label, style = MaterialTheme.typography.titleSmallEmphasized)
                            Text("${snap.sizeBytes / 1024} KB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton({ onRestoreSnapshot(snap.filename) }) { Text("Restore") }
                    }
                }
            }
        }
        TextButton({ confirmWipe = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Delete all journal data", color = MaterialTheme.colorScheme.error)
        }
    }

    if (showEncryptDialog) {
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showEncryptDialog = false },
            title = { Text("Encrypt backup") },
            text = { OutlinedTextField(pass, { pass = it }, label = { Text("Passphrase") }, singleLine = true) },
            confirmButton = {
                TextButton({
                    if (pass.length >= 4) { onExportEncrypted(pass); showEncryptDialog = false }
                }) { Text("Export") }
            },
            dismissButton = { TextButton({ showEncryptDialog = false }) { Text("Cancel") } },
        )
    }

    if (showShiftDialog) {
        var mins by remember { mutableStateOf("-60") }
        AlertDialog(
            onDismissRequest = { showShiftDialog = false },
            title = { Text("Shift all timestamps") },
            text = { OutlinedTextField(mins, { mins = it }, label = { Text("Offset minutes (e.g. -60 or +30)") }, singleLine = true) },
            confirmButton = {
                TextButton({
                    mins.toLongOrNull()?.let(onShiftTimes)
                    showShiftDialog = false
                }) { Text("Apply") }
            },
            dismissButton = { TextButton({ showShiftDialog = false }) { Text("Cancel") } },
        )
    }

    if (showRenameDialog) {
        var fromName by remember { mutableStateOf("") }
        var toName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Move / rename substance") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(fromName, { fromName = it }, label = { Text("Current name") }, singleLine = true)
                    OutlinedTextField(toName, { toName = it }, label = { Text("New name") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton({
                    if (fromName.isNotBlank() && toName.isNotBlank()) {
                        onRenameSubstance(fromName.trim(), toName.trim())
                        showRenameDialog = false
                    }
                }) { Text("Apply") }
            },
            dismissButton = { TextButton({ showRenameDialog = false }) { Text("Cancel") } },
        )
    }

    if (showConvertDialog) {
        var subName by remember { mutableStateOf("") }
        var targetUnit by remember { mutableStateOf("mg") }
        AlertDialog(
            onDismissRequest = { showConvertDialog = false },
            title = { Text("Convert / fix units") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(subName, { subName = it }, label = { Text("Substance") }, singleLine = true)
                    FlowRowCompat(listOf("µg", "mg", "g", "mL")) { u ->
                        FilterChip(targetUnit == u, { targetUnit = u }, { Text(u) })
                    }
                }
            },
            confirmButton = {
                TextButton({
                    if (subName.isNotBlank()) {
                        onConvertUnits(subName.trim(), targetUnit)
                        showConvertDialog = false
                    }
                }) { Text("Convert") }
            },
            dismissButton = { TextButton({ showConvertDialog = false }) { Text("Cancel") } },
        )
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Delete all journal data?") },
            text = { Text("A local recovery snapshot will be created before clearing entries.") },
            confirmButton = {
                TextButton({ onWipeAll(); confirmWipe = false }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ confirmWipe = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CreditsSheet(dismiss: () -> Unit) {
    val assets = LocalContext.current.assets
    val licenses by produceState("", assets) {
        value = withContext(Dispatchers.IO) {
            listOf("DATA-LICENSES.txt", "MIT-Kestrel.txt", "OFL-GoogleSans.txt").joinToString("\n\n") { file ->
                try { assets.open(file).bufferedReader().use { it.readText() } } catch (_: Exception) { "" }
            }
        }
    }
    DetailSheet(stringResource(R.string.licenses), dismiss) {
        Text(stringResource(R.string.credits), style = MaterialTheme.typography.titleMedium)
        Text(licenses, style = MaterialTheme.typography.bodySmall)
        Button(dismiss, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.close))
        }
    }
}
