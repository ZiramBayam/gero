package com.gero.personal

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.room.withTransaction
import com.gero.personal.data.GeroStorage
import com.gero.personal.data.TodayPlan
import com.gero.personal.domain.GeroWidgetProgress
import com.gero.personal.domain.GeroWidgetRoutine
import com.gero.personal.domain.GeroWidgetRoutineLabel
import com.gero.personal.domain.GeroWidgetTarget
import com.gero.personal.domain.projectGeroWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val geroWidgetOpenToday = "com.gero.personal.OPEN_WIDGET_TODAY"

private val widgetDate = ActionParameters.Key<String>("gero_date")
private val widgetKey = ActionParameters.Key<String>("gero_routine")
private val widgetRevision = ActionParameters.Key<Long>("gero_revision")
private val widgetDateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.forLanguageTag("id-ID"))
private val widgetCompactDateFormat = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.forLanguageTag("id-ID"))

private data class WidgetUpdate(val revision: Long = 0, val staleId: GlanceId? = null)
private val widgetUpdates = MutableStateFlow(WidgetUpdate())

private data class WidgetContent(val plan: TodayPlan?, val message: Int, val largeFont: Boolean)

private suspend fun loadWidgetContent(context: Context): WidgetContent {
    val largeFont = context.resources.configuration.fontScale >= 1.4f
    return try {
        WidgetContent(geroDailyStore(context).loadToday(), R.string.gero_widget_no_plan, largeFont)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        WidgetContent(null, R.string.gero_widget_unavailable, largeFont)
    }
}

private fun TodayPlan.widgetProgress(): GeroWidgetProgress = projectGeroWidget(
    date.toString(),
    items.map { GeroWidgetRoutine(it.routineKey, it.required, it.status, it.revision) },
    shouldCheckIn,
)

private abstract class GeroWidget(private val showToday: Boolean) : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val startedAt = widgetUpdates.value
        val initial = loadWidgetContent(context)
        updateWidgetAlarmSafely(context)
        provideContent {
            val content by produceState(initial to startedAt.staleId, id) {
                widgetUpdates.collect { update ->
                    if (update != startedAt) value = loadWidgetContent(context) to update.staleId
                }
            }
            GeroWidgetCard(content.first, showToday, content.second == id)
        }
    }
}

private class GeroProgressWidget : GeroWidget(showToday = false)
private class GeroTodayWidget : GeroWidget(showToday = true)

class GeroWidgetProgressReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GeroProgressWidget()

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        if (!hasGeroWidgets(context)) cancelWidgetAlarm(context)
    }
}

class GeroWidgetTodayReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GeroTodayWidget()

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        if (!hasGeroWidgets(context)) cancelWidgetAlarm(context)
    }
}

class GeroWidgetDone : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val date = parameters[widgetDate]
        val key = parameters[widgetKey]
        val revision = parameters[widgetRevision]
        val completed = if (date == null || key == null || revision == null) {
            false
        } else {
            try {
                val store = geroDailyStore(context)
                GeroStorage.database(context).withTransaction {
                    val today = store.loadToday() ?: return@withTransaction false
                    val target = GeroWidgetTarget(date, key, revision)
                    today.widgetProgress().allows(target) && store.complete(target.date, target.key) != null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }
        refreshGeroWidgets(context, staleId = glanceId.takeUnless { completed })
    }
}

internal suspend fun refreshGeroWidgets(context: Context, staleId: GlanceId? = null) {
    if (!hasGeroWidgets(context)) return
    widgetUpdates.update { WidgetUpdate(it.revision + 1, staleId) }
    for (widget in listOf(GeroProgressWidget(), GeroTodayWidget())) {
        try {
            widget.updateAll(context)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A launcher can remove a widget while a refresh is queued.
        }
    }
    updateWidgetAlarmSafely(context)
}

@Composable
@OptIn(ExperimentalGlanceApi::class)
private fun GeroWidgetCard(content: WidgetContent, showToday: Boolean, stale: Boolean) {
    val context = LocalContext.current
    val width = LocalSize.current.width
    val largeFont = content.largeFont
    val compact = width < 215.dp || largeFont
    val open = actionStartActivity(
        Intent(context, MainActivity::class.java).setAction(geroWidgetOpenToday)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    )
    val plan = content.plan
    val modifier = GlanceModifier.fillMaxSize().appWidgetBackground()
        .background(R.color.gero_widget_surface).cornerRadius(18.dp)
        .clickable(open).padding(if (compact) 9.dp else 12.dp)
    Column(modifier, verticalAlignment = Alignment.CenterVertically) {
        when {
            stale -> {
                WidgetText(context.getString(R.string.gero_widget_changed), bold = true, maxLines = 2)
                WidgetText(context.getString(R.string.gero_widget_open_today), R.color.gero_widget_lime)
            }
            plan == null -> {
                WidgetText(context.getString(R.string.app_name), R.color.gero_widget_lime, bold = true)
                WidgetText(context.getString(content.message), maxLines = 2)
                if (!largeFont) WidgetText(context.getString(R.string.gero_widget_open), R.color.gero_widget_muted)
            }
            showToday -> TodayWidgetContent(plan, compact, largeFont)
            else -> {
                WidgetText(context.getString(R.string.app_name), R.color.gero_widget_lime, bold = true)
                WidgetText(context.getString(R.string.gero_widget_streak, plan.streak.current), size = if (largeFont) 17 else 26, bold = true)
                WidgetText(widgetProgressLabel(context, plan.widgetProgress(), compact), R.color.gero_widget_muted, size = 12, maxLines = 2)
            }
        }
    }
}

