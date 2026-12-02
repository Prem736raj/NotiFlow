package com.premraj.notiflow.wellbeing.capture

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.premraj.notiflow.wellbeing.data.WellbeingEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException

/** Application/worker startup restores work only. A visible Activity may restore prior observation intent. */
object CaptureRecovery {
    private fun graph(context: Context) = EntryPointAccessors.fromApplication(context.applicationContext, WellbeingEntryPoint::class.java)
    suspend fun restoreWork(context: Context) {
        if (graph(context).settings().consent()) UsageRefreshWorker.schedule(context) else UsageRefreshWorker.cancel(context)
    }
    suspend fun start(context: Context, explicit: Boolean = false, resetError: Boolean = false, visible: () -> Boolean = { true }): Boolean {
        val repository = graph(context).repository()
        val settings = repository.settings
        if (!settings.consent() || !repository.hasAccess()) { settings.setCapture(false); return false }
        if (explicit) settings.setCapture(true)
        if (!settings.captureEnabled() || !visible()) return false
        if (PickupService.running.value) {
            // An explicit retry acknowledges a previous transient collection error.
            if (resetError) {
                settings.captureIssue(CaptureIssue.NONE)
                PickupService.issue.value = CaptureIssue.NONE
            }
            return true
        }
        return try {
            ContextCompat.startForegroundService(context, Intent(context, PickupService::class.java)); true
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            PickupService.issue.value = CaptureIssue.START
            settings.captureIssue(CaptureIssue.START); false
        }
    }
    suspend fun stop(context: Context) {
        graph(context).settings().setCapture(false)
        context.stopService(Intent(context, PickupService::class.java))
    }
}
