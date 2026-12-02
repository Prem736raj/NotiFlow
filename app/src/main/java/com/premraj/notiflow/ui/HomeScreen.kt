package com.premraj.notiflow.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.premraj.notiflow.R
import androidx.compose.ui.unit.dp
import com.premraj.notiflow.data.ExpenseSummary
import com.premraj.notiflow.data.ExpenseTimeRange
import com.premraj.notiflow.data.HomeSection
import com.premraj.notiflow.data.HistoryCursor
import com.premraj.notiflow.data.readNotificationData
import com.premraj.notiflow.data.HistoryPage
import com.premraj.notiflow.data.HistoryCounts
import com.premraj.notiflow.data.InsightsTimeRange
import com.premraj.notiflow.data.NotificationInsights
import com.premraj.notiflow.data.NotificationItem
import com.premraj.notiflow.data.NotificationPriority
import com.premraj.notiflow.data.NotificationState
import com.premraj.notiflow.intelligence.LocalIntelligence
import com.premraj.notiflow.util.NotificationChannels
import com.premraj.notiflow.util.NotificationPosting
import java.util.Calendar
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    notificationRevision: Long,
    historyPage: suspend (HomeSection, HistoryCursor?, Long, Boolean) -> HistoryPage,
    historyCounts: suspend () -> HistoryCounts,
    homeDashboardCounts: suspend (Long, Long, Long) -> com.premraj.notiflow.data.HomeDashboardCounts,
    selectedSection: HomeSection,
    listenerEnabled: Boolean,
    listenerConnected: Boolean = false,
    lastCapturedAt: Long = 0L,
    lastProcessingIssueAt: Long = 0L,
    latestProcessingFailed: Boolean = false,
    reminderRecoveryRetrying: Boolean = false,
    hideSensitive: Boolean,
    onGetExpenseSummary: suspend (ExpenseTimeRange, Long) -> ExpenseSummary,
    onGetExpensePage: suspend (ExpenseTimeRange, Long, com.premraj.notiflow.data.TransactionType?, com.premraj.notiflow.data.ExpenseCursor?) -> com.premraj.notiflow.data.ExpensePage,
    onGetInsights: suspend (InsightsTimeRange) -> com.premraj.notiflow.data.InsightsSnapshot,
    onToggleQuietPackage: (String, Boolean) -> Unit = { _, _ -> },
    onSetState: (Long, NotificationState) -> Unit = { _, _ -> },
    onSetReminder: (Long, Long?) -> Unit = { _, _ -> },
    onRestoreItem: (NotificationItem) -> Unit = {},
    onTogglePin: (NotificationItem) -> Unit = {},
    onBulkSetState: suspend (Set<Long>, NotificationState) -> Unit = { _, _ -> },
    onBulkSnooze: suspend (Set<Long>, Long) -> Boolean = { _, _ -> true },
    onBulkDelete: suspend (Set<Long>) -> Unit = {},
    onSectionChange: (HomeSection) -> Unit,
    onOpenNotification: (NotificationItem) -> Unit,
    onOpenNotificationId: (Long) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    expenseTrackingEnabled: Boolean,
    onOpenWellbeing: () -> Unit,
    onReconnectListener: () -> Boolean = { false }
) {
    val context = LocalContext.current
    val reconnectRequestedMessage = stringResource(R.string.capture_reconnect_requested)
    val reconnectFailedMessage = stringResource(R.string.capture_reconnect_failed)
    val reminderRequestedMessage = stringResource(R.string.reminder_requested_feedback)
    val bulkReminderRequestedMessage = stringResource(R.string.reminder_bulk_requested_feedback)
    val bulkReminderRecoveryMessage = stringResource(R.string.bulk_reminder_recovery)
    val bulkFailureMessage = stringResource(R.string.bulk_action_failure)

    val lifecycleOwner = LocalLifecycleOwner.current
    var reminderAlertsEnabled by remember { mutableStateOf(NotificationPosting.canPost(context, NotificationChannels.REMINDERS)) }
    var clockMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(context, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                clockMillis = System.currentTimeMillis()
                reminderAlertsEnabled = NotificationPosting.canPost(context, NotificationChannels.REMINDERS)
                delay(30_000L)
            }
        }
    }
    val dark = LocalNotiFlowDarkTheme.current
    val captureActive = listenerEnabled && listenerConnected && !latestProcessingFailed
    val listenerStatus = when {
        !listenerEnabled -> stringResource(R.string.capture_short_off)
        listenerConnected && latestProcessingFailed -> stringResource(R.string.capture_processing_attention)
        listenerConnected -> stringResource(R.string.capture_short_connected)
        else -> stringResource(R.string.capture_short_disconnected)
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var bulkDeleteConfirm by remember { mutableStateOf(false) }
    var bulkDeleting by remember { mutableStateOf(false) }
    var bulkActionRunning by remember { mutableStateOf(false) }
    var bulkDeleteError by remember { mutableStateOf(false) }
    var moreExpanded by remember { mutableStateOf(false) }
    var showListenerHealth by remember { mutableStateOf(false) }
    var showDemoInbox by remember { mutableStateOf(false) }
    var focusOnHigh by rememberSaveable { mutableStateOf(false) }
    val isPagedHistory = selectedSection in setOf(HomeSection.HISTORY, HomeSection.DELETED, HomeSection.ALL, HomeSection.DIGEST, HomeSection.LATER, HomeSection.NOW)
    val highOnly = selectedSection == HomeSection.NOW && focusOnHigh
    var historyRows by remember(selectedSection, highOnly) { mutableStateOf<List<NotificationItem>?>(null) }
    var historyCursor by remember(selectedSection, highOnly) { mutableStateOf<HistoryCursor?>(null) }
    var historyPagesRequested by remember { mutableStateOf(1) }
    var historyLoading by remember { mutableStateOf(false) }
    var historyLoadFailed by remember(selectedSection, highOnly) { mutableStateOf(false) }
    var historyRetry by remember { mutableStateOf(0) }
    var priorityEpoch by remember { mutableStateOf(0L) }

    LaunchedEffect(selectedSection, notificationRevision, if (selectedSection == HomeSection.NOW) priorityEpoch else 0L,
        highOnly, historyRetry) {
        historyPagesRequested = 1
        historyLoading = false
        if (isPagedHistory) {
            val pageNow = clockMillis
            var loaded = 0
            var cursor: HistoryCursor? = null
            snapshotFlow { historyPagesRequested }.collect { requested ->
                while (loaded < requested) {
                    historyLoading = true
                    val page = readNotificationData("Load inbox page") {
                        historyPage(selectedSection, cursor, pageNow, highOnly)
                    }.getOrNull()
                    historyLoading = false
                    historyLoadFailed = page == null
                    if (page == null) break
                    historyRows = if (loaded == 0) page.items else historyRows.orEmpty() + page.items
                    cursor = page.next
                    historyCursor = page.next
                    loaded++
                    if (page.next == null) break
                }
            }
        }
    }

    fun exitSelection() {
        selectionMode = false
        selectedIds = emptySet()
        bulkDeleteConfirm = false
    }

    BackHandler(enabled = selectionMode && !bulkDeleting && !bulkActionRunning) { exitSelection() }

    fun showBulkResult(message: String) {
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
        }
        exitSelection()
    }

    fun runBulkAction(operation: suspend () -> String) {
        if (bulkActionRunning) return
        bulkActionRunning = true
        coroutineScope.launch {
            try {
                showBulkResult(operation())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(bulkFailureMessage, duration = SnackbarDuration.Long)
            } finally {
                bulkActionRunning = false
            }
        }
    }

    LaunchedEffect(selectedSection) {
        selectionMode = false
        selectedIds = emptySet()
        bulkDeleteConfirm = false
    }

    var counts by remember { mutableStateOf(HistoryCounts(0, 0, 0)) }
    val showHistoryCounts = selectedSection == HomeSection.HISTORY || selectedSection == HomeSection.DELETED
    LaunchedEffect(notificationRevision, showHistoryCounts, historyRetry) {
        if (showHistoryCounts) {
            readNotificationData("Load history counts") { historyCounts() }.onSuccess { counts = it }
        }
    }
    val (historyCount, deletedCount, _) = counts

    val visible = when (selectedSection) {
        HomeSection.NOW, HomeSection.LATER, HomeSection.ALL, HomeSection.DIGEST, HomeSection.HISTORY, HomeSection.DELETED -> historyRows.orEmpty()
        HomeSection.EXPENSES -> emptyList()
        HomeSection.INSIGHTS -> emptyList()
    }

    val startOfToday = Calendar.getInstance().apply {
        timeInMillis = clockMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val endOfToday = Calendar.getInstance().apply {
        timeInMillis = clockMillis
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59)
        set(Calendar.MILLISECOND, 999)
    }.timeInMillis
    var dashboardCounts by remember { mutableStateOf(com.premraj.notiflow.data.HomeDashboardCounts()) }
    LaunchedEffect(notificationRevision, clockMillis, startOfToday, endOfToday, historyRetry) {
        val expiry = dashboardCounts.nextPriorityExpiry
        readNotificationData("Load inbox counts") {
            homeDashboardCounts(clockMillis, startOfToday, endOfToday)
        }.onSuccess { updated ->
            if (expiry != null && clockMillis >= expiry) priorityEpoch++
            dashboardCounts = updated
        }
    }
    val highPriorityCount = dashboardCounts.important
    val dueToday = dashboardCounts.dueToday
    val overdueCount = dashboardCounts.overdue
    val scheduledReminders = dashboardCounts.scheduled
    val dueReminders = dashboardCounts.due

    if (showDemoInbox) DemoInbox(onDismiss = { showDemoInbox = false })

    if (showListenerHealth) {
        AlertDialog(
            onDismissRequest = { showListenerHealth = false },
            title = { Text(stringResource(R.string.capture_health_title)) },
            text = {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(when {
                        !listenerEnabled -> stringResource(R.string.capture_health_access_off)
                        !listenerConnected -> stringResource(R.string.capture_health_disconnected)
                        else -> stringResource(R.string.capture_health_connected_explanation)
                    })
                    Text(
                        if (lastCapturedAt > 0) stringResource(R.string.capture_last_captured, DateFormat.getDateTimeInstance().format(Date(lastCapturedAt)))
                        else stringResource(R.string.capture_health_no_record),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (lastProcessingIssueAt > 0L) {
                        Text(stringResource(R.string.capture_last_issue,
                            DateFormat.getDateTimeInstance().format(Date(lastProcessingIssueAt))),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (latestProcessingFailed) {
                        Text(stringResource(R.string.capture_processing_warning), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(stringResource(R.string.capture_health_troubleshoot),
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { showListenerHealth = false; onSettings() }) { Text(stringResource(R.string.capture_diagnostics)) }
            },
            dismissButton = {
                TextButton(onClick = { showListenerHealth = false }) { Text(stringResource(R.string.capture_close)) }
            }
        )
    }

    if (bulkDeleteConfirm) {
        val deletedMessage = stringResource(R.string.history_selected_deleted, selectedIds.size)
        AlertDialog(
            onDismissRequest = { if (!bulkDeleting) bulkDeleteConfirm = false },
            title = { Text(stringResource(R.string.history_selected_title, selectedIds.size)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(stringResource(R.string.history_selected_explanation))
                    if (bulkDeleteError) Text(stringResource(R.string.history_selected_failure), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !bulkDeleting,
                    onClick = {
                        val ids = selectedIds.toSet()
                        bulkDeleting = true
                        bulkDeleteError = false
                        coroutineScope.launch {
                            try {
                                onBulkDelete(ids)
                                showBulkResult(deletedMessage)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                bulkDeleteError = true
                            } finally {
                                bulkDeleting = false
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(if (bulkDeleting) R.string.history_delete_running else R.string.history_selected_delete)) }
            },
            dismissButton = {
                TextButton(enabled = !bulkDeleting, onClick = { bulkDeleteConfirm = false; bulkDeleteError = false }) { Text(stringResource(R.string.history_cancel)) }
            }
        )
    }

    val listState = key(selectedSection) { rememberLazyListState() }
    val metricsPerRow = if (LocalDensity.current.fontScale >= 1.5f) 2 else 3
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (selectionMode) {
                val doneFeedback = stringResource(R.string.bulk_done_feedback, selectedIds.size)
                val archiveFeedback = stringResource(R.string.bulk_archive_feedback, selectedIds.size)
                BulkActionBar(
                    selectedCount = if (bulkActionRunning) 0 else selectedIds.size,
                    onDone = {
                        val ids = selectedIds.toSet()
                        runBulkAction { onBulkSetState(ids, NotificationState.DONE); doneFeedback }
                    },
                    onSnooze = {
                        val ids = selectedIds.toSet()
                        val requestedAt = System.currentTimeMillis() + 60 * 60 * 1000L
                        runBulkAction {
                            if (onBulkSnooze(ids, requestedAt)) bulkReminderRequestedMessage else bulkReminderRecoveryMessage
                        }
                    },
                    onArchive = {
                        val ids = selectedIds.toSet()
                        runBulkAction { onBulkSetState(ids, NotificationState.ARCHIVED); archiveFeedback }
                    },
                    onDelete = { bulkDeleteConfirm = true }
                )
            } else {
                InboxNavigation(
                    section = selectedSection,
                    moreExpanded = moreExpanded,
                    onMoreExpanded = { moreExpanded = it },
                    onSectionChange = onSectionChange,
                    onOpenWellbeing = onOpenWellbeing,
                    onOpenDemo = { showDemoInbox = true }
                )
            }
        },
        topBar = {
            val captureLabel = stringResource(R.string.capture_status_view, listenerStatus)
            if (selectionMode) {
                val visibleIds = visible.map { it.id }.toSet()
                val allSelected = visibleIds.isNotEmpty() && selectedIds.containsAll(visibleIds)
                ScreenBar(
                    title = pluralStringResource(R.plurals.inbox_selected, selectedIds.size, selectedIds.size),
                    leading = {
                        IconButton(enabled = !bulkActionRunning, onClick = { exitSelection() }) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.inbox_cancel_selection))
                        }
                    }
                ) {
                    TextButton(
                        enabled = visibleIds.isNotEmpty() && !bulkActionRunning,
                        onClick = {
                            selectedIds = if (allSelected) selectedIds - visibleIds else selectedIds + visibleIds
                        }
                    ) {
                        Text(stringResource(if (allSelected) R.string.inbox_clear_loaded else R.string.inbox_select_loaded))
                    }
                }
            } else {
                ScreenBar(
                    title = stringResource(R.string.app_name),
                    leading = {
                        Image(
                            painterResource(R.drawable.app_logo), contentDescription = null,
                            modifier = Modifier.size(30.dp).clip(MaterialTheme.shapes.small)
                        )
                    }
                ) {
                    IconButton(onClick = { showListenerHealth = true }) {
                        Icon(
                            if (captureActive) Icons.Outlined.MonitorHeart else Icons.Outlined.Info,
                            contentDescription = captureLabel,
                            tint = captureStatusColor(captureActive)
                        )
                    }
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.screen_search))
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.screen_settings))
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!selectionMode) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(homeSectionTitle(selectedSection)),
                            modifier = Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.headlineMedium
                        )
                        if (visible.isNotEmpty()) {
                            IconButton(onClick = { selectionMode = true }) {
                                Icon(Icons.Outlined.CheckBox, contentDescription = stringResource(R.string.inbox_select))
                            }
                        }
                    }
                }
            }

            // Permission warning banner if notification listener is off
            if (!selectionMode && !listenerEnabled) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (dark) Color(0xFF451A03) else Color(0xFFFEF3C7)
                        ),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, if (dark) Color(0xFF78350F) else Color(0xFFFDE68A))
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFF59E0B).copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Outlined.NotificationsOff,
                                        contentDescription = null,
                                        tint = Color(0xFFF59E0B),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        stringResource(R.string.capture_home_access_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (dark) Color(0xFFFEF3C7) else Color(0xFF78350F)
                                    )
                                    Text(
                                        stringResource(R.string.capture_home_access_description),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (dark) Color(0xFFFCD34D) else Color(0xFF92400E)
                                    )
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFF59E0B),
                                    contentColor = Color(0xFF451A03)
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(stringResource(R.string.capture_open_android_settings), fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = { showDemoInbox = true }) {
                                Text(stringResource(R.string.demo_open))
                            }
                        }
                    }
                }
            }

            if (!selectionMode && listenerEnabled && !listenerConnected) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(stringResource(R.string.capture_disconnected_title), style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer)
                            Text(stringResource(R.string.capture_disconnected_description),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            Row {
                                TextButton(onClick = {
                                    val requested = onReconnectListener()
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar(
                                            if (requested) reconnectRequestedMessage
                                            else reconnectFailedMessage
                                        )
                                    }
                                }) { Text(stringResource(R.string.capture_reconnect)) }
                                TextButton(onClick = { showListenerHealth = true }) { Text(stringResource(R.string.capture_learn_more)) }
                            }
                        }
                    }
                }
            }

            if (!selectionMode && listenerEnabled && listenerConnected && latestProcessingFailed) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.capture_processing_issue_title),
                                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            Text(stringResource(R.string.capture_processing_warning),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            TextButton(onClick = { showListenerHealth = true }) {
                                Text(stringResource(R.string.capture_waiting_help))
                            }
                        }
                    }
                }
            }

            if (!selectionMode && selectedSection == HomeSection.NOW && listenerEnabled && listenerConnected && !latestProcessingFailed && lastCapturedAt <= 0L) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.capture_waiting_title), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.capture_waiting_description), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { showListenerHealth = true }) {
                                Text(stringResource(R.string.capture_waiting_help))
                            }
                            TextButton(onClick = { showDemoInbox = true }) {
                                Text(stringResource(R.string.demo_open))
                            }
                        }
                    }
                }
            }

            if (!selectionMode && reminderRecoveryRetrying) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Reminder scheduling needs attention", style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer)
                            Text("NotiFlow could not check or schedule reminders. It will retry while running; review your reminders in Later.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            TextButton(onClick = { onSectionChange(HomeSection.LATER) }) { Text("View Later") }
                        }
                    }
                }
            }

            if (!selectionMode && ((!reminderAlertsEnabled && scheduledReminders > 0) || dueReminders > 0)) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (reminderAlertsEnabled) "Reminders need review" else "Reminder alerts are off", style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer)
                            Text(if (reminderAlertsEnabled)
                                "$dueReminders ${if (dueReminders == 1) "reminder is" else "reminders are"} due. Delivery can be delayed or missed while alerts are off. Review or reschedule in Later."
                            else if (dueReminders > 0)
                                "$dueReminders ${if (dueReminders == 1) "reminder is" else "reminders are"} due while Android alerts are off. Review or reschedule them in Later."
                            else
                                "$scheduledReminders ${if (scheduledReminders == 1) "reminder is" else "reminders are"} scheduled, but Android alerts are off. Enable alerts to receive them.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { onSectionChange(HomeSection.LATER) }) { Text("View Later") }
                                if (!reminderAlertsEnabled) {
                                    TextButton(onClick = onSettings) { Text("Alert settings") }
                                }
                            }
                        }
                    }
                }
            }

            if (selectedSection == HomeSection.LATER) {
                item {
                    Text(
                        stringResource(R.string.reminder_timing_explanation),
                        modifier = Modifier.padding(horizontal = 20.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (selectedSection == HomeSection.HISTORY || selectedSection == HomeSection.DELETED) {
                item {
                    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionChip("History", historyCount, Icons.Outlined.History,
                            selectedSection == HomeSection.HISTORY) { onSectionChange(HomeSection.HISTORY) }
                        SectionChip("Removed", deletedCount, Icons.Outlined.Security,
                            selectedSection == HomeSection.DELETED) { onSectionChange(HomeSection.DELETED) }
                    }
                }
            }

            if (!selectionMode && selectedSection == HomeSection.NOW && (listenerEnabled || dashboardCounts.total > 0)) {
                item {
                    ScreenPanel(Modifier.padding(horizontal = 16.dp), highlighted = true) {
                        Text(stringResource(R.string.inbox_overview), style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() })
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            maxItemsInEachRow = metricsPerRow
                        ) {
                            HomeStatTile(stringResource(R.string.inbox_high_priority), highPriorityCount,
                                Modifier.weight(1f)) { focusOnHigh = true }
                            HomeStatTile(stringResource(R.string.inbox_due_today), dueToday,
                                Modifier.weight(1f)) { onSectionChange(HomeSection.LATER) }
                            HomeStatTile(stringResource(R.string.inbox_overdue), overdueCount,
                                Modifier.weight(1f)) { onSectionChange(HomeSection.LATER) }
                        }
                        FilterChip(
                            selected = focusOnHigh,
                            onClick = { focusOnHigh = !focusOnHigh },
                            label = { Text(stringResource(R.string.inbox_high_only)) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Star, contentDescription = null,
                                    modifier = Modifier.size(16.dp))
                            }
                        )
                    }
                }
            }

            // Empty state, expenses dashboard, insights dashboard, or notification list
            if (selectedSection == HomeSection.EXPENSES) {
                item {
                    ExpensesDashboard(
                        notificationRevision = notificationRevision,
                        onGetExpenseSummary = onGetExpenseSummary,
                        onGetExpensePage = onGetExpensePage,
                        onOpenNotificationId = onOpenNotificationId,
                        expenseTrackingEnabled = expenseTrackingEnabled,
                        onSettings = onSettings
                    )
                }
            } else if (selectedSection == HomeSection.INSIGHTS) {
                item {
                    InsightsDashboard(
                        notificationRevision = notificationRevision,
                        onGetInsights = onGetInsights,
                        onToggleQuietPackage = onToggleQuietPackage
                    )
                }
            } else if (isPagedHistory && historyLoadFailed) {
                item { NotificationLoadError(Modifier.padding(horizontal = 16.dp)) { historyRetry++ } }
            } else if (isPagedHistory && historyRows == null) {
                item { Text("Loading notifications…", modifier = Modifier.padding(horizontal = 16.dp)) }
            } else if (visible.isEmpty() && selectedSection == HomeSection.NOW &&
                !listenerEnabled && dashboardCounts.total == 0) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.inbox_no_important), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.inbox_no_important_description),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else if (visible.isEmpty()) {
                item {
                    val (title, body, icon) = when (selectedSection) {
                        HomeSection.NOW -> Triple(
                            "No important alerts",
                            "New important alerts will appear here.",
                            Icons.Outlined.CheckCircle
                        )
                        HomeSection.LATER -> Triple(
                            "Nothing saved for later",
                            "Save a notification here when you want to follow up.",
                            Icons.Outlined.AccessTime
                        )
                        HomeSection.ALL -> Triple(
                            "Your inbox is empty",
                            "New alerts appear here after notification access is enabled. Try sending a test notification from another app.",
                            Icons.Outlined.Notifications
                        )
                        HomeSection.DIGEST -> Triple(
                            "No alerts in Digest",
                            "Low-priority promotions and social updates will appear here.",
                            Icons.AutoMirrored.Outlined.ViewList
                        )
                        HomeSection.HISTORY -> Triple(
                            "History is clear",
                            "Completed, archived, dismissed, and source-removed alerts remain reviewable here.",
                            Icons.Outlined.History
                        )
                        HomeSection.DELETED -> Triple(
                            "No removed notifications",
                            "Notifications canceled by their source apps can be preserved here. This does not prove a sender used “Delete for everyone”.",
                            Icons.Outlined.Security
                        )
                        HomeSection.EXPENSES -> Triple(
                            "No expenses",
                            "",
                            Icons.Outlined.AccountBalanceWallet
                        )
                        HomeSection.INSIGHTS -> Triple(
                            "No insights yet",
                            "Insights will calculate as notification history develops.",
                            Icons.Outlined.BarChart
                        )
                    }
                    EmptyState(title = if (focusOnHigh && selectedSection == HomeSection.NOW) "No high-priority alerts" else title,
                        message = if (focusOnHigh && selectedSection == HomeSection.NOW)
                            "No high-priority or pinned alerts here. Clear the filter to see all important alerts."
                        else body, icon = icon)
                    if (focusOnHigh && selectedSection == HomeSection.NOW) {
                        TextButton(onClick = { focusOnHigh = false },
                            modifier = Modifier.fillMaxWidth()) { Text("Show all important alerts") }
                    }
                    if ((selectedSection == HomeSection.NOW || selectedSection == HomeSection.LATER) &&
                        (listenerEnabled || dashboardCounts.total > 0)) {
                        TextButton(
                            onClick = { onSectionChange(HomeSection.ALL) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Browse all notifications") }
                    }
                }
            } else {
                itemsIndexed(visible, key = { _, item -> item.id }) { index, item ->
                    val currentLaterGroup = if (selectedSection == HomeSection.LATER) laterGroup(item.remindAt, clockMillis) else null
                    val previousLaterGroup = if (index > 0 && selectedSection == HomeSection.LATER)
                        laterGroup(visible[index - 1].remindAt, clockMillis) else null
                    if (currentLaterGroup != null && currentLaterGroup != previousLaterGroup) {
                        Text(
                            text = stringResource(when (currentLaterGroup) {
                                LaterGroup.DUE -> R.string.later_group_due
                                LaterGroup.UPCOMING -> R.string.later_group_upcoming
                                LaterGroup.UNSCHEDULED -> R.string.later_group_unscheduled
                            }),
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    NotificationCard(
                        item = item,
                        hideSensitive = hideSensitive,
                        onClick = {
                            if (selectionMode && !bulkActionRunning) {
                                selectedIds = if (item.id in selectedIds) {
                                    selectedIds - item.id
                                } else {
                                    selectedIds + item.id
                                }
                            } else if (!selectionMode) {
                                onOpenNotification(item)
                            }
                        },
                        onQuickRemind = { triggerAtMillis ->
                            onSetReminder(item.id, triggerAtMillis)
                            coroutineScope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                val result = snackbarHostState.showSnackbar(
                                    message = reminderRequestedMessage,
                                    actionLabel = "Undo",
                                    duration = SnackbarDuration.Short
                                )
                                if (result == SnackbarResult.ActionPerformed) {
                                    onRestoreItem(item)
                                }
                            }
                        },
                        onQuickDone = {
                            onSetState(item.id, NotificationState.DONE)
                            coroutineScope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                val result = snackbarHostState.showSnackbar(
                                    message = "Marked as Done",
                                    actionLabel = "Undo",
                                    duration = SnackbarDuration.Short
                                )
                                if (result == SnackbarResult.ActionPerformed) {
                                    onRestoreItem(item)
                                }
                            }
                        },
                        onQuickTogglePin = {
                            onTogglePin(item)
                        },
                        selectionMode = selectionMode,
                        selected = item.id in selectedIds,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
                if (isPagedHistory && historyCursor != null) {
                    item {
                        TextButton(
                            onClick = { historyPagesRequested++ },
                            enabled = !historyLoading,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) { Text(if (historyLoading) "Loading…" else "Load more") }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeStatTile(
    label: String,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(count.toString(), style = MaterialTheme.typography.titleLarge)
            Text(label, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun InboxNavigation(
    section: HomeSection,
    moreExpanded: Boolean,
    onMoreExpanded: (Boolean) -> Unit,
    onSectionChange: (HomeSection) -> Unit,
    onOpenWellbeing: () -> Unit,
    onOpenDemo: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val largeLabels = LocalDensity.current.fontScale >= 1.5f
    val tabs = listOf(HomeSection.NOW, HomeSection.LATER, HomeSection.ALL, null)
    Surface(color = colors.surface) {
        Column(Modifier.navigationBarsPadding().selectableGroup()) {
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.65f))
            tabs.chunked(if (largeLabels) 2 else 4).forEach { tabRow ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp)) {
                    tabRow.forEach { tab ->
                        val icon = when (tab) {
                            HomeSection.NOW -> Icons.Outlined.Notifications
                            HomeSection.LATER -> Icons.Outlined.AccessTime
                            HomeSection.ALL -> Icons.AutoMirrored.Outlined.ViewList
                            else -> Icons.Outlined.MoreHoriz
                        }
                        val label = when (tab) {
                            HomeSection.NOW -> R.string.inbox_important
                            HomeSection.LATER -> R.string.inbox_later
                            HomeSection.ALL -> R.string.inbox_all
                            else -> R.string.inbox_more
                        }
                        Box(Modifier.weight(1f)) {
                            InboxTab(
                                selected = tab == section || (tab == null && section !in tabs),
                                label = stringResource(label),
                                icon = icon,
                                horizontal = largeLabels,
                                onClick = {
                                    if (tab == null) onMoreExpanded(true) else onSectionChange(tab)
                                }
                            )
                            if (tab == null) {
                                InboxMoreMenu(
                                    expanded = moreExpanded,
                                    onDismiss = { onMoreExpanded(false) },
                                    onSectionChange = onSectionChange,
                                    onOpenWellbeing = onOpenWellbeing,
                                    onOpenDemo = onOpenDemo
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxTab(
    selected: Boolean,
    label: String,
    icon: ImageVector,
    horizontal: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val tabModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .clip(MaterialTheme.shapes.medium)
        .selectable(selected = selected, role = Role.Tab, onClick = onClick)
        .padding(horizontal = 4.dp, vertical = 6.dp)
    val indicator: @Composable () -> Unit = {
        Surface(
            shape = CircleShape,
            color = if (selected) colors.primaryContainer else colors.surface,
            contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier
                .padding(horizontal = if (horizontal) 6.dp else 14.dp, vertical = 4.dp)
                .size(22.dp))
        }
    }
    val text: @Composable () -> Unit = {
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
            color = if (selected) colors.primary else colors.onSurfaceVariant)
    }
    if (horizontal) {
        Row(tabModifier, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
            indicator()
            text()
        }
    } else {
        Column(tabModifier, horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            indicator()
            text()
        }
    }
}

@Composable
private fun InboxMoreMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onSectionChange: (HomeSection) -> Unit,
    onOpenWellbeing: () -> Unit,
    onOpenDemo: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        listOf(HomeSection.DIGEST, HomeSection.HISTORY, HomeSection.EXPENSES, HomeSection.INSIGHTS).forEach { destination ->
            DropdownMenuItem(
                text = { Text(stringResource(homeSectionTitle(destination))) },
                onClick = {
                    onDismiss()
                    onSectionChange(destination)
                }
            )
        }
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(stringResource(R.string.wb_home)) },
            onClick = { onDismiss(); onOpenWellbeing() }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.demo_open)) },
            onClick = { onDismiss(); onOpenDemo() }
        )
    }
}

private fun homeSectionTitle(section: HomeSection): Int = when (section) {
    HomeSection.NOW -> R.string.inbox_important
    HomeSection.LATER -> R.string.inbox_later
    HomeSection.ALL -> R.string.inbox_all_notifications
    HomeSection.DIGEST -> R.string.inbox_digest
    HomeSection.HISTORY -> R.string.inbox_history
    HomeSection.DELETED -> R.string.inbox_removed
    HomeSection.EXPENSES -> R.string.inbox_expenses
    HomeSection.INSIGHTS -> R.string.inbox_insights
}

@Composable
private fun BulkActionBar(
    selectedCount: Int,
    onDone: () -> Unit,
    onSnooze: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        tonalElevation = 3.dp,
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            BulkAction(
                icon = Icons.Outlined.CheckCircle,
                label = "Done",
                enabled = selectedCount > 0,
                onClick = onDone,
                modifier = Modifier.weight(1f)
            )
            BulkAction(
                icon = Icons.Outlined.AccessTime,
                label = "1 hour",
                enabled = selectedCount > 0,
                onClick = onSnooze,
                modifier = Modifier.weight(1f)
            )
            BulkAction(
                icon = Icons.Outlined.Archive,
                label = "Archive",
                enabled = selectedCount > 0,
                onClick = onArchive,
                modifier = Modifier.weight(1f)
            )
            BulkAction(
                icon = Icons.Outlined.Delete,
                label = "Delete",
                enabled = selectedCount > 0,
                onClick = onDelete,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun BulkAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
private fun SectionChip(
    label: String,
    count: Int?,
    icon: ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (isSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val border = if (isSelected) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    }

    Surface(
        shape = RoundedCornerShape(100.dp),
        color = containerColor,
        border = border,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor
            )
            if (count != null && count > 0) {
                Surface(
                    shape = RoundedCornerShape(100.dp),
                    color = contentColor.copy(alpha = 0.15f)
                ) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = contentColor,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp)
                    )
                }
            }
        }
    }
}

