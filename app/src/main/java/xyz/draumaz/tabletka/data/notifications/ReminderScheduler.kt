package xyz.draumaz.tabletka.data.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import xyz.draumaz.tabletka.MainActivity
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.design.labelRes
import xyz.draumaz.tabletka.domain.DailyDoseItem
import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.NotificationPrefs
import xyz.draumaz.tabletka.domain.RouteOfAdministration
import xyz.draumaz.tabletka.domain.doseFormatted
import xyz.draumaz.tabletka.settings.AppLanguage
import xyz.draumaz.tabletka.updates.UpdateInstaller
import java.util.Calendar

/**
 * Schedules local medication reminders, check-ins, and low-stock notifications
 * respecting quiet hours and privacy disclosure modes (hide names / hide details).
 */
class ReminderScheduler(private val base: Context) {
    private val context get() = AppLanguage.localized(base)
    private val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    init {
        ensureChannels()
    }

    internal fun ensureChannels() {
        val channels = listOf(
            NotificationChannel(CH_CAFFEINE, context.getString(R.string.caffeine_channel), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_MEDS, context.getString(R.string.med_reminders), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_CHECKIN, context.getString(R.string.session_checkins), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_INVENTORY, context.getString(R.string.low_stock), NotificationManager.IMPORTANCE_DEFAULT),
        )
        channels.forEach { nm.createNotificationChannel(it) }
    }

    fun rescheduleAll(items: List<DailyDoseItem>, prefs: NotificationPrefs) {
        if (!prefs.masterEnabled || !prefs.routineEnabled) return
        val now = Calendar.getInstance()
        items.filter { it.remind && !it.isAsNeeded }.take(24).forEach { item ->
            val slot = item.reminderTimesMinutes.firstOrNull() ?: 480
            val target = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, slot / 60)
                set(Calendar.MINUTE, slot % 60)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= now.timeInMillis) add(Calendar.DAY_OF_YEAR, 1)
            }
            scheduleOnce(item.id.hashCode(), CH_MEDS, target.timeInMillis, prefs, item)
        }
    }

    fun scheduleCheckIn(sessionId: String, delayMinutes: Int, prefs: NotificationPrefs) {
        if (!prefs.masterEnabled || !prefs.checkInEnabled) return
        val triggerMs = System.currentTimeMillis() + delayMinutes * 60_000L
        if (isInQuietHours(triggerMs, prefs)) return
        scheduleOnce("ci_$sessionId".hashCode(), CH_CHECKIN, triggerMs, prefs)
    }

    fun notifyLowStock(name: String, remaining: Double, unit: String, prefs: NotificationPrefs) {
        if (!prefs.masterEnabled || !prefs.inventoryEnabled) return
        val title = if (prefs.hideDetails) context.getString(R.string.app_name) else context.getString(R.string.reminder_low_stock, name)
        val body = if (prefs.hideDetails) context.getString(R.string.reminder) else context.getString(R.string.reminder_remaining, remaining.doseFormatted(), unit)
        postNow("inv_$name".hashCode(), CH_INVENTORY, title, body)
    }

    fun notifyCaffeine(entry: DoseEntry, prefs: NotificationPrefs) {
        if (!prefs.masterEnabled || !nm.areNotificationsEnabled()) return
        val redact = prefs.hideDetails || prefs.hideReminderNames
        val title = context.getString(if (redact) R.string.app_name else R.string.caffeine_logged)
        val body = when {
            prefs.hideDetails -> context.getString(R.string.dose_saved)
            prefs.hideReminderNames -> context.getString(R.string.sustenance_saved)
            else -> context.getString(
                if (entry.isApproximate) R.string.caffeine_estimate else R.string.caffeine_amount,
                entry.amount.doseFormatted(), entry.productName,
            )
        }
        postNow(entry.id.hashCode(), CH_CAFFEINE, title, body)
    }

    // Resolve labels at delivery time. A language change must also affect pending alarms.
    private fun scheduleOnce(
        reqCode: Int, channel: String, triggerMs: Long, prefs: NotificationPrefs, item: DailyDoseItem? = null,
    ) {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("id", reqCode)
            putExtra("channel", channel)
            putExtra("private", prefs.hideDetails)
            if (!prefs.hideDetails && !prefs.hideReminderNames && item != null) {
                putExtra("medicine", item.substance)
                putExtra("quantity", "${item.amount.doseFormatted()} ${item.unit}")
                putExtra("route", item.route.wireValue)
            }
        }
        val pi = PendingIntent.getBroadcast(
            context, reqCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        try {
            if (Build.VERSION.SDK_INT >= 31 && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            }
        } catch (_: SecurityException) {
            am.set(AlarmManager.RTC_WAKEUP, triggerMs, pi)
        }
    }

    internal fun postNow(id: Int, channel: String, title: String, body: String) {
        val launch = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            context, id, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.mark)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(contentPi)
            .apply {
                if (channel == CH_CAFFEINE) {
                    setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    setTimeoutAfter(30_000)
                    setStyle(NotificationCompat.BigTextStyle().bigText(body))
                }
            }
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(id, notif)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted yet
        }
    }

    private fun isInQuietHours(triggerMs: Long, prefs: NotificationPrefs): Boolean {
        if (!prefs.quietHoursEnabled) return false
        val cal = Calendar.getInstance().apply { timeInMillis = triggerMs }
        val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val start = prefs.quietHoursStartMinutes
        val end = prefs.quietHoursEndMinutes
        return if (start <= end) mins in start until end else mins >= start || mins < end
    }

    companion object {
        const val CH_CAFFEINE = "tabletka_caffeine"
        const val CH_MEDS = "tabletka_meds"
        const val CH_CHECKIN = "tabletka_checkins"
        const val CH_INVENTORY = "tabletka_inventory"
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra("id", 0)
        val channel = intent.getStringExtra("channel") ?: ReminderScheduler.CH_MEDS
        val res = AppLanguage.localized(context).resources
        val name = intent.getStringExtra("medicine")
        val (title, body) = when {
            // Preserve alarms queued by an earlier version of Tabletka.
            intent.hasExtra("title") -> intent.getStringExtra("title").orEmpty() to intent.getStringExtra("body").orEmpty()
            intent.getBooleanExtra("private", true) -> res.getString(R.string.app_name) to res.getString(R.string.reminder)
            channel == ReminderScheduler.CH_CHECKIN -> res.getString(R.string.reminder_checkin) to res.getString(R.string.reminder_checkin_body)
            name == null -> res.getString(R.string.reminder_title) to res.getString(R.string.reminder_scheduled)
            else -> {
                val route = RouteOfAdministration.parse(intent.getStringExtra("route"))
                name to "${intent.getStringExtra("quantity")} · ${res.getString(route.labelRes)}"
            }
        }
        ReminderScheduler(context).postNow(id, channel, title, body)
    }
}

class BootRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) UpdateInstaller(context).clearAfterInstall()
        // Lightweight reschedule hook; full journal reschedule runs on app open if DB is locked.
        ReminderScheduler(context)
    }
}
