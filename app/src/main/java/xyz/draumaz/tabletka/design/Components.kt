package xyz.draumaz.tabletka.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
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
            SpringButton(onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
                colors = ButtonDefaults.buttonColors(ink, container)) {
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
    OptionRow(title, detail, Modifier.cardAction(onClick = onClick),
        leading = { BadgeIcon(icon, tone) },
        trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) })
}

@Composable
fun SwitchRow(
    title: String, detail: String?, icon: ImageVector, checked: Boolean, tone: Tone = Tone.Primary,
    onChange: (Boolean) -> Unit,
) {
    val tap = rememberKeyTap()
    val source = remember { MutableInteractionSource() }
    OptionRow(title, detail, Modifier.pressScale(source, 0.97f).toggleable(checked, source, ripple(), role = Role.Switch) {
        tap()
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
    val tap = rememberKeyTap()
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val vertical = labels.any {
            with(LocalDensity.current) { measurer.measure(it, style).size.width.toDp() + 22.dp > maxWidth / choices.size }
        }
        @Composable
        fun option(index: Int, modifier: Modifier) {
            val active = choices[index] == selected
            val source = remember { MutableInteractionSource() }
            val colors = MaterialTheme.colorScheme
            val fill by animateColorAsState(if (active) colors.primary else colors.surfaceContainerHigh,
                MaterialTheme.motionScheme.defaultEffectsSpec(), label = "choice fill")
            val ink by animateColorAsState(if (active) colors.onPrimary else colors.onSurface,
                MaterialTheme.motionScheme.defaultEffectsSpec(), label = "choice ink")
            val start = if (index == 0) 28.dp else 8.dp
            val end = if (index == choices.lastIndex) 28.dp else 8.dp
            val group = if (vertical) groupShape(index, choices.size)
                else RoundedCornerShape(start, end, end, start)
            val rounding by animateFloatAsState(if (active) 1f else 0f,
                MaterialTheme.motionScheme.fastSpatialSpec(), label = "choice corners")
            Box(
                modifier.pressScale(source, 0.95f)
                    .graphicsLayer {
                        val fraction = rounding.coerceIn(0f, 1f)
                        fun radius(corner: CornerSize): Float {
                            val startPx = corner.toPx(size, this)
                            return startPx + (size.minDimension / 2 - startPx) * fraction
                        }
                        shape = RoundedCornerShape(radius(group.topStart), radius(group.topEnd),
                            radius(group.bottomEnd), radius(group.bottomStart))
                        clip = true
                    }
                    .drawBehind { drawRect(fill) }
                    .selectable(active, source, ripple(), role = Role.RadioButton) {
                        if (!active) {
                            tap()
                            onSelect(choices[index])
                        }
                    }
                    .heightIn(min = 52.dp).padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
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
    SheetFrame(dismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 20.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMediumEmphasized)
            body()
        }
    }
}

/** Shared modal window. The caller owns its scroll container and bottom content inset. */
@Composable
internal fun SheetFrame(dismiss: () -> Unit, body: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = dismiss,
        // Reserve the cutout before Material measures the sheet and places its drag anchors.
        // Inside contentWindowInsets, the top inset depends on the current sheet offset.
        // Animating that content's height would feed the changing inset back into the offset.
        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal) },
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        // The sheet owns a separate window from the edge-to-edge activity.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.isNavigationBarContrastEnforced = false }
        Box {
            body()
            SystemBarFade(bottom = true)
        }
    }
}
