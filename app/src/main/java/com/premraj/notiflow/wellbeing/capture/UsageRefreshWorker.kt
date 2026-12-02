package com.premraj.notiflow.wellbeing.capture

import android.content.Context
import androidx.work.*
import com.premraj.notiflow.wellbeing.data.WellbeingEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

class UsageRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val entry = EntryPointAccessors.fromApplication(applicationContext, WellbeingEntryPoint::class.java)
        if (!entry.settings().consent()) return Result.success()
        if (!entry.repository().hasAccess()) { entry.settings().setCapture(false); return Result.success() }
        return try {
            entry.repository().refresh(java.time.LocalDate.now().minusDays(1)); entry.repository().refresh()
            com.premraj.notiflow.wellbeing.reduction.WellbeingWidget.update(applicationContext)
            Result.success()
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            if (!entry.settings().consent() || !entry.repository().hasAccess()) {
                entry.settings().setCapture(false); Result.success()
            } else if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
    companion object {
        fun schedule(context: Context): androidx.work.Operation {
            com.premraj.notiflow.wellbeing.reports.ReportWorker.schedule(context)
            return WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "wellbeing-refresh", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UsageRefreshWorker>(15, TimeUnit.MINUTES).build())
        }
        fun cancel(context: Context): androidx.work.Operation {
            com.premraj.notiflow.wellbeing.reports.ReportWorker.cancel(context)
            return WorkManager.getInstance(context).cancelUniqueWork("wellbeing-refresh")
        }
    }
}
