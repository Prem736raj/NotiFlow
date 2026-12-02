package com.premraj.notiflow.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.premraj.notiflow.appGraph
import com.premraj.notiflow.NotiFlowApplication
import com.premraj.notiflow.data.AppThemeMode
import com.premraj.notiflow.data.HomeSection
import com.premraj.notiflow.data.HistoryCursor
import com.premraj.notiflow.data.AutomationAction
import com.premraj.notiflow.data.AutomationRule
import com.premraj.notiflow.data.ExpenseCategory
import com.premraj.notiflow.data.ExpenseSummary
import com.premraj.notiflow.data.ExpenseTimeRange
import com.premraj.notiflow.data.InsightsTimeRange
import com.premraj.notiflow.data.LearnedPreference
import com.premraj.notiflow.data.MetricsTracker
import com.premraj.notiflow.data.NotificationCategory
import com.premraj.notiflow.data.NotificationInsights
import com.premraj.notiflow.data.NotificationItem
import com.premraj.notiflow.data.NotificationPriority
import com.premraj.notiflow.data.NotificationState
import com.premraj.notiflow.data.SearchCursor
import com.premraj.notiflow.data.NotificationSearchConstraints
import com.premraj.notiflow.data.SavedMedia
import com.premraj.notiflow.data.TransactionType
import com.premraj.notiflow.data.readNotificationData
import com.premraj.notiflow.intelligence.LocalIntelligence
import com.premraj.notiflow.util.BackupExporter
import com.premraj.notiflow.util.PreparedArchive
import com.premraj.notiflow.util.restoreArchiveData
import com.premraj.notiflow.util.restoreWithReminderRecovery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.UUID

data class RestoreSummary(
    val notificationsImported: Int,
    val vipRulesImported: Int,
    val automationRulesImported: Int = 0,
    val reminderRecoveryRequested: Boolean = false
)

enum class HistoryClearStatus { IDLE, RUNNING, SUCCEEDED, FAILED, ALREADY_RUNNING }

class NotiFlowViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = application.appGraph
    val notificationRevision: StateFlow<Long> = graph.store.revision
    val savedMedia: StateFlow<List<SavedMedia>> = graph.store.savedMedia
    val initialLoadComplete: StateFlow<Boolean> = graph.store.initialLoadComplete
    val reminderRecoveryRetrying = (application as NotiFlowApplication).reminderRecoveryRetrying

    private val _preferencesVersion = MutableStateFlow(0)
    val preferencesVersion: StateFlow<Int> = _preferencesVersion.asStateFlow()

    private val _exclusionChangePending = MutableStateFlow(false)
    val exclusionChangePending: StateFlow<Boolean> = _exclusionChangePending.asStateFlow()

    private val _historyClearStatus = MutableStateFlow(HistoryClearStatus.IDLE)
    val historyClearStatus: StateFlow<HistoryClearStatus> = _historyClearStatus.asStateFlow()

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    fun unlock() {
        _isUnlocked.value = true
    }

    fun lock() {
        _isUnlocked.value = false
    }

    private val _observedApps = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val observedApps: StateFlow<List<Pair<String, String>>> = _observedApps.asStateFlow()

    private val _storageStats = MutableStateFlow(0 to 0L)
    val storageStats: StateFlow<Pair<Int, Long>> = _storageStats.asStateFlow()

    private val _savedMediaStats = MutableStateFlow(0 to 0L)
    val savedMediaStats: StateFlow<Pair<Int, Long>> = _savedMediaStats.asStateFlow()

    private val _mediaScanMessage = MutableStateFlow<String?>(null)
    val mediaScanMessage: StateFlow<String?> = _mediaScanMessage.asStateFlow()
    private val _mediaStopping = MutableStateFlow(false)
    val mediaStopping: StateFlow<Boolean> = _mediaStopping.asStateFlow()

    val preferences get() = graph.preferences

    suspend fun searchPage(after: SearchCursor?, constraints: NotificationSearchConstraints, matches: (NotificationItem) -> Boolean) =
        graph.store.searchPage(after, constraints = constraints, matches = matches)

    suspend fun historyPage(section: HomeSection, after: HistoryCursor?, now: Long, focusOnHigh: Boolean) =
        graph.store.historyPage(section, after, now = now, focusOnHigh = focusOnHigh)
    suspend fun historyCounts() = graph.store.historyCounts()
    suspend fun previewAutomationRule(keyword: String, packageName: String?) = graph.store.previewAutomationRule(keyword, packageName)
    suspend fun homeDashboardCounts(now: Long, start: Long, end: Long) = graph.store.homeDashboardCounts(now, start, end)
    suspend fun notificationById(id: Long) = graph.store.get(id)

    suspend fun searchApps() = graph.store.observedApps()

    init {
        refreshObservedApps()
        refreshStorageStats()
        viewModelScope.launch {
            readNotificationData("Synchronize VIP flags") {
                graph.vipOperationGate.run {
                    graph.store.synchronizeVipFlags(graph.preferences.vipRules())
                }
            }
        }
    }

    fun completeOnboarding() {
        graph.preferences.onboardingComplete = true
        bumpPrefs()
    }

    fun setState(id: Long, state: NotificationState) = viewModelScope.launch {
        graph.reminderOperationGate.runCommitted {
            graph.store.setState(id, state)
            if (state == NotificationState.LATER) {
                MetricsTracker.recordEvent(getApplication(), MetricsTracker.EVENT_NOTIFICATION_MARKED_LATER)
            } else {
                graph.workScheduler.cancelReminder(id)
            }
        }
        refreshStorageStats()
    }

    fun setReminder(id: Long, atMillis: Long?) = viewModelScope.launch {
        graph.reminderOperationGate.runCommitted {
            graph.store.setReminder(id, atMillis)
            if (atMillis == null) {
                graph.workScheduler.cancelReminder(id)
            } else {
                scheduleReminderOrRequestRecovery(id, atMillis)
                MetricsTracker.recordEvent(getApplication(), MetricsTracker.EVENT_REMINDER_SCHEDULED)
            }
        }
    }

    /** Restore one snapshot after an inbox quick action, including its reminder schedule. */
    fun restoreNotification(item: NotificationItem) = viewModelScope.launch {
        graph.reminderOperationGate.runCommitted {
            val originalReminder = item.remindAt.takeIf { item.state == NotificationState.LATER }
            graph.store.restoreWorkflowState(item.id, item.state, originalReminder)
            if (originalReminder != null) {
                scheduleReminderOrRequestRecovery(item.id, originalReminder)
            } else {
                graph.workScheduler.cancelReminder(item.id)
            }
        }
    }

    fun setCategory(item: NotificationItem, category: NotificationCategory) = viewModelScope.launch {
        graph.store.setCategory(item.id, category)
        graph.preferences.upsertLearnedPreference(
            LearnedPreference(item.packageName, item.sender, category = category)
        )
        bumpPrefs()
    }

    fun setPriority(item: NotificationItem, priority: NotificationPriority) = viewModelScope.launch {
        graph.store.setPriority(item.id, priority)
        graph.preferences.upsertLearnedPreference(
            LearnedPreference(item.packageName, item.sender, priority = priority)
        )
        bumpPrefs()
    }

    fun setPinned(item: NotificationItem, pinned: Boolean) = viewModelScope.launch {
        graph.store.setPinned(item.id, pinned)
    }

    fun markRead(id: Long) = viewModelScope.launch {
        readNotificationData("Mark notification as read") { graph.store.setRead(id, true) }
    }

    fun setVip(item: NotificationItem, enabled: Boolean) = viewModelScope.launch {
        graph.vipOperationGate.runCommitted {
            graph.preferences.setVip(item.packageName, item.sender, enabled)
            graph.store.synchronizeVipFlags(graph.preferences.vipRules())
            if (!enabled && !item.priorityOverridden) {
                val learnedPriority = graph.preferences.matchingPreference(item.packageName, item.sender)?.priority
                val basePriority = learnedPriority ?: LocalIntelligence.classify(
                    packageName = item.packageName,
                    title = item.title,
                    body = item.body,
                    sender = item.sender
                ).priority
                graph.store.setPriority(item.id, basePriority, userOverride = false)
            }
        }
        bumpPrefs()
    }

    suspend fun delete(id: Long) {
        graph.reminderOperationGate.runCommitted {
            graph.store.delete(id)
            try {
                graph.workScheduler.cancelRemindersAndWait(listOf(id))
            } finally {
                graph.workScheduler.dismissPostedReminders(listOf(id))
            }
        }
        refreshStorageStats()
    }

    suspend fun bulkSetState(ids: Set<Long>, state: NotificationState) {
        if (ids.isEmpty()) return
        graph.reminderOperationGate.runCommitted {
            graph.store.bulkSetState(ids, state)
            if (state != NotificationState.LATER) {
                graph.workScheduler.cancelRemindersAndWait(ids)
            }
        }
        refreshStorageStats()
    }

    /** Returns false if a committed reminder needs scheduling recovery. */
    suspend fun bulkSnooze(ids: Set<Long>, triggerAtMillis: Long): Boolean {
        if (ids.isEmpty()) return true
        val scheduled = graph.reminderOperationGate.runCommitted {
            graph.store.bulkSetReminder(ids, triggerAtMillis)
            var success = true
            for (id in ids) {
                if (!scheduleReminderOrRequestRecovery(id, triggerAtMillis)) {
                    success = false
                    break
                }
            }
            success
        }
        MetricsTracker.recordEvent(getApplication(), MetricsTracker.EVENT_REMINDER_SCHEDULED)
        refreshStorageStats()
        return scheduled
    }

    suspend fun bulkDelete(ids: Set<Long>) {
        if (ids.isEmpty()) return
        graph.reminderOperationGate.runCommitted {
            graph.store.bulkDelete(ids)
            try {
                graph.workScheduler.cancelRemindersAndWait(ids)
            } finally {
                graph.workScheduler.dismissPostedReminders(ids)
            }
        }
        refreshStorageStats()
    }

    /** The database remains authoritative if WorkManager cannot accept the request yet. */
    private suspend fun scheduleReminderOrRequestRecovery(id: Long, atMillis: Long): Boolean =
        try {
            graph.workScheduler.scheduleReminder(id, atMillis)
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            getApplication<NotiFlowApplication>().requestReminderRecovery(afterFailure = true)
            false
        }

    fun clearAllHistory() {
        if (_historyClearStatus.value == HistoryClearStatus.RUNNING) return
        if (!graph.captureExclusionGate.beginHistoryClear()) {
            _historyClearStatus.value = HistoryClearStatus.ALREADY_RUNNING
            return
        }
        _historyClearStatus.value = HistoryClearStatus.RUNNING
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                graph.captureExclusionGate.clearHistory {
                    graph.reminderOperationGate.runCommitted {
                        graph.store.clearAll()
                        try {
                            graph.workScheduler.cancelAllRemindersAndWait()
                        } finally {
                            graph.workScheduler.dismissPostedReminders()
                        }
                    }
                }
                refreshStorageStats()
                _historyClearStatus.value = HistoryClearStatus.SUCCEEDED
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _historyClearStatus.value = HistoryClearStatus.FAILED
            }
        }
    }

    fun clearHistory() = clearAllHistory()

    fun dismissHistoryClearStatus() {
        if (_historyClearStatus.value != HistoryClearStatus.RUNNING) {
            _historyClearStatus.value = HistoryClearStatus.IDLE
        }
    }

    fun removeExpenseForNotification(notificationId: Long) = viewModelScope.launch {
        graph.store.deleteExpenseByNotificationId(notificationId)
    }

    fun setDigestEnabled(enabled: Boolean) {
        graph.preferences.digestEnabled = enabled
        if (enabled) {
            graph.workScheduler.scheduleDigest(updateExisting = true)
        } else {
            graph.workScheduler.cancelDigest()
        }
        bumpPrefs()
    }

    fun setDigestTime(hour: Int, minute: Int) {
        graph.preferences.digestHour = hour
        graph.preferences.digestMinute = minute
        if (graph.preferences.digestEnabled) {
            graph.workScheduler.scheduleDigest(updateExisting = true)
        }
        bumpPrefs()
    }

    fun setAutoCleanup(enabled: Boolean) {
        graph.preferences.autoCleanupEnabled = enabled
        bumpPrefs()
    }

    fun setRetentionDays(days: Int) {
        graph.preferences.retentionDays = days
        bumpPrefs()
    }

    fun runCleanupNow() = viewModelScope.launch {
        graph.store.cleanup(graph.preferences.retentionDays)
        refreshStorageStats()
    }

    fun setHideSensitivePreviews(enabled: Boolean) {
        graph.preferences.hideSensitivePreviews = enabled
        bumpPrefs()
    }

    fun setAutoCopyOtp(enabled: Boolean) {
        graph.preferences.autoCopyOtp = enabled
        bumpPrefs()
    }

    fun setExpenseTrackerEnabled(enabled: Boolean) {
        graph.preferences.expenseTrackerEnabled = enabled
        bumpPrefs()
    }

    private fun expenseRange(range: ExpenseTimeRange, now: Long): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val (since, until) = when (range) {
            ExpenseTimeRange.TODAY -> {
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis to Long.MAX_VALUE
            }
            ExpenseTimeRange.THIS_WEEK -> {
                (now - 7 * 86_400_000L) to Long.MAX_VALUE
            }
            ExpenseTimeRange.THIS_MONTH -> {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis to Long.MAX_VALUE
            }
            ExpenseTimeRange.ALL_TIME -> 0L to Long.MAX_VALUE
        }
        return since to until
    }

    suspend fun getExpenseSummary(range: ExpenseTimeRange, now: Long): ExpenseSummary {
        val (since, until) = expenseRange(range, now)
        return graph.store.getExpenseSummary(since, until)
    }

    suspend fun getExpensePage(
        range: ExpenseTimeRange, now: Long, type: com.premraj.notiflow.data.TransactionType?,
        after: com.premraj.notiflow.data.ExpenseCursor?
    ): com.premraj.notiflow.data.ExpensePage {
        val (since, until) = expenseRange(range, now)
        return graph.store.expensePage(since, until, type, after)
    }

    suspend fun computeInsights(range: InsightsTimeRange): com.premraj.notiflow.data.InsightsSnapshot = graph.store.insightsSnapshot(range)

    fun setExcludedPackage(packageName: String, excluded: Boolean) {
        if (_exclusionChangePending.value) return
        _exclusionChangePending.value = true
        viewModelScope.launch {
            try {
                graph.captureExclusionGate.setExcluded(packageName, excluded)
                bumpPrefs()
            } finally {
                _exclusionChangePending.value = false
            }
        }
    }

    fun setQuietPackage(packageName: String, quiet: Boolean) {
        graph.preferences.setQuietPackage(packageName, quiet)
        bumpPrefs()
    }

    fun setQuietCategory(category: NotificationCategory, quiet: Boolean) {
        graph.preferences.setQuietCategory(category, quiet)
        bumpPrefs()
    }

    fun setVipApp(packageName: String, enabled: Boolean) = viewModelScope.launch {
        graph.vipOperationGate.runCommitted {
            graph.preferences.setVip(packageName, null, enabled)
            graph.store.synchronizeVipFlags(graph.preferences.vipRules())
        }
        bumpPrefs()
    }

    fun removeVipRule(token: String) = viewModelScope.launch {
        val pkg = token.substringBefore('|')
        val sender = token.substringAfter('|').takeIf { it.isNotBlank() }
        graph.vipOperationGate.runCommitted {
            graph.preferences.setVip(pkg, sender, false)
            graph.store.synchronizeVipFlags(graph.preferences.vipRules())
        }
        bumpPrefs()
    }

    fun addAutomationRule(keyword: String, packageName: String?, action: AutomationAction) {
        val normalized = keyword.trim()
        if (normalized.isEmpty()) return
        graph.preferences.addAutomationRule(
            AutomationRule(
                id = UUID.randomUUID().toString(),
                keyword = normalized,
                packageName = packageName?.takeIf { it.isNotBlank() },
                action = action
            )
        )
        bumpPrefs()
    }

    fun setAutomationRuleEnabled(id: String, enabled: Boolean) {
        graph.preferences.setAutomationRuleEnabled(id, enabled)
        bumpPrefs()
    }

    fun removeAutomationRule(id: String) {
        graph.preferences.removeAutomationRule(id)
        bumpPrefs()
    }

    fun removeLearnedPreference(token: String) {
        val pkg = token.substringBefore('|')
        val sender = token.substringAfter('|').takeIf { it.isNotBlank() }
        graph.preferences.removeLearnedPreference(pkg, sender)
        bumpPrefs()
    }

    fun clearLearnedPreferences() {
        graph.preferences.clearLearnedPreferences()
        bumpPrefs()
    }

    fun setAppThemeMode(mode: AppThemeMode) {
        graph.preferences.appThemeMode = mode
        bumpPrefs()
    }

    fun setUseDynamicColors(enabled: Boolean) {
        graph.preferences.useDynamicColors = enabled
        bumpPrefs()
    }

    fun setAppLockEnabled(enabled: Boolean) {
        graph.preferences.appLockEnabled = enabled
        bumpPrefs()
    }

    suspend fun createEncryptedArchiveFile(context: Context, password: String): File {
        val vipRules = graph.preferences.vipRules()
        val automationRules = graph.preferences.automationRules()
        return graph.store.withArchiveSnapshot { count, notifications ->
            val backupsDir = File(context.cacheDir, "backups").apply { mkdirs() }
            val file = File.createTempFile("notiflow-backup-", ".enc", backupsDir)
            BackupExporter.writeStreamingBackup(file, notifications, count, vipRules, automationRules, password)
            file
        }
    }

    suspend fun prepareEncryptedArchive(context: Context, uri: Uri, password: String): PreparedArchive =
        withContext(Dispatchers.IO) {
            val payload = context.contentResolver.openInputStream(uri)?.use { stream ->
                BackupExporter.readArchive(stream)
            } ?: throw BackupExporter.CorruptArchiveException("Could not read the selected archive")
            BackupExporter.prepareArchive(payload, password)
        }

    suspend fun restorePreparedArchive(archive: PreparedArchive): RestoreSummary {
        val generation = graph.captureExclusionGate.restoreGeneration()
        return withContext(Dispatchers.IO) {
            val restored = graph.captureExclusionGate.restoreIfHistoryUnchanged(generation, graph.reminderOperationGate) {
                withContext(NonCancellable) {
                    restoreWithReminderRecovery(
                        restore = {
                            graph.vipOperationGate.run {
                                restoreArchiveData(archive.root, graph.store, graph.preferences)
                            }
                        },
                        // Imported rows receive local IDs, so schedule from the store.
                        reconcile = { graph.workScheduler.restorePendingReminders(graph.store.pendingReminders()) },
                        requestRecovery = {
                            getApplication<NotiFlowApplication>().requestReminderRecovery(afterFailure = true)
                        }
                    )
                }
            }

            _observedApps.value = graph.store.observedApps()
            _storageStats.value = graph.store.storageStats()
            bumpPrefs()
            RestoreSummary(
                notificationsImported = restored.first.notifications,
                vipRulesImported = restored.first.vipRules,
                automationRulesImported = restored.first.automationRules,
                reminderRecoveryRequested = restored.second
            )
        }
    }

    fun refreshObservedApps() = viewModelScope.launch {
        readNotificationData("Load observed apps") { graph.store.observedApps() }
            .onSuccess { _observedApps.value = it }
    }

    fun refreshStorageStats() = viewModelScope.launch {
        readNotificationData("Load notification storage usage") { graph.store.storageStats() }
            .onSuccess { _storageStats.value = it }
        readNotificationData("Load saved media storage usage") { graph.store.savedMediaStats() }
            .onSuccess { _savedMediaStats.value = it }
    }

    fun setSaveMediaEnabled(enabled: Boolean) {
        if (_mediaStopping.value) return
        if (!enabled) {
            _mediaStopping.value = true
            com.premraj.notiflow.data.MediaSaver.requestStop(graph.preferences)
            // A queued worker also checks the preference; cancellation is best effort.
            runCatching { graph.workScheduler.cancelMediaScan() }
            bumpPrefs()
            viewModelScope.launch {
                try {
                    com.premraj.notiflow.data.MediaSaver.awaitIdle()
                } finally {
                    _mediaStopping.value = false
                    refreshStorageStats()
                }
            }
            return
        }
        graph.preferences.saveMediaEnabled = enabled
        graph.workScheduler.ensureMediaScanScheduled()
        viewModelScope.launch {
            val result = try {
                com.premraj.notiflow.data.MediaSaver.scan(getApplication(), graph.store, graph.preferences)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            _mediaScanMessage.value = result?.summary ?: getApplication<Application>().getString(com.premraj.notiflow.R.string.media_scan_failed)
            refreshStorageStats()
        }
        bumpPrefs()
    }

    fun runMediaScanNow() = viewModelScope.launch {
        val result = try {
            com.premraj.notiflow.data.MediaSaver.scan(getApplication(), graph.store, graph.preferences)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (result?.missingPermission == true && !graph.preferences.saveMediaEnabled) {
            _mediaScanMessage.value = "Enable media saving and grant photo permission first."
        } else {
            _mediaScanMessage.value = result?.summary ?: getApplication<Application>().getString(com.premraj.notiflow.R.string.media_scan_failed)
        }
        refreshStorageStats()
    }

    fun deleteSavedMedia(id: Long) = deleteSavedMediaCopies(id)

    fun clearSavedMedia() = deleteSavedMediaCopies(null)

    private fun deleteSavedMediaCopies(id: Long?) = viewModelScope.launch {
        _mediaScanMessage.value = null
        try {
            val result = com.premraj.notiflow.data.MediaSaver.deleteSavedCopies(
                getApplication(), graph.store, id, includeUntracked = id == null
            )
            _mediaScanMessage.value = if (result.failed > 0) {
                getApplication<Application>().getString(com.premraj.notiflow.R.string.media_delete_partial, result.removed, result.failed)
            } else {
                getApplication<Application>().getString(com.premraj.notiflow.R.string.media_delete_result, result.removed)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _mediaScanMessage.value = getApplication<Application>().getString(com.premraj.notiflow.R.string.media_delete_failed)
        } finally {
            refreshStorageStats()
        }
    }

    fun consumeMediaScanMessage() {
        _mediaScanMessage.value = null
    }

    private fun bumpPrefs() {
        _preferencesVersion.value += 1
        refreshObservedApps()
    }
}

