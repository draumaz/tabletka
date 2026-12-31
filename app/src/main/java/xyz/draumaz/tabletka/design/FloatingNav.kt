// Geometry and button treatment adapted from Kestrel. See src/main/assets/MIT-Kestrel.txt.
package xyz.draumaz.tabletka.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalDragOrCancellation
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

data class Destination<T : Any>(
    val key: T,
    val label: String,
    val icon: ImageVector,
    val activeIcon: ImageVector = icon,
)

internal val NavHeight = 64.dp
internal val NavLift = 20.dp
private val TabHeight = 48.dp
private val TabGap = 6.dp
private val Edge = 8.dp

/** A pinned overlay. The host owns system insets and reserves space at the end of each list. */
@Composable
fun <T : Any> FloatingNav(
    items: List<Destination<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val keys = items.map { it.key }
    require(keys.size in 2..5 && keys.distinct().size == keys.size && selected in keys)
    val colors = MaterialTheme.colorScheme
    val tint = if (colors.surface.luminance() < 0.5f) colors.surfaceContainerHigh else colors.surfaceContainer
    val haptics = LocalHapticFeedback.current
    val tap = rememberKeyTap()
    val current by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val tabs = remember(keys) { mutableMapOf<T, LayoutCoordinates>() }
    val row = remember(keys) { mutableStateOf<LayoutCoordinates?>(null) }
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLargeEmphasized
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // Budget every tab before measuring any one of them. A long translation must never
        // squeeze the last icon out of the row. Stay in the same mode across tab changes.
        val density = LocalDensity.current
        val iconsWidth = with(density) {
            Edge.roundToPx() * 2 + TabHeight.roundToPx() * items.size + TabGap.roundToPx() * (items.size - 1)
        }
        val fits = with(density) {
            items.all {
                val size = measurer.measure(it.label, style, maxLines = 1).size
                iconsWidth + 20.dp.roundToPx() + size.width <= constraints.maxWidth &&
                    size.height <= TabHeight.roundToPx()
            }
        }
        val shadow = Color.Black.copy(alpha = 0.25f)
        val backing = if (GlassSupported) {
            Modifier.glass(CircleShape, tint.copy(alpha = GlassDefaults.CardTint), fallback = tint)
        } else {
            Modifier.shadow(14.dp, CircleShape, ambientColor = shadow, spotColor = shadow)
                .background(tint, CircleShape)
        }
        val gesture = if (iconsWidth > constraints.maxWidth) {
            Modifier.horizontalScroll(rememberScrollState())
        } else {
            Modifier.onPlaced { row.value = it }.pointerInput(keys, haptics) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // The selected label expands and shifts the entire bar. Freeze hit areas
                    // in window coordinates so the spring cannot retarget a stationary finger.
                    val targets = tabs.mapNotNull { (key, coordinates) ->
                        if (!coordinates.isAttached) return@mapNotNull null
                        val left = coordinates.positionInWindow().x
                        key to (left..(left + coordinates.size.width))
                    }
                    var last = current
                    fun pick(x: Float) {
                        val origin = row.value?.takeIf { it.isAttached }?.positionInWindow()?.x ?: return
                        val target = targets.firstOrNull { origin + x in it.second }?.first ?: return
                        if (last != target) {
                            last = target
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            select(target)
                        }
                    }
                    var change = awaitHorizontalTouchSlopOrCancellation(down.id) { event, _ ->
                        event.consume()
                    } ?: return@awaitEachGesture
                    while (true) {
                        // Include the final up event even if no move landed in the last tab.
                        pick(change.position.x)
                        if (!change.pressed) break
                        change.consume()
                        change = awaitHorizontalDragOrCancellation(change.id) ?: break
                    }
                }
            }
        }
        Box(Modifier.height(NavHeight).then(backing).clip(CircleShape).padding(horizontal = Edge)) {
            Row(
                Modifier.fillMaxHeight().selectableGroup().then(gesture),
                horizontalArrangement = Arrangement.spacedBy(TabGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { index, item ->
                    key(item.key) {
                        NavButton(
                            item, selected == item.key, fits, items.lastIndex - index,
                            Modifier.onPlaced { tabs[item.key] = it },
                        ) {
                            tap()
                            select(item.key)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T : Any> NavButton(
    item: Destination<T>,
    selected: Boolean,
    showLabel: Boolean,
    followingTabs: Int,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val ink by animateColorAsState(if (selected) colors.onPrimary else colors.onSurfaceVariant,
        spring(1f, 1600f), label = "tab ink")
    val fill by animateColorAsState(if (selected) colors.primary else colors.primary.copy(alpha = 0f),
        spring(1f, 1600f), label = "selection")
    val expanded = selected && showLabel
    val expansion by animateFloatAsState(if (expanded) 1f else 0f,
        spring(0.65f, 400f, 0.001f), label = "tab width")
    val opacity by animateFloatAsState(if (expanded) 1f else 0f,
        MaterialTheme.motionScheme.defaultEffectsSpec(), label = "tab label")

    // Keep the label measured at full width through reversals. Only the capsule edge and
    // the icon inset move. The icon owns the accessible name even when the label fades.
    Layout(
        modifier = modifier.height(TabHeight)
            .pressScale(source, 0.88f)
            .clip(CircleShape).drawBehind { drawRect(fill) }
            .selectable(selected, source, ripple(), role = Role.Tab, onClick = onClick),
        content = {
            Icon(if (selected) item.activeIcon else item.icon, item.label, Modifier.size(24.dp), tint = ink)
            if (showLabel) {
                Text(item.label, Modifier.clearAndSetSemantics {}, color = ink,
                    style = MaterialTheme.typography.labelLargeEmphasized, maxLines = 1)
            }
        },
    ) { children, constraints ->
        val icon = children.first().measure(Constraints())
        val label = children.getOrNull(1)?.measure(Constraints())
        val base = TabHeight.roundToPx()
        // A fast drag can leave several springs in flight. Reserve every later hit target.
        val extra = if (label == null) 0 else tabExtraWidth(
            constraints.maxWidth, base, TabGap.roundToPx(), followingTabs,
            label.width + 20.dp.roundToPx(), expansion,
        )
        val reveal = if (label == null) 0f else (extra.toFloat() / (label.width + 20.dp.roundToPx())).coerceAtMost(1f)
        val inset = (base - icon.width) / 2 + (6.dp.toPx() * reveal).roundToInt()
        layout(base + extra, base) {
            icon.placeRelative(inset, (base - icon.height) / 2)
            if (label != null && extra > 0) {
                label.placeRelativeWithLayer(inset + icon.width + 8.dp.roundToPx(), (base - label.height) / 2) {
                    alpha = opacity
                }
            }
        }
    }
}
