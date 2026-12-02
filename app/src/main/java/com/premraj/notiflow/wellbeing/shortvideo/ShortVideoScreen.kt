package com.premraj.notiflow.wellbeing.shortvideo

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import com.premraj.notiflow.wellbeing.ui.wellbeingDuration

@HiltViewModel
class ShortVideoViewModel @Inject constructor(val settings: ShortSettings, val repository: ShortVideoRepository) : ViewModel() {
    val options = settings.options.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ShortOptions())
    val totals = repository.totals().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun set(key: String, value: Boolean, done: () -> Unit = {}) { viewModelScope.launch { settings.set(key, value); done() } }
    fun clear() { viewModelScope.launch { repository.clear() } }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortVideoScreen(onBack: () -> Unit, vm: ShortVideoViewModel = viewModel()) {
    val context = LocalContext.current
    val options by vm.options.collectAsStateWithLifecycle()
    val totals by vm.totals.collectAsStateWithLifecycle()
    val connected by ShortVideoAccessibilityService.connected.collectAsStateWithLifecycle()
    val debug by ShortVideoAccessibilityService.debug.collectAsStateWithLifecycle()
    val observations by ShortVideoAccessibilityService.shortObservations.collectAsStateWithLifecycle()
    val error by vm.repository.error.collectAsStateWithLifecycle()
    var disclosure by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    fun startNotification() {
        runCatching { ContextCompat.startForegroundService(context, Intent(context, LiveCounterService::class.java)) }
            .onFailure { message = R.string.wb_live_error }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { startNotification() }
    BackHandler { onBack() }
    Scaffold(topBar = {
        ScreenBar(stringResource(R.string.wb_shortvideo_short_video_counter), onBack, stringResource(R.string.wb_shortvideo_back))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                ScreenPanel() {
                    Text(stringResource(R.string.wb_shortvideo_experimental_detectors), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.wb_shortvideo_counts_visible_video_impressions_not_unique))
                    Text(stringResource(R.string.wb_shortvideo_accuracy_limits))
                    Text(if (!options.enabled) stringResource(R.string.wb_count_off) else if (connected) stringResource(R.string.wb_connected) else stringResource(R.string.wb_disconnected))
                    Button(onClick = { disclosure = true }) { Text(if (options.enabled) stringResource(R.string.wb_review_access) else stringResource(R.string.wb_count_enable)) }
                    if (options.enabled) OutlinedButton(onClick = { vm.set("enabled", false) { context.stopService(Intent(context, LiveCounterService::class.java)) } }) { Text(stringResource(R.string.wb_shortvideo_stop_counting)) }
                    if (options.enabled) OutlinedButton(onClick = { if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else startNotification() }) { Text(stringResource(R.string.wb_shortvideo_show_live_notification)) }
                }
            }
            error?.let { item { Text(stringResource(R.string.wb_count_error), color = MaterialTheme.colorScheme.error) } }
            message?.let { item { Text(stringResource(it)) } }
            items(totals, key = { it.pkg }) { total ->
                Card { Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(VideoDetectors.all.first { it.packageName == total.pkg }.label, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.wb_count_periods, total.today, total.week, total.month))
                    Text(stringResource(R.string.wb_mode_times, wellbeingDuration(total.shortMs), wellbeingDuration(total.normalMs)))
                    if (total.pkg == ResourceDetector.YOUTUBE) Text(stringResource(R.string.wb_watch_opens, total.longToday))
                    if (total.legacyEvents) Text(stringResource(R.string.wb_shortvideo_legacy_counts), style = MaterialTheme.typography.bodySmall)
                    observations[total.pkg]?.let {
                        Text(stringResource(if (it.hasIndex) R.string.wb_shortvideo_signal_pager
                            else if (it.hasLabel) R.string.wb_shortvideo_signal_label
                            else R.string.wb_shortvideo_signal_missing), style = MaterialTheme.typography.bodySmall)
                    }
                } }
            }
            item {
                Text(stringResource(R.string.wb_shortvideo_optional_live_bubble))
                Text(stringResource(R.string.wb_shortvideo_show_today_s_counters_over_other))
                Switch(checked = options.overlay, onCheckedChange = { vm.set("overlay", it) })
                Text(stringResource(R.string.wb_shortvideo_detector_debug_memory_only))
                Text(stringResource(R.string.wb_shortvideo_shows_event_type_package_resource_ids))
                Switch(checked = options.debug, onCheckedChange = { vm.set("debug", it) })
                TextButton(onClick = { clear = true }) { Text(stringResource(R.string.wb_shortvideo_delete_video_counts_and_mode_times)) }
            }
            if (options.debug) items(debug.asReversed()) { event ->
                Text("${event.time} · ${event.pkg} · type ${event.type} · ${event.mode} · index ${event.pageIndex} · +short ${event.shortCounted} · +long ${event.longCounted}\n${event.ids.joinToString()}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (disclosure) AlertDialog(onDismissRequest = { disclosure = false }, title = { Text(stringResource(R.string.wb_shortvideo_accessibility_access_for_video_counting)) },
        text = { Text(stringResource(R.string.wb_shortvideo_notiflow_uses_android_accessibility_to_read), Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { disclosure = false; vm.set("enabled", true) {
            runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                .onFailure { message = R.string.wb_short_settings }
        } }) { Text(stringResource(R.string.wb_shortvideo_agree_and_open_settings)) } }, dismissButton = { TextButton(onClick = { disclosure = false }) { Text(stringResource(R.string.wb_shortvideo_not_now)) } })
    if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text(stringResource(R.string.wb_shortvideo_delete_video_history)) }, text = { Text(stringResource(R.string.wb_shortvideo_counting_will_stop_screen_time_and)) },
        confirmButton = { TextButton(onClick = { clear = false; vm.set("enabled", false) { vm.clear() } }) { Text(stringResource(R.string.wb_shortvideo_stop_and_delete)) } },
        dismissButton = { TextButton(onClick = { clear = false }) { Text(stringResource(R.string.wb_shortvideo_cancel)) } })
}
