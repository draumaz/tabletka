package xyz.draumaz.tabletka.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.inputText
import androidx.compose.ui.semantics.isSensitiveData
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.TabletkaApplication
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.sync.*
import java.text.DateFormat
import java.util.Date

@Composable
internal fun SyncRow() {
    val manager = (LocalContext.current.applicationContext as? TabletkaApplication)?.sync ?: return
    val status by manager.state.collectAsState()
    var open by remember { mutableStateOf(false) }
    val label = when {
        status.server == null -> stringResource(R.string.sync_off)
        status.issue != null || status.conflicts > 0 -> stringResource(R.string.sync_error)
        !status.automatic -> stringResource(R.string.sync_paused)
        else -> lastSync(status)
    }
    ActionRow(stringResource(R.string.sync_title), label, Icons.Rounded.CloudSync, Tone.Secondary) { open = true }
    if (open) SyncSheet(manager, status) { open = false }
}

@Composable
private fun lastSync(status: SyncStatus): String {
    if (status.lastSuccess == 0L) return stringResource(R.string.sync_pending)
    val formatter = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, LocalLocale.current.platformLocale)
    return stringResource(R.string.sync_last, formatter.format(Date(status.lastSuccess)))
}

private val SyncIssue.label: Int get() = when (this) {
    SyncIssue.ADDRESS -> R.string.sync_invalid_address
    SyncIssue.TOKEN -> R.string.sync_invalid_token
    SyncIssue.LOCAL_PERMISSION -> R.string.sync_permission
    SyncIssue.OFFLINE -> R.string.sync_offline
    SyncIssue.TLS -> R.string.sync_tls
    SyncIssue.AUTH -> R.string.sync_auth
    SyncIssue.SERVER -> R.string.sync_server_error
    SyncIssue.SERVER_CHANGED -> R.string.sync_changed
    SyncIssue.BUSY -> R.string.sync_retry
    SyncIssue.TOO_LARGE -> R.string.sync_large
    SyncIssue.INVALID_RESPONSE -> R.string.sync_invalid_response
    SyncIssue.KEY -> R.string.sync_key_error
    SyncIssue.STORAGE -> R.string.sync_storage_error
}

