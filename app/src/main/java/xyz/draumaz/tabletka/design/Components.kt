package xyz.draumaz.tabletka.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PageTitle(title: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(Modifier.weight(1f)) {
            // A short title should stay together beside its action. Keep the same wide family
            // and allow wrapping at the smallest step so large accessibility text stays readable.
            val measurer = rememberTextMeasurer()
            val display = MaterialTheme.typography.displaySmallEmphasized
            val styles = listOf(display, display.copy(fontSize = 32.sp, lineHeight = 40.sp),
                display.copy(fontSize = 28.sp, lineHeight = 36.sp))
            val style = styles.firstOrNull { measurer.measure(title, it).size.width <= constraints.maxWidth }
                ?: styles.last()
            Text(title, Modifier.semantics { heading() }, style = style)
        }
        action?.invoke()
    }
}

@Composable
fun SectionTitle(label: String) {
    Text(label, Modifier.semantics { heading() }.padding(start = 10.dp, top = 10.dp),
        style = MaterialTheme.typography.titleLargeEmphasized)
}

@Composable
fun Hero(
    title: String,
    action: String,
    icon: ImageVector,
    onClick: () -> Unit,
    art: @Composable BoxScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(colors.primaryContainer, label = "hero")
    val ink by animateColorAsState(colors.onPrimaryContainer, label = "hero ink")
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(40.dp),
        color = container, contentColor = ink) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().height(144.dp), contentAlignment = Alignment.Center, content = art)
            Text(title, style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
            Button(onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
                shapes = ButtonDefaults.shapes(), colors = ButtonDefaults.buttonColors(ink, container)) {
                Icon(icon, null)
                Spacer(Modifier.width(10.dp))
                Text(action, style = MaterialTheme.typography.titleMediumEmphasized,
                    textAlign = TextAlign.Center)
            }
        }
    }
}

fun groupShape(index: Int, count: Int): RoundedCornerShape {
    require(index in 0 until count)
    val top = if (index == 0) 30.dp else 8.dp
    val bottom = if (index == count - 1) 30.dp else 8.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

/** Use for a short, fixed group. For long lists use keyed lazy items and groupShape. */
@Composable
fun Group(vararg rows: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        rows.forEachIndexed { index, row ->
            Surface(Modifier.fillMaxWidth(), shape = groupShape(index, rows.size),
                color = MaterialTheme.colorScheme.surfaceContainer, content = row)
        }
    }
}

enum class Tone { Primary, Secondary, Tertiary }

@Composable
fun BadgeIcon(icon: ImageVector, tone: Tone = Tone.Primary) {
    val (fill, ink) = with(MaterialTheme.colorScheme) {
        when (tone) {
            Tone.Primary -> primaryContainer to onPrimaryContainer
            Tone.Secondary -> secondaryContainer to onSecondaryContainer
            Tone.Tertiary -> tertiaryContainer to onTertiaryContainer
        }
    }
    Box(Modifier.size(46.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(24.dp), tint = ink)
    }
}

@Composable
fun OptionRow(
    title: String, detail: String?, modifier: Modifier = Modifier,
    leading: @Composable () -> Unit, trailing: @Composable () -> Unit,
) {
    @Composable
    fun RowText(modifier: Modifier) {
        Column(modifier) {
            Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth().heightIn(min = 64.dp)) {
        // Give the copy the full line before the badge and switch start splitting words.
        val stack = maxWidth < 300.dp || (LocalDensity.current.fontScale >= 1.3f && maxWidth < 430.dp)
        if (stack) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    leading()
                    trailing()
                }
                RowText(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                leading()
                RowText(Modifier.weight(1f))
                trailing()
            }
        }
    }
}

@Composable
fun ActionRow(
    title: String, detail: String?, icon: ImageVector, tone: Tone = Tone.Primary,
    onClick: () -> Unit,
) {
    OptionRow(title, detail, Modifier.clickable(role = Role.Button, onClick = onClick),
        leading = { BadgeIcon(icon, tone) },
        trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) })
}

@Composable
fun SwitchRow(
    title: String, detail: String?, icon: ImageVector, checked: Boolean, tone: Tone = Tone.Primary,
    onChange: (Boolean) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    OptionRow(title, detail, Modifier.toggleable(checked, role = Role.Switch) {
        haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        onChange(it)
    }, leading = { BadgeIcon(icon, tone) }, trailing = {
        Switch(checked, onCheckedChange = null,
            thumbContent = if (checked) ({ Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }) else null)
    })
}

/** A connected single-select control. At large font scales keep complete labels in a column. */
@Composable
fun <T> ChoiceStrip(
    choices: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit,
) {
    val labels = choices.map { label(it) }
    val style = MaterialTheme.typography.labelLargeEmphasized
    val measurer = rememberTextMeasurer()
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val vertical = labels.any {
            with(LocalDensity.current) { measurer.measure(it, style).size.width.toDp() + 22.dp > maxWidth / choices.size }
        }
        @Composable
        fun option(index: Int, modifier: Modifier) {
            val active = choices[index] == selected
            val colors = MaterialTheme.colorScheme
            val fill by animateColorAsState(if (active) colors.primary else colors.surfaceContainerHigh)
            val ink by animateColorAsState(if (active) colors.onPrimary else colors.onSurface)
            val start = if (index == 0) 28.dp else 8.dp
            val end = if (index == choices.lastIndex) 28.dp else 8.dp
            val shape = when {
                active -> CircleShape
                vertical -> groupShape(index, choices.size)
                else -> RoundedCornerShape(start, end, end, start)
            }
            Box(modifier.clip(shape).background(fill).selectable(active, role = Role.RadioButton) {
                if (!active) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onSelect(choices[index])
                }
            }.heightIn(min = 52.dp).padding(8.dp), contentAlignment = Alignment.Center) {
                Text(labels[index], style = style, color = ink, textAlign = TextAlign.Center)
            }
        }
        if (vertical) Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            choices.indices.forEach { option(it, Modifier.fillMaxWidth()) }
        } else Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            choices.indices.forEach { option(it, Modifier.weight(1f)) }
        }
    }
}

@Composable
fun DetailSheet(title: String, dismiss: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMediumEmphasized)
            body()
        }
    }
}
