package com.premraj.notiflow

import android.app.Application
import android.util.Log
import com.premraj.notiflow.data.NotificationStore
import com.premraj.notiflow.data.CaptureExclusionGate
import com.premraj.notiflow.data.ReminderOperationGate
import com.premraj.notiflow.data.VipOperationGate
import com.premraj.notiflow.data.UserPreferences
import com.premraj.notiflow.service.NotiFlowNotificationListener
import com.premraj.notiflow.util.NotificationChannels
import com.premraj.notiflow.widget.NotificationWidget
import com.premraj.notiflow.work.WorkScheduler
import com.premraj.notiflow.work.ReminderRecoveryCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@dagger.hilt.android.HiltAndroidApp
class NotiFlowApplication : Application() {
    lateinit var graph: AppGraph
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val reminderRecovery by lazy {
        ReminderRecoveryCoordinator(appScope,
            onFailure = { error -> Log.w("NotiFlowReminders", "Reminder recovery failed; will retry", error) }
        ) {
            graph.store.initialLoadComplete.first { it }
            graph.reminderOperationGate.run {
                graph.workScheduler.restorePendingReminders(graph.store.pendingReminders())
            }
        }
    }
    val reminderRecoveryRetrying get() = reminderRecovery.retrying

    override fun onCreate() {
        super.onCreate()
        NotiFlowNotificationListener.restoreLastCapture(this)
        graph = AppGraph(this)
        NotificationChannels.create(this)
        appScope.launch {
            try { com.premraj.notiflow.wellbeing.capture.CaptureRecovery.restoreWork(this@NotiFlowApplication) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { /* Credential storage/work scheduling may be unavailable until unlock. */ }
        }
        graph.workScheduler.ensureCleanupScheduled()
        if (graph.preferences.digestEnabled) graph.workScheduler.scheduleDigest(updateExisting = false)
        graph.workScheduler.ensureMediaScanScheduled()
        if (graph.preferences.saveMediaEnabled) {
            appScope.launch {
                runCatching {
                    com.premraj.notiflow.data.MediaSaver.scan(this@NotiFlowApplication, graph.store, graph.preferences)
                }
            }
        }
        requestReminderRecovery()
        appScope.launch {
            graph.store.initialLoadComplete.first { it }
            graph.store.revision.collect {
                NotificationWidget.update(this@NotiFlowApplication)
            }
        }
    }

    /** Recovery is shared by startup and imports, and continues while the process is alive. */
    fun requestReminderRecovery(afterFailure: Boolean = false) = reminderRecovery.request(afterFailure)
}

class AppGraph(application: Application) {
    val preferences = UserPreferences(application)
    val captureExclusionGate = CaptureExclusionGate(preferences)
    val reminderOperationGate = ReminderOperationGate()
    val vipOperationGate = VipOperationGate()
    val store = NotificationStore(application)
    val workScheduler = WorkScheduler(application, preferences)
}

val android.content.Context.appGraph: AppGraph
    get() = (applicationContext as NotiFlowApplication).graph

