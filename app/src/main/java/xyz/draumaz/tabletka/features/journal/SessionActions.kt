package xyz.draumaz.tabletka.features.journal

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.Session

@Composable
internal fun BoxScope.DoseSelectionBar(
    count: Int, total: Int, onClear: () -> Unit, onSelectAll: () -> Unit, onDelete: () -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = count > 0,
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        enter = fadeIn(motion.fastEffectsSpec()) + slideInVertically(motion.fastSpatialSpec()) { it / 2 },
        exit = fadeOut(motion.fastEffectsSpec()) + slideOutVertically(motion.fastSpatialSpec()) { it / 2 },
    ) {
        Surface(
            shape = RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 5.dp,
        ) {
            Row(
                Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SpringIconButton(onClear) { Icon(Icons.Rounded.Close, "Clear selection") }
                Text(
                    "$count selected", Modifier.weight(1f).padding(horizontal = 6.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                )
                SpringIconButton(onSelectAll, enabled = count in 1 until total) {
                    Icon(Icons.Rounded.SelectAll, "Select all doses")
                }
                SpringIconButton(onDelete, enabled = count > 0) {
                    Icon(Icons.Rounded.Delete, "Delete selected doses", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
internal fun DeleteDosesDialog(session: Session, ids: Set<String>, dismiss: () -> Unit, onDelete: () -> Unit) {
    val single = session.doses.singleOrNull { it.id in ids }
    val description = when {
        single != null -> "This removes ${single.displayTitle} from your journal."
        else -> "This removes the ${ids.size} selected entries from your journal."
    }
    val ending = when {
        ids.size < session.doses.size -> ""
        session.notes.isNotEmpty() || !session.note.isNullOrBlank() -> " This also deletes the session and its notes."
        else -> " This also removes the empty session."
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (single != null) "Delete entry?" else "Delete ${ids.size} entries?") },
        text = { Text(description + ending) },
        confirmButton = {
            SpringTextButton(onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { SpringTextButton(dismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun CombineSessionsDialog(
    previousLabel: String, total: Int, dismiss: () -> Unit, onCombine: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Combine with previous session?") },
        text = { Text("Combine this session with $previousLabel? All $total entries and their notes will stay together.") },
        confirmButton = { SpringTextButton(onCombine) { Text("Combine") } },
        dismissButton = { SpringTextButton(dismiss) { Text("Cancel") } },
    )
}
