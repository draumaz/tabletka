package xyz.draumaz.tabletka.data.store

import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import xyz.draumaz.tabletka.BuildConfig
import xyz.draumaz.tabletka.TabletkaApplication
import xyz.draumaz.tabletka.domain.caffeineDose

/** Write-only IPC. No journal data, profile names or other substances cross this boundary. */
class CaffeineProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val app = context?.applicationContext as? TabletkaApplication ?: return null
        // ContentProvider.call has no inherent read/write distinction. Enforce the signature
        // permission here too, then restrict it to the matching, framework-verified package.
        app.enforceCallingPermission("${app.packageName}.permission.LOG_CAFFEINE", null)
        val caller = if (BuildConfig.DEBUG) "xyz.draumaz.sustenance.debug" else "xyz.draumaz.sustenance"
        if (callingPackage != caller || method != "logCaffeineV1" || extras == null) return null
        val entry = caffeineDose(
            arg.orEmpty(), extras.getString("food").orEmpty(), extras.getDouble("mg"),
            extras.getLong("timeMs"), extras.getBoolean("estimated"),
        ) ?: return null
        // External calls arrive on Binder threads. Wait for the insert so a failed write
        // cannot be mistaken for success by the other app.
        val saved = runBlocking {
            withTimeoutOrNull(10_000) { app.repository.importCaffeine(entry) }
        }
        return Bundle().apply {
            putBoolean("saved", saved == true)
            // Only the OS notification grant is actionable in Sustenance. Keep profile
            // preferences private, including whether alerts are paused or redacted.
            putBoolean("notificationsBlocked",
                app.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == false)
        }
    }

    override fun getType(uri: Uri): String? = null
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
}
