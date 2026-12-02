package com.premraj.notiflow.work

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.R
import com.premraj.notiflow.appGraph
import com.premraj.notiflow.data.MetricsTracker
import com.premraj.notiflow.util.NotificationChannels
import com.premraj.notiflow.util.NotificationPosting
import kotlin.coroutines.cancellation.CancellationException

class ReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_NOTIFICATION_ID, -1L)
        if (id <= 0) return Result.failure()
        val scheduledAt = inputData.getLong(KEY_REMINDER_AT, -1L)
        if (!NotificationPosting.canPost(applicationContext, NotificationChannels.REMINDERS)) {
            // Keep the due reminder in Later with its original time. Home shows
            // overdue reminders so they remain actionable when alerts are blocked.
            return Result.success()
        }

        val notificationId = NotificationPosting.safeNotificationId(id, 10_000)
        return runCatching {
            val delivered = applicationContext.appGraph.store.deliverReminderIfCurrent(
                id, scheduledAt.takeIf { it > 0 }
            ) { item ->
                val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_OPEN_NOTIFICATION_ID, id)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pendingIntent = PendingIntent.getActivity(
                    applicationContext,
                    NotificationPosting.safeNotificationId(id, 20_000),
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val content = reminderContent(item, applicationContext.appGraph.preferences.hideSensitivePreviews)

                val publicVersion = NotificationCompat.Builder(applicationContext, NotificationChannels.REMINDERS)
                    .setSmallIcon(R.drawable.ic_notiflow)
                    .setContentTitle(applicationContext.getString(R.string.reminder_notification_title))
                    .setContentText(applicationContext.getString(R.string.reminder_public_text))
                    .build()

                val notification = NotificationCompat.Builder(applicationContext, NotificationChannels.REMINDERS)
                    .setSmallIcon(R.drawable.ic_notiflow)
                    .setContentTitle(content?.let { applicationContext.getString(R.string.reminder_source_title, it.source) }
                        ?: applicationContext.getString(R.string.reminder_notification_title))
                    .setContentText(content?.title ?: applicationContext.getString(R.string.reminder_sensitive_text))
                    .setStyle(
                        NotificationCompat.BigTextStyle().bigText(
                            if (content == null) applicationContext.getString(R.string.reminder_sensitive_expanded)
                            else content.body ?: applicationContext.getString(R.string.reminder_no_preview)
                        )
                    )
                    .setContentIntent(pendingIntent)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setPublicVersion(publicVersion)
                    .build()

                postNotification(notificationId, notification)
            }
            if (delivered) {
                MetricsTracker.recordEvent(applicationContext, MetricsTracker.EVENT_REMINDER_DELIVERED)
            }
        }.fold(
            onSuccess = { Result.success() },
            onFailure = { error ->
                if (error is CancellationException) throw error
                Result.retry()
            }
        )
    }

    @SuppressLint("MissingPermission")
    private fun postNotification(id: Int, notification: android.app.Notification) {
        NotificationManagerCompat.from(applicationContext).notify(id, notification)
    }

    companion object {
        const val KEY_NOTIFICATION_ID = "notification_id"
        const val KEY_REMINDER_AT = "reminder_at"
    }
}
