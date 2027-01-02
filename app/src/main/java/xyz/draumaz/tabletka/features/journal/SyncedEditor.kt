package xyz.draumaz.tabletka.features.journal

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.design.SpringTextButton

/**
 * An editor can still have a draft when a foreground pull changes its source.
 * Keep the draft intact until the user explicitly chooses to reload. The caller
 * always saves against the latest record, including any new session link.
 */
@Composable
internal fun <T> SyncedEditor(
    version: T,
    visible: Boolean = true,
    onRemoved: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var seen by remember { mutableStateOf(version) }
    var generation by remember { mutableIntStateOf(0) }
    key(generation) { content() }
    if (!visible || version == seen) return
    val removed = version == null && onRemoved != null
    AlertDialog(
        onDismissRequest = { seen = version },
        title = { Text(stringResource(if (removed) R.string.synced_removed else R.string.synced_changed)) },
        text = { Text(stringResource(if (removed) R.string.synced_note_removed else R.string.synced_review)) },
        confirmButton = {
            SpringTextButton({
                if (removed) onRemoved() else {
                    generation++
                    seen = version
                }
            }) { Text(stringResource(if (removed) R.string.discard_draft else R.string.load_latest)) }
        },
        dismissButton = { SpringTextButton({ seen = version }) { Text(stringResource(R.string.keep_draft)) } },
    )
}
