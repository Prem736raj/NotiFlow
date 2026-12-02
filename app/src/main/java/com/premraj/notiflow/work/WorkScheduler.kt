package com.premraj.notiflow.work

import android.content.Context
import android.app.NotificationManager
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.premraj.notiflow.data.PendingReminder
import com.premraj.notiflow.data.UserPreferences
import com.premraj.notiflow.util.NotificationChannels
import com.premraj.notiflow.util.NotificationPosting
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class WorkScheduler(
    private val context: Context,
    private val preferences: UserPreferences
) {
    private val workManager get() = WorkManager.getInstance(context)

    suspend fun scheduleReminder(notificationId: Long, atMillis: Long) {
        enqueueReminder(notificationId, atMillis, ExistingWorkPolicy.REPLACE)
    }

    private suspend fun enqueueReminder(notificationId: Long, atMillis: Long, policy: ExistingWorkPolicy) = withContext(Dispatchers.IO) {
        val delay = (atMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(
                ReminderWorker.KEY_NOTIFICATION_ID to notificationId,
                ReminderWorker.KEY_REMINDER_AT to atMillis
            ))
            .addTag(REMINDER_TAG)
            .addTag(reminderVersionTag(notificationId, atMillis))
            .build()
        workManager.enqueueUniqueWork(
            "notiflow-reminder-$notificationId",
            policy,
            request
        ).result.get(10, TimeUnit.SECONDS)
    }

    /**
     * Reconcile persisted reminders with WorkManager after startup or archive import.
     * KEEP alone can preserve an obsolete time after a crash during rescheduling;
     * unconditional REPLACE can cancel a worker already running at the correct time.
     * A version tag identifies the exact due time without inspecting worker input.
     */
    suspend fun restorePendingReminders(items: Collection<PendingReminder>) = withContext(Dispatchers.IO) {
        // Do not guess that no work exists if the query fails: REPLACE could
        // cancel an already-running worker and cause duplicate delivery.
        val activeVersions = workManager.getWorkInfosByTag(REMINDER_TAG).get(10, TimeUnit.SECONDS)
            .asSequence()
            .filterNot { it.state.isFinished }
            .flatMap { it.tags.asSequence() }
            .toSet()
        items.forEach { item ->
            if (reminderVersionTag(item.notificationId, item.remindAt) !in activeVersions) {
                enqueueReminder(item.notificationId, item.remindAt, ExistingWorkPolicy.REPLACE)
            }
        }
    }

    private fun reminderVersionTag(notificationId: Long, atMillis: Long): String =
        "notiflow-reminder-version-$notificationId-$atMillis"

    fun cancelReminder(notificationId: Long) {
        workManager.cancelUniqueWork("notiflow-reminder-$notificationId")
    }

    /** Await deletion-related cancellation before reporting completion to the user. */
    suspend fun cancelRemindersAndWait(notificationIds: Collection<Long>) = withContext(Dispatchers.IO) {
        // Submit every cancellation before waiting, so one slow operation does
        // not prevent cancellation requests for the other selected reminders.
        val operations = notificationIds.distinct().map { id ->
            workManager.cancelUniqueWork("notiflow-reminder-$id")
        }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        operations.forEach { operation ->
            val remaining = (deadline - System.nanoTime()).coerceAtLeast(0L)
            operation.result.get(remaining, TimeUnit.NANOSECONDS)
        }
    }

    suspend fun cancelAllRemindersAndWait() = withContext(Dispatchers.IO) {
        workManager.cancelAllWorkByTag(REMINDER_TAG).result.get(10, TimeUnit.SECONDS)
        Unit
    }

    /** Remove reminders already visible in the notification shade after history deletion. */
    fun dismissPostedReminders(notificationIds: Collection<Long>? = null) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val ids = notificationIds?.mapTo(mutableSetOf()) { NotificationPosting.safeNotificationId(it, 10_000) }
        manager.activeNotifications
            .filter { it.notification.channelId == NotificationChannels.REMINDERS && (ids == null || it.id in ids) }
            .forEach { manager.cancel(it.tag, it.id) }
    }

    fun scheduleDigest(updateExisting: Boolean = true) {
        if (!preferences.digestEnabled) {
            workManager.cancelUniqueWork(DIGEST_WORK)
            return
        }
        workManager.enqueueUniqueWork(
            DIGEST_WORK,
            if (updateExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            digestRequest()
        )
    }

    /**
     * Called by DigestWorker after a successful/best-effort daily run. Recomputing
     * the next local clock target avoids cumulative 24-hour periodic-work drift.
     */
    fun scheduleNextDigest() {
        if (!preferences.digestEnabled) return
        workManager.enqueueUniqueWork(
            DIGEST_WORK,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            digestRequest()
        )
    }

    fun cancelDigest() {
        workManager.cancelUniqueWork(DIGEST_WORK)
    }

    fun ensureCleanupScheduled() {
        val request = PeriodicWorkRequestBuilder<CleanupWorker>(24, TimeUnit.HOURS).build()
        workManager.enqueueUniquePeriodicWork(
            CLEANUP_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun ensureMediaScanScheduled() {
        if (!preferences.saveMediaEnabled) {
            workManager.cancelUniqueWork(MEDIA_SCAN_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<MediaScanWorker>(1, TimeUnit.HOURS).build()
        workManager.enqueueUniquePeriodicWork(
            MEDIA_SCAN_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun cancelMediaScan() {
        workManager.cancelUniqueWork(MEDIA_SCAN_WORK)
    }

    private fun digestRequest() = OneTimeWorkRequestBuilder<DigestWorker>()
        .setInitialDelay(
            millisUntilNext(preferences.digestHour, preferences.digestMinute),
            TimeUnit.MILLISECONDS
        )
        .build()

    private fun millisUntilNext(hour: Int, minute: Int): Long {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (!after(now)) add(Calendar.DAY_OF_YEAR, 1)
        }
        return (target.timeInMillis - now.timeInMillis).coerceAtLeast(1_000L)
    }

    private companion object {
        const val DIGEST_WORK = "notiflow-digest"
        const val CLEANUP_WORK = "notiflow-cleanup"
        const val REMINDER_TAG = "notiflow-reminders"
        const val MEDIA_SCAN_WORK = "notiflow-media-scan"
    }
}

