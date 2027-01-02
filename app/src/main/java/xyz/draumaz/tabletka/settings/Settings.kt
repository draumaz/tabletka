package xyz.draumaz.tabletka.settings

import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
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
import xyz.draumaz.tabletka.updates.DEFAULT_AUTOMATIC_CHECKS
import xyz.draumaz.tabletka.updates.UpdateModel

@Composable
fun PaletteSheet(selected: Palette, dismiss: () -> Unit, choose: (Palette) -> Unit) {
    val tap = rememberKeyTap()
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val options = Palette.entries.filter { it != Palette.Wallpaper || Build.VERSION.SDK_INT >= 31 }
    DetailSheet(stringResource(R.string.palette), dismiss) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            options.forEachIndexed { index, option ->
                val palette = paletteScheme(option, dark)
                val source = remember { MutableInteractionSource() }
                Surface(shape = groupShape(index, options.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                    OptionRow(
                        stringResource(option.label), null,
                        Modifier.pressScale(source, 0.97f).selectable(option == selected, source, ripple(), role = Role.RadioButton) {
                            tap()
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
private fun SettingsFooter(messages: SnackbarHostState, onCredits: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val linkFailed = stringResource(R.string.link_failed)
    fun openLink(url: String) {
        try {
            uriHandler.openUri(url)
        } catch (_: IllegalArgumentException) {
            scope.launch { messages.showSnackbar(linkFailed) }
        }
    }

    Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            painterResource(R.drawable.mark), null,
            Modifier.size(84.dp).background(paletteScheme(Palette.Lilac, false).primaryContainer, CircleShape),
        )
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMediumEmphasized)
        SpringTextButton({ openLink("https://github.com/draumaz") }, Modifier.heightIn(min = 48.dp)) {
            val version = stringResource(R.string.version, BuildConfig.VERSION_NAME)
            val by = stringResource(R.string.footer_by)
            val primary = MaterialTheme.colorScheme.primary
            Text(
                buildAnnotatedString {
                    append("$version · $by ")
                    withStyle(SpanStyle(color = primary, fontWeight = FontWeight.SemiBold)) { append("draumaz") }
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            stringResource(R.string.medical_disclaimer),
            Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        SpringTextButton(onCredits, Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.licenses))
        }
        SpringTextButton({ openLink("https://github.com/draumaz/tabletka") }, Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Rounded.Code, null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.footer_source))
        }
        Spacer(Modifier.height(4.dp))
        SpringFilledTonalButton({ openLink("https://ko-fi.com/draumaz") }, Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Rounded.Favorite, null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.footer_support))
        }
    }
}

