package xyz.draumaz.tabletka.updates

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import xyz.draumaz.tabletka.BuildConfig
import java.io.IOException

/** Activity-scoped, so rotation and the Android permission screen won't restart a download. */
internal class UpdateModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("tabletka_updates", Context.MODE_PRIVATE)
    private val installer = UpdateInstaller(application)
    private var transfer: Job? = null

    var open by mutableStateOf(false)
        private set
    var automatic by mutableStateOf(prefs.getBoolean("automatic", DEFAULT_AUTOMATIC_CHECKS))
        private set
    var lastChecked by mutableLongStateOf(prefs.getLong("lastChecked", 0))
        private set
    var checking by mutableStateOf(false)
        private set
    var result by mutableStateOf<ReleaseCheck?>(null)
        private set
    val available get() = (result as? ReleaseCheck.Available)?.release
    var progress by mutableStateOf<Float?>(null)
        private set
    var ready by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun show() { open = true }

    fun dismiss() { open = false }

    fun setAutomaticChecks(enabled: Boolean) {
        prefs.edit { putBoolean("automatic", enabled) }
        automatic = enabled
    }

    fun onForeground() {
        if (!open && !ready && shouldCheck(automatic, prefs.getLong("lastAttempt", 0), System.currentTimeMillis())) {
            check(manual = false)
        }
    }

    fun check(manual: Boolean = true) {
        if (checking || progress != null) return
        checking = true
        error = null
        prefs.edit { putLong("lastAttempt", System.currentTimeMillis()) }
        viewModelScope.launch {
            try {
                val response = ReleaseClient.latest(BuildConfig.VERSION_NAME)
                val release = (response as? ReleaseCheck.Available)?.release
                ready = release != null && installer.hasVerifiedCopy(release)
                result = response
                lastChecked = System.currentTimeMillis()
                prefs.edit { putLong("lastChecked", lastChecked) }
                if (!manual && automatic && release != null) show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = when (e) {
                    is RateLimited -> RATE_LIMIT
                    is IOException -> "Couldn’t reach GitHub. Check your connection and try again."
                    else -> "Couldn’t read the latest release. You can view it on GitHub."
                }
            } finally {
                checking = false
            }
        }
    }

    fun download() {
        val release = available ?: return
        if (checking || progress != null || release.apk == null) return
        error = null
        progress = 0f
        transfer = viewModelScope.launch {
            try {
                installer.download(release) { fraction -> progress = fraction }
                ready = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = when (e) {
                    is RateLimited -> RATE_LIMIT
                    is InvalidUpdate -> "This APK didn’t pass the update checks. Nothing was installed."
                    else -> "Download failed. Check your connection and free space, then try again."
                }
            } finally {
                progress = null
            }
        }
    }

    fun cancelDownload() {
        transfer?.cancel()
    }

    fun install(launch: (Intent) -> Unit) {
        if (!ready || checking) return
        error = null
        try {
            launch(installer.installIntent())
        } catch (_: IOException) {
            ready = false
            error = "Android cleared the download. Download the update again."
        } catch (_: Exception) {
            error = "Couldn’t open the Android installer. You can get the APK on GitHub."
        }
    }

    private companion object {
        const val RATE_LIMIT = "GitHub is limiting requests. Try again later."
    }
}
