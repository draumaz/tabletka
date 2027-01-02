package xyz.draumaz.tabletka.design

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.domain.EntryTime
import xyz.draumaz.tabletka.domain.entryInstants
import xyz.draumaz.tabletka.domain.pickerMillis
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date

@Composable
internal fun EntryTimeButton(time: EntryTime, onPick: (EntryTime.Exact) -> Unit) {
    val context = LocalContext.current
    val finishTyping = rememberFinishTyping()
    var editing by remember { mutableStateOf<Long?>(null) }
    val label = if (time is EntryTime.Exact) {
        val date = Date(time.timestampMs)
        "${DateFormat.getMediumDateFormat(context).format(date)} · ${DateFormat.getTimeFormat(context).format(date)}"
    } else stringResource(R.string.time_exact)
    SpringOutlinedButton(
        onClick = {
            finishTyping()
            editing = time.resolve(System.currentTimeMillis())
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Icon(Icons.Rounded.Schedule, null)
        Spacer(Modifier.width(8.dp))
        Crossfade(label, animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(), label = "entry time") {
            Text(it, style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"))
        }
    }
    editing?.let { start ->
        EntryTimeDialog(start, dismiss = { editing = null }) {
            onPick(EntryTime.Exact(it))
            editing = null
        }
    }
}

@Composable
private fun EntryTimeDialog(start: Long, dismiss: () -> Unit, confirm: (Long) -> Unit) {
    val initial = remember(start) { Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()) }
    val clock = rememberTimePickerState(
        initialHour = initial.hour, initialMinute = initial.minute,
        is24Hour = DateFormat.is24HourFormat(LocalContext.current),
    )
    var date by remember { mutableStateOf(initial.toLocalDate()) }
    var calendar by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    val instants = remember(date, clock.hour, clock.minute) {
        date.entryInstants(clock.hour, clock.minute, initial.zone)
    }
    var choice by remember(instants) {
        mutableIntStateOf(instants.indexOfFirst { start in it until it + 60_000L }.coerceAtLeast(0))
    }
    val selected = instants.getOrNull(choice)
    AlertDialog(
        onDismissRequest = dismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.time_entry), Modifier.weight(1f))
                SpringIconButton({ typing = !typing }) {
                    StateIcon(if (typing) Icons.Rounded.Schedule else Icons.Rounded.Keyboard,
                        if (typing) stringResource(R.string.time_clock) else stringResource(R.string.time_type))
                }
            }
        },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SpringTextButton({ calendar = true }) {
                    Icon(Icons.Rounded.CalendarMonth, stringResource(R.string.time_change_date))
                    Spacer(Modifier.width(8.dp))
                    Text(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalLocale.current.platformLocale)))
                }
                AnimatedContent(typing, label = "time input") { useKeyboard ->
                    if (useKeyboard) TimeInput(clock) else TimePicker(clock, layoutType = TimePickerLayoutType.Vertical)
                }
                when (instants.size) {
                    0 -> Text(stringResource(R.string.time_skipped), color = MaterialTheme.colorScheme.error)
                    2 -> {
                        Text(stringResource(R.string.time_repeated))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            instants.forEachIndexed { index, ms ->
                                SpringFilterChip(choice == index, { choice = index }, {
                                    Text("UTC${Instant.ofEpochMilli(ms).atZone(initial.zone).offset}")
                                })
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            SpringTextButton({ selected?.let(confirm) }, enabled = selected != null) { Text(stringResource(R.string.time_set)) }
        },
        dismissButton = { SpringTextButton(dismiss) { Text(stringResource(R.string.cancel)) } },
    )
    if (calendar) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = date.takeIf { it.year in DatePickerDefaults.YearRange }?.pickerMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { calendar = false },
            confirmButton = {
                SpringTextButton({
                    picker.selectedDateMillis?.let {
                        date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        calendar = false
                    }
                }, enabled = picker.selectedDateMillis != null) { Text(stringResource(R.string.date_set)) }
            },
            dismissButton = { SpringTextButton({ calendar = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(picker) }
    }
}
