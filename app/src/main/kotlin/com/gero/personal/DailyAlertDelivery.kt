package com.gero.personal

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.room.withTransaction
import com.gero.personal.data.CustomHabitsStore
import com.gero.personal.data.GeroStorage
import com.gero.personal.data.OutdoorSession
import com.gero.personal.data.ReminderPreferences
import com.gero.personal.data.ScheduledAlert
import com.gero.personal.domain.CareProductStatus
import com.gero.personal.domain.DayMode
import com.gero.personal.domain.HabitMeasure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

internal const val dailyAlertOpen = "com.gero.personal.OPEN_DAILY_ALERT"
internal const val dailyAlertGroup = "com.gero.personal.ALERT_GROUP"
internal const val dailyAlertTarget = "com.gero.personal.ALERT_TARGET"
private const val deliverAlert = "deliver"
private const val snoozeAlert = "snooze"
private const val finishAlert = "done"
private val alertId = Regex("[0-9A-Za-z_/.-]{1,130}")

internal class DailyAlertDelivery(context: Context, private val clock: Clock = Clock.systemUTC()) {
    private val app = context.applicationContext
    private val db = GeroStorage.database(app)
    private val dao = db.alerts()
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val planStore = geroDailyStore(app)

    suspend fun reconcile() = db.withTransaction {
        val active = dao.all().associateBy { it.id }
        val settings = db.dao().settings()
        val zone = settings?.zoneId?.let(ZoneId::of) ?: ZoneId.systemDefault()
        val now = LocalDateTime.now(clock.withZone(zone))
        val dates = listOf(now.toLocalDate(), now.toLocalDate().plusDays(1))
        val channelsEnabled = settings != null && notificationPermission(app) && notifications.areNotificationsEnabled()
        val prefs = db.reminders().preferences() ?: ReminderPreferences()
        val stockTags = if (channelsEnabled && prefs.stockNudge) currentStockTags() else emptySet()
        val candidates = if (channelsEnabled) dates.flatMap { candidates(it, now, zone, prefs) } else emptyList()
        val wanted = candidates.associateBy { it.id }
        for (previous in active.values) {
            if (previous.group == "stock" && previous.delivered) {
                if (previous.target !in stockTags) {
                    notifications.cancel(previous.id, 0)
                    dao.delete(previous.id)
                }
                continue
            }
            if (previous.id !in wanted && (!previous.delivered || previous.date < now.toLocalDate().minusDays(7).toString())) {
                cancelAlarm(previous)
                notifications.cancel(previous.id, 0)
                dao.delete(previous.id)
            } else if (previous.id !in wanted && previous.delivered) {
                notifications.cancel(previous.id, 0)
            }
        }
        for (candidate in candidates) {
            val old = active[candidate.id]
            if (old?.delivered == true) continue
            val next = old?.takeIf {
                (it.snoozed || it.group == "stock") && it.millis + 2 * 60 * 60 * 1000L > clock.millis()
            } ?: candidate
            if (next.millis <= clock.millis()) {
                if (old != null && next.millis != old.millis) {
                    cancelAlarm(old)
                    dao.delete(old.id)
                }
                continue
            }
            if (old != next) dao.save(next)
            arm(next)
        }
    }

    private suspend fun currentStockTags(): Set<String> = db.careDao().products().first()
        .filter { it.status in setOf(CareProductStatus.LOW, CareProductStatus.EMPTY) }
        .map { "${it.id}-${it.status.name}" }
        .toSet()

