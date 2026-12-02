package com.premraj.notiflow.wellbeing.reports

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import com.premraj.notiflow.R
import com.premraj.notiflow.ui.ScreenBar
import com.premraj.notiflow.ui.ScreenPanel
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.premraj.notiflow.wellbeing.data.*
import com.premraj.notiflow.wellbeing.ui.wellbeingDuration
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@HiltViewModel
class ReportsViewModel @Inject constructor(val reports: ReportRepository,
    private val usage: WellbeingRepository, val settings: WellbeingSettings) : ViewModel() {
    val report = MutableStateFlow<ReportData?>(null)
    val loading = MutableStateFlow(false)
    val error = MutableStateFlow<Int?>(null)
    val history = reports.history.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val notifications = settings.flow.map { it[booleanPreferencesKey("reportNotifications")] == true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    private var job: Job? = null
    private fun loadReport(block: suspend () -> ReportData) {
        val previous = job
        job = viewModelScope.launch {
            previous?.cancelAndJoin()
            loading.value = true; error.value = null
            try { report.value = block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { report.value = null; error.value = R.string.wb_report_error }
            finally { loading.value = false }
        }
    }
    fun generate(period: ReportPeriod) = loadReport {
        if (settings.consent() && usage.hasAccess()) {
            usage.refresh(LocalDate.now().minusDays(1)); usage.refresh()
        }
        reports.generate(period)
    }
    fun openSaved(key: String) = loadReport { reports.load(key) ?: error("Saved report no longer available") }
    fun select(saved: StoredReport) {
        job?.cancel(); loading.value = false; error.value = null
        runCatching { ReportCodec.decode(saved.payload) }.onSuccess { report.value = it }
            .onFailure { error.value = R.string.wb_saved_report_error }
    }
    fun notifications(enabled: Boolean) { viewModelScope.launch { settings.setReportNotifications(enabled) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(onBack: () -> Unit, vm: ReportsViewModel = viewModel(), initialPeriod: ReportPeriod = ReportPeriod.DAILY, initialReportKey: String? = null) {
    LaunchedEffect(initialPeriod, initialReportKey) {
        if (initialReportKey != null) vm.openSaved(initialReportKey) else vm.generate(initialPeriod)
    }
    val report by vm.report.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val notifications by vm.notifications.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val dateFormat = remember(locale) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    }
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var exportError by remember { mutableStateOf<Int?>(null) }
    var sharePdf by remember { mutableStateOf<Boolean?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> vm.notifications(granted) }
    BackHandler { onBack() }
    Scaffold(topBar = {
        ScreenBar(stringResource(R.string.wb_reports_wellbeing_reports), onBack, stringResource(R.string.wb_reports_back))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                ScreenPanel {
                    Text(stringResource(R.string.wb_reports_completed_calendar_periods), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.wb_reports_daily_yesterday_weekly_previous_monday_sunday),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReportPeriod.entries.forEach { period ->
                            FilterChip(
                                selected = (report?.window?.period ?: initialPeriod) == period,
                                enabled = !loading,
                                onClick = { vm.generate(period) },
                                label = { Text(stringResource(ReportPresentation.period(period))) }
                            )
                        }
                    }
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    val notificationsDescription = stringResource(R.string.wb_reports_optional_report_ready_notifications)
                    HorizontalDivider()
                    Row(
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(notificationsDescription, Modifier.weight(1f))
                        Switch(
                            checked = notifications,
                            modifier = Modifier.semantics { contentDescription = notificationsDescription },
                            onCheckedChange = {
                                if (it && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else vm.notifications(it)
                            }
                        )
                    }
                }
            }
            error?.let { item { Text(stringResource(it), color = MaterialTheme.colorScheme.error) } }
            exportError?.let { item { Text(stringResource(it), color = MaterialTheme.colorScheme.error) } }
            report?.let { r ->
                item {
                    val lastDay = r.window.end.minusDays(1)
                    val periodLabel = listOf(r.window.start, lastDay).distinct()
                        .joinToString(" – ") { it.format(dateFormat) }
                    ScreenPanel(highlighted = true) {
                        Text(periodLabel, style = MaterialTheme.typography.titleLarge)
                        if (r.coverageKnown && r.observedDays == 0 && r.totalMs == 0L) {
                            Text(stringResource(R.string.wb_report_no_screen_time), style = MaterialTheme.typography.titleMedium)
                        } else {
                            Text(ReportPresentation.total(context, r), style = MaterialTheme.typography.headlineSmall)
                            Text(ReportPresentation.split(context, r), style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(ReportPresentation.coverage(context, r), style = MaterialTheme.typography.bodySmall)
                    }
                }
                item {
                    ScreenPanel {
                        Text(stringResource(R.string.wb_report_detail_heading), style = MaterialTheme.typography.titleMedium)
                        Text(ReportPresentation.pickups(context, r))
                        Text(ReportPresentation.blocked(context, r))
                        Text(ReportPresentation.sessions(context, r))
                        Text(ReportPresentation.change(context, r))
                        HorizontalDivider()
                        Text(ReportPresentation.score(context, r), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.wb_reports_habit_heuristic_not_a_medical_assessment),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item { ScreenPanel { ReportCharts(r) } }
                item {
                    Text(stringResource(R.string.wb_reports_top_five_unproductive_apps), style = MaterialTheme.typography.titleLarge)
                    if (r.wasteApps.isEmpty()) Text(stringResource(R.string.wb_reports_no_unproductive_app_usage_recorded))
                    r.wasteApps.forEach { Text("${it.label}: ${wellbeingDuration(it.millis)}") }
                    Text(stringResource(R.string.wb_reports_observed_shorts_reels), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.wb_reports_zero_means_no_recorded_impressions_counting))
                    Text(ReportPresentation.quality(context, r))
                    if (r.videos.isEmpty()) Text(stringResource(R.string.wb_reports_no_recorded_events_counting_may_have))
                    r.videos.forEach { Text(ReportPresentation.video(context, r, it)) }
                }
                item {
                    Text(stringResource(R.string.wb_reports_three_suggestions), style = MaterialTheme.typography.titleLarge)
                    ReportPresentation.tips(context, r).forEachIndexed { index, tip -> Text("${index + 1}. $tip") }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !exporting, onClick = { sharePdf = true }) { Text(stringResource(R.string.wb_reports_export_pdf)) }
                        OutlinedButton(enabled = !exporting, onClick = { sharePdf = false }) { Text(stringResource(R.string.wb_reports_export_image)) }
                    }
                }
            }
            item { Text(stringResource(R.string.wb_reports_saved_reports), style = MaterialTheme.typography.titleLarge) }
            items(history, key = { it.reportKey }) { saved ->
                val savedReport = remember(saved.payload) { runCatching { ReportCodec.decode(saved.payload) }.getOrNull() }
                val savedLabel = savedReport?.let { stringResource(ReportPresentation.period(it.window.period)) + " · ${it.window.start}" }
                    ?: stringResource(R.string.wb_saved_report_error)
                TextButton(onClick = { vm.select(saved) }) { Text(savedLabel) }
            }
        }
    }
    sharePdf?.let { pdf -> AlertDialog(onDismissRequest = { sharePdf = null }, title = { Text(stringResource(R.string.wb_reports_share_this_report)) },
        text = { Text(stringResource(R.string.wb_reports_the_exported_file_includes_app_usage)) },
        confirmButton = { TextButton(onClick = {
            sharePdf = null
            report?.let { snapshot -> scope.launch {
                exporting = true; exportError = null
                try {
                    val file = withContext(Dispatchers.IO) { ReportExport.create(context, snapshot, pdf) }
                    ReportExport.share(context, file, pdf)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { exportError = R.string.wb_export_error }
                finally { exporting = false }
            } }
        }) { Text(stringResource(R.string.wb_reports_create_and_choose_recipient)) } }, dismissButton = { TextButton(onClick = { sharePdf = null }) { Text(stringResource(R.string.wb_reports_cancel)) } }) }
}

@Composable
private fun ReportCharts(r: ReportData) {
    val context = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    val trendDescription = r.dailyMs.mapIndexed { i, ms ->
        stringResource(R.string.wb_hour_usage, r.window.start.plusDays(i.toLong()).toString(), ms / 60_000)
    }.joinToString()
    val splitDescription = ReportPresentation.split(context, r)
    val heatDescription = r.heatMs.mapIndexed { i, ms ->
        stringResource(R.string.wb_heat_cell, i / 24 + 1, i % 24, ms / 60_000)
    }.joinToString()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.wb_reports_daily_trend), style = MaterialTheme.typography.titleMedium)
        Canvas(Modifier.fillMaxWidth().height(130.dp).semantics { contentDescription = trendDescription }) {
            val max = maxOf(1L, r.dailyMs.maxOrNull() ?: 1)
            val step = size.width / (r.dailyMs.size - 1).coerceAtLeast(1)
            r.dailyMs.zipWithNext().forEachIndexed { i, (a, b) -> drawLine(primary,
                Offset(i * step, size.height - a.toFloat() / max * size.height), Offset((i + 1) * step, size.height - b.toFloat() / max * size.height), 4f) }
            if (r.dailyMs.size == 1) drawCircle(primary, 5f, Offset(5f, size.height - r.dailyMs[0].toFloat() / max * size.height))
        }
        Text(stringResource(R.string.wb_reports_per_app_time_top_five))
        r.apps.take(5).forEach { app ->
            Text("${app.label}: ${wellbeingDuration(app.millis)}")
            LinearProgressIndicator(progress = { app.millis.toFloat() / maxOf(1L, r.apps.first().millis) }, modifier = Modifier.fillMaxWidth())
        }
        Text(splitDescription)
        Canvas(Modifier.fillMaxWidth().height(130.dp).semantics { contentDescription = splitDescription }) {
            val d = size.height; val left = (size.width - d) / 2
            val fraction = if (r.totalMs > 0) r.productiveMs.toFloat() / r.totalMs else 0f
            drawArc(primary, -90f, fraction * 360, false, Offset(left, 0f), Size(d, d), style = androidx.compose.ui.graphics.drawscope.Stroke(24f))
            drawArc(secondary, -90 + fraction * 360, (1 - fraction) * 360, false, Offset(left, 0f), Size(d, d), style = androidx.compose.ui.graphics.drawscope.Stroke(24f))
        }
        Text(stringResource(R.string.wb_reports_hourly_heatmap_mon_sun_rows_00))
        Canvas(Modifier.fillMaxWidth().height(120.dp).semantics { contentDescription = heatDescription }) {
            val max = maxOf(1L, r.heatMs.maxOrNull() ?: 1)
            val w = size.width / 24; val h = size.height / 7
            r.heatMs.forEachIndexed { i, value -> drawRect(primary.copy(alpha = 0.1f + 0.9f * value.toFloat() / max),
                Offset(i % 24 * w, i / 24 * h), Size((w - 2).coerceAtLeast(1f), (h - 2).coerceAtLeast(1f))) }
        }
    }
}

/** Notification entry uses the same saved language and report UI as the dashboard. */
@Composable
fun ReportDestination(period: ReportPeriod, onBack: () -> Unit, reportKey: String? = null,
    presentation: com.premraj.notiflow.wellbeing.extras.WellbeingPresentationViewModel = viewModel()) {
    val options by presentation.options.collectAsStateWithLifecycle()
    com.premraj.notiflow.wellbeing.extras.WellbeingLocale(options.language) {
        ReportsScreen(onBack = onBack, initialPeriod = period, initialReportKey = reportKey)
    }
}
