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
import androidx.compose.ui.platform.LocalLocale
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
import java.text.DateFormat
import java.util.Date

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
            Group(
                { ActionRow(stringResource(R.string.palette), stringResource(prefs.palette.label), Icons.Rounded.Palette) { paletteOpen = true } },
                { LanguageRow() },
            )
            SectionTitle(stringResource(R.string.feedback))
            Group(
                { SwitchRow(stringResource(R.string.motion), stringResource(R.string.motion_hint), Icons.Rounded.Animation, prefs.ambient, Tone.Secondary) { change(prefs.copy(ambient = it)) } },
                { SwitchRow(stringResource(R.string.haptics), stringResource(R.string.haptics_hint), Icons.Rounded.Vibration, prefs.haptics, Tone.Tertiary) { change(prefs.copy(haptics = it)) } },
            )
            if (journalState != null && onUpdateProfile != null) {
                SectionTitle(stringResource(R.string.catalog_display))
                val p = journalState.profile
                ChoiceStrip(LibraryMode.entries, p.libraryMode, { stringResource(it.labelRes) }) { onUpdateProfile(p.copy(libraryMode = it)) }
                Group(
                    { SwitchRow(stringResource(R.string.detailed_pharmacology), stringResource(R.string.detailed_pharmacology_hint), Icons.Rounded.Science, p.disclosureTier == DisclosureTier.DETAILED, Tone.Primary) { onUpdateProfile(p.copy(disclosureTier = if (it) DisclosureTier.DETAILED else DisclosureTier.SIMPLE)) } },
                    { ActionRow(stringResource(R.string.source_priority), p.sourcePriority.take(3).joinToString(" › "), Icons.AutoMirrored.Rounded.Sort, Tone.Secondary) { sourcesOpen = true } },
                    { ActionRow(stringResource(R.string.navigation_tabs), p.pinnedTabs.mapNotNull(tabLabels::get).joinToString(", "), Icons.Rounded.ViewCarousel, Tone.Tertiary) { tabsOpen = true } },
                )
            }
        },
        second = {
            if (journalState != null && onUpdateProfile != null) {
                val p = journalState.profile
                SectionTitle(stringResource(R.string.journal_models))
                Group(
                    { ActionRow(stringResource(R.string.your_body), stringResource(R.string.your_body_detail, p.bodyWeightKg.doseFormatted(), "%02d:00".format(p.bedtimeMinutes / 60)), Icons.Rounded.AccessibilityNew, Tone.Primary) { bodyOpen = true } },
                    { SwitchRow(stringResource(R.string.split_days), stringResource(R.string.split_days_hint), Icons.Rounded.CalendarViewDay, p.splitDaysAtNoon, Tone.Secondary) { onUpdateProfile(p.copy(splitDaysAtNoon = it)) } },
                    { SwitchRow(stringResource(R.string.mild_alerts), stringResource(R.string.mild_alerts_hint), Icons.Rounded.Info, p.warnOnMildActive, Tone.Tertiary) { onUpdateProfile(p.copy(warnOnMildActive = it)) } },
                    *if (p.mutedInteractionPairs.isNotEmpty()) {
                        arrayOf<@Composable () -> Unit>({
                            ActionRow(
                                stringResource(R.string.muted_interactions),
                                pluralStringResource(R.plurals.muted_pairs, p.mutedInteractionPairs.size, p.mutedInteractionPairs.size),
                                Icons.Rounded.NotificationsOff,
                                Tone.Primary,
                            ) { mutedOpen = true }
                        })
                    } else emptyArray(),
                )
                SectionTitle(stringResource(R.string.privacy_data))
                Group(
                    *if (journalState.activeProfile.isOwner && !journalState.isDecoyActive) {
                        arrayOf<@Composable () -> Unit>({ SyncRow() })
                    } else emptyArray(),
                    { ActionRow(stringResource(R.string.notifications), if (journalState.notificationPrefs.masterEnabled) stringResource(R.string.enabled) else stringResource(R.string.paused), Icons.Rounded.Notifications, Tone.Primary) { notifOpen = true } },
                    { ActionRow(stringResource(R.string.privacy_profiles), if (profileManager?.isLockEnabled == true) stringResource(R.string.passcode_enabled) else stringResource(R.string.unlocked), Icons.Rounded.Lock, Tone.Secondary) { privacyOpen = true } },
                    {
                        val count = journalState.doses.size
                        ActionRow(
                            stringResource(R.string.backup_cleanup), pluralStringResource(R.plurals.entries_on_device, count, count),
                            Icons.Rounded.Storage, Tone.Tertiary,
                        ) { onOpenDataStorage?.invoke() }
                    },
                )
            }
            if (updates != null) {
                Group({
                    val detail = when {
                        updates.ready -> stringResource(R.string.ready_install)
                        updates.progress != null -> stringResource(R.string.downloading)
                        updates.available != null -> stringResource(R.string.version_available, updates.available?.version.orEmpty())
                        else -> stringResource(R.string.version_check, BuildConfig.VERSION_NAME)
                    }
                    ActionRow(stringResource(R.string.app_updates), detail, Icons.Rounded.SystemUpdate, Tone.Primary, updates::show)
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
        DetailSheet(stringResource(R.string.body_clock), { bodyOpen = false }) {
            OutlinedTextField(wt, { wt = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.body_weight)) }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(bedH, { bedH = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text(stringResource(R.string.bedtime)) }, singleLine = true)
                OutlinedTextField(wakeH, { wakeH = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text(stringResource(R.string.wake_hour)) }, singleLine = true)
                OutlinedTextField(dayStart, { dayStart = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text(stringResource(R.string.day_start)) }, singleLine = true)
            }
            SpringFilterChip(grapefruit, { grapefruit = !grapefruit }, { Text(stringResource(R.string.grapefruit_toggle)) })
            SpringFilterChip(aldh2, { aldh2 = !aldh2 }, { Text(stringResource(R.string.aldh2)) })
            Text(stringResource(R.string.phenotype), style = MaterialTheme.typography.labelLargeEmphasized)
            FlowRowCompat(CypPhenotype.entries) { ph ->
                SpringFilterChip(cyp2d6 == ph, { cyp2d6 = ph }, { Text(stringResource(ph.labelRes)) })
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
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.save)) }
        }
    }

    if (sourcesOpen && journalState != null && onUpdateProfile != null) {
        val order = remember { mutableStateListOf(*journalState.profile.sourcePriority.toTypedArray()) }
        DetailSheet(stringResource(R.string.source_priority), { sourcesOpen = false }) {
            Text(stringResource(R.string.source_priority_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            order.forEachIndexed { idx, src ->
                Surface(Modifier.fillMaxWidth(), shape = groupShape(idx, order.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${idx + 1}. $src", Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                        SpringIconButton({ if (idx > 0) { val tmp = order[idx - 1]; order[idx - 1] = order[idx]; order[idx] = tmp } }, enabled = idx > 0) {
                            Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.move_up))
                        }
                        SpringIconButton({ if (idx < order.lastIndex) { val tmp = order[idx + 1]; order[idx + 1] = order[idx]; order[idx] = tmp } }, enabled = idx < order.lastIndex) {
                            Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.move_down))
                        }
                    }
                }
            }
            SpringButton({
                onUpdateProfile(journalState.profile.copy(sourcePriority = order.toList()))
                sourcesOpen = false
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.save_order)) }
        }
    }

    if (tabsOpen && journalState != null && onUpdateProfile != null) {
        val selected = remember { mutableStateListOf(*journalState.profile.pinnedTabs.toTypedArray()) }
        DetailSheet(stringResource(R.string.navigation_tabs), { tabsOpen = false }) {
            Text(stringResource(R.string.navigation_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.apply_tabs)) }
        }
    }

    if (mutedOpen && journalState != null && onUpdateProfile != null) {
        val p = journalState.profile
        val pairs = p.mutedInteractionPairs.sorted()
        DetailSheet(stringResource(R.string.muted_interactions), { mutedOpen = false }) {
            if (pairs.isEmpty()) {
                Text(stringResource(R.string.no_muted), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                pairs.forEachIndexed { idx, key ->
                    Surface(Modifier.fillMaxWidth(), shape = groupShape(idx, pairs.size), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(key.replace("|", " + "), Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                            SpringTextButton({ onUpdateProfile(p.copy(mutedInteractionPairs = p.mutedInteractionPairs - key)) }) {
                                Text(stringResource(R.string.unmute))
                            }
                        }
                    }
                }
                SpringOutlinedButton(
                    onClick = { onUpdateProfile(p.copy(mutedInteractionPairs = emptySet())); mutedOpen = false },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.unmute_all)) }
            }
        }
    }

    if (notifOpen && journalState != null && onUpdateNotifications != null) {
        val n = journalState.notificationPrefs
        val context = LocalContext.current
        DetailSheet(stringResource(R.string.notifications), { notifOpen = false }) {
            if (context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == false) {
                TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    notifOpen = false
                }) { Text(stringResource(R.string.allow_notifications)) }
            }
            Group(
                { SwitchRow(stringResource(R.string.enable_notifications), stringResource(R.string.enable_notifications_hint), Icons.Rounded.Notifications, n.masterEnabled, Tone.Primary) { onUpdateNotifications(n.copy(masterEnabled = it)) } },
                { SwitchRow(stringResource(R.string.med_reminders), stringResource(R.string.routine_alerts), Icons.Rounded.Medication, n.routineEnabled, Tone.Secondary) { onUpdateNotifications(n.copy(routineEnabled = it)) } },
                { SwitchRow(stringResource(R.string.session_checkins), stringResource(R.string.session_checkins_hint), Icons.AutoMirrored.Rounded.NoteAdd, n.checkInEnabled, Tone.Tertiary) { onUpdateNotifications(n.copy(checkInEnabled = it)) } },
                { SwitchRow(stringResource(R.string.low_stock), stringResource(R.string.low_stock_hint), Icons.Rounded.Inventory2, n.inventoryEnabled, Tone.Primary) { onUpdateNotifications(n.copy(inventoryEnabled = it)) } },
                { SwitchRow(stringResource(R.string.quiet_hours), stringResource(R.string.quiet_hours_hint), Icons.Rounded.Bedtime, n.quietHoursEnabled, Tone.Secondary) { onUpdateNotifications(n.copy(quietHoursEnabled = it)) } },
                { SwitchRow(stringResource(R.string.hide_names), stringResource(R.string.hide_names_hint), Icons.Rounded.VisibilityOff, n.hideReminderNames, Tone.Tertiary) { onUpdateNotifications(n.copy(hideReminderNames = it)) } },
                { SwitchRow(stringResource(R.string.hide_details), stringResource(R.string.hide_details_hint), Icons.Rounded.PrivacyTip, n.hideDetails, Tone.Primary) { onUpdateNotifications(n.copy(hideDetails = it)) } },
            )
        }
    }

    if (privacyOpen && journalState != null && profileManager != null) {
        var newPin by remember { mutableStateOf("") }
        var decoyPin by remember { mutableStateOf("") }
        var newProfileName by remember { mutableStateOf("") }
        DetailSheet(stringResource(R.string.privacy_profiles), { privacyOpen = false }) {
            if (!journalState.isDecoyActive) {
                Text(stringResource(R.string.lock_pin), style = MaterialTheme.typography.labelLargeEmphasized)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newPin, { if (it.length <= 4) newPin = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text(stringResource(R.string.main_pin)) }, singleLine = true)
                    SpringButton({ if (newPin.length == 4) { profileManager.setMainPin(newPin); newPin = ""; privacyOpen = false } }) { Text(stringResource(R.string.set_pin)) }
                }
                if (profileManager.isLockEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(decoyPin, { if (it.length <= 4) decoyPin = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text(stringResource(R.string.decoy_pin)) }, singleLine = true)
                        SpringButton({ if (decoyPin.length == 4) { profileManager.setDecoyPin(decoyPin); decoyPin = "" } }) { Text(stringResource(R.string.set_pin)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpringFilledTonalButton({ onLockNow?.invoke(); privacyOpen = false }) { Text(stringResource(R.string.lock_now)) }
                        SpringTextButton({ profileManager.setMainPin(null); privacyOpen = false }) { Text(stringResource(R.string.disable_lock), color = MaterialTheme.colorScheme.error) }
                    }
                }
                HorizontalDivider()
                Text(stringResource(R.string.local_profiles), style = MaterialTheme.typography.labelLargeEmphasized)
                journalState.profiles.forEach { pm ->
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (pm.isOwner && pm.name == "Personal") stringResource(R.string.personal_profile) else pm.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                            if (pm.id == journalState.activeProfile.id) Text(stringResource(R.string.active_profile), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLargeEmphasized)
                            else SpringTextButton({ onSwitchProfile?.invoke(pm.id); privacyOpen = false }) { Text(stringResource(R.string.switch_profile)) }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newProfileName, { newProfileName = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.new_profile_name)) }, singleLine = true)
                    SpringButton({ if (newProfileName.isNotBlank()) { onCreateProfile?.invoke(newProfileName); newProfileName = "" } }) { Text(stringResource(R.string.add)) }
                }
            } else {
                Text(stringResource(R.string.pin_protected), style = MaterialTheme.typography.bodyMedium)
                SpringFilledTonalButton({ onLockNow?.invoke(); privacyOpen = false }) { Text(stringResource(R.string.lock_now)) }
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

    ToolFrame(stringResource(R.string.backup_cleanup), onBack) {
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
            Text(
                listOf(
                    pluralStringResource(R.plurals.dose_count, state.doses.size, state.doses.size),
                    pluralStringResource(R.plurals.session_count, state.sessions.size, state.sessions.size),
                    pluralStringResource(R.plurals.med_count, state.dailyItems.size, state.dailyItems.size),
                    pluralStringResource(R.plurals.supply_count, state.inventoryStates.size, state.inventoryStates.size),
                    stringResource(R.string.custom_count, state.customSubstances.size),
                ).joinToString(" · "),
                Modifier.padding(14.dp),
                style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        SectionTitle(stringResource(R.string.export_label))
        Group(
            { ActionRow("Tabletka / Piru JSON v2", stringResource(R.string.export_detail), Icons.Rounded.Download, Tone.Primary, onExportJson) },
            { ActionRow(stringResource(R.string.backup_encrypted), stringResource(R.string.backup_technical), Icons.Rounded.EnhancedEncryption, Tone.Secondary) { showEncryptDialog = true } },
            { ActionRow("PsychonautWiki JSON", stringResource(R.string.pw_compatible), Icons.Rounded.SwapHoriz, Tone.Tertiary, onExportPsyLog) },
            { ActionRow(stringResource(R.string.csv_spreadsheet), stringResource(R.string.csv_description), Icons.Rounded.TableChart, Tone.Primary, onExportCsv) },
        )
        SectionTitle(stringResource(R.string.import_label))
        Group(
            { ActionRow(stringResource(R.string.merge_file), stringResource(R.string.merge_formats), Icons.Rounded.FileOpen, Tone.Primary) { onImportFile(false) } },
            { ActionRow(stringResource(R.string.replace_file), stringResource(R.string.snapshot_first), Icons.Rounded.UploadFile, Tone.Secondary) { onImportFile(true) } },
        )
        SectionTitle(stringResource(R.string.cleanup))
        Group(
            { ActionRow(stringResource(R.string.remove_duplicates), stringResource(R.string.remove_duplicates_hint), Icons.Rounded.CleaningServices, Tone.Primary, onRemoveDuplicates) },
            { ActionRow(stringResource(R.string.rename_substance), stringResource(R.string.rename_substance_hint), Icons.Rounded.DriveFileRenameOutline, Tone.Secondary) { showRenameDialog = true } },
            { ActionRow(stringResource(R.string.convert_units), stringResource(R.string.convert_units_hint), Icons.Rounded.Straighten, Tone.Tertiary) { showConvertDialog = true } },
            { ActionRow(stringResource(R.string.shift_time), stringResource(R.string.shift_time_hint), Icons.Rounded.Schedule, Tone.Primary) { showShiftDialog = true } },
        )
        if (!state.isDecoyActive) {
            SectionTitle(stringResource(R.string.snapshots))
            SpringFilledTonalButton(onCreateSnapshot, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Rounded.Save, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.new_snapshot))
            }
            val locale = LocalLocale.current.platformLocale
            val created = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale) }
            state.snapshots.take(5).forEachIndexed { idx, snap ->
                Surface(Modifier.fillMaxWidth(), shape = groupShape(idx, state.snapshots.take(5).size), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            val label = when (snap.label) {
                                "Manual backup" -> stringResource(R.string.snap_manual)
                                "Before import" -> stringResource(R.string.snap_import)
                                "Before delete all" -> stringResource(R.string.snap_delete)
                                "Before sync conflict" -> stringResource(R.string.snap_sync)
                                "Snapshot" -> stringResource(R.string.snap_other)
                                else -> snap.label
                            }
                            Text(label, style = MaterialTheme.typography.titleSmallEmphasized)
                            Text(stringResource(R.string.snap_detail, created.format(Date(snap.createdAtMs)), (snap.sizeBytes + 1023) / 1024), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        SpringTextButton({ onRestoreSnapshot(snap.filename) }) { Text(stringResource(R.string.restore)) }
                    }
                }
            }
        }
        SpringTextButton({ confirmWipe = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.delete_all), color = MaterialTheme.colorScheme.error)
        }
    }

    if (showEncryptDialog) {
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showEncryptDialog = false },
            title = { Text(stringResource(R.string.encrypt_backup)) },
            text = { OutlinedTextField(pass, { pass = it }, label = { Text(stringResource(R.string.passphrase)) }, singleLine = true) },
            confirmButton = {
                SpringTextButton({
                    if (pass.length >= 4) { onExportEncrypted(pass); showEncryptDialog = false }
                }) { Text(stringResource(R.string.export_label)) }
            },
            dismissButton = { SpringTextButton({ showEncryptDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (showShiftDialog) {
        var mins by remember { mutableStateOf("-60") }
        AlertDialog(
            onDismissRequest = { showShiftDialog = false },
            title = { Text(stringResource(R.string.shift_all)) },
            text = { OutlinedTextField(mins, { mins = it }, label = { Text(stringResource(R.string.offset_hint)) }, singleLine = true) },
            confirmButton = {
                SpringTextButton({
                    mins.toLongOrNull()?.let(onShiftTimes)
                    showShiftDialog = false
                }) { Text(stringResource(R.string.apply)) }
            },
            dismissButton = { SpringTextButton({ showShiftDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (showRenameDialog) {
        var fromName by remember { mutableStateOf("") }
        var toName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text(stringResource(R.string.rename_substance)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(fromName, { fromName = it }, label = { Text(stringResource(R.string.current_name)) }, singleLine = true)
                    OutlinedTextField(toName, { toName = it }, label = { Text(stringResource(R.string.new_name)) }, singleLine = true)
                }
            },
            confirmButton = {
                SpringTextButton({
                    if (fromName.isNotBlank() && toName.isNotBlank()) {
                        onRenameSubstance(fromName.trim(), toName.trim())
                        showRenameDialog = false
                    }
                }) { Text(stringResource(R.string.apply)) }
            },
            dismissButton = { SpringTextButton({ showRenameDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (showConvertDialog) {
        var subName by remember { mutableStateOf("") }
        var targetUnit by remember { mutableStateOf("mg") }
        AlertDialog(
            onDismissRequest = { showConvertDialog = false },
            title = { Text(stringResource(R.string.convert_units)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(subName, { subName = it }, label = { Text(stringResource(R.string.substance)) }, singleLine = true)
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
                }) { Text(stringResource(R.string.convert)) }
            },
            dismissButton = { SpringTextButton({ showConvertDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text(stringResource(R.string.delete_all_confirm)) },
            text = { Text(stringResource(R.string.sync_wipe_warning)) },
            confirmButton = {
                SpringTextButton({ onWipeAll(); confirmWipe = false }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { SpringTextButton({ confirmWipe = false }) { Text(stringResource(R.string.cancel)) } },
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
