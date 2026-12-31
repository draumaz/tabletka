package xyz.draumaz.tabletka.design

import androidx.compose.animation.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role

/** Share the control's press stream so a cancelled tap releases with the ripple. */
@Composable
internal fun Modifier.pressScale(source: InteractionSource, pressedScale: Float): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) pressedScale else 1f, spring(0.6f, 800f), label = "press",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Use the actual control's window, including in sheets and dialogs. The platform
 * respects the system touch feedback setting. Emit only on a completed action. */
@Composable
internal fun rememberKeyTap(): () -> Unit {
    val view = LocalView.current
    val enabled = LocalHapticsEnabled.current
    return remember(view, enabled) {
        { if (enabled) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
    }
}

@Composable
private fun withKeyTap(action: () -> Unit): () -> Unit {
    val tap = rememberKeyTap()
    return { tap(); action() }
}

@Composable
internal fun Modifier.cardAction(
    enabled: Boolean = true, pressedScale: Float = 0.97f,
    onLongClickLabel: String? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val scaled = pressScale(source, pressedScale)
    return if (onLongClick == null) {
        scaled.clickable(source, ripple(), enabled = enabled, role = Role.Button, onClick = withKeyTap(onClick))
    } else {
        scaled.combinedClickable(
            source, ripple(), enabled = enabled, role = Role.Button,
            onLongClickLabel = onLongClickLabel, onLongClick = withKeyTap(onLongClick),
            hapticFeedbackEnabled = false, onClick = withKeyTap(onClick),
        )
    }
}

@Composable
internal fun SpringButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Button(
        onClick = withKeyTap(onClick), interactionSource = source,
        modifier = Modifier.pressScale(source, 0.96f).then(modifier),
        enabled = enabled, shapes = ButtonDefaults.shapes(), colors = colors, content = content,
    )
}

@Composable
internal fun SpringFilledTonalButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    FilledTonalButton(
        onClick = withKeyTap(onClick), interactionSource = source,
        modifier = Modifier.pressScale(source, 0.96f).then(modifier),
        enabled = enabled, shapes = ButtonDefaults.shapes(), content = content,
    )
}

@Composable
internal fun SpringOutlinedButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = withKeyTap(onClick), interactionSource = source,
        modifier = Modifier.pressScale(source, 0.96f).then(modifier),
        enabled = enabled, shapes = ButtonDefaults.shapes(), content = content,
    )
}

@Composable
internal fun SpringTextButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    TextButton(
        onClick = withKeyTap(onClick), interactionSource = source,
        modifier = Modifier.pressScale(source, 0.92f).then(modifier),
        enabled = enabled, shapes = ButtonDefaults.shapes(), content = content,
    )
}

@Composable
internal fun SpringIconButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    IconButton(
        onClick = withKeyTap(onClick), interactionSource = source,
        modifier = Modifier.pressScale(source, 0.86f).then(modifier),
        enabled = enabled, content = content,
    )
}

@Composable
internal fun SpringFilterChip(
    selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val source = remember { MutableInteractionSource() }
    FilterChip(
        onClick = withKeyTap(onClick), interactionSource = source,
        modifier = Modifier.pressScale(source, 0.92f).then(modifier),
        selected = selected, label = label,
    )
}

@Composable
internal fun SpringSuggestionChip(
    onClick: () -> Unit, label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val source = remember { MutableInteractionSource() }
    SuggestionChip(
        onClick = withKeyTap(onClick), interactionSource = source,
        modifier = Modifier.pressScale(source, 0.92f).then(modifier),
        label = label,
    )
}

@Composable
internal fun SpringAssistChip(
    onClick: () -> Unit, label: @Composable () -> Unit,
    modifier: Modifier = Modifier, leadingIcon: (@Composable () -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    AssistChip(
        onClick = withKeyTap(onClick), interactionSource = source,
        modifier = Modifier.pressScale(source, 0.92f).then(modifier),
        label = label, leadingIcon = leadingIcon,
    )
}

/** Expand below a stable control and retire the old actions as soon as the selection changes. */
@Composable
internal fun <T : Any> AnimatedSection(
    value: T?,
    label: String,
    contentKey: (T) -> Any = { Unit },
    content: @Composable (T) -> Unit,
) {
    AnimatedContent(
        targetState = value,
        contentKey = { it?.let(contentKey) },
        transitionSpec = {
            (fadeIn(tween(150, delayMillis = 45)) togetherWith fadeOut(tween(90)))
                .using(SizeTransform { _, _ -> spring(1f, 500f) })
        },
        contentAlignment = Alignment.TopStart,
        label = label,
    ) { item ->
        // Keep the same content while typing. Only a new section or day fades in.
        Box(Modifier.fillMaxWidth().inactiveIf(item != value).animateContentSize(spring(1f, 500f))) {
            if (item != null) content(item)
        }
    }
}

/** A single accessible label stays in place while the glyphs exchange. */
@Composable
internal fun StateIcon(icon: ImageVector, description: String? = null) {
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = icon,
        modifier = Modifier.semantics { if (description != null) contentDescription = description },
        transitionSpec = {
            (scaleIn(motion.fastSpatialSpec(), 0.65f) + fadeIn(motion.defaultEffectsSpec())) togetherWith
                (scaleOut(motion.fastSpatialSpec(), 0.65f) + fadeOut(motion.fastEffectsSpec()))
        },
        label = "state icon",
    ) { glyph -> Icon(glyph, null) }
}
