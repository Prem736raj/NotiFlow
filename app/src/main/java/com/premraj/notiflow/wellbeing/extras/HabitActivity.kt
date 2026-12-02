package com.premraj.notiflow.wellbeing.extras

import android.content.Intent
import android.os.*
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.premraj.notiflow.R
import com.premraj.notiflow.ui.ScreenBar
import com.premraj.notiflow.ui.ScreenPanel
import com.premraj.notiflow.appGraph
import com.premraj.notiflow.ui.NotiFlowTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.delay

@AndroidEntryPoint
class HabitActivity : ComponentActivity() {
    @Inject lateinit var settings: ExtrasSettings
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val options by settings.flow.collectAsStateWithLifecycle(initialValue = null)
            val saved = options ?: return@setContent
            NotiFlowTheme(themeMode = appGraph.preferences.appThemeMode, useDynamicColor = appGraph.preferences.useDynamicColors) {
                WellbeingLocale(saved.language) { HabitScreen(saved.habit, ::home, ::exit) }
            }
        }
    }
    private fun home() { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
    private fun exit() { if (intent.getBooleanExtra("returnHome", false)) home() else finish() }
}
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HabitScreen(initial: ReplacementHabit, onHome: () -> Unit, onBack: () -> Unit) {
    var selectedName by rememberSaveable(initial.name) { mutableStateOf(initial.name) }
    val selected = ReplacementHabit.valueOf(selectedName)
    var started by rememberSaveable { mutableLongStateOf(-1) }
    var elapsed by remember { mutableLongStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(started, selected, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            elapsed = if (started < 0) 0 else (SystemClock.elapsedRealtime() - started).coerceAtLeast(0)
            while (started >= 0 && elapsed < selected.seconds * 1000L) {
                delay(200); elapsed = (SystemClock.elapsedRealtime() - started).coerceAtLeast(0)
            }
        }
    }
    val progress = HabitClock.progress(selected, elapsed)
    BackHandler(onBack = onBack)
    Scaffold(topBar = {
        ScreenBar(stringResource(R.string.wb_replace_habit), onBack, stringResource(R.string.wb_back))
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReplacementHabit.entries.forEach { habit ->
                    FilterChip(
                        selected = selected == habit,
                        onClick = { selectedName = habit.name; started = -1; elapsed = 0 },
                        label = { Text(stringResource(habit.label())) }
                    )
                }
            }
            ScreenPanel(highlighted = true) {
                Text(stringResource(when (selected) {
                    ReplacementHabit.BREATHE -> R.string.wb_breathe_guide
                    ReplacementHabit.READ -> R.string.wb_read_guide
                    ReplacementHabit.WALK -> R.string.wb_walk_guide
                }))
                Text(stringResource(R.string.wb_seconds_remaining, progress.remainingSeconds),
                    style = MaterialTheme.typography.headlineMedium)
                Text(if (progress.complete && started >= 0) stringResource(R.string.wb_habit_complete)
                    else if (started < 0 || selected != ReplacementHabit.BREATHE)
                        stringResource(R.string.wb_habit_duration, selected.seconds)
                    else stringResource(if (progress.inhale) R.string.wb_inhale else R.string.wb_exhale))
                LinearProgressIndicator(
                    progress = { (elapsed / (selected.seconds * 1000f)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Button(onClick = { started = SystemClock.elapsedRealtime(); elapsed = 0 }) { Text(stringResource(if (started < 0) R.string.wb_start else R.string.wb_restart)) }
            OutlinedButton(onClick = onHome) { Text(stringResource(R.string.wb_return_home)) }
            Text(stringResource(R.string.wb_habit_note))
        }
    }
}
