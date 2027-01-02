package xyz.draumaz.tabletka.design

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.R

/** Read both locals inside the window that owns the field, including modal sheets. */
@Composable
internal fun rememberFinishTyping(): () -> Unit {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    return remember(keyboard, focus) {
        {
            keyboard?.hide()
            focus.clearFocus()
        }
    }
}

@Composable
internal fun ItemSearchField(
    query: String, onChange: (String) -> Unit,
    placeholder: String = stringResource(R.string.item_search_hint),
    source: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val finishTyping = rememberFinishTyping()
    val motion = MaterialTheme.motionScheme
    val focused by source.collectIsFocusedAsState()
    val ink by animateColorAsState(
        if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        motion.defaultEffectsSpec(), label = "search focus",
    )
    // Keep the text, cursor and IME composition stationary. Give the magnifier a short
    // impulse on each edit, starting from its current scale even during rapid typing.
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(query) {
        if (query.isNotEmpty()) pulse.animateTo(1f, spring(0.65f, 850f), initialVelocity = -5f)
        else pulse.animateTo(1f, motion.fastSpatialSpec())
    }
    OutlinedTextField(
        value = query, onValueChange = onChange, singleLine = true, interactionSource = source,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            Icon(Icons.Rounded.Search, null, Modifier.graphicsLayer {
                scaleX = pulse.value
                scaleY = pulse.value
            }, tint = ink)
        },
        trailingIcon = {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                AnimatedVisibility(
                    visible = query.isNotEmpty(),
                    enter = scaleIn(motion.fastSpatialSpec(), 0.6f) + fadeIn(motion.defaultEffectsSpec()),
                    exit = scaleOut(motion.fastSpatialSpec(), 0.6f) + fadeOut(motion.fastEffectsSpec()),
                ) {
                    SpringIconButton({ onChange("") }, enabled = query.isNotEmpty()) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.clear))
                    }
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { finishTyping() }),
        modifier = Modifier.fillMaxWidth(),
    )
}