    private suspend fun candidates(
        date: LocalDate, now: LocalDateTime, zone: ZoneId, prefs: ReminderPreferences,
    ): List<ScheduledAlert> {
        val settings = db.dao().settings() ?: return emptyList()
        val today = now.toLocalDate()
        val plan = if (date == today) planStore.loadToday() else null
        val protected = plan?.mode == DayMode.RECOVERY || plan?.protection == "PROTECTED"
        val alerts = mutableListOf<ScheduledAlert>()
        fun add(group: String, minute: Int, target: String? = null, keySuffix: String? = target) {
            val local = date.atStartOfDay().plusMinutes(minute.toLong())
            val time = prefs.quietHours().defer(local)
            if (time.toLocalDate() == date) {
                val id = listOfNotNull(date.toString(), group, keySuffix).joinToString("/")
                alerts += ScheduledAlert(id, date.toString(), group, target, time.atZone(zone).toInstant().toEpochMilli())
            }
        }
        val groupMinutes = if (plan != null) {
            plan.items.filter { it.required && it.status == "PENDING" }.groupBy { it.routineKey.substringAfterLast('_') }
                .mapValues { (_, items) -> items.mapNotNull { it.scheduledMinute }.minOrNull() }
        } else {
            val bit = 1 shl (date.dayOfWeek.value - 1)
            planStore.templates(date).filter { it.enabled && it.required && it.weekdays and bit != 0 }
                .groupBy { it.key.substringAfterLast('_') }.mapValues { (_, items) -> items.mapNotNull { it.scheduledMinute }.minOrNull() }
        }
        if (settings.remindersEnabled && !protected) {
            if ("am" in groupMinutes) add("am", groupMinutes["am"] ?: settings.wakeMinutes)
            if ("pm" in groupMinutes) add("pm", groupMinutes["pm"] ?: (settings.bedtimeMinutes + 1320) % 1440)
            if (prefs.streakNudge && groupMinutes.isNotEmpty()) add("streak", (prefs.quietStart - 30).coerceAtLeast(0))
        }
        val key = date.toString()
        if (prefs.mealNudge && db.nutritionDao().journeyMeals(key, key).isEmpty()) add("meal", 12 * 60)
        val activity = db.journeyLogs().records(key, key).any { it.kind == "ACTIVITY" }
        if (prefs.movementNudge && !protected && !activity) add("movement", prefs.movementMinute)
        if (prefs.activeBreaks && !protected) {
            val cadence = prefs.breakMinutes.coerceIn(60, 90)
            for (minute in (prefs.focusStart + cadence) until prefs.focusEnd step cadence) {
                add("break", minute, keySuffix = minute.toString())
            }
        }
        if (prefs.maintenanceNudge && !protected &&
            db.careDao().maintenance().first().any { task -> task.nextDue?.let { it <= key } == true }
        ) add("maintenance", 18 * 60)
        if (prefs.reviewNudge) {
            val schedule = db.coaching().settings()
            if (date.dayOfWeek.value == (schedule?.weekday ?: 7)) add("review", schedule?.minuteOfDay ?: 19 * 60)
        }
        if (prefs.stockNudge && date == today) {
            val delivered = dao.all().filter { it.group == "stock" && it.delivered }.mapNotNull { it.target }.toSet()
            for (tag in currentStockTags() - delivered) {
                add("stock", (now.hour * 60 + now.minute + 2).coerceAtMost(1439), tag)
            }
        }
        if (!protected) {
            val habits = CustomHabitsStore(db, db.habits(), clock).overview(date, plan?.mode ?: DayMode.NORMAL)
            for (habit in habits) {
                val config = habit.today ?: continue
                val time = config.reminderMinutes ?: continue
                if (habit.visibleToday && config.scheduled(date) && habit.totalToday < config.target && !habit.skippedToday) {
                    add("habit", time, habit.id)
                }
            }
        }
        val outdoor = dao.outdoor()
        if (outdoor != null && outdoor.date == key && outdoor.nextAtMillis < outdoor.endsAtMillis &&
            outdoor.endsAtMillis > clock.millis()
        ) {
            val time = Instant.ofEpochMilli(outdoor.nextAtMillis).atZone(zone)
            add("spf", time.hour * 60 + time.minute, keySuffix = outdoor.nextAtMillis.toString())
        }
        return alerts.filter { notifications.getNotificationChannel(channel(it.group))?.importance != NotificationManager.IMPORTANCE_NONE }
    }

    suspend fun handle(id: String, operation: String, expected: Long) {
        db.withTransaction {
            val value = dao.find(id) ?: return@withTransaction
            if (value.millis != expected) return@withTransaction
            val zone = db.dao().settings()?.zoneId?.let(ZoneId::of) ?: return@withTransaction
            val now = LocalDateTime.now(clock.withZone(zone))
            val date = now.toLocalDate()
            if (value.date != date.toString()) return@withTransaction
            val prefs = db.reminders().preferences() ?: ReminderPreferences()
            val valid = if (value.group == "stock") {
                prefs.stockNudge && value.target in currentStockTags() &&
                    notifications.getNotificationChannel("stock")?.importance != NotificationManager.IMPORTANCE_NONE
            } else {
                candidates(date, now, zone, prefs).any { it.id == value.id }
            }
            if (!valid || !notificationPermission(app) || !notifications.areNotificationsEnabled()) return@withTransaction
            when (operation) {
                deliverAlert -> {
                    if (value.delivered || clock.millis() < expected || clock.millis() - expected > 2 * 60 * 60 * 1000L) return@withTransaction
                    if (prefs.quietHours().contains(now.hour * 60 + now.minute)) return@withTransaction
                    val ordinary = setOf("am", "pm", "streak", "meal", "movement")
                    if (value.group in ordinary && dao.all().count { it.date == value.date && it.group in ordinary && it.delivered } >= prefs.dailyNudgeLimit) return@withTransaction
                    dao.save(value.copy(delivered = true))
                    post(value, prefs.showPreview)
                }
                snoozeAlert -> {
                    if (!value.delivered) return@withTransaction
                    val time = prefs.quietHours().defer(now.plusMinutes(prefs.snoozeMinutes.toLong()))
                    if (time.toLocalDate() != date) return@withTransaction
                    val next = value.copy(millis = time.atZone(zone).toInstant().toEpochMilli(), delivered = false, snoozed = true)
                    dao.save(next)
                    notifications.cancel(value.id, 0)
                    arm(next)
                }
                finishAlert -> {
                    if (value.group != "habit" || !value.delivered) return@withTransaction
                    val target = value.target ?: return@withTransaction
                    val template = db.habits().template(target, value.date)?.version()?.config ?: return@withTransaction
                    if (template.measure != HabitMeasure.DONE) return@withTransaction
                    val key = java.util.UUID.nameUUIDFromBytes(value.id.toByteArray()).toString()
                    CustomHabitsStore(db, db.habits(), clock).addSession(key, target, date, date, 1, "")
                    notifications.cancel(value.id, 0)
                }
            }
        }
        reconcile()
    }

