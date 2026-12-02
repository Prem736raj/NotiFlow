package com.premraj.notiflow.wellbeing.protection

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.premraj.notiflow.R
import com.premraj.notiflow.appGraph
import com.premraj.notiflow.wellbeing.extras.*
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import com.premraj.notiflow.ui.NotiFlowTheme
import com.premraj.notiflow.ui.ScreenPanel
import kotlinx.coroutines.delay

@AndroidEntryPoint
class ProtectionBlockedActivity : ComponentActivity() {
    @Inject lateinit var extras: ExtrasSettings
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val until = intent.getLongExtra("until", SystemClock.elapsedRealtime() + 30_000)
        setContent {
            val options by extras.flow.collectAsStateWithLifecycle(initialValue = ExtraOptions())
            NotiFlowTheme(
                themeMode = appGraph.preferences.appThemeMode,
                useDynamicColor = appGraph.preferences.useDynamicColors
            ) {
                WellbeingLocale(options.language) {
                    BlockedScreen(
                        until = until,
                        habit = options.habit,
                        onHabit = {
                            startActivity(Intent(this, HabitActivity::class.java).putExtra("returnHome", true))
                            finish()
                        },
                        onHome = ::home
                    )
                }
            }
        }
    }

    private fun home() { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
}

@Composable
private fun BlockedScreen(until: Long, habit: ReplacementHabit, onHabit: () -> Unit, onHome: () -> Unit) {
    var remaining by remember(until) { mutableLongStateOf((until - SystemClock.elapsedRealtime()).coerceAtLeast(0)) }
    LaunchedEffect(until) {
        while (remaining > 0) {
            delay(200)
            remaining = (until - SystemClock.elapsedRealtime()).coerceAtLeast(0)
        }
    }
    BackHandler(onBack = onHome)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, androidx.compose.ui.Alignment.CenterVertically)
        ) {
            Text(stringResource(R.string.wb_blocked), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.wb_fresh_start), color = MaterialTheme.colorScheme.onSurfaceVariant)
            ScreenPanel(highlighted = true) {
                Text(
                    if (remaining > 0) stringResource(R.string.wb_cooldown, (remaining + 999) / 1000)
                    else stringResource(R.string.wb_pause_complete),
                    style = MaterialTheme.typography.titleLarge
                )
            }
            Button(onClick = onHabit, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.wb_habit_action, stringResource(habit.label())))
            }
            OutlinedButton(onClick = onHome, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.wb_return_home))
            }
            Text(stringResource(R.string.wb_block_privacy), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