@Composable
internal fun PageScope.SettingsPage(
    prefs: Preferences,
    tabLabels: Map<String, String>,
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
    updates: UpdateModel? = null,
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
                    { ActionRow("Navigation tabs", p.pinnedTabs.mapNotNull(tabLabels::get).joinToString(", "), Icons.Rounded.ViewCarousel, Tone.Tertiary) { tabsOpen = true } },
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
                    {
                        val count = journalState.doses.size
                        ActionRow(
                            "Backup, import & cleanup", pluralStringResource(R.plurals.entries_on_device, count, count),
                            Icons.Rounded.Storage, Tone.Tertiary,
                        ) { onOpenDataStorage?.invoke() }
                    },
                )
            }
            if (updates != null) {
                Group({
                    val detail = when {
                        updates.ready -> "Ready to install"
                        updates.progress != null -> "Downloading update"
                        updates.available != null -> "Version ${updates.available?.version} available"
                        else -> "Version ${BuildConfig.VERSION_NAME} · Check GitHub"
                    }
                    ActionRow("App updates", detail, Icons.Rounded.SystemUpdate, Tone.Primary, updates::show)
                })
            }
            SpringFilledTonalButton(
                onClick = {
                    val previous = prefs
                    val checkedAutomatically = updates?.automatic ?: DEFAULT_AUTOMATIC_CHECKS
                    change(Preferences())
                    updates?.setAutomaticChecks(DEFAULT_AUTOMATIC_CHECKS)
                    scope.launch {
                        if (messages.showSnackbar(restored, undo, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                            update(previous)
                            updates?.setAutomaticChecks(checkedAutomatically)
                        }
                    }
                },
                enabled = prefs != Preferences() || (updates != null && updates.automatic != DEFAULT_AUTOMATIC_CHECKS),
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
            ) {
                Icon(Icons.Rounded.Restore, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.reset))
            }
            SettingsFooter(messages) { creditsOpen = true }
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
            SpringFilterChip(grapefruit, { grapefruit = !grapefruit }, { Text("Show grapefruit toggle") })
            SpringFilterChip(aldh2, { aldh2 = !aldh2 }, { Text("ALDH2 deficiency") })
            Text("CYP2D6 phenotype (display only)", style = MaterialTheme.typography.labelLargeEmphasized)
            FlowRowCompat(CypPhenotype.entries) { ph ->
                SpringFilterChip(cyp2d6 == ph, { cyp2d6 = ph }, { Text(ph.label) })
            }
            SpringButton({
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
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Save") }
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
                        SpringIconButton({ if (idx > 0) { val tmp = order[idx - 1]; order[idx - 1] = order[idx]; order[idx] = tmp } }, enabled = idx > 0) {
                            Icon(Icons.Rounded.KeyboardArrowUp, "Move up")
                        }
                        SpringIconButton({ if (idx < order.lastIndex) { val tmp = order[idx + 1]; order[idx + 1] = order[idx]; order[idx] = tmp } }, enabled = idx < order.lastIndex) {
                            Icon(Icons.Rounded.KeyboardArrowDown, "Move down")
                        }
                    }
                }
            }
            SpringButton({
                onUpdateProfile(journalState.profile.copy(sourcePriority = order.toList()))
                sourcesOpen = false
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Save order") }
        }
    }

    if (tabsOpen && journalState != null && onUpdateProfile != null) {
        val selected = remember { mutableStateListOf(*journalState.profile.pinnedTabs.toTypedArray()) }
        DetailSheet("Navigation tabs", { tabsOpen = false }) {
            Text("Choose 2 to 5 tabs for the floating pill.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            tabLabels.forEach { (key, lbl) ->
                val isOn = key in selected
                SpringFilterChip(
                    selected = isOn,
                    onClick = {
                        if (isOn && selected.size > 2 && key != "journal") selected.remove(key)
                        else if (!isOn && selected.size < 5) selected.add(key)
                    },
                    label = { Text(lbl) },
                )
            }
            SpringButton({
                onUpdateProfile(journalState.profile.copy(pinnedTabs = selected.toList()))
                tabsOpen = false
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Apply tabs") }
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
                            SpringTextButton({ onUpdateProfile(p.copy(mutedInteractionPairs = p.mutedInteractionPairs - key)) }) {
                                Text("Unmute")
                            }
                        }
                    }
                }
                SpringOutlinedButton(
                    onClick = { onUpdateProfile(p.copy(mutedInteractionPairs = emptySet())); mutedOpen = false },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Unmute all") }
            }
        }
    }

    if (notifOpen && journalState != null && onUpdateNotifications != null) {
        val n = journalState.notificationPrefs
        val context = LocalContext.current
        DetailSheet("Notifications", { notifOpen = false }) {
            if (context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == false) {
                TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    notifOpen = false
                }) { Text(stringResource(R.string.allow_notifications)) }
            }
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
                    SpringButton({ if (newPin.length == 4) { profileManager.setMainPin(newPin); newPin = ""; privacyOpen = false } }) { Text("Set") }
                }
                if (profileManager.isLockEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(decoyPin, { if (it.length <= 4) decoyPin = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("Decoy PIN (optional)") }, singleLine = true)
                        SpringButton({ if (decoyPin.length == 4) { profileManager.setDecoyPin(decoyPin); decoyPin = "" } }) { Text("Set") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpringFilledTonalButton({ onLockNow?.invoke(); privacyOpen = false }) { Text("Lock now") }
                        SpringTextButton({ profileManager.setMainPin(null); privacyOpen = false }) { Text("Disable lock", color = MaterialTheme.colorScheme.error) }
                    }
                }
                HorizontalDivider()
                Text("Local profiles", style = MaterialTheme.typography.labelLargeEmphasized)
                journalState.profiles.forEach { pm ->
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(pm.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                            if (pm.id == journalState.activeProfile.id) Text("Active", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLargeEmphasized)
                            else SpringTextButton({ onSwitchProfile?.invoke(pm.id); privacyOpen = false }) { Text("Switch") }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newProfileName, { newProfileName = it }, Modifier.weight(1f), label = { Text("New profile name") }, singleLine = true)
                    SpringButton({ if (newProfileName.isNotBlank()) { onCreateProfile?.invoke(newProfileName); newProfileName = "" } }) { Text("Add") }
                }
            } else {
                Text("Passcode protection is active.", style = MaterialTheme.typography.bodyMedium)
                SpringFilledTonalButton({ onLockNow?.invoke(); privacyOpen = false }) { Text("Lock now") }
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
                listOf(
                    pluralStringResource(R.plurals.dose_count, state.doses.size, state.doses.size),
                    pluralStringResource(R.plurals.session_count, state.sessions.size, state.sessions.size),
                    pluralStringResource(R.plurals.med_count, state.dailyItems.size, state.dailyItems.size),
                    pluralStringResource(R.plurals.supply_count, state.inventoryStates.size, state.inventoryStates.size),
                    "${state.customSubstances.size} custom",
                ).joinToString(" · "),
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
            SpringFilledTonalButton(onCreateSnapshot, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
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
                        SpringTextButton({ onRestoreSnapshot(snap.filename) }) { Text("Restore") }
                    }
                }
            }
        }
        SpringTextButton({ confirmWipe = true }, modifier = Modifier.fillMaxWidth()) {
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
                SpringTextButton({
                    if (pass.length >= 4) { onExportEncrypted(pass); showEncryptDialog = false }
                }) { Text("Export") }
            },
            dismissButton = { SpringTextButton({ showEncryptDialog = false }) { Text("Cancel") } },
        )
    }

    if (showShiftDialog) {
        var mins by remember { mutableStateOf("-60") }
        AlertDialog(
            onDismissRequest = { showShiftDialog = false },
            title = { Text("Shift all timestamps") },
            text = { OutlinedTextField(mins, { mins = it }, label = { Text("Offset minutes (e.g. -60 or +30)") }, singleLine = true) },
            confirmButton = {
                SpringTextButton({
                    mins.toLongOrNull()?.let(onShiftTimes)
                    showShiftDialog = false
                }) { Text("Apply") }
            },
            dismissButton = { SpringTextButton({ showShiftDialog = false }) { Text("Cancel") } },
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
                SpringTextButton({
                    if (fromName.isNotBlank() && toName.isNotBlank()) {
                        onRenameSubstance(fromName.trim(), toName.trim())
                        showRenameDialog = false
                    }
                }) { Text("Apply") }
            },
            dismissButton = { SpringTextButton({ showRenameDialog = false }) { Text("Cancel") } },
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
                        SpringFilterChip(targetUnit == u, { targetUnit = u }, { Text(u) })
                    }
                }
            },
            confirmButton = {
                SpringTextButton({
                    if (subName.isNotBlank()) {
                        onConvertUnits(subName.trim(), targetUnit)
                        showConvertDialog = false
                    }
                }) { Text("Convert") }
            },
            dismissButton = { SpringTextButton({ showConvertDialog = false }) { Text("Cancel") } },
        )
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Delete all journal data?") },
            text = { Text("A local recovery snapshot will be created before clearing entries.") },
            confirmButton = {
                SpringTextButton({ onWipeAll(); confirmWipe = false }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { SpringTextButton({ confirmWipe = false }) { Text("Cancel") } },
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
        SpringButton(dismiss, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.close))
        }
    }
}
