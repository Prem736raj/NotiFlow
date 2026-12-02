package com.premraj.notiflow.wellbeing.extras

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.premraj.notiflow.R
import com.premraj.notiflow.ui.ScreenBar
import com.premraj.notiflow.ui.ScreenPanel
import com.premraj.notiflow.wellbeing.data.WellbeingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import com.premraj.notiflow.wellbeing.capture.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Locale

@HiltViewModel
class InsightsViewModel @Inject constructor(private val repository: InsightRepository, private val usage: WellbeingRepository) : ViewModel() {
    val captureHealth = combine(usage.settings.capture, PickupService.running, PickupService.issue, flow {
        while (true) { emit(System.currentTimeMillis()); delay(5000) }
    }) { prefs, running, issue, now ->
        CapturePolicy.health(usage.settings.consent(), usage.hasAccess(),
            if (issue == CaptureIssue.NONE) prefs else prefs.copy(issue = issue), running, now)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CaptureHealth.OFF)
    val snapshot = mutableStateOf<InsightSnapshot?>(null)
    val loading = mutableStateOf(false)
    val failed = mutableStateOf(false)
    private var job: Job? = null
    fun refresh() {
        job?.cancel()
        job = viewModelScope.launch {
            loading.value = true; failed.value = false
            try {
                if (usage.settings.consent() && usage.hasAccess()) {
                    usage.refresh(java.time.LocalDate.now().minusDays(1)); usage.refresh()
                }
                snapshot.value = repository.read()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed.value = true }
            finally { loading.value = false }
        }
    }
    fun baseline(remove: Boolean) = viewModelScope.launch {
        try { if (remove) repository.removeBaseline() else repository.saveBaseline(); refresh() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed.value = true }
    }
}
fun ReplacementHabit.label(): Int = when (this) { ReplacementHabit.BREATHE -> R.string.wb_breathe; ReplacementHabit.READ -> R.string.wb_read; ReplacementHabit.WALK -> R.string.wb_walk }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(onBack: () -> Unit, vm: InsightsViewModel = viewModel(), presentation: WellbeingPresentationViewModel = viewModel()) {
    val context = LocalContext.current
    val options by presentation.options.collectAsStateWithLifecycle()
    val captureHealth by vm.captureHealth.collectAsStateWithLifecycle()
    val snapshot by vm.snapshot; val loading by vm.loading; val failed by vm.failed
    var confirm by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) vm.refresh() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    BackHandler { onBack() }
    Scaffold(topBar = {
        ScreenBar(stringResource(R.string.wb_insights), onBack, stringResource(R.string.wb_back))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                ScreenPanel() {
                    Text(stringResource(R.string.wb_insights_intro))
                    OutlinedButton(onClick = vm::refresh, enabled = !loading) { Text(stringResource(R.string.wb_refresh)) }
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (failed) Text(stringResource(R.string.wb_insight_error), color = MaterialTheme.colorScheme.error)
                }
            }
            snapshot?.let { s ->
                item {
                    Text(stringResource(R.string.wb_unlock_triggers), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.wb_trigger_coverage, s.triggers.matchedUnlocks, s.triggers.observedUnlocks))
                    Text(stringResource(R.string.wb_trigger_method))
                    Text(stringResource(when (captureHealth) {
                        CaptureHealth.OFF -> R.string.wb_not_observing
                        CaptureHealth.PERMISSION -> R.string.wb_capture_permission
                        CaptureHealth.INTERRUPTED -> R.string.wb_capture_interrupted
                        CaptureHealth.ERROR -> R.string.wb_capture_problem
                        CaptureHealth.OBSERVING -> R.string.wb_observing
                    }))
                    if (!s.usageAccess) Text(stringResource(R.string.wb_insight_old_history))
                    if (s.triggers.apps.isEmpty()) Text(stringResource(R.string.wb_no_triggers))
                    s.triggers.apps.take(5).forEach { app -> Text(stringResource(R.string.wb_trigger_app, s.labels[app.pkg] ?: app.pkg, app.count)) }
                }
                item {
                    Text(stringResource(R.string.wb_worst_hours), style = MaterialTheme.typography.titleLarge)
                    val hours = s.triggers.hourlyUnproductiveMs.withIndex().filter { it.value > 0 }.sortedByDescending { it.value }.take(3)
                    if (hours.isEmpty()) Text(stringResource(R.string.wb_no_hours))
                    hours.forEach { (hour, ms) ->
                        Text(stringResource(R.string.wb_hour_usage, String.format(Locale.ROOT, "%02d:00–%02d:00", hour, (hour + 1) % 24), ms / 60_000))
                    }
                    Text(stringResource(R.string.wb_hours_method))
                    Text(stringResource(R.string.wb_insight_recorded_days, s.recordedDays))
                }
                item {
                    Text(stringResource(R.string.wb_reclaimed), style = MaterialTheme.typography.titleLarge)
                    s.baseline?.let { Text(stringResource(R.string.wb_saved_baseline, it.start.toString(), it.end.minusDays(1).toString(), it.totalMs / 60_000)) }
                    val reclaimed = s.reclaimed
                    if (reclaimed.state == ReclaimedState.READY) {
                        val saved = reclaimed.savedMs!!
                        Text(stringResource(if (saved >= 0) R.string.wb_saved_time else R.string.wb_extra_time,
                            kotlin.math.abs(saved) / 3_600_000, kotlin.math.abs(saved) / 60_000 % 60), style = MaterialTheme.typography.headlineSmall)
                    } else Text(stringResource(when (reclaimed.state) {
                        ReclaimedState.NO_BASELINE -> R.string.wb_baseline_needed
                        ReclaimedState.ZONE_CHANGED -> R.string.wb_baseline_zone
                        ReclaimedState.NEED_LATER_WEEK -> R.string.wb_baseline_later
                        else -> R.string.wb_baseline_incomplete
                    }))
                    Text(stringResource(R.string.wb_baseline_method))
                    OutlinedButton(enabled = s.candidate != null && !loading, onClick = { confirm = true }) { Text(stringResource(if (s.baseline == null) R.string.wb_save_baseline else R.string.wb_replace_baseline)) }
                    if (s.baseline != null) TextButton(onClick = { vm.baseline(true) }) { Text(stringResource(R.string.wb_remove_baseline)) }
                }
            }
            item {
                Text(stringResource(R.string.wb_replace_habit), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.wb_habit_preference))
                ReplacementHabit.entries.forEach { habit -> Row(Modifier.fillMaxWidth()) {
                    RadioButton(selected = options.habit == habit, onClick = { presentation.habit(habit) })
                    TextButton(onClick = { presentation.habit(habit) }) { Text(stringResource(habit.label())) }
                } }
                Button(onClick = { context.startActivity(Intent(context, HabitActivity::class.java)) }) { Text(stringResource(R.string.wb_try_habit)) }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text(stringResource(R.string.wb_save_baseline)) },
        text = { Text(stringResource(R.string.wb_baseline_confirm)) }, confirmButton = { TextButton(onClick = { confirm = false; vm.baseline(false) }) { Text(stringResource(R.string.wb_save)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.wb_cancel)) } })
}
