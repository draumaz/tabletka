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
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import xyz.draumaz.tabletka.BuildConfig
import xyz.draumaz.tabletka.R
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
    var linkError by remember { mutableStateOf<Int?>(null) }
    LifecycleResumeEffect(ready) {
        canInstall = ready && context.packageManager.canRequestPackageInstalls()
        onPauseOrDispose {}
    }
    val button = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    val title = when {
        model.checking -> stringResource(R.string.update_checking)
        progress != null -> if (progress < 1f) stringResource(R.string.update_downloading, (progress * 100).roundToInt()) else stringResource(R.string.update_verifying)
        ready -> stringResource(R.string.update_install_ready, release?.version.orEmpty())
        release != null -> stringResource(R.string.update_available, release.version)
        model.error != null -> stringResource(R.string.check_failed)
        model.result == ReleaseCheck.Unpublished -> stringResource(R.string.no_release)
        model.result == ReleaseCheck.Current -> stringResource(R.string.current_release)
        else -> "Tabletka ${BuildConfig.VERSION_NAME}"
    }

    DetailSheet(stringResource(R.string.app_updates), model::dismiss) {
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
                    val checked = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, LocalLocale.current.platformLocale).format(Date(model.lastChecked))
                    Text(stringResource(R.string.update_installed, BuildConfig.VERSION_NAME, checked), style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(stringResource(R.string.check_updates_hint),
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        (linkError ?: model.error)?.let {
            Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        when {
            model.checking -> Unit
            progress != null -> SpringOutlinedButton(model::cancelDownload, button) { Text(stringResource(R.string.cancel_download)) }
            ready && !canInstall -> {
                Text(stringResource(R.string.update_allow),
                    style = MaterialTheme.typography.bodyMedium)
                SpringButton({
                    linkError = null
                    try {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
                    } catch (_: Exception) {
                        linkError = R.string.update_allow_hint
                    }
                }, button) { Text(stringResource(R.string.update_settings)) }
            }
            ready -> SpringButton({ model.install { context.startActivity(it) } }, button) { Text(stringResource(R.string.install_update)) }
            release?.apk != null -> SpringButton({ model.download() }, button) {
                Icon(Icons.Rounded.Download, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.download_update, Formatter.formatShortFileSize(context, release.apk.bytes)))
            }
            release != null -> Text(stringResource(R.string.no_compatible_apk),
                style = MaterialTheme.typography.bodyMedium)
            else -> SpringButton({ linkError = null; model.check() }, button) { Text(stringResource(R.string.check_now)) }
        }
        if (!model.checking && release != null && release.notes.isNotBlank()) {
            Text(stringResource(R.string.release_notes), style = MaterialTheme.typography.titleMediumEmphasized)
            Text(release.notes, style = MaterialTheme.typography.bodyMedium)
        }
        Group({
            SwitchRow(stringResource(R.string.auto_updates), stringResource(R.string.auto_updates_hint),
                Icons.Rounded.Update, model.automatic, Tone.Secondary, model::setAutomaticChecks)
        })
        if (release != null && !model.checking && progress == null) {
            SpringOutlinedButton({ linkError = null; model.check() }, button) { Text(stringResource(R.string.check_again)) }
        }
        SpringTextButton({
            linkError = null
            try {
                uriHandler.openUri(release?.page ?: RELEASES_PAGE)
            } catch (_: Exception) {
                linkError = R.string.update_no_browser
            }
        }, Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.github_releases))
        }
    }
}