@Composable
private fun SyncSheet(manager: SyncManager, status: SyncStatus, dismiss: () -> Unit) {
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val server = status.server
    var url by remember(server) { mutableStateOf("") }
    // Intentionally never saved in a Bundle or copied back out of the Keystore.
    val token = remember(server) { TextFieldState() }
    var auto by remember { mutableStateOf(true) }
    var httpAccepted by remember(server, url) { mutableStateOf(false) }
    var confirmHttp by remember(server, url) { mutableStateOf<Boolean?>(null) }
    var disconnect by remember { mutableStateOf(false) }
    var showTest by remember(url, token.text) { mutableStateOf(false) }
    var permissionDenied by remember(server, url) { mutableStateOf(false) }
    var linkError by remember { mutableStateOf(false) }
    val endpoint = remember(url, server) { runCatching { SyncEndpoint.parse(server ?: url) }.getOrNull() }
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val grant = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        permissionDenied = !allowed
        if (allowed) afterPermission?.invoke()
        afterPermission = null
    }
    fun request(action: () -> Unit) {
        showTest = true
        permissionDenied = false
        if (endpoint?.local == true && context.needsNetworkGrant()) {
            afterPermission = action
            grant.launch(LOCAL_NETWORK)
        } else action()
    }
    fun connect(testOnly: Boolean) {
        // Even a connection test sends the bearer token. Confirm before the first request.
        if (endpoint?.cleartext == true && !httpAccepted) confirmHttp = testOnly
        else request { manager.connect(url, token.text.toString(), auto, testOnly) }
    }
    fun open(link: String) {
        linkError = runCatching { links.openUri(link) }.isFailure
    }
    val button = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    val body = MaterialTheme.typography.bodyMedium
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant

    DetailSheet(stringResource(R.string.sync_title), dismiss) {
        if (server == null) {
            Text(stringResource(R.string.sync_explain), style = body)
            OutlinedTextField(
                url, { url = it }, Modifier.fillMaxWidth(), enabled = !status.busy,
                label = { Text(stringResource(R.string.sync_address)) },
                placeholder = { Text("https://tabletka.example.com") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                singleLine = true,
            )
            OutlinedSecureTextField(
                token,
                Modifier.fillMaxWidth().semantics {
                    // The visual mask alone leaves the token in the accessibility tree.
                    // Keep edit and paste actions and report only the character count.
                    val masked = AnnotatedString("•".repeat(token.text.length))
                    isSensitiveData = true
                    inputText = masked
                    editableText = masked
                },
                enabled = !status.busy,
                label = { Text(stringResource(R.string.sync_secret)) },
                textObfuscationMode = TextObfuscationMode.Hidden,
            )
            if (url.trim().startsWith("http://", true)) {
                Text(stringResource(R.string.sync_warning), color = MaterialTheme.colorScheme.error, style = body)
            }
            Text(stringResource(R.string.sync_data), style = body, color = secondary)
        } else {
            Text(server, style = MaterialTheme.typography.titleMedium)
            Text(lastSync(status), style = body, color = secondary)
        }
        Group({
            SwitchRow(stringResource(R.string.sync_auto), stringResource(R.string.sync_auto_info),
                Icons.Rounded.Sync, if (server == null) auto else status.automatic, Tone.Secondary) { enabled ->
                if (server == null) auto = enabled
                else if (!status.busy) manager.setAutomatic(enabled)
            }
        })
        val error = when {
            permissionDenied -> SyncIssue.LOCAL_PERMISSION
            server != null || showTest -> status.issue
            else -> null
        }
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when {
                status.busy -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.sync_busy), style = body)
                }
                error != null -> Text(stringResource(error.label), color = MaterialTheme.colorScheme.error, style = body)
                showTest && status.tested -> Text(stringResource(R.string.sync_ok), style = body)
            }
            if (server != null && status.conflicts > 0) {
                Text(stringResource(R.string.sync_conflict), style = body)
                SpringTextButton(manager::acknowledgeConflicts) { Text(stringResource(R.string.sync_got_it)) }
            }
            if (linkError) Text(stringResource(R.string.link_failed), style = body)
        }
        if ((error == SyncIssue.OFFLINE || error == SyncIssue.LOCAL_PERMISSION) && context.needsNetworkGrant()) {
            SpringOutlinedButton({ grant.launch(LOCAL_NETWORK) }, button) { Text(stringResource(R.string.sync_grant)) }
        }
        if (server == null) {
            val ready = !status.busy && url.isNotBlank() && token.text.isNotBlank()
            SpringButton({ connect(testOnly = false) }, button, ready) {
                Text(stringResource(R.string.sync_connect))
            }
            SpringOutlinedButton({ connect(testOnly = true) }, button, ready) {
                Text(stringResource(R.string.sync_check))
            }
            SpringTextButton({ open("https://github.com/draumaz/tabletka/blob/main/docs/sync.md") }, button) {
                Text(stringResource(R.string.sync_setup))
            }
        } else {
            SpringButton({ request { manager.syncNow() } }, button, !status.busy) {
                Icon(Icons.Rounded.Sync, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.sync_now))
            }
            SpringFilledTonalButton({ open(server) }, button) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.sync_dashboard))
            }
            Text(stringResource(R.string.sync_dashboard_info), style = body, color = secondary)
            SpringTextButton({ disconnect = true }, button, !status.busy) {
                Text(stringResource(R.string.sync_disconnect), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    confirmHttp?.let { testOnly ->
        AlertDialog(
            onDismissRequest = { confirmHttp = null },
            title = { Text(stringResource(R.string.sync_http_title)) },
            text = {
                Text(stringResource(R.string.sync_http_detail, endpoint?.base.orEmpty()))
            },
            confirmButton = {
                SpringTextButton({
                    httpAccepted = true
                    confirmHttp = null
                    connect(testOnly)
                }) { Text(stringResource(R.string.sync_http_continue)) }
            },
            dismissButton = {
                SpringTextButton({ confirmHttp = null }) { Text(stringResource(R.string.sync_cancel)) }
            },
        )
    }
    if (disconnect) AlertDialog(
        onDismissRequest = { disconnect = false },
        title = { Text(stringResource(R.string.sync_disconnect_question)) },
        text = { Text(stringResource(R.string.sync_disconnect_info)) },
        confirmButton = {
            SpringTextButton({ disconnect = false; showTest = false; manager.disconnect() }) {
                Text(stringResource(R.string.sync_disconnect))
            }
        },
        dismissButton = { SpringTextButton({ disconnect = false }) { Text(stringResource(R.string.sync_cancel)) } },
    )
}
