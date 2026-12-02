package com.premraj.notiflow.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.os.SystemClock
import android.util.Log
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.R
import com.premraj.notiflow.appGraph
import com.premraj.notiflow.data.AutomationEngine
import com.premraj.notiflow.data.ClassificationResult
import com.premraj.notiflow.data.IncomingNotification
import com.premraj.notiflow.data.NotificationCategory
import com.premraj.notiflow.data.NotificationPriority
import com.premraj.notiflow.intelligence.ActionExtractor
import com.premraj.notiflow.intelligence.LocalIntelligence
import com.premraj.notiflow.util.NotificationChannels
import com.premraj.notiflow.util.NotificationPosting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import android.content.ComponentName
import android.provider.Settings
import com.premraj.notiflow.data.MetricsTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class NotiFlowNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val notificationEvents = Channel<NotificationEvent>(Channel.UNLIMITED)
    private var mediaObserver: android.database.ContentObserver? = null

    private sealed interface NotificationEvent {
        data class Posted(val notification: StatusBarNotification, val generation: Long) : NotificationEvent
        data class Removed(val key: String, val removedBySource: Boolean) : NotificationEvent
    }

    override fun onCreate() {
        super.onCreate()
        restoreLastCapture(applicationContext)
        runCatching { registerMediaWatcher() }
        scope.launch {
            // A remove must never overtake its earlier post while classification
            // and database writes run in the background.
            for (event in notificationEvents) {
                try {
                    when (event) {
                        is NotificationEvent.Posted -> processPosted(event.notification, event.generation)
                        is NotificationEvent.Removed -> appGraph.store.markRemoved(
                            event.key,
                            removedBySource = event.removedBySource
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Exceptions can contain sensitive values; record only coarse health metadata.
                    runCatching { recordProcessingIssue(applicationContext, System.currentTimeMillis()) }
                    Log.w("NotiFlowListener", "Could not process notification event")
                }
            }
        }
    }

    private fun registerMediaWatcher() {
        val applicationContext = this
        val saver = com.premraj.notiflow.data.MediaSaver
        val observer = saver.createObserver(applicationContext)
        runCatching {
            saver.observedUris.forEach { uri ->
                contentResolver.registerContentObserver(uri, true, observer)
            }
            mediaObserver = observer
        }.onFailure {
            runCatching {
                contentResolver.unregisterContentObserver(observer)
            }
            mediaObserver = null
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        _isServiceConnected.value = true
        rebindGate.onConnected()
        runCatching {
            MetricsTracker.recordEvent(applicationContext, MetricsTracker.EVENT_PERMISSION_ENABLED)
        }
    }

    override fun onListenerDisconnected() {
        _isServiceConnected.value = false
        if (instance === this) instance = null
        runCatching {
            MetricsTracker.recordEvent(applicationContext, MetricsTracker.EVENT_LISTENER_DISCONNECTED)
            if (!isAccessGranted(this)) {
                MetricsTracker.recordEvent(applicationContext, MetricsTracker.EVENT_PERMISSION_REVOKED)
            }
        }
        if (isAccessGranted(this) && rebindGate.tryAutomatic(SystemClock.elapsedRealtime())) {
            runCatching {
                requestRebind(ComponentName(this, NotiFlowNotificationListener::class.java))
            }
        }
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        _isServiceConnected.value = false
        if (instance === this) instance = null
        runCatching {
            mediaObserver?.let { contentResolver.unregisterContentObserver(it) }
        }
        mediaObserver = null
        notificationEvents.close()
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val generation = appGraph.captureExclusionGate.captureGeneration()
        if (sbn.packageName == packageName) return
        // Do not queue posts received while the source is excluded, even if it is later allowed.
        if (sbn.packageName in appGraph.preferences.excludedPackages()) return

        val notification = sbn.notification ?: return

        // Group summaries duplicate child notifications for an inbox/digest product.
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        // Default product policy: do not persist ongoing/foreground-service status notifications.
        if (
            sbn.isOngoing ||
            (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            (notification.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
        ) {
            return
        }

        // Callback order is preserved; processing runs on the IO consumer.
        notificationEvents.trySend(NotificationEvent.Posted(sbn, generation))
    }

    private suspend fun processPosted(sbn: StatusBarNotification, generation: Long) {
        appGraph.captureExclusionGate.processIfAllowed(sbn.packageName, generation) {
            processAllowedPost(sbn)
        }
    }

    private suspend fun processAllowedPost(sbn: StatusBarNotification) {
        val graph = appGraph

        val notification = sbn.notification ?: return
        val extras = notification.extras

        val messagingStyle =
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)

        val latestMessage = messagingStyle?.messages?.lastOrNull()

        val title = extras
            ?.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()
            ?.trim()
            ?.takeIf { it.isNotBlank() }

        val sender = latestMessage
            ?.person
            ?.name
            ?.toString()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: messagingStyle
                ?.conversationTitle
                ?.toString()
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            ?: extras
                ?.getCharSequence(Notification.EXTRA_SUB_TEXT)
                ?.toString()
                ?.trim()
                ?.takeIf { it.isNotBlank() }

        val body = latestMessage
            ?.text
            ?.toString()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: extras
                ?.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?.toString()
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            ?: extras
                ?.getCharSequence(Notification.EXTRA_TEXT)
                ?.toString()
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            ?: extras
                ?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.joinToString("\n") { it.toString() }
                ?.trim()
                ?.takeIf { it.isNotBlank() }

        val appName = runCatching {
            val info = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrElse {
            friendlyPackageFallback(sbn.packageName)
        }

        val fast = LocalIntelligence.classify(
            packageName = sbn.packageName,
            title = title,
            body = body,
            sender = sender
        )

        val personalizedFast = applyPersonalization(
            classification = fast,
            packageName = sbn.packageName,
            sender = sender
        )

        val automation = AutomationEngine.evaluate(
            rules = graph.preferences.automationRules(),
            packageName = sbn.packageName,
            title = title,
            body = body,
            sender = sender
        )

        val initial = if (automation.highPriority) {
            personalizedFast.copy(
                priority = NotificationPriority.HIGH,
                confidence = maxOf(personalizedFast.confidence, 0.9f),
                reason = "Automation rule matched"
            )
        } else {
            personalizedFast
        }

        val incoming = IncomingNotification(
            key = sbn.key,
            packageName = sbn.packageName,
            appName = appName,
            title = title,
            body = body,
            sender = sender,
            postedAt = sbn.postTime
        )

        val writeResult = graph.vipOperationGate.run {
            graph.store.upsertIncomingWithResult(
                incoming = incoming,
                classification = initial,
                isVip = graph.preferences.isVip(sbn.packageName, sender),
                expenseTrackingEnabled = graph.preferences.expenseTrackerEnabled
            )
        }
        val id = writeResult.id

        // Automatic OTP copy feature
        val otpCode = ActionExtractor.extractOtpCode(title, body)
        if (otpCode != null && graph.preferences.autoCopyOtp &&
            (initial.category == NotificationCategory.OTP || fast.category == NotificationCategory.OTP)
        ) {
            handleAutoCopyOtp(otpCode, appName, id)
        }

        graph.store.applyAutomationActionsIfActive(id, automation.pin, automation.archive)

        val stored = graph.store.get(id) ?: return
        recordLastCapture(applicationContext, System.currentTimeMillis())
        if (writeResult.expenseProcessingFailed) {
            recordProcessingIssue(applicationContext, System.currentTimeMillis())
        }
        runCatching {
            MetricsTracker.recordEvent(this, MetricsTracker.EVENT_CAPTURE_VERIFIED)
        }

        val quietBySource = sbn.packageName in graph.preferences.quietPackages()
        val quietByCategory = stored.category in graph.preferences.quietCategories()

        val sensitiveByDeterministicRules =
            otpCode != null ||
            fast.category in setOf(NotificationCategory.OTP, NotificationCategory.PAYMENT) ||
            initial.category in setOf(NotificationCategory.OTP, NotificationCategory.PAYMENT)

        val safeToSuppress =
            !sensitiveByDeterministicRules &&
            LocalIntelligence.isSafeLowValueForSuppression(stored)

        // Never destroy source notifications based on heuristic classification.
        // Only explicit user-configured quiet sources or categories are cancelled.
        val quietWouldSuppress = (quietBySource || quietByCategory) && safeToSuppress
        if (quietWouldSuppress) {
            runCatching { cancelNotification(sbn.key) }
        }
    }

    private suspend fun handleAutoCopyOtp(code: String, appName: String, notificationId: Long) {
        withContext(Dispatchers.Main.immediate) {
            runCatching {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = ClipData.newPlainText("Verification Code", code).apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        description.extras = PersistableBundle().apply {
                            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                        }
                    }
                }
                clipboard?.setPrimaryClip(clip)
            }
        }

        if (NotificationPosting.canPost(this, NotificationChannels.OTP_ALERTS)) {
            val tapIntent = PendingIntent.getActivity(
                this,
                NotificationPosting.safeNotificationId(notificationId, 80_000),
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra("notification_id", notificationId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val alert = NotificationCompat.Builder(this, NotificationChannels.OTP_ALERTS)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("✓ OTP copied")
                .setContentText("Verification code from $appName is in your clipboard")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(Notification.CATEGORY_STATUS)
                .setContentIntent(tapIntent)
                .setAutoCancel(true)
                .setTimeoutAfter(30_000L)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .build()

            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NotificationPosting.safeNotificationId(notificationId, 90_000), alert)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        notificationEvents.trySend(NotificationEvent.Removed(sbn.key, removedBySource = false))
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        if (sbn.packageName == packageName) return
        val removedBySource = reason == REASON_APP_CANCEL || reason == REASON_APP_CANCEL_ALL
        notificationEvents.trySend(NotificationEvent.Removed(sbn.key, removedBySource = removedBySource))
    }

    private fun applyPersonalization(
        classification: ClassificationResult,
        packageName: String,
        sender: String?
    ): ClassificationResult {
        val learned = appGraph.preferences.matchingPreference(
            packageName,
            sender
        ) ?: return classification

        return classification.copy(
            category = learned.category ?: classification.category,
            priority = learned.priority ?: classification.priority,
            confidence = maxOf(classification.confidence, 0.96f),
            reason = "Personal preference"
        )
    }

    private fun friendlyPackageFallback(packageName: String): String {
        return packageName
            .substringAfterLast('.')
            .replace('_', ' ')
            .replaceFirstChar { it.uppercase() }
            .ifBlank { packageName }
    }

    companion object {
        @Volatile
        private var instance: NotiFlowNotificationListener? = null

        private val rebindGate = ListenerRebindGate()
        private const val HEALTH_PREFERENCES = "notiflow_listener_health"
        private val healthLock = Any()
        private var healthStore: CaptureHealthStore? = null

        private val _isServiceConnected = MutableStateFlow(false)
        val isServiceConnected: StateFlow<Boolean> = _isServiceConnected.asStateFlow()

        private val _captureHealth = MutableStateFlow(CaptureHealth())
        val captureHealth: StateFlow<CaptureHealth> = _captureHealth.asStateFlow()

        fun isConnected(): Boolean = _isServiceConnected.value

        fun getCaptureHealth(): CaptureHealth = _captureHealth.value

        /** Restore a coarse health timestamp without persisting notification content. */
        fun restoreLastCapture(context: Context) {
            synchronized(healthLock) {
                val store = healthStore ?: CaptureHealthStore(
                    context.applicationContext.getSharedPreferences(HEALTH_PREFERENCES, Context.MODE_PRIVATE)
                ).also { healthStore = it }
                _captureHealth.value = store.read()
            }
        }

        private fun recordLastCapture(context: Context, atMillis: Long) {
            synchronized(healthLock) {
                restoreLastCapture(context)
                _captureHealth.value = healthStore!!.recordCapture(atMillis)
            }
        }

        private fun recordProcessingIssue(context: Context, atMillis: Long) {
            synchronized(healthLock) {
                restoreLastCapture(context)
                _captureHealth.value = healthStore!!.recordIssue(atMillis)
            }
        }

        fun isAccessGranted(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            val expected = ComponentName(context, NotiFlowNotificationListener::class.java)
            return containsEnabledListener(flat, expected.packageName, expected.className)
        }

        fun requestRebindSafely(context: Context): Boolean {
            if (!rebindGate.tryManual(SystemClock.elapsedRealtime())) return false
            return runCatching {
                requestRebind(ComponentName(context, NotiFlowNotificationListener::class.java))
                true
            }.getOrDefault(false)
        }

        fun openOriginal(
            context: Context,
            notificationKey: String,
            sourcePackage: String
        ): Boolean {
            val service = instance

            // Best option: original notification's content intent.
            val openedOriginal = service?.let {
                val sbn = runCatching {
                    it.activeNotifications.firstOrNull { n ->
                        n.key == notificationKey
                    }
                }.getOrNull()

                val pendingIntent = sbn?.notification?.contentIntent
                if (pendingIntent != null) {
                    try {
                        pendingIntent.send()
                        true
                    } catch (_: PendingIntent.CanceledException) {
                        false
                    }
                } else {
                    false
                }
            } == true

            if (openedOriginal) return true

            // Fallback: front-door source app.
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val sender = context.packageManager.getLaunchIntentSenderForPackage(sourcePackage)
                    sender.sendIntent(context, 0, null, null, null)
                } else {
                    val intent = context.packageManager.getLaunchIntentForPackage(sourcePackage)
                        ?: return@runCatching false
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
                true
            }.getOrDefault(false)
        }
    }
}

