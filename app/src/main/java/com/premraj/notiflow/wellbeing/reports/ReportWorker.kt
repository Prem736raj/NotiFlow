package com.premraj.notiflow.wellbeing.reports

import android.content.Context
import androidx.work.*
import com.premraj.notiflow.wellbeing.data.WellbeingEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

class ReportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = EntryPointAccessors.fromApplication(applicationContext, WellbeingEntryPoint::class.java)
        if (!graph.settings().consent() || !graph.repository().hasAccess()) return Result.success()
        return try {
            graph.repository().refresh(LocalDate.now().minusDays(1))
            graph.repository().refresh()
            for (period in ReportPeriod.entries) {
                if (!graph.settings().consent() || !graph.repository().hasAccess()) return Result.success()
                val report = graph.reports().generate(period)
                if (graph.repository().hasAccess()) ReportNotifier(applicationContext, graph.settings()).post(report)
            }
            Result.success()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            if (!graph.settings().consent() || !graph.repository().hasAccess()) Result.success()
            else if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
    companion object {
        fun schedule(context: Context) = WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "wellbeing-reports", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ReportWorker>(12, TimeUnit.HOURS).build())
        fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork("wellbeing-reports")
    }
}
