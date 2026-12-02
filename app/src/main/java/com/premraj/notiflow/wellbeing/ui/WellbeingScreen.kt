package com.premraj.notiflow.wellbeing.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.OndemandVideo
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.premraj.notiflow.wellbeing.capture.*
import com.premraj.notiflow.wellbeing.domain.AppCategory
import com.premraj.notiflow.wellbeing.extras.*
import com.premraj.notiflow.R
import com.premraj.notiflow.ui.DestinationRow
import com.premraj.notiflow.ui.PrivacyScreen
import com.premraj.notiflow.ui.ScreenBar
import com.premraj.notiflow.ui.ScreenPanel
import com.premraj.notiflow.wellbeing.protection.ProtectionScreen
import com.premraj.notiflow.wellbeing.reduction.ReductionScreen
import com.premraj.notiflow.wellbeing.reports.ReportsScreen
import com.premraj.notiflow.wellbeing.shortvideo.ShortVideoScreen

private enum class WellbeingPage { OVERVIEW, REPORTS, LIMITS, VIDEOS, PROTECTION, INSIGHTS, PRIVACY, BATTERY }

fun durationText(ms: Long): String = "${ms / 3_600_000}h ${(ms / 60_000) % 60}m"
@Composable
fun wellbeingDuration(ms: Long): String = stringResource(R.string.wb_duration, ms / 3_600_000, ms / 60_000 % 60)
private fun categoryLabel(category: AppCategory): Int = when (category) {
    AppCategory.SOCIAL -> R.string.wb_social; AppCategory.VIDEO -> R.string.wb_video
    AppCategory.GAMES -> R.string.wb_games; AppCategory.PRODUCTIVE -> R.string.wb_productive
    AppCategory.EDUCATION -> R.string.wb_education; AppCategory.OTHER -> R.string.wb_other
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WellbeingScreen(onBack: () -> Unit, vm: WellbeingViewModel = viewModel(), presentation: WellbeingPresentationViewModel = viewModel()) {
    val options by presentation.options.collectAsStateWithLifecycle()
    WellbeingLocale(options.language) { WellbeingContent(onBack, vm, options.language, presentation::language) }
}
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun WellbeingContent(onBack: () -> Unit, vm: WellbeingViewModel, language: String, setLanguage: (String) -> Unit) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val running by PickupService.running.collectAsStateWithLifecycle()
    val capture by vm.capture.collectAsStateWithLifecycle()
    val captureIssue by PickupService.issue.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); now = System.currentTimeMillis() } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var page by rememberSaveable { mutableStateOf(WellbeingPage.OVERVIEW) }
    val overviewList = rememberLazyListState()
    var usageDisclosureDismissed by rememberSaveable { mutableStateOf(false) }
    val showOverview = { page = WellbeingPage.OVERVIEW }
    BackHandler { if (page != WellbeingPage.OVERVIEW) showOverview() else onBack() }
    when (page) {
        WellbeingPage.OVERVIEW -> Unit
        WellbeingPage.REPORTS -> { ReportsScreen(onBack = showOverview); return }
        WellbeingPage.LIMITS -> { ReductionScreen(onBack = showOverview); return }
        WellbeingPage.VIDEOS -> { ShortVideoScreen(onBack = showOverview); return }
        WellbeingPage.PROTECTION -> { ProtectionScreen(onBack = showOverview); return }
        WellbeingPage.INSIGHTS -> { InsightsScreen(onBack = showOverview); return }
        WellbeingPage.PRIVACY -> { PrivacyScreen(onBack = showOverview); return }
        WellbeingPage.BATTERY -> { BatteryGuidanceScreen(onBack = showOverview); return }
    }
    var pickupDisclosure by remember { mutableStateOf(false) }
    var clearConfirm by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<Int?>(null) }
    fun startCapture(explicit: Boolean = true) {
        vm.startCapture(context, explicit) { ok -> if (!ok) actionError = R.string.wb_capture_error }
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Foreground services can run if notifications are denied, but disclosure remains explicit.
        startCapture()
    }
    fun stop() {
        context.stopService(Intent(context, PickupService::class.java))
        UsageRefreshWorker.cancel(context)
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) vm.refresh() }
        lifecycle.addObserver(observer)
        vm.refresh()
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(state.consent, state.access, state.loading) {
        if (state.loading) return@LaunchedEffect
        if (state.consent && state.access) UsageRefreshWorker.schedule(context)
        else stop()
    }
    Scaffold(topBar = {
        ScreenBar(stringResource(R.string.wb_home), onBack, stringResource(R.string.wb_back))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = overviewList, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                ScreenPanel {
                    Text(stringResource(R.string.wb_collection_health), style = MaterialTheme.typography.titleMedium)
                    val effective = if (captureIssue != CaptureIssue.NONE) capture.copy(issue = captureIssue) else capture
                    val health = CapturePolicy.health(state.consent, state.access, effective, running, now)
                    Text(stringResource(when (health) {
                        CaptureHealth.OFF -> R.string.wb_not_observing
                        CaptureHealth.PERMISSION -> R.string.wb_capture_permission
                        CaptureHealth.INTERRUPTED -> R.string.wb_capture_interrupted
                        CaptureHealth.ERROR -> R.string.wb_capture_problem
                        CaptureHealth.OBSERVING -> R.string.wb_observing
                    }))
                    if (capture.restarted) Text(stringResource(R.string.wb_capture_restarted))
                    if (capture.refreshedAt > 0) Text(stringResource(R.string.wb_last_usage_refresh,
                        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(capture.refreshedAt))))
                    if (capture.heartbeat > 0) Text(stringResource(R.string.wb_last_observed,
                        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(capture.heartbeat))))
                }
            }
            if (!state.consent || !state.access) {
                item {
                    ScreenPanel {
                        Text(stringResource(R.string.wb_usage_access), style = MaterialTheme.typography.titleMedium)
                        if (usageDisclosureDismissed) {
                            TextButton(onClick = { usageDisclosureDismissed = false }) {
                                Text(stringResource(R.string.wb_review_usage))
                            }
                        } else {
                            Text(stringResource(R.string.wb_usage_disclosure), style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = {
                                vm.accept {
                                    runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                                        .onFailure { actionError = R.string.wb_usage_settings_error }
                                }
                            }) { Text(stringResource(R.string.wb_agree_usage)) }
                            TextButton(onClick = { usageDisclosureDismissed = true }) {
                                Text(stringResource(R.string.wb_not_now))
                            }
                        }
                    }
                }
            }
            state.error?.let { item { Text(stringResource(R.string.wb_usage_error), color = MaterialTheme.colorScheme.error) } }
            actionError?.let { item { Text(stringResource(it), color = MaterialTheme.colorScheme.error) } }
            if (state.consent && state.access) {
                item {
                    ScreenPanel(highlighted = true) {
                        Text(stringResource(R.string.wb_today, wellbeingDuration(state.snapshot.totalMs)), style = MaterialTheme.typography.headlineSmall)
                        Text(stringResource(R.string.wb_android_estimate))
                        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        OutlinedButton(onClick = vm::refresh) { Text(stringResource(R.string.wb_refresh)) }
                    }
                }
            }
            item {
                ScreenPanel {
                    DestinationRow(stringResource(R.string.wb_reports), Icons.Outlined.BarChart,
                        onClick = { page = WellbeingPage.REPORTS })
                    DestinationRow(stringResource(R.string.wb_limits), Icons.Outlined.Schedule,
                        onClick = { page = WellbeingPage.LIMITS })
                    DestinationRow(stringResource(R.string.wb_short_counter), Icons.Outlined.OndemandVideo,
                        onClick = { page = WellbeingPage.VIDEOS })
                    DestinationRow(stringResource(R.string.wb_protection), Icons.Outlined.Security,
                        onClick = { page = WellbeingPage.PROTECTION })
                    DestinationRow(stringResource(R.string.wb_insights), Icons.Outlined.QueryStats,
                        onClick = { page = WellbeingPage.INSIGHTS })
                }
            }
            if (state.consent && state.access) {
                item {
                    Text(stringResource(R.string.wb_hourly), style = MaterialTheme.typography.titleMedium)
                    val bars = state.snapshot.hourly
                    val color = MaterialTheme.colorScheme.primary
                    val hourlyDescription = bars.mapIndexed { hour, value ->
                        stringResource(R.string.wb_hour_usage, "$hour:00", value / 60_000)
                    }.joinToString(", ")
                    Canvas(Modifier.fillMaxWidth().height(120.dp).semantics {
                        contentDescription = hourlyDescription
                    }) {
                        val width = size.width / 24
                        val max = maxOf(1L, bars.maxOrNull() ?: 1)
                        bars.forEachIndexed { index, value ->
                            val height = size.height * value.toFloat() / max
                            drawRect(color, Offset(index * width, size.height - height), Size(width * 0.75f, height))
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("00"); Text("06"); Text("12"); Text("18"); Text("23")
                    }
                }
                item {
                    Text(stringResource(R.string.wb_pickup_counts, state.snapshot.unlocks, state.snapshot.pickups))
                    Text(stringResource(R.string.wb_pickup_note))
                    Button(onClick = { if (capture.requested) vm.stopCapture(context) else pickupDisclosure = true }) {
                        Text(stringResource(if (capture.requested) R.string.wb_pickup_stop else R.string.wb_pickup_enable))
                    }
                    if (capture.requested && (!running || captureIssue != CaptureIssue.NONE))
                        OutlinedButton(onClick = { startCapture(false) }) { Text(stringResource(R.string.wb_capture_retry)) }
                }
                item { Text(stringResource(R.string.wb_productivity), style = MaterialTheme.typography.titleLarge) }
                items(AppCategory.entries, key = { it.name }) { category ->
                    val categoryName = stringResource(categoryLabel(category))
                    val productiveDescription = stringResource(R.string.wb_category_productive, categoryName)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(categoryName)
                        Switch(checked = category in state.snapshot.productive,
                            modifier = Modifier.semantics { contentDescription = productiveDescription },
                            onCheckedChange = { vm.productive(category, it) })
                    }
                }
                item { Text(stringResource(R.string.wb_apps), style = MaterialTheme.typography.titleLarge) }
                items(state.snapshot.apps, key = { it.packageName }) { app ->
                    var expanded by remember { mutableStateOf(false) }
                    Card { Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(app.label, style = MaterialTheme.typography.titleMedium)
                        Text("${app.packageName} · ${wellbeingDuration(app.durationMs)}")
                        Box {
                            TextButton(onClick = { expanded = true }) { Text(stringResource(categoryLabel(app.category))) }
                            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                                AppCategory.entries.forEach { category -> DropdownMenuItem(
                                    text = { Text(stringResource(categoryLabel(category))) }, onClick = { expanded = false; vm.category(app.packageName, category) }) }
                            }
                        }
                    } }
                }
            }
            item {
                ScreenPanel {
                    Text(stringResource(R.string.wb_language), style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("system" to R.string.wb_system_language, "en" to R.string.wb_english, "hi" to R.string.wb_hindi).forEach { (value, label) ->
                            FilterChip(selected = language == value, onClick = { setLanguage(value) },
                                label = { Text(stringResource(label)) })
                        }
                    }
                    DestinationRow(stringResource(R.string.wb_privacy_title), Icons.Outlined.PrivacyTip,
                        onClick = { page = WellbeingPage.PRIVACY })
                    DestinationRow(stringResource(R.string.wb_battery_help), Icons.Outlined.BatterySaver,
                        onClick = { page = WellbeingPage.BATTERY })
                    Text(stringResource(R.string.wb_local_intro), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (state.consent) item {
                OutlinedButton(onClick = { vm.disable(false, ::stop) }) { Text(stringResource(R.string.wb_off)) }
            }
            item { TextButton(onClick = { clearConfirm = true }) { Text(stringResource(R.string.wb_clear_off)) } }
        }
    }
    if (pickupDisclosure) AlertDialog(onDismissRequest = { pickupDisclosure = false }, title = { Text(stringResource(R.string.wb_pickup_title)) },
        text = { Text(stringResource(R.string.wb_pickup_disclosure)) },
        confirmButton = { TextButton(onClick = {
            pickupDisclosure = false
            if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else startCapture()
        }) { Text(stringResource(R.string.wb_agree_start)) } }, dismissButton = { TextButton(onClick = { pickupDisclosure = false }) { Text(stringResource(R.string.wb_not_now)) } })
    if (clearConfirm) AlertDialog(onDismissRequest = { clearConfirm = false }, title = { Text(stringResource(R.string.wb_clear_title)) },
        text = { Text(stringResource(R.string.wb_clear_disclosure)) },
        confirmButton = { TextButton(onClick = { clearConfirm = false; vm.disable(true, ::stop) }) { Text(stringResource(R.string.wb_delete_off)) } },
        dismissButton = { TextButton(onClick = { clearConfirm = false }) { Text(stringResource(R.string.wb_cancel)) } })
}
