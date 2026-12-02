package com.premraj.notiflow.wellbeing.protection

import android.Manifest
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.*
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import com.premraj.notiflow.R
import com.premraj.notiflow.ui.ScreenBar
import com.premraj.notiflow.ui.ScreenPanel
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate

@HiltViewModel
class ProtectionViewModel @Inject constructor(val settings: ProtectionSettings, val lists: DomainLists,
    private val blocks: BlockRepository, @ApplicationContext private val context: android.content.Context) : ViewModel() {
    val options = settings.flow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ProtectionOptions())
    val counts = blocks.counts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val message = MutableStateFlow<Int?>(null)
    val busy = MutableStateFlow(false)
    init { action { lists.current() } }
    private fun action(body: suspend () -> Unit) { viewModelScope.launch {
        try { body() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { message.value = R.string.wb_protection_error }
    } }
    fun flag(key: String, value: Boolean, done: () -> Unit = {}) = action { settings.set(key, value); done() }
    fun pin(pin: CharArray) = action { settings.setInitialPin(pin); message.value = R.string.wb_pin_saved }
    fun endpoint(value: String) = action { settings.setEndpoint(value); message.value = R.string.wb_partner_saved }
    fun removeEndpoint() = action { settings.removeEndpoint(); androidx.work.WorkManager.getInstance(context).cancelAllWorkByTag("partner-alert") }
    fun requestStop() = action { settings.requestStop() }
    fun cancelStop() = action { settings.setLong("stopReady", 0) }
    fun stop(pin: CharArray) = action {
        val before = settings.flow.first()
        if (settings.authorizeStop(pin)) {
            context.stopService(Intent(context, LocalDnsVpnService::class.java))
            context.getSystemService(DevicePolicyManager::class.java).removeActiveAdmin(ComponentName(context, ProtectionAdminReceiver::class.java))
            if (before.vpn) ProtectionAlerts.disabled(context, "vpn", force = true)
            if (before.browser) ProtectionAlerts.disabled(context, "browser", force = true)
            message.value = R.string.wb_protection_off
        } else message.value = R.string.wb_pin_wait
    }
    fun clear() = action {
        blocks.clear()
        withContext(Dispatchers.IO) {
            java.io.File(context.cacheDir, "wellbeing_reports").listFiles()?.filter { it.isFile }?.forEach { it.delete() }
        }
    }
    fun update() = action {
        busy.value = true
        try { lists.update(); message.value = R.string.wb_list_updated }
        finally { busy.value = false }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProtectionScreen(onBack: () -> Unit, vm: ProtectionViewModel = viewModel()) {
    val context = LocalContext.current
    val adminExplanation = stringResource(R.string.wb_admin_explanation)
    val options by vm.options.collectAsStateWithLifecycle()
    val counts by vm.counts.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val listStatus by vm.lists.status.collectAsStateWithLifecycle()
    val vpnRunning by LocalDnsVpnService.running.collectAsStateWithLifecycle()
    val vpnStatus by LocalDnsVpnService.status.collectAsStateWithLifecycle()
    val browserRunning by BrowserProtectionService.connected.collectAsStateWithLifecycle()
    val browserStatus by BrowserProtectionService.status.collectAsStateWithLifecycle()
    var disclosure by remember { mutableStateOf<String?>(null) }
    var pinDialog by remember { mutableStateOf(false) }
    var stopDialog by remember { mutableStateOf(false) }
    var webhookDialog by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    BackHandler { onBack() }
    fun startVpn() {
        vm.flag("vpn", true) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, LocalDnsVpnService::class.java)) }
                .onFailure { vm.flag("vpn", false); vm.message.value = R.string.wb_vpn_start_error }
        }
    }
    val vpnPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) startVpn() else vm.message.value = R.string.wb_vpn_denied
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.message.value = if (it) R.string.wb_alerts_on else R.string.wb_alerts_hidden
    }
    Scaffold(topBar = {
        ScreenBar(stringResource(R.string.wb_protection_content_protection), onBack, stringResource(R.string.wb_protection_back))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                ScreenPanel() {
                    Text(stringResource(R.string.wb_protection_two_layers_private_by_design), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.wb_protection_blocked_domains_and_page_text_are))
                    Text(stringResource(R.string.wb_protection_coverage_is_limited_encrypted_dns_in))
                }
            }
            message?.let { item { Text(stringResource(it)) } }
            item {
                Text(stringResource(R.string.wb_protection_local_dns_vpn), style = MaterialTheme.typography.titleLarge)
                Text(if (options.vpn && vpnRunning) stringResource(vpnStatus) else if (options.vpn) stringResource(R.string.wb_vpn_disconnected) else stringResource(R.string.wb_off_short))
                Button(onClick = { disclosure = "vpn" }) { Text(stringResource(R.string.wb_protection_enable_reconnect_dns_filter)) }
                Text(stringResource(R.string.wb_protection_routes_the_virtual_dns_address_only))
                Text(stringResource(R.string.wb_protection_safesearch_for_common_google_search_domains))
                Switch(options.safeSearch, onCheckedChange = { vm.flag("safeSearch", it) })
                Text(stringResource(R.string.wb_protection_dns_mappings_request_the_providers_strict))
            }
            item {
                Text(stringResource(R.string.wb_protection_browser_layer), style = MaterialTheme.typography.titleLarge)
                Text(if (!options.browser) stringResource(R.string.wb_off_short) else if (browserRunning) stringResource(browserStatus) else stringResource(R.string.wb_disconnected))
                Text(stringResource(R.string.wb_protection_profiles_chrome_firefox_brave_edge_samsung))
                Button(onClick = { disclosure = "browser" }) { Text(stringResource(R.string.wb_protection_enable_review_browser_access)) }
                Text(stringResource(R.string.wb_protection_also_check_explicit_keywords_in_addresses))
                Switch(options.keywords, onCheckedChange = { vm.flag("keywords", it) })
                Text(stringResource(R.string.wb_protection_keyword_matches_can_cause_false_positives))
            }
            item {
                Text(stringResource(R.string.wb_protection_local_list_history), style = MaterialTheme.typography.titleLarge)
                Text(if (listStatus.count == null) stringResource(R.string.wb_list_loading) else stringResource(R.string.wb_list_count, listStatus.count!!))
                Text(stringResource(R.string.wb_protection_bundled_block_list_project_data_license))
                OutlinedButton(onClick = { disclosure = "updates" }) { Text(if (options.updates) stringResource(R.string.wb_review_updates) else stringResource(R.string.wb_enable_updates)) }
                if (options.updates) {
                    OutlinedButton(onClick = vm::update, enabled = !busy) { Text(if (busy) stringResource(R.string.wb_updating) else stringResource(R.string.wb_update_now)) }
                    TextButton(onClick = { vm.flag("updates", false) }) { Text(stringResource(R.string.wb_protection_turn_automatic_updates_off)) }
                }
                val today = LocalDate.now().toString()
                Text(stringResource(R.string.wb_block_counts, counts.filter { it.day == today }.sumOf { it.count }, counts.sumOf { it.count }))
                val cleanMs = if (options.cleanSince > 0 && now - options.heartbeat in 0..90_000) (now - options.cleanSince).coerceAtLeast(0) else 0
                Text(stringResource(R.string.wb_clean_streak, cleanMs / 86_400_000, cleanMs / 3_600_000 % 24))
                Text(stringResource(R.string.wb_protection_counts_are_daily_aggregates_dns_retries))
                TextButton(onClick = { clear = true }) { Text(stringResource(R.string.wb_protection_delete_block_counts_and_saved_reports)) }
            }
            item {
                Text(stringResource(R.string.wb_protection_pause_before_disabling), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.wb_protection_notiflow_s_off_flow_waits_60))
                if (!options.pinSet) OutlinedButton(onClick = { pinDialog = true }) { Text(stringResource(R.string.wb_protection_set_protection_pin)) } else Text(stringResource(R.string.wb_protection_protection_pin_configured_locally))
                OutlinedButton(onClick = { disclosure = "admin" }) { Text(stringResource(R.string.wb_protection_optional_administrator_reminder)) }
                Button(onClick = { vm.requestStop(); stopDialog = true }) { Text(stringResource(R.string.wb_protection_request_protection_off_admin_removal)) }
                OutlinedButton(onClick = { if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.message.value = R.string.wb_manage_alerts }) { Text(stringResource(R.string.wb_protection_enable_local_disable_alerts)) }
                Text(stringResource(R.string.wb_protection_service_callbacks_alert_when_available_scheduled))
            }
            item {
                Text(stringResource(R.string.wb_protection_optional_accountability_partner), style = MaterialTheme.typography.titleLarge)
                Text(if (options.partner && options.webhookSet) stringResource(R.string.wb_partner_on) else stringResource(R.string.wb_partner_off))
                Text(stringResource(when (options.delivery) { "No partner event sent" -> R.string.wb_delivery_0; "Partner delivery expired; review your endpoint" -> R.string.wb_delivery_1; "Generic disable event delivered" -> R.string.wb_delivery_2; "Partner delivery pending; will retry" -> R.string.wb_delivery_3; "Partner endpoint rejected delivery; review configuration" -> R.string.wb_delivery_4; "Partner delivery pending; check endpoint and connection" -> R.string.wb_delivery_5; else -> R.string.wb_delivery_0 }))
                Text(stringResource(R.string.wb_protection_with_separate_consent_a_user_supplied))
                OutlinedButton(onClick = { webhookDialog = true }) { Text(stringResource(R.string.wb_protection_configure_partner_webhook)) }
                if (options.webhookSet) TextButton(onClick = vm::removeEndpoint) { Text(stringResource(R.string.wb_protection_remove_endpoint_and_cancel_pending_partner)) }
            }
        }
    }
    disclosure?.let { kind ->
        val title = when (kind) { "vpn" -> stringResource(R.string.wb_vpn_disclosure_title); "browser" -> stringResource(R.string.wb_browser_disclosure_title); "admin" -> stringResource(R.string.wb_admin_disclosure_title); else -> stringResource(R.string.wb_update_disclosure_title) }
        val body = when (kind) {
            "vpn" -> stringResource(R.string.wb_protection_disclosure_0)
            "browser" -> stringResource(R.string.wb_protection_disclosure_1)
            "admin" -> stringResource(R.string.wb_protection_disclosure_2)
            else -> stringResource(R.string.wb_protection_disclosure_3)
        }
        AlertDialog(onDismissRequest = { disclosure = null }, title = { Text(title) }, text = {
            Text(body, Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()))
        }, confirmButton = { TextButton(onClick = {
            disclosure = null
            when (kind) {
                "vpn" -> { val request = VpnService.prepare(context); if (request == null) startVpn() else vpnPermission.launch(request) }
                "browser" -> vm.flag("browser", true) { runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }.onFailure { vm.message.value = R.string.wb_browser_settings } }
                "admin" -> runCatching { context.startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(context, ProtectionAdminReceiver::class.java))
                    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, adminExplanation)) }.onFailure { vm.message.value = R.string.wb_admin_unavailable }
                else -> vm.flag("updates", true) { BlocklistUpdateWorker.schedule(context); vm.update() }
            }
        }) { Text(stringResource(R.string.wb_protection_agree_and_continue)) } }, dismissButton = { TextButton(onClick = { disclosure = null }) { Text(stringResource(R.string.wb_protection_not_now)) } })
    }
    if (pinDialog) {
        var pin by remember { mutableStateOf("") }; var confirm by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { pinDialog = false; pin = ""; confirm = "" }, title = { Text(stringResource(R.string.wb_protection_set_a_6_12_digit_pin)) }, text = { Column {
            OutlinedTextField(pin, onValueChange = { pin = it.take(12) }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), label = { Text(stringResource(R.string.wb_protection_pin)) })
            OutlinedTextField(confirm, onValueChange = { confirm = it.take(12) }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), label = { Text(stringResource(R.string.wb_protection_repeat_pin)) })
        } }, confirmButton = { TextButton(enabled = pin.length in 6..12 && pin.all(Char::isDigit) && pin == confirm, onClick = { vm.pin(pin.toCharArray()); pin = ""; confirm = ""; pinDialog = false }) { Text(stringResource(R.string.wb_protection_save_pin)) } }, dismissButton = { TextButton(onClick = { pin = ""; confirm = ""; pinDialog = false }) { Text(stringResource(R.string.wb_protection_cancel)) } })
    }
    if (stopDialog) {
        var pin by remember { mutableStateOf("") }
        val seconds = ((options.stopReadyAt - now + 999) / 1000).coerceAtLeast(0)
        AlertDialog(onDismissRequest = { vm.cancelStop(); stopDialog = false; pin = "" }, title = { Text(stringResource(R.string.wb_protection_a_moment_to_reconsider)) }, text = { Column {
            Text(stringResource(R.string.wb_stop_wait, seconds))
            if (options.pinSet) OutlinedTextField(pin, onValueChange = { pin = it.take(12) }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), label = { Text(stringResource(R.string.wb_protection_protection_pin)) })
        } }, confirmButton = { TextButton(enabled = seconds == 0L && options.stopReadyAt > 0, onClick = { vm.stop(pin.toCharArray()); pin = ""; stopDialog = false }) { Text(stringResource(R.string.wb_protection_turn_off_and_remove_admin)) } }, dismissButton = { TextButton(onClick = { vm.cancelStop(); pin = ""; stopDialog = false }) { Text(stringResource(R.string.wb_protection_keep_protection)) } })
    }
    if (webhookDialog) {
        var endpoint by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { endpoint = ""; webhookDialog = false }, title = { Text(stringResource(R.string.wb_protection_allow_generic_partner_alerts)) }, text = { Column {
            Text(stringResource(R.string.wb_protection_only_use_an_https_endpoint_you))
            OutlinedTextField(endpoint, onValueChange = { endpoint = it.take(4096) }, label = { Text(stringResource(R.string.wb_protection_https_webhook_url)) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        } }, confirmButton = { TextButton(enabled = WebhookPolicy.valid(endpoint), onClick = { vm.endpoint(endpoint); endpoint = ""; webhookDialog = false }) { Text(stringResource(R.string.wb_protection_agree_and_enable_alerts)) } }, dismissButton = { TextButton(onClick = { endpoint = ""; webhookDialog = false }) { Text(stringResource(R.string.wb_protection_not_now)) } })
    }
    if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text(stringResource(R.string.wb_protection_delete_local_protection_counts)) }, text = { Text(stringResource(R.string.wb_protection_this_deletes_daily_blocked_counts_and)) },
        confirmButton = { TextButton(onClick = { vm.clear(); clear = false }) { Text(stringResource(R.string.wb_protection_delete)) } }, dismissButton = { TextButton(onClick = { clear = false }) { Text(stringResource(R.string.wb_protection_cancel)) } })
}