@Composable
private fun TodayWidgetContent(plan: TodayPlan, compact: Boolean, largeFont: Boolean) {
    val context = LocalContext.current
    val progress = plan.widgetProgress()
    val next = progress.next
    WidgetText(plan.date.format(if (compact) widgetCompactDateFormat else widgetDateFormat), R.color.gero_widget_muted, size = 12)
    if (!compact && next != null) {
        WidgetText(context.getString(R.string.gero_widget_next), bold = true)
    }
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val label = if (next == null) R.string.gero_widget_complete else next.label
        Column(GlanceModifier.defaultWeight()) {
            WidgetText(context.getString(label), bold = compact, maxLines = if (largeFont) 1 else 2)
        }
        val target = progress.target
        if (target != null && !compact) {
            WidgetDoneButton(actionRunCallback<GeroWidgetDone>(actionParametersOf(
                widgetDate to target.date, widgetKey to target.key, widgetRevision to target.revision,
            )))
        }
    }
    if (!largeFont) Spacer(GlanceModifier.height(3.dp))
    WidgetText(widgetProgressLabel(context, progress, compact), R.color.gero_widget_muted, size = 12)
}

@Composable
private fun WidgetDoneButton(action: Action) {
    val context = LocalContext.current
    Text(
        text = context.getString(R.string.gero_widget_done),
        style = TextStyle(color = ColorProvider(Color(context.getColor(R.color.gero_widget_forest))), fontSize = 13.sp, fontWeight = FontWeight.Bold),
        modifier = GlanceModifier.clickable(action).background(R.color.gero_widget_lime)
            .cornerRadius(10.dp).padding(horizontal = 14.dp, vertical = 12.dp),
        maxLines = 1,
    )
}

@Composable
private fun WidgetText(text: String, color: Int = R.color.gero_widget_ink, size: Int = 14, bold: Boolean = false, maxLines: Int = 1) {
    val textColor = Color(LocalContext.current.getColor(color))
    Text(
        text = text,
        style = TextStyle(color = ColorProvider(textColor), fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal),
        maxLines = maxLines,
    )
}

private fun widgetProgressLabel(context: Context, progress: GeroWidgetProgress, compact: Boolean): String =
    if (progress.required == 0) {
        context.getString(R.string.gero_widget_no_required)
    } else {
        context.getString(if (compact) R.string.gero_widget_progress_short else R.string.gero_widget_progress, progress.completed, progress.required)
    }

private val GeroWidgetRoutineLabel.label: Int
    get() = when (this) {
        GeroWidgetRoutineLabel.MORNING -> R.string.gero_widget_morning
        GeroWidgetRoutineLabel.EVENING -> R.string.gero_widget_evening
        GeroWidgetRoutineLabel.CARE -> R.string.gero_widget_care
    }

private fun hasGeroWidgets(context: Context): Boolean {
    val manager = AppWidgetManager.getInstance(context)
    return manager.getAppWidgetIds(ComponentName(context, GeroWidgetProgressReceiver::class.java)).isNotEmpty() ||
        manager.getAppWidgetIds(ComponentName(context, GeroWidgetTodayReceiver::class.java)).isNotEmpty()
}

private fun widgetPendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
    context, 0, Intent(context, GeroWidgetRefreshReceiver::class.java),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

private fun cancelWidgetAlarm(context: Context) {
    context.getSystemService(AlarmManager::class.java).cancel(widgetPendingIntent(context))
}

private suspend fun updateWidgetAlarmSafely(context: Context) {
    try {
        if (!hasGeroWidgets(context)) return
        val settings = GeroStorage.database(context).dao().settings() ?: run {
            cancelWidgetAlarm(context)
            return
        }
        val zone = ZoneId.of(settings.zoneId)
        val midnight = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, midnight, widgetPendingIntent(context))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // The next app open or launcher update reconciles a missed day change.
    }
}

class GeroWidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                refreshGeroWidgets(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}
