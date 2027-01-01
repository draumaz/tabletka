package xyz.draumaz.tabletka.updates

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Only a verified APK enters the directory exposed to Android's installer. */
internal class UpdateInstaller(private val context: Context) {
    private val folder = File(context.cacheDir, "updates")
    private val verified = File(folder, "tabletka.apk")
    private val temp = File(context.cacheDir, "tabletka-download.apk")

    fun clearAfterInstall() {
        verified.delete()
        temp.delete()
    }

    private fun verify(file: File, release: Release) {
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val installed = pm.getPackageInfo(context.packageName, flags)
        val candidate = pm.getPackageArchiveInfo(file.path, flags) ?: throw InvalidUpdate()
        val app = candidate.applicationInfo ?: throw InvalidUpdate()
        val signers = installed.signingInfo?.apkContentsSigners.orEmpty().toSet()
        val version = candidate.versionName ?: throw InvalidUpdate()
        if (candidate.packageName != installed.packageName ||
            candidate.longVersionCode <= installed.longVersionCode ||
            app.minSdkVersion > Build.VERSION.SDK_INT ||
            app.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 ||
            signers.isEmpty() || signers != candidate.signingInfo?.apkContentsSigners.orEmpty().toSet() ||
            runCatching { compareVersions(version, release.version) }.getOrNull() != 0
        ) throw InvalidUpdate()
    }

    // Re-check a previous download if Android reclaimed the activity while granting install access.
    suspend fun hasVerifiedCopy(release: Release): Boolean = withContext(Dispatchers.IO) {
        val apk = release.apk ?: return@withContext false
        files.withLock {
            if (!verified.isFile) return@withLock false
            val valid = try {
                verified.inputStream().use { checkApkBytes(it, apk) }
                verify(verified, release)
                true
            } catch (_: IOException) {
                false
            }
            if (!valid) verified.delete()
            valid
        }
    }

    suspend fun download(release: Release, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val apk = requireNotNull(release.apk)
        files.withLock {
            try {
                ReleaseClient.download(apk, temp, progress)
                ensureActive()
                verify(temp, release)
                ensureActive()
                folder.mkdirs()
                if (!temp.renameTo(verified)) throw IOException("Unable to save update")
            } finally {
                temp.delete()
            }
        }
    }

    fun installIntent(): Intent {
        if (!verified.isFile) throw IOException("Update is no longer cached")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", verified)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private companion object {
        val files = Mutex()
    }
}
