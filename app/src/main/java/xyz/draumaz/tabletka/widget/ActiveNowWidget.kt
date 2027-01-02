package xyz.draumaz.tabletka.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import xyz.draumaz.tabletka.TabletkaApplication
import xyz.draumaz.tabletka.data.store.ProfileManager
import xyz.draumaz.tabletka.settings.AppLanguage

class ActiveNowWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            REFRESH, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> update(context)
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        update(context)

    override fun onDisabled(context: Context) = schedule(context, null)

    private fun update(context: Context) {
        val app = context.applicationContext as TabletkaApplication
        val manager = AppWidgetManager.getInstance(app)
        if (manager.ids(app).isEmpty()) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(8_000) {
                    mutex.withLock { render(app, manager) }
                } ?: showPrivate(app, manager)
            } catch (_: Exception) {
                // Never leave a previous profile's data on the launcher after an error.
                showPrivate(app, manager)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun render(app: TabletkaApplication, manager: AppWidgetManager) {
        val profiles = ProfileManager(app)
        if (profiles.isLockEnabled || profiles.activeProfileId() == ProfileManager.DECOY_ID) {
            return showPrivate(app, manager)
        }
        val repository = app.repository
        repository.state.first { it.catalogReady }
        repository.refreshActiveNow()
        val state = repository.state.value
        fun visible() = !profiles.isLockEnabled && !state.isDecoyActive && !state.activeProfile.isDecoy &&
            state.activeProfile.id == profiles.activeProfileId() && state.profile.onboardingDone
        if (!visible()) return showPrivate(app, manager)
        val now = System.currentTimeMillis()
        val card = WidgetCard(AppLanguage.localized(app), state, now)
        val ids = manager.ids(app)
        for (id in ids) {
            val views = card.views(manager.getAppWidgetOptions(id))
            if (!visible()) return showPrivate(app, manager)
            manager.updateAppWidget(id, views)
        }
        if (ids.isNotEmpty()) schedule(app, card.refreshAt)
    }

    private fun showPrivate(context: Context, manager: AppWidgetManager) {
        schedule(context, null)
        val ids = manager.ids(context)
        if (ids.isNotEmpty()) {
            val privateCard = WidgetCard(AppLanguage.localized(context), null, System.currentTimeMillis())
            manager.updateAppWidget(ids, privateCard.views(Bundle.EMPTY))
        }
    }

    companion object {
        private const val REFRESH = "xyz.draumaz.tabletka.widget.REFRESH"
        private val mutex = Mutex()

        private fun AppWidgetManager.ids(context: Context) =
            getAppWidgetIds(ComponentName(context, ActiveNowWidget::class.java))

        private fun request(context: Context) = Intent(context, ActiveNowWidget::class.java).setAction(REFRESH)

        fun refresh(context: Context) {
            if (AppWidgetManager.getInstance(context).ids(context).isNotEmpty()) {
                context.sendBroadcast(request(context))
            }
        }

        internal fun refreshAction(context: Context): PendingIntent =
            PendingIntent.getBroadcast(context, 0, request(context), PendingIntent.FLAG_IMMUTABLE)

        private fun schedule(context: Context, atMs: Long?) {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val action = refreshAction(context)
            if (atMs == null) alarms.cancel(action)
            else alarms.set(AlarmManager.RTC, atMs, action)
        }
    }
}
