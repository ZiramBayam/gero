package com.gero.personal

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.room.withTransaction
import com.gero.personal.data.GeroStorage
import com.gero.personal.data.OneTimeReminder
import com.gero.personal.data.OneTimeReminders
import com.gero.personal.data.ReminderDao
import com.gero.personal.data.ReminderPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

private const val onceChannel = "once"
private const val reminderAction = "com.gero.personal.REMINDER"
private const val completeAction = "com.gero.personal.REMINDER_COMPLETE"
private const val snoozeAction = "com.gero.personal.REMINDER_SNOOZE"
private const val reminderMaxDelayMillis = 6 * 60 * 60 * 1000L
internal const val openReminderId = "com.gero.personal.OPEN_REMINDER"
internal const val openReminderEditor = "com.gero.personal.EDIT_REMINDER"

internal fun notificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

internal class ReminderDelivery(
    private val context: Context,
    private val dao: ReminderDao,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val db = GeroStorage.database(context)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val oneTime = OneTimeReminders(db, dao, clock)

    fun registerChannels() {
        val channels = listOf(
            "routine" to R.string.notification_routine_channel,
            "spf" to R.string.notification_spf_channel,
            "movement" to R.string.notification_movement_channel,
            "maintenance" to R.string.notification_maintenance_channel,
            "review" to R.string.notification_review_channel,
            "stock" to R.string.notification_stock_channel,
            "habit" to R.string.notification_habit_channel,
            onceChannel to R.string.reminder_title,
        ).map { (id, title) ->
            NotificationChannel(id, context.getString(title), NotificationManager.IMPORTANCE_DEFAULT)
        }
        notifications.createNotificationChannels(channels)
    }

    fun enabled(): Boolean = notificationPermission(context) && notifications.areNotificationsEnabled() &&
        notifications.getNotificationChannel(onceChannel)?.importance != NotificationManager.IMPORTANCE_NONE

    fun sendTest() {
        registerChannels()
        if (!enabled()) return
        notifications.notify(
            "gero_test", 0,
            Notification.Builder(context, onceChannel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.notification_test_heading))
                .setContentText(context.getString(R.string.notification_generic))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .build(),
        )
    }

    fun clear(entries: List<OneTimeReminder>) {
        for (entry in entries) alarmIntent(entry, 0, PendingIntent.FLAG_NO_CREATE)?.let(alarms::cancel)
        notifications.cancelAll()
    }

    suspend fun reconcile() = db.withTransaction {
        registerChannels()
        val zone = zone()
        val now = LocalDateTime.now(clock.withZone(zone))
        val preferences = dao.preferences() ?: ReminderPreferences()
        for (entry in dao.reminders()) {
            val desired = if (enabled() && entry.status == "PENDING" && entry.notify && entry.deliveredAtMillis == null) {
                preferences.quietHours().schedule(entry.localTime(), now, entry.allowQuietHours, sameDate = false)
                    ?.atZone(zone)?.toInstant()?.toEpochMilli()
            } else {
                null
            }
            if (desired == null) {
                val previous = entry.scheduledForMillis
                val pendingDelivery = previous != null && previous <= clock.millis() &&
                    clock.millis() - previous <= reminderMaxDelayMillis && entry.status == "PENDING" &&
                    entry.notify && enabled() && entry.deliveredAtMillis == null
                if (!pendingDelivery) {
                    val pending = alarmIntent(entry, 0L, PendingIntent.FLAG_NO_CREATE)
                    pending?.let(alarms::cancel)
                    if (entry.scheduledForMillis != null) dao.recordSchedule(entry.id, entry.revision, null)
                }
                if (entry.status != "PENDING" || !entry.notify) notifications.cancel(entry.id, 0)
                continue
            }
            dao.recordSchedule(entry.id, entry.revision, desired)
            val pending = checkNotNull(alarmIntent(entry, desired, PendingIntent.FLAG_UPDATE_CURRENT))
            if (preferences.preciseOptIn && (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms())) {
                try {
                    alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, desired, pending)
                    continue
                } catch (_: SecurityException) {
                    // Permission may be revoked between the capability check and scheduling.
                }
            }
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, desired, pending)
        }
    }

    suspend fun deliver(id: String, revision: Long, due: Long) = db.withTransaction {
        val now = clock.millis()
        if (!enabled() || now < due || now - due > reminderMaxDelayMillis) return@withTransaction
        val entry = dao.reminder(id) ?: return@withTransaction
        val preferences = dao.preferences() ?: ReminderPreferences()
        val local = Instant.ofEpochMilli(now).atZone(zone())
        if (!entry.allowQuietHours && preferences.quietHours().contains(local.hour * 60 + local.minute)) {
            val next = preferences.quietHours().defer(local.toLocalDateTime())
            val shifted = next.atZone(local.zone).toInstant().toEpochMilli()
            if (entry.status == "PENDING" && entry.notify && entry.revision == revision &&
                entry.deliveredAtMillis == null && entry.scheduledForMillis == due && shifted > now
            ) {
                dao.recordSchedule(id, revision, shifted)
                val pending = checkNotNull(alarmIntent(entry, shifted, PendingIntent.FLAG_UPDATE_CURRENT))
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, shifted, pending)
            }
            return@withTransaction
        }
        if (dao.markDelivered(id, revision, due, now) == 0) return@withTransaction
        val publicMessage = Notification.Builder(context, onceChannel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.notification_generic))
            .build()
        val notification = Notification.Builder(context, onceChannel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_once_heading))
            .setContentText(if (preferences.showPreview) entry.title else context.getString(R.string.notification_generic))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicMessage)
            .setAutoCancel(true)
            .setContentIntent(activityIntent(entry, edit = false))
            .addAction(Notification.Action.Builder(null, context.getString(R.string.mark_done), actionIntent(entry, completeAction)).build())
            .addAction(Notification.Action.Builder(null, context.getString(R.string.reminder_snooze), actionIntent(entry, snoozeAction)).build())
            .addAction(Notification.Action.Builder(null, context.getString(R.string.reminder_reschedule), activityIntent(entry, edit = true)).build())
            .build()
        notifications.notify(entry.id, 0, notification)
    }

    suspend fun respond(id: String, revision: Long, action: String) {
        val changed = when (action) {
            completeAction -> oneTime.finish(id, revision, complete = true)
            snoozeAction -> oneTime.snooze(id, revision, dao.preferences()?.snoozeMinutes ?: 15, zone())
            else -> false
        }
        if (changed) notifications.cancel(id, 0)
        reconcile()
    }

    private suspend fun zone(): ZoneId =
        db.dao().settings()?.zoneId?.let(ZoneId::of) ?: ZoneId.systemDefault()

    private fun alarmIntent(entry: OneTimeReminder, due: Long, flag: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            context, 0, receiverIntent(entry, reminderAction).putExtra("due", due),
            flag or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun actionIntent(entry: OneTimeReminder, action: String): PendingIntent =
        PendingIntent.getBroadcast(context, 0, receiverIntent(entry, action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun receiverIntent(entry: OneTimeReminder, action: String): Intent =
        Intent(context, GeroReminderReceiver::class.java)
            .setAction(action)
            .setData(uri(entry.id, action))
            .putExtra("revision", entry.revision)

    private fun activityIntent(entry: OneTimeReminder, edit: Boolean): PendingIntent =
        PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java)
                .setAction(openReminderId)
                .setData(uri(entry.id, if (edit) "edit" else "open"))
                .putExtra(openReminderEditor, edit)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun uri(id: String, route: String): Uri =
        Uri.Builder().scheme("gero-internal").authority("reminder").appendPath(route).appendPath(id).build()
}

class GeroReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val id = intent.data?.lastPathSegment
        val revision = intent.getLongExtra("revision", -1)
        if (action in setOf(reminderAction, completeAction, snoozeAction) && (!validReminderId(id) || revision < 0)) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val database = GeroStorage.database(context)
                val delivery = ReminderDelivery(context.applicationContext, database.reminders())
                when (action) {
                    reminderAction -> delivery.deliver(checkNotNull(id), revision, intent.getLongExtra("due", -1))
                    completeAction, snoozeAction -> delivery.respond(checkNotNull(id), revision, action)
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                    Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                        delivery.reconcile()
                        DailyAlertDelivery(context).reconcile()
                        refreshGeroWidgets(context.applicationContext)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

internal fun validReminderId(id: String?): Boolean =
    id != null && id.length == 36 && runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