    suspend fun startOutdoor() = db.withTransaction {
        val zone = db.dao().settings()?.zoneId?.let(ZoneId::of) ?: return@withTransaction
        val now = clock.instant().atZone(zone)
        val end = now.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        dao.startOutdoor(OutdoorSession(date = now.toLocalDate().toString(), startedAtMillis = clock.millis(),
            nextAtMillis = clock.millis() + 2 * 60 * 60 * 1000, endsAtMillis = end))
    }

    suspend fun stopOutdoor() = dao.stopOutdoor()

    suspend fun clear(previous: List<ScheduledAlert> = emptyList()) {
        for (alert in (previous + dao.all()).distinctBy { it.id }) {
            cancelAlarm(alert)
            notifications.cancel(alert.id, 0)
            dao.delete(alert.id)
        }
        dao.stopOutdoor()
    }

    private suspend fun post(value: ScheduledAlert, preview: Boolean) {
        val detail = when (value.group) {
            "am" -> R.string.alert_am
            "pm", "streak" -> R.string.alert_pm
            "meal" -> R.string.alert_meal
            "movement", "break" -> R.string.alert_movement
            "maintenance", "stock" -> R.string.alert_maintenance
            "review" -> R.string.alert_review
            "habit" -> R.string.alert_habit
            else -> R.string.alert_spf
        }
        val selectedChannel = channel(value.group)
        val open = PendingIntent.getActivity(
            app, 0,
            Intent(app, MainActivity::class.java).setAction(dailyAlertOpen)
                .setData(Uri.Builder().scheme("gero-internal").authority("alert").appendPath(value.id).build())
                .putExtra(dailyAlertGroup, value.group).putExtra(dailyAlertTarget, value.target)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val visibility = Notification.Builder(app, selectedChannel)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(app.getString(R.string.app_name))
            .setContentText(app.getString(R.string.notification_generic)).build()
        val builder = Notification.Builder(app, selectedChannel)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(app.getString(R.string.app_name))
            .setContentText(app.getString(if (preview) detail else R.string.notification_generic))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(visibility)
            .setAutoCancel(true).setContentIntent(open)
            .addAction(Notification.Action.Builder(
                null, app.getString(R.string.reminder_snooze), checkNotNull(action(value, snoozeAlert)),
            ).build())
        val kind = value.target?.takeIf { value.group == "habit" }?.let { db.habits().template(it, value.date)?.measure }
        if (kind == HabitMeasure.DONE.name) {
            builder.addAction(Notification.Action.Builder(
                null, app.getString(R.string.mark_done), checkNotNull(action(value, finishAlert)),
            ).build())
        }
        notifications.notify(value.id, 0, builder.build())
    }

    private fun channel(group: String): String = when (group) {
        "movement", "break" -> "movement"
        "maintenance", "review", "stock", "habit", "spf" -> group
        else -> "routine"
    }

    private fun arm(value: ScheduledAlert) {
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, value.millis, checkNotNull(action(value, deliverAlert)))
    }

    private fun cancelAlarm(value: ScheduledAlert) {
        action(value, deliverAlert, PendingIntent.FLAG_NO_CREATE)?.let(alarms::cancel)
    }

    private fun action(value: ScheduledAlert, operation: String, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT): PendingIntent? =
        PendingIntent.getBroadcast(
            app, 0, Intent(app, GeroDailyAlertReceiver::class.java).setAction(operation)
                .setData(Uri.Builder().scheme("gero-internal").authority("alert").appendPath(value.id).build())
                .putExtra("expected", value.millis),
            PendingIntent.FLAG_IMMUTABLE or flags,
        )
}

class GeroDailyAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val operation = intent.action?.takeIf { it in setOf(deliverAlert, snoozeAlert, finishAlert) } ?: return
        val id = intent.data?.lastPathSegment?.takeIf(alertId::matches) ?: return
        val expected = intent.getLongExtra("expected", -1L)
        if (expected < 0) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                DailyAlertDelivery(context).handle(id, operation, expected)
            } finally {
                pending.finish()
            }
        }
    }
}
