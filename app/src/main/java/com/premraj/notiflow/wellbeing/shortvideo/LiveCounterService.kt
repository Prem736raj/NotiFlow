package com.premraj.notiflow.wellbeing.shortvideo

import android.app.*
import android.content.*
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.R
import com.premraj.notiflow.wellbeing.extras.*
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

@AndroidEntryPoint
class LiveCounterService : Service() {
    @Inject lateinit var repository: ShortVideoRepository
    @Inject lateinit var settings: ShortSettings
    @Inject lateinit var extras: ExtrasSettings
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    override fun onCreate() {
        super.onCreate()
        startForeground(6802, notification(this, getString(R.string.wb_counter_wait)))
        scope.launch {
            combine(settings.options, repository.totals(), ShortVideoAccessibilityService.connected, extras.flow) { options, totals, connected, presentation ->
                val local = WellbeingLocales.context(this@LiveCounterService, presentation.language)
                val text = if (!connected) local.getString(R.string.wb_disconnected) else
                    local.getString(R.string.wb_counter_values, totals.getOrNull(0)?.today ?: 0,
                        totals.getOrNull(1)?.today ?: 0, totals.getOrNull(2)?.today ?: 0)
                options.enabled to notification(local, text)
            }.collect { (enabled, notification) ->
                if (!enabled) { stopSelf(); return@collect }
                getSystemService(NotificationManager::class.java).notify(6802, notification)
            }
        }
    }
    private fun notification(local: Context, text: String): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("short-counter", local.getString(R.string.wb_counter_channel), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, LiveCounterService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, "short-counter").setSmallIcon(R.drawable.ic_notiflow)
            .setContentTitle(local.getString(R.string.wb_counter_title)).setContentText(text).setOnlyAlertOnce(true)
            .setContentIntent(open).setOngoing(true).addAction(0, local.getString(R.string.wb_shortvideo_stop_counting), stop).build()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            scope.launch { settings.set("enabled", false); stopSelf() }
            return START_NOT_STICKY
        }
        // System recreation re-reads persisted consent; the collector stops when disabled.
        return START_STICKY
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
}
