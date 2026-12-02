package com.premraj.notiflow.wellbeing.protection

import android.Manifest
import android.app.*
import android.app.admin.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.R
import com.premraj.notiflow.wellbeing.extras.WellbeingLocales
import com.premraj.notiflow.wellbeing.data.WellbeingEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

object ProtectionHealth {
    suspend fun heartbeat(settings: ProtectionSettings) {
        val o = settings.flow.first()
        val healthy = (o.vpn || o.browser) && (!o.vpn || (LocalDnsVpnService.running.value && LocalDnsVpnService.upstreamReady.value)) && (!o.browser || BrowserProtectionService.connected.value)
        settings.heartbeat(healthy, System.currentTimeMillis())
        if (o.vpn && LocalDnsVpnService.running.value) settings.set("alerted:vpn", false)
        if (o.browser && BrowserProtectionService.connected.value) settings.set("alerted:browser", false)
    }
    fun browserEnabled(context: Context): Boolean = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        ?.split(':')?.any { ComponentName.unflattenFromString(it) == ComponentName(context, BrowserProtectionService::class.java) } == true
}
object ProtectionAlerts {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    fun adminEnabled(context: Context, finished: () -> Unit) {
        val app = context.applicationContext
        scope.launch {
            try {
                EntryPointAccessors.fromApplication(app, WellbeingEntryPoint::class.java)
                    .protectionSettings().rearmDisabled("admin")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Never log endpoint or event data. */ }
            finally { finished() }
        }
    }
    fun disabled(context: Context, component: String, force: Boolean = false) {
        val app = context.applicationContext
        scope.launch {
            try {
            val settings = EntryPointAccessors.fromApplication(app, WellbeingEntryPoint::class.java).protectionSettings()
            val generation = settings.partnerGeneration()
            val o = settings.flow.first()
            val expected = when (component) { "vpn" -> o.vpn; "browser" -> o.browser; else -> true }
            if ((!expected && !force) || !settings.markDisabled(component)) return@launch
            settings.heartbeat(false, System.currentTimeMillis())
            local(app, R.string.wb_protection_disabled, component)
            if (o.partner && o.webhookSet) WorkManager.getInstance(app).enqueue(
                OneTimeWorkRequestBuilder<PartnerAlertWorker>().setInputData(workDataOf("time" to System.currentTimeMillis(), "generation" to generation))
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).addTag("partner-alert").build())
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                // Never log endpoint/exception details; a background alert failure must not crash the app.
                runCatching { local(app, R.string.wb_protection_check_error) }
            }
        }
    }
    suspend fun local(context: Context, text: Int, component: String? = null) {
        val local = WellbeingLocales.saved(context)
        val body = if (component == null) local.getString(text) else local.getString(text, local.getString(when (component) {
            "vpn" -> R.string.wb_vpn_component; "browser" -> R.string.wb_browser_component; "admin" -> R.string.wb_admin_component; else -> R.string.wb_generic_component
        }))
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("protection-alerts", local.getString(R.string.wb_protection_alert_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val pending = PendingIntent.getActivity(context, 6811, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(6811, NotificationCompat.Builder(context, "protection-alerts").setSmallIcon(R.drawable.ic_notiflow)
            .setContentTitle(local.getString(R.string.wb_protection_review)).setContentText(body).setContentIntent(pending).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build())
    }
}
class PartnerAlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = EntryPointAccessors.fromApplication(applicationContext, WellbeingEntryPoint::class.java).protectionSettings()
        val options = settings.flow.first()
        if (!options.partner || !options.webhookSet) return@withContext Result.success()
        if (settings.partnerGeneration() != inputData.getString("generation")) return@withContext Result.success()
        val time = inputData.getLong("time", 0)
        if (!WebhookPolicy.eligible(time, System.currentTimeMillis(), runAttemptCount)) {
            settings.delivery("Partner delivery expired; review your endpoint"); return@withContext Result.failure()
        }
        try {
            settings.withPartnerEndpoint(inputData.getString("generation")) { endpoint ->
                currentCoroutineContext().ensureActive()
                val code = PartnerTransport.post(endpoint)
                when {
                    code in 200..299 -> { settings.delivery("Generic disable event delivered"); Result.success() }
                    WebhookPolicy.retryable(code) -> { settings.delivery("Partner delivery pending; will retry"); Result.retry() }
                    else -> { settings.delivery("Partner endpoint rejected delivery; review configuration"); Result.failure() }
                }
            } ?: Result.success() // Removed/replaced consent, including work from older app versions.
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { settings.delivery("Partner delivery pending; check endpoint and connection"); Result.retry() }
    }
}
class ProtectionMonitorWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val settings = EntryPointAccessors.fromApplication(applicationContext, WellbeingEntryPoint::class.java).protectionSettings()
        val o = settings.flow.first()
        if (o.vpn && !LocalDnsVpnService.running.value) ProtectionAlerts.disabled(applicationContext, "vpn")
        if (o.browser && !ProtectionHealth.browserEnabled(applicationContext)) ProtectionAlerts.disabled(applicationContext, "browser")
        ProtectionHealth.heartbeat(settings)
        return Result.success()
    }
    companion object {
        fun schedule(context: Context) = WorkManager.getInstance(context).enqueueUniquePeriodicWork("protection-health", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ProtectionMonitorWorker>(15, TimeUnit.MINUTES).build())
    }
}
class BlocklistUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = EntryPointAccessors.fromApplication(applicationContext, WellbeingEntryPoint::class.java)
        if (!graph.protectionSettings().flow.first().updates) return Result.success()
        return try { graph.domainLists().update(); Result.success() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { if (runAttemptCount < 3) Result.retry() else Result.failure() }
    }
    companion object {
        fun schedule(context: Context) = WorkManager.getInstance(context).enqueueUniquePeriodicWork("protection-lists", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<BlocklistUpdateWorker>(7, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build()).build())
    }
}
class ProtectionAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        val pending = goAsync()
        ProtectionAlerts.adminEnabled(context) { pending.finish() }
    }
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        context.getString(R.string.wb_admin_removal)
    override fun onDisabled(context: Context, intent: Intent) { ProtectionAlerts.disabled(context, "admin", force = true) }
}
