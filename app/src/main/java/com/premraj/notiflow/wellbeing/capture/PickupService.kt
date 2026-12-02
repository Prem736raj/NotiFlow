package com.premraj.notiflow.wellbeing.capture

import android.app.*
import android.content.*
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.R
import com.premraj.notiflow.wellbeing.data.WellbeingRepository
import com.premraj.notiflow.wellbeing.extras.*
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.Channel

@AndroidEntryPoint
class PickupService : Service() {
    @Inject lateinit var repository: WellbeingRepository
    @Inject lateinit var extras: ExtrasSettings
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val events = Channel<Pair<String, Long>>(64)
    private var registered = false
    private var foreground = false
    private var observation: Job? = null
    @Volatile private var stopping = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (stopping || !registered) return
            val kind = when (intent.action) {
                Intent.ACTION_SCREEN_ON -> "PICKUP"
                Intent.ACTION_USER_PRESENT -> "UNLOCK"
                else -> return
            }
            if (!events.trySend(kind to System.currentTimeMillis()).isSuccess) scope.launch { problem(CaptureIssue.QUEUE) }
        }
    }
    private suspend fun problem(value: CaptureIssue) {
        issue.value = value
        try { repository.settings.captureIssue(value) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Preserve in-memory failure status even if preferences cannot be written. */ }
    }
    override fun onCreate() {
        super.onCreate()
        try { startForeground(6801, notification(this)); foreground = true }
        catch (_: Exception) { issue.value = CaptureIssue.START; stopSelf(); return }
        scope.launch { try { extras.flow.collect { options ->
            if (!stopping) getSystemService(NotificationManager::class.java).notify(6801,
                notification(WellbeingLocales.context(this@PickupService, options.language)))
        } } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Keep the initial notification if localisation is unavailable. */ } }
        scope.launch {
            for ((kind, at) in events) if (!stopping) {
                try {
                    if (repository.recordDevice(kind, at) && issue.value == CaptureIssue.STORAGE) problem(CaptureIssue.NONE)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { problem(CaptureIssue.STORAGE) }
            }
        }
    }
    private fun notification(local: Context): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("wellbeing-capture", local.getString(R.string.wb_capture_channel), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, PickupService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, "wellbeing-capture")
            .setSmallIcon(R.drawable.ic_notiflow).setContentTitle(local.getString(R.string.wb_capture_title))
            .setContentText(local.getString(R.string.wb_capture_body)).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open).setOngoing(true).addAction(0, local.getString(R.string.wb_stop), stop).build()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foreground) return START_NOT_STICKY
        if (intent?.action == ACTION_STOP) {
            stopping = true; running.value = false
            scope.launch {
                try { repository.settings.setCapture(false) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { problem(CaptureIssue.STORAGE) }
                finally { finish() }
            }
            return START_NOT_STICKY
        }
        if (stopping) return START_NOT_STICKY
        if (observation?.isActive != true) observation = scope.launch {
            try {
                val prefs = repository.settings
                if (!CapturePolicy.mayObserve(prefs.consent(), repository.hasAccess(), prefs.captureEnabled())) {
                    if (!repository.hasAccess() || !prefs.consent()) prefs.setCapture(false)
                    finish(); return@launch
                }
                problem(CaptureIssue.NONE)
                withContext(Dispatchers.Main) {
                    if (!stopping && !registered) {
                        ContextCompat.registerReceiver(this@PickupService, receiver,
                            IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) },
                            ContextCompat.RECEIVER_NOT_EXPORTED)
                        registered = true; running.value = true
                    }
                }
                if (stopping) return@launch
                prefs.captureStarted(System.currentTimeMillis())
                launch {
                    try { prefs.flow.collect {
                        if (!prefs.consent() || !prefs.captureEnabled()) finish()
                    } }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { problem(CaptureIssue.STORAGE); finish() }
                }
                var heartbeatAt = android.os.SystemClock.elapsedRealtime()
                while (isActive && !stopping) {
                    if (!repository.hasAccess()) { prefs.setCapture(false); finish(); break }
                    if (android.os.SystemClock.elapsedRealtime() - heartbeatAt >= 30_000) {
                        prefs.pickupHeartbeat(System.currentTimeMillis())
                        heartbeatAt = android.os.SystemClock.elapsedRealtime()
                    }
                    delay(2000)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { problem(CaptureIssue.STORAGE); finish() }
        }
        // Android may recreate us with a null intent. Re-read consent/intent; never set it true here.
        return START_STICKY
    }
    private suspend fun finish() {
        stopping = true; running.value = false
        withContext(Dispatchers.Main) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    }
    override fun onDestroy() {
        stopping = true
        if (registered) unregisterReceiver(receiver)
        running.value = false
        events.close(); scope.cancel()
        // Keep saved intent after ordinary destruction; explicit Stop/revocation clears it first.
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object {
        const val ACTION_STOP = "STOP"
        val running = MutableStateFlow(false)
        val issue = MutableStateFlow(CaptureIssue.NONE)
    }
}
