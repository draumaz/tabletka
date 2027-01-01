package xyz.draumaz.tabletka.updates

import android.content.Intent
import android.provider.Settings
import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import xyz.draumaz.tabletka.BuildConfig
import xyz.draumaz.tabletka.design.*
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@Composable
internal fun UpdatesSheet(model: UpdateModel) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val release = model.available
    val progress = model.progress
    val ready = model.ready
    var canInstall by remember { mutableStateOf(false) }
    var linkError by remember { mutableStateOf<String?>(null) }
    LifecycleResumeEffect(ready) {
        canInstall = ready && context.packageManager.canRequestPackageInstalls()
        onPauseOrDispose {}
    }
    val button = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    val title = when {
        model.checking -> "Checking GitHub…"
        progress != null -> if (progress < 1f) "Downloading · ${(progress * 100).roundToInt()}%" else "Verifying update…"
        ready -> "Ready to install ${release?.version}"
        release != null -> "Tabletka ${release.version} is available"
        model.error != null -> "Check failed"
        model.result == ReleaseCheck.Unpublished -> "No releases published yet"
        model.result == ReleaseCheck.Current -> "You’re up to date"
        else -> "Tabletka ${BuildConfig.VERSION_NAME}"
    }

    DetailSheet("App updates", model::dismiss) {
        Surface(
            Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(if (ready || model.result == ReleaseCheck.Current) Icons.Rounded.CheckCircle else Icons.Rounded.SystemUpdate,
                    null, Modifier.size(32.dp))
                Text(title, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleLargeEmphasized)
                if (model.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                if (model.lastChecked > 0L) {
                    val checked = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(model.lastChecked))
                    Text("Installed ${BuildConfig.VERSION_NAME} · Checked $checked", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Check for new releases on GitHub. Your journal stays on this device.",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        (linkError ?: model.error)?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        when {
            model.checking -> Unit
            progress != null -> SpringOutlinedButton(model::cancelDownload, button) { Text("Cancel download") }
            ready && !canInstall -> {
                Text("In Android settings, turn on “Allow from this source” for Tabletka. Then come back here to install.",
                    style = MaterialTheme.typography.bodyMedium)
                SpringButton({
                    linkError = null
                    try {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
                    } catch (_: Exception) {
                        linkError = "Open Android settings and find “Install unknown apps” for Tabletka."
                    }
                }, button) { Text("Open Android settings") }
            }
            ready -> SpringButton({ model.install { context.startActivity(it) } }, button) { Text("Install update") }
            release?.apk != null -> SpringButton({ model.download() }, button) {
                Icon(Icons.Rounded.Download, null)
                Spacer(Modifier.width(8.dp))
                Text("Download · ${Formatter.formatShortFileSize(context, release.apk.bytes)}")
            }
            release != null -> Text("This release has no compatible APK. See GitHub for details.",
                style = MaterialTheme.typography.bodyMedium)
            else -> SpringButton({ linkError = null; model.check() }, button) { Text("Check now") }
        }
        if (!model.checking && release != null && release.notes.isNotBlank()) {
            Text("What’s new", style = MaterialTheme.typography.titleMediumEmphasized)
            Text(release.notes, style = MaterialTheme.typography.bodyMedium)
        }
        Group({
            SwitchRow("Automatic checks", "Check GitHub when you open Tabletka, at most once every 6 hours. You choose when to download.",
                Icons.Rounded.Update, model.automatic, Tone.Secondary, model::setAutomaticChecks)
        })
        if (release != null && !model.checking && progress == null) {
            SpringOutlinedButton({ linkError = null; model.check() }, button) { Text("Check again") }
        }
        SpringTextButton({
            linkError = null
            try {
                uriHandler.openUri(release?.page ?: RELEASES_PAGE)
            } catch (_: Exception) {
                linkError = "Couldn’t open GitHub on this device."
            }
        }, Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text("View releases on GitHub")
        }
    }
}
