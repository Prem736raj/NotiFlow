package com.premraj.notiflow.wellbeing.reduction

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import com.premraj.notiflow.R
import com.premraj.notiflow.ui.ScreenBar
import com.premraj.notiflow.ui.ScreenPanel
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.premraj.notiflow.wellbeing.data.*
import com.premraj.notiflow.wellbeing.shortvideo.*
import com.premraj.notiflow.wellbeing.ui.wellbeingDuration
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.*

data class LimitApp(val pkg: String, val label: String)
@HiltViewModel
class ReductionViewModel @Inject constructor(val settings: ReductionSettings, private val usage: WellbeingRepository,
    private val goals: GoalRepository, shortSettings: ShortSettings, shortRepository: ShortVideoRepository, @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context) : ViewModel() {
    val options = settings.options.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ReductionOptions())
    val detectorStatus = combine(shortSettings.options, ShortVideoAccessibilityService.connected,
        shortRepository.error, ShortVideoAccessibilityService.activeSurface, flow {
            while (true) { emit(System.currentTimeMillis()); delay(2000) }
        }) { flags, connected, error, active, now ->
        when {
            !flags.enabled -> R.string.wb_reduction_detector_off
            !connected -> R.string.wb_reduction_detector_disconnected
            error != null -> R.string.wb_reduction_detector_storage
            active == null || now - active.sampledAt !in 0..2000 -> R.string.wb_reduction_detector_stale
            active.mode == VideoMode.SHORT -> R.string.wb_reduction_detector_short
            active.mode == VideoMode.NORMAL -> R.string.wb_reduction_detector_normal
            else -> R.string.wb_reduction_detector_unknown
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), R.string.wb_reduction_detector_stale)
    val apps = MutableStateFlow<List<LimitApp>>(emptyList())
    val progress = MutableStateFlow<GoalProgress?>(null)
    val message = MutableStateFlow<Int?>(null)
    val loading = MutableStateFlow(false)
    init { refresh() }
    fun change(change: (ReductionOptions) -> ReductionOptions, done: () -> Unit = {}) { viewModelScope.launch {
        try { settings.update(change); updateGoal(); done() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { message.value = R.string.wb_save_limits_error }
    } }
    fun refresh() { viewModelScope.launch {
        if (loading.value) return@launch
        loading.value = true
        try {
            apps.value = withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .filter { it.activityInfo.packageName != context.packageName }
                    .map { LimitApp(it.activityInfo.packageName, it.loadLabel(context.packageManager).toString()) }.distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
            }
            updateGoal()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { message.value = R.string.wb_goal_error }
        finally { loading.value = false }
    } }
    fun importBaseline() { viewModelScope.launch {
        if (loading.value) return@launch
        loading.value = true
        try {
            for (offset in 14L downTo 0L) usage.refresh(LocalDate.now().minusDays(offset))
            updateGoal(); message.value = R.string.wb_import_done
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { message.value = R.string.wb_import_error }
        finally { loading.value = false }
    } }
    private suspend fun updateGoal() {
        progress.value = goals.read()
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReductionScreen(onBack: () -> Unit, vm: ReductionViewModel = viewModel()) {
    val context = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) vm.refresh()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val options by vm.options.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val detectorStatus by vm.detectorStatus.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val connected by ReductionAccessibilityService.connected.collectAsStateWithLifecycle()
    val status by ReductionAccessibilityService.status.collectAsStateWithLifecycle()
    var disclosure by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<LimitApp?>(null) }
    var schedule by remember { mutableStateOf<FocusSchedule?>(null) }
    BackHandler { onBack() }
    Scaffold(topBar = {
        ScreenBar(stringResource(R.string.wb_reduction_limits_focus), onBack, stringResource(R.string.wb_reduction_back))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                ScreenPanel() {
                    Text(stringResource(R.string.wb_reduction_make_room_for_what_matters), style = MaterialTheme.typography.headlineSmall)
                    Text(if (!options.enabled) stringResource(R.string.wb_limits_off) else if (connected) stringResource(R.string.wb_limit_connected) else stringResource(R.string.wb_limit_reconnect))
                    Text(stringResource(R.string.wb_reduction_app_limits_use_android_s_foreground))
                    Button(onClick = { disclosure = true }) { Text(stringResource(R.string.wb_reduction_enable_review_blocking_access)) }
                    if (options.enabled) OutlinedButton(onClick = { vm.change({ it.copy(enabled = false) }) }) { Text(stringResource(R.string.wb_reduction_turn_limits_off)) }
                    Text(stringResource(R.string.wb_reduction_a_limit_opens_a_10_second))
                }
            }
            status?.let { item { Text(stringResource(it), color = MaterialTheme.colorScheme.error) } }
            item {
                Text(stringResource(detectorStatus))
                Text(stringResource(R.string.wb_reduction_count_quality))
            }
            message?.let { item { Text(stringResource(it)) } }
            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            item {
                Text(stringResource(R.string.wb_reduction_weekly_goal), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.wb_week_goal, options.weeklyReduction))
                Slider(options.weeklyReduction.toFloat(), onValueChange = { value -> vm.change({ it.copy(weeklyReduction = value.toInt()) }) }, valueRange = 5f..50f, steps = 8)
                progress?.let { p ->
                    Text(p.targetDailyMs?.let { stringResource(R.string.wb_goal_budget, wellbeingDuration(it), wellbeingDuration(p.weekUsedMs), wellbeingDuration(p.weekBudgetMs ?: 0)) } ?: stringResource(R.string.wb_goal_unknown))
                    Text(stringResource(R.string.wb_streak_days, p.streak, stringResource(when { p.streak >= 30 -> R.string.wb_badge_30; p.streak >= 7 -> R.string.wb_badge_7; p.streak >= 3 -> R.string.wb_badge_3; else -> R.string.wb_badge_first })))
                }
                OutlinedButton(onClick = vm::importBaseline, enabled = !loading) { Text(stringResource(R.string.wb_reduction_import_available_baseline_refresh)) }
            }
            item {
                Text(stringResource(R.string.wb_reduction_doomscroll_alert), style = MaterialTheme.typography.titleLarge)
                Text(if (options.doomThreshold == 0) stringResource(R.string.wb_off_short) else stringResource(R.string.wb_doom_rule, options.doomThreshold))
                Row { listOf(0, 10, 20, 30).forEach { n -> TextButton(onClick = { vm.change({ it.copy(doomThreshold = n) }) }) { Text(if (n == 0) stringResource(R.string.wb_off_short) else "$n") } } }
            }
            item {
                Text(stringResource(R.string.wb_reduction_schedules), style = MaterialTheme.typography.titleLarge)
                listOf(options.focus, options.bedtime).forEach { s ->
                    OutlinedButton(onClick = { schedule = s }) { Text(stringResource(R.string.wb_schedule_summary, stringResource(if (s.name == "Focus") R.string.wb_focus else R.string.wb_bedtime), stringResource(if (s.enabled) R.string.wb_on else R.string.wb_off_short), s.packages.size)) }
                }
                Text(stringResource(R.string.wb_reduction_times_follow_your_device_s_local))
                Text(stringResource(R.string.wb_reduction_grayscale_suggestion_android_settings_digital_wellbeing))
                TextButton(onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } }) { Text(stringResource(R.string.wb_reduction_open_accessibility_settings)) }
            }
            item { Text(stringResource(R.string.wb_reduction_daily_limits_0_means_no_limit), style = MaterialTheme.typography.titleLarge) }
            items(apps, key = { it.pkg }) { app ->
                val rule = options.limits.firstOrNull { it.pkg == app.pkg }
                OutlinedCard(onClick = { editing = app }) { Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(app.label); Text(stringResource(R.string.wb_daily_rules, rule?.minutes ?: 0, rule?.shorts ?: 0))
                } }
            }
            item { Text(stringResource(R.string.wb_reduction_widget_add_notiflow_wellbeing_from_your)) }
        }
    }
    editing?.let { app ->
        val rule = options.limits.firstOrNull { it.pkg == app.pkg } ?: AppLimit(app.pkg)
        var minutes by remember(app.pkg) { mutableStateOf(rule.minutes.toString()) }
        var shorts by remember(app.pkg) { mutableStateOf(rule.shorts.toString()) }
        val m = minutes.toIntOrNull(); val s = shorts.toIntOrNull()
        val supported = com.premraj.notiflow.wellbeing.shortvideo.VideoDetectors.all.any { it.packageName == app.pkg }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(app.label) }, text = { Column {
            OutlinedTextField(minutes, onValueChange = { minutes = it }, label = { Text(stringResource(R.string.wb_reduction_minutes_day_0_1440)) }, singleLine = true)
            if (supported) OutlinedTextField(shorts, onValueChange = { shorts = it }, label = { Text(stringResource(R.string.wb_reduction_shorts_day_0_10000)) }, singleLine = true)
            Text(stringResource(R.string.wb_reduction_limits_apply_only_while_their_observation))
        } }, confirmButton = { TextButton(enabled = m != null && m in 0..1440 && (!supported || s != null && s in 0..10000), onClick = {
            vm.change({ o -> o.copy(limits = o.limits.filterNot { it.pkg == app.pkg } + AppLimit(app.pkg, m!!, if (supported) s!! else 0)) }); editing = null
        }) { Text(stringResource(R.string.wb_reduction_save)) } }, dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.wb_reduction_cancel)) } })
    }
    schedule?.let { original -> ScheduleEditor(original, apps, onDismiss = { schedule = null }) { updated ->
        vm.change({ if (original.name == "Focus") it.copy(focus = updated) else it.copy(bedtime = updated) }); schedule = null
    } }
    if (disclosure) AlertDialog(onDismissRequest = { disclosure = false }, title = { Text(stringResource(R.string.wb_reduction_accessibility_access_for_limits)) },
        text = { Text(stringResource(R.string.wb_reduction_notiflow_uses_android_accessibility_to_observe), Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { disclosure = false; vm.change({ it.copy(enabled = true) }) {
            runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }.onFailure { vm.message.value = R.string.wb_limits_settings }
        } }) { Text(stringResource(R.string.wb_reduction_agree_and_open_settings)) } }, dismissButton = { TextButton(onClick = { disclosure = false }) { Text(stringResource(R.string.wb_reduction_not_now)) } })
}
@Composable
private fun ScheduleEditor(original: FocusSchedule, apps: List<LimitApp>, onDismiss: () -> Unit, save: (FocusSchedule) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    fun clock(value: Int) = "%02d:%02d".format(value / 60, value % 60)
    fun parse(value: String): Int? = runCatching { LocalTime.parse(value).let { it.hour * 60 + it.minute } }.getOrNull()
    var start by remember { mutableStateOf(clock(original.startMinute)) }
    var end by remember { mutableStateOf(clock(original.endMinute)) }
    var enabled by remember { mutableStateOf(original.enabled) }
    var days by remember { mutableStateOf(original.days) }
    var selected by remember { mutableStateOf(original.packages) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(if (original.name == "Focus") R.string.wb_focus else R.string.wb_bedtime)) }, text = {
        Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
            Row { Text(stringResource(R.string.wb_reduction_enabled)); Switch(enabled, onCheckedChange = { enabled = it }) }
            OutlinedTextField(start, onValueChange = { start = it }, label = { Text(stringResource(R.string.wb_reduction_start_hh_mm)) }, singleLine = true)
            OutlinedTextField(end, onValueChange = { end = it }, label = { Text(stringResource(R.string.wb_reduction_end_hh_mm)) }, singleLine = true)
            Text(stringResource(R.string.wb_reduction_start_days))
            DayOfWeek.entries.forEach { day -> Row { Checkbox(day.value in days, onCheckedChange = { days = if (it) days + day.value else days - day.value }); Text(day.getDisplayName(java.time.format.TextStyle.FULL, locale)) } }
            Text(stringResource(R.string.wb_reduction_apps_to_block))
            apps.forEach { app -> Row { Checkbox(app.pkg in selected, onCheckedChange = { selected = if (it) selected + app.pkg else selected - app.pkg }); Text(app.label) } }
        }
    }, confirmButton = { TextButton(enabled = parse(start) != null && parse(end) != null && parse(start) != parse(end) && (!enabled || days.isNotEmpty() && selected.isNotEmpty()), onClick = {
        save(original.copy(enabled = enabled, startMinute = parse(start)!!, endMinute = parse(end)!!, days = days, packages = selected))
    }) { Text(stringResource(R.string.wb_reduction_save)) } }, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.wb_reduction_cancel)) } })
}
