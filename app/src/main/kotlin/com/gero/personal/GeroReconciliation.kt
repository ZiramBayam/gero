package com.gero.personal

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.gero.personal.data.GeroStorage
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

private const val recurringWork = "gero-reconciliation"

class GeroReconciliation(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        val db = GeroStorage.database(applicationContext)
        if (db.dao().settings() != null) {
            ReminderDelivery(applicationContext, db.reminders()).reconcile()
            DailyAlertDelivery(applicationContext).reconcile()
            refreshGeroWidgets(applicationContext)
        }
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Result.retry()
    }
}

internal fun keepGeroReconciled(context: Context, enabled: Boolean) {
    val work = WorkManager.getInstance(context)
    if (enabled) {
        work.enqueueUniquePeriodicWork(
            recurringWork, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<GeroReconciliation>(6, TimeUnit.HOURS).build(),
        )
    } else {
        work.cancelUniqueWork(recurringWork)
    }
}
