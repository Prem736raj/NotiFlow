package com.premraj.notiflow.ui

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsOff
import com.premraj.notiflow.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.premraj.notiflow.data.HomeSection
import com.premraj.notiflow.data.MetricsTracker
import com.premraj.notiflow.data.NotificationItem
import com.premraj.notiflow.data.readNotificationData
import com.premraj.notiflow.service.NotiFlowNotificationListener

private enum class AppScreen { HOME, SEARCH, SETTINGS, DETAIL }

@Composable
internal fun NotificationLoadError(modifier: Modifier = Modifier, onRetry: () -> Unit) {
    Column(modifier) {
        Text(stringResource(R.string.notification_load_error))
        TextButton(onClick = onRetry) { Text(stringResource(R.string.search_try_again)) }
    }
}

@Composable
fun NotiFlowApp(
    viewModel: NotiFlowViewModel,
    requestedNotificationId: Long?,
    requestedDigest: Boolean,
    requestedReport: String? = null,
    requestedReportKey: String? = null,
    onNavigationRequestConsumed: () -> Unit
) {
    val context = LocalContext.current
    val notificationRevision by viewModel.notificationRevision.collectAsStateWithLifecycle()
    val initialLoadComplete by viewModel.initialLoadComplete.collectAsStateWithLifecycle()
    val reminderRecoveryRetrying by viewModel.reminderRecoveryRetrying.collectAsStateWithLifecycle()
    val prefVersion by viewModel.preferencesVersion.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(AppScreen.HOME.name) }
    var section by rememberSaveable { mutableStateOf(HomeSection.NOW.name) }
    var detailId by rememberSaveable { mutableStateOf<Long?>(null) }
    var detailOrigin by rememberSaveable { mutableStateOf(AppScreen.HOME) }
    var detailFromMedia by rememberSaveable { mutableStateOf(false) }
    val screenState = rememberSaveableStateHolder()
    fun openDetail(id: Long, origin: AppScreen, fromMedia: Boolean = false) {
        detailId = id
        detailOrigin = origin
        detailFromMedia = fromMedia
        screen = AppScreen.DETAIL.name
        viewModel.markRead(id)
        MetricsTracker.recordEvent(context, MetricsTracker.EVENT_NOTIFICATION_RETRIEVED)
    }

    var privacyOpen by rememberSaveable { mutableStateOf(false) }
    var savedMediaOpen by rememberSaveable { mutableStateOf(false) }
    fun closeDetail() {
        screen = detailOrigin.name
        savedMediaOpen = detailFromMedia
        detailFromMedia = false
        detailId = null
    }
    var wellbeingOpen by rememberSaveable { mutableStateOf(false) }
    var reportDestination by rememberSaveable { mutableStateOf<String?>(null) }
    var reportDestinationKey by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(requestedReport, requestedReportKey) {
        if (requestedReport != null) {
            reportDestinationKey = requestedReportKey
            reportDestination = requestedReport
            onNavigationRequestConsumed()
        }
    }
    BackHandler(enabled = reportDestination != null) { reportDestination = null }
    reportDestination?.let { value ->
        val period = com.premraj.notiflow.wellbeing.reports.ReportPeriod.valueOf(value)
        androidx.compose.runtime.key(value) {
            com.premraj.notiflow.wellbeing.reports.ReportDestination(period, onBack = { reportDestination = null }, reportKey = reportDestinationKey)
        }
        return
    }
    BackHandler(enabled = wellbeingOpen) { wellbeingOpen = false }
    if (wellbeingOpen) {
        com.premraj.notiflow.wellbeing.ui.WellbeingScreen(onBack = { wellbeingOpen = false })
        return
    }

    val listenerEnabled = rememberNotificationListenerState(context)
    val listenerConnected by NotiFlowNotificationListener.isServiceConnected.collectAsStateWithLifecycle()
    val captureHealth by NotiFlowNotificationListener.captureHealth.collectAsStateWithLifecycle()
    @Suppress("UNUSED_VARIABLE") val recomposePrefs = prefVersion
    val onboardingComplete = viewModel.preferences.onboardingComplete

    BackHandler(enabled = privacyOpen) { privacyOpen = false }
    BackHandler(enabled = savedMediaOpen) { savedMediaOpen = false }

    if (privacyOpen) {
        PrivacyScreen(onBack = { privacyOpen = false })
        return
    }

    if (savedMediaOpen) {
        SavedMediaScreen(
            viewModel = viewModel,
            onOpenNotification = { linkedId ->
                savedMediaOpen = false
                openDetail(linkedId, AppScreen.SETTINGS, fromMedia = true)
            },
            onBack = { savedMediaOpen = false }
        )
        return
    }

    LaunchedEffect(requestedNotificationId, requestedDigest, initialLoadComplete) {
        when {
            requestedNotificationId != null && initialLoadComplete -> {
                val lookup = readNotificationData("Resolve notification link") {
                    viewModel.notificationById(requestedNotificationId)
                }
                if (lookup.isFailure || lookup.getOrNull() != null) {
                    openDetail(requestedNotificationId, AppScreen.HOME)
                }
                onNavigationRequestConsumed()
            }
            requestedNotificationId != null -> Unit
            requestedDigest -> {
                section = HomeSection.DIGEST.name
                screen = AppScreen.HOME.name
                onNavigationRequestConsumed()
            }
        }
    }

    if (!onboardingComplete) {
        OnboardingScreen(
            listenerEnabled = listenerEnabled,
            viewModel = viewModel,
            onOpenPrivacy = { privacyOpen = true },
            onComplete = viewModel::completeOnboarding
        )
        return
    }

    val currentScreen = runCatching { AppScreen.valueOf(screen) }.getOrDefault(AppScreen.HOME)
    BackHandler(enabled = currentScreen != AppScreen.HOME) {
        if (currentScreen == AppScreen.DETAIL) closeDetail()
        else screen = AppScreen.HOME.name
    }

    screenState.SaveableStateProvider(currentScreen.name) {
        when (currentScreen) {
            AppScreen.HOME -> HomeScreen(
                notificationRevision = notificationRevision,
                historyPage = viewModel::historyPage,
                historyCounts = viewModel::historyCounts,
                homeDashboardCounts = viewModel::homeDashboardCounts,
                selectedSection = runCatching { HomeSection.valueOf(section) }.getOrDefault(HomeSection.NOW),
                listenerEnabled = listenerEnabled,
                listenerConnected = listenerConnected,
                lastCapturedAt = captureHealth.lastCapturedAt,
                lastProcessingIssueAt = captureHealth.lastIssueAt,
                latestProcessingFailed = captureHealth.latestProcessingFailed,
                reminderRecoveryRetrying = reminderRecoveryRetrying,
                hideSensitive = viewModel.preferences.hideSensitivePreviews,
                expenseTrackingEnabled = viewModel.preferences.expenseTrackerEnabled,
                onGetExpenseSummary = viewModel::getExpenseSummary,
                onGetExpensePage = viewModel::getExpensePage,
                onGetInsights = viewModel::computeInsights,
                onToggleQuietPackage = viewModel::setQuietPackage,
                onSetState = viewModel::setState,
                onSetReminder = viewModel::setReminder,
                onRestoreItem = viewModel::restoreNotification,
                onTogglePin = { viewModel.setPinned(it, !it.pinned) },
                onBulkSetState = viewModel::bulkSetState,
                onBulkSnooze = viewModel::bulkSnooze,
                onBulkDelete = viewModel::bulkDelete,
                onSectionChange = { section = it.name },
                onOpenNotification = { openDetail(it.id, AppScreen.HOME) },
                onOpenNotificationId = { openDetail(it, AppScreen.HOME) },
                onSearch = {
                    screenState.removeState(AppScreen.SEARCH.name)
                    screen = AppScreen.SEARCH.name
                },
                onOpenWellbeing = { wellbeingOpen = true },
                onReconnectListener = { NotiFlowNotificationListener.requestRebindSafely(context) },
                onSettings = {
                    viewModel.refreshObservedApps()
                    viewModel.refreshStorageStats()
                    screen = AppScreen.SETTINGS.name
                }
            )
            AppScreen.SEARCH -> SearchScreen(
                notificationRevision = notificationRevision,
                searchPage = viewModel::searchPage,
                searchApps = viewModel::searchApps,
                hideSensitive = viewModel.preferences.hideSensitivePreviews,
                onBack = { screen = AppScreen.HOME.name },
                onOpenNotification = { openDetail(it.id, AppScreen.SEARCH) }
            )
            AppScreen.SETTINGS -> SettingsScreen(
                viewModel = viewModel,
                listenerEnabled = listenerEnabled,
                onOpenPrivacy = { privacyOpen = true },
                onOpenSavedMedia = { savedMediaOpen = true },
                onOpenWellbeing = { wellbeingOpen = true },
                onBack = { screen = AppScreen.HOME.name }
            )
            AppScreen.DETAIL -> {
                var item by remember(detailId) { mutableStateOf<NotificationItem?>(null) }
                var loaded by remember(detailId) { mutableStateOf(false) }
                var loadFailed by remember(detailId) { mutableStateOf(false) }
                var retry by remember(detailId) { mutableStateOf(0) }
                var holdDetailForDeletion by remember(detailId) { mutableStateOf(false) }
                LaunchedEffect(detailId, notificationRevision, initialLoadComplete, retry) {
                    if (initialLoadComplete && !holdDetailForDeletion) {
                        val lookup = readNotificationData("Load notification detail") {
                            detailId?.let { viewModel.notificationById(it) }
                        }
                        if (!holdDetailForDeletion) {
                            loadFailed = lookup.isFailure
                            item = lookup.getOrNull()
                            loaded = true
                        }
                    }
                }
                if (item == null) {
                    Scaffold(topBar = { ScreenBar(stringResource(R.string.screen_notification_detail), ::closeDetail) }) { padding ->
                        if (loadFailed) {
                            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                                NotificationLoadError { retry++ }
                            }
                        } else if (loaded) {
                            Column(
                                Modifier.padding(padding).verticalScroll(rememberScrollState())
                            ) {
                                EmptyState(
                                    stringResource(R.string.detail_unavailable_title),
                                    stringResource(R.string.detail_unavailable_body),
                                    Icons.Outlined.NotificationsOff
                                )
                            }
                        } else {
                            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    }
                } else {
                    val currentItem = checkNotNull(item)
                    DetailScreen(
                        item = currentItem,
                        hideSensitive = viewModel.preferences.hideSensitivePreviews,
                        autoCopyOtp = viewModel.preferences.autoCopyOtp,
                        onBack = ::closeDetail,
                        onStateChange = { viewModel.setState(currentItem.id, it) },
                        onSetReminder = { viewModel.setReminder(currentItem.id, it) },
                        onCategoryChange = { viewModel.setCategory(currentItem, it) },
                        onPriorityChange = { viewModel.setPriority(currentItem, it) },
                        onPinnedChange = { viewModel.setPinned(currentItem, it) },
                        onVipChange = { viewModel.setVip(currentItem, it) },
                        onDelete = {
                            // Keep the last detail visible through both deletion and
                            // partial failure. A late revision must not dismiss its
                            // error dialog before the user can review the outcome.
                            holdDetailForDeletion = true
                            viewModel.delete(currentItem.id)
                            closeDetail()
                        },
                        onRemoveExpense = {
                            viewModel.removeExpenseForNotification(currentItem.id)
                        },
                        onOpenOriginal = {
                            NotiFlowNotificationListener.openOriginal(
                                context = context,
                                notificationKey = currentItem.notificationKey,
                                sourcePackage = currentItem.packageName
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberNotificationListenerState(context: Context): Boolean {
    var enabled by remember { mutableStateOf(NotiFlowNotificationListener.isAccessGranted(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val newEnabled = NotiFlowNotificationListener.isAccessGranted(context)
                if (enabled && !newEnabled) {
                    MetricsTracker.recordEvent(context, MetricsTracker.EVENT_PERMISSION_REVOKED)
                }
                enabled = newEnabled
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return enabled
}
