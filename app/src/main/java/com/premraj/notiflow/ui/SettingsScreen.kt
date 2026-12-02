package com.premraj.notiflow.ui

import android.Manifest
import android.app.KeyguardManager
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storage
import com.premraj.notiflow.service.NotiFlowNotificationListener
import com.premraj.notiflow.util.DiagnosticsExporter
import com.premraj.notiflow.util.BackupExporter
import com.premraj.notiflow.util.PreparedArchive
import java.text.SimpleDateFormat
import java.util.Date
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.premraj.notiflow.util.ArchiveShareException
import com.premraj.notiflow.util.createAndShareArchive
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.premraj.notiflow.data.AppThemeMode
import com.premraj.notiflow.R
import com.premraj.notiflow.data.AutomationAction
import com.premraj.notiflow.data.AutomationEngine
import com.premraj.notiflow.data.AutomationRule
import com.premraj.notiflow.data.MediaSaver
import com.premraj.notiflow.data.NotificationCategory
import com.premraj.notiflow.util.NotificationChannels
import com.premraj.notiflow.util.NotificationPosting
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.Locale

private data class RuleMatchPreview(val count: Int, val examples: List<com.premraj.notiflow.data.NotificationItem>)

private fun automationActionLabel(action: AutomationAction): Int = when (action) {
    AutomationAction.PIN -> R.string.rule_action_pin
    AutomationAction.HIGH_PRIORITY -> R.string.rule_action_priority
    AutomationAction.ARCHIVE -> R.string.rule_action_archive
}

private fun automationActionDescription(action: AutomationAction): Int = when (action) {
    AutomationAction.PIN -> R.string.rule_action_pin_description
    AutomationAction.HIGH_PRIORITY -> R.string.rule_action_priority_description
    AutomationAction.ARCHIVE -> R.string.rule_action_archive_description
}

private fun archiveErrorMessage(resources: android.content.res.Resources, error: Throwable, exporting: Boolean): String {
    if (error is CancellationException) throw error
    val message = when (error) {
        is BackupExporter.InvalidPasswordException -> R.string.archive_invalid_password
        is BackupExporter.CorruptArchiveException -> R.string.archive_corrupt
        is BackupExporter.ArchiveTooLargeException -> R.string.archive_too_large
        is BackupExporter.WeakPasswordException -> R.string.archive_weak_password
        else -> if (exporting) R.string.archive_export_failed else R.string.archive_open_failed
    }
    return resources.getString(message)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: NotiFlowViewModel,
    listenerEnabled: Boolean,
    onOpenPrivacy: () -> Unit,
    onOpenSavedMedia: () -> Unit,
    onOpenWellbeing: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val observedApps by viewModel.observedApps.collectAsStateWithLifecycle()
    val notificationRevision by viewModel.notificationRevision.collectAsStateWithLifecycle()
    val storage by viewModel.storageStats.collectAsStateWithLifecycle()
    val prefVersion by viewModel.preferencesVersion.collectAsStateWithLifecycle()
    val historyClearStatus by viewModel.historyClearStatus.collectAsStateWithLifecycle()
    val isServiceConnected by NotiFlowNotificationListener.isServiceConnected.collectAsStateWithLifecycle()
    val captureHealth by NotiFlowNotificationListener.captureHealth.collectAsStateWithLifecycle()
    val prefs = viewModel.preferences
    val deviceSecure = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
    val scope = rememberCoroutineScope()

    var rebindStatusMessage by remember { mutableStateOf<Int?>(null) }
    var exportingDiagnostics by remember { mutableStateOf(false) }
    var diagnosticsPreview by remember { mutableStateOf<Pair<java.io.File, String>?>(null) }
    var diagnosticsError by remember { mutableStateOf<String?>(null) }
    var clearConfirm by remember { mutableStateOf(false) }
    var backupDialog by remember { mutableStateOf(false) }
    var backupPassphrase by remember { mutableStateOf("") }
    var archiveCreating by remember { mutableStateOf(false) }
    var archiveError by remember { mutableStateOf<String?>(null) }
    var restoreDialog by remember { mutableStateOf(false) }
    var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var restorePassphrase by remember { mutableStateOf("") }
    var preparedArchive by remember { mutableStateOf<PreparedArchive?>(null) }
    var restoring by remember { mutableStateOf(false) }
    var restoreError by remember { mutableStateOf<String?>(null) }
    var restoreMessage by remember { mutableStateOf<String?>(null) }
    var ruleDialog by remember { mutableStateOf(false) }
    var ruleKeyword by remember { mutableStateOf("") }
    var rulePackage by remember { mutableStateOf<String?>(null) }
    var ruleAction by remember { mutableStateOf(AutomationAction.HIGH_PRIORITY) }
    var ruleAppMenu by remember { mutableStateOf(false) }
    var mediaPermissionDenied by remember { mutableStateOf(false) }
    var mediaDisclosure by remember { mutableStateOf(false) }
    var mediaActionConfirmClear by remember { mutableStateOf(false) }
    var mediaActionScanBusy by remember { mutableStateOf(false) }
    var exclusionDialog by remember { mutableStateOf(false) }

    val appNames = remember(observedApps) { observedApps.toMap() }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        // Partial photo access ("select photos") denies the full permissions but grants
        // READ_MEDIA_VISUAL_USER_SELECTED, so only the shared access check decides.
        if (MediaSaver.hasMediaReadAccess(context)) {
            mediaPermissionDenied = false
            viewModel.setSaveMediaEnabled(true)
        } else {
            viewModel.setSaveMediaEnabled(false)
            mediaPermissionDenied = true
        }
    }

    LaunchedEffect(mediaActionScanBusy) {
        if (mediaActionScanBusy) {
            viewModel.runMediaScanNow()
            mediaActionScanBusy = false
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            restoreUri = uri
            restorePassphrase = ""
            preparedArchive = null
            restoreError = null
            restoreDialog = true
        }
    }
    var postGranted by remember(prefVersion) {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    var reminderAlertsEnabled by remember { mutableStateOf(NotificationPosting.canPost(context, NotificationChannels.REMINDERS)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(context, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                postGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                reminderAlertsEnabled = NotificationPosting.canPost(context, NotificationChannels.REMINDERS)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val postPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        postGranted = it
        reminderAlertsEnabled = NotificationPosting.canPost(context, NotificationChannels.REMINDERS)
    }

    if (exclusionDialog) {
        NotificationExclusionDialog(viewModel = viewModel, onDismiss = { exclusionDialog = false })
    }

    if (clearConfirm || historyClearStatus != HistoryClearStatus.IDLE) {
        val running = historyClearStatus == HistoryClearStatus.RUNNING
        val finished = historyClearStatus == HistoryClearStatus.SUCCEEDED || historyClearStatus == HistoryClearStatus.FAILED || historyClearStatus == HistoryClearStatus.ALREADY_RUNNING
        val dismissClear = { clearConfirm = false; viewModel.dismissHistoryClearStatus() }
        AlertDialog(
            onDismissRequest = { if (!running) dismissClear() },
            title = { Text(stringResource(if (finished) R.string.history_delete_title else R.string.history_delete_confirm_title)) },
            text = {
                Text(stringResource(when (historyClearStatus) {
                    HistoryClearStatus.IDLE -> R.string.history_delete_explanation
                    HistoryClearStatus.RUNNING -> R.string.history_delete_running
                    HistoryClearStatus.SUCCEEDED -> R.string.history_delete_succeeded
                    HistoryClearStatus.FAILED -> R.string.history_delete_failed
                    HistoryClearStatus.ALREADY_RUNNING -> R.string.history_delete_already_running
                }), Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = { if (finished) dismissClear() else viewModel.clearHistory() }, enabled = !running) {
                    Text(stringResource(if (finished) R.string.history_ok else if (running) R.string.history_deleting else R.string.history_delete_all))
                }
            },
            dismissButton = { if (!finished) TextButton(onClick = dismissClear, enabled = !running) { Text(stringResource(R.string.history_cancel)) } }
        )
    }

    if (mediaDisclosure) {
        AlertDialog(
            onDismissRequest = { mediaDisclosure = false },
            title = { Text(stringResource(R.string.media_disclosure_title)) },
            text = {
                Text(stringResource(R.string.media_disclosure_body),
                    Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = {
                    mediaDisclosure = false
                    if (MediaSaver.hasMediaReadAccess(context)) {
                        mediaPermissionDenied = false
                        viewModel.setSaveMediaEnabled(true)
                    } else {
                        mediaPermissionLauncher.launch(MediaSaver.requestedPermissions())
                    }
                }) { Text(stringResource(R.string.media_disclosure_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { mediaDisclosure = false }) { Text(stringResource(R.string.media_disclosure_not_now)) }
            }
        )
    }

    diagnosticsPreview?.let { (file, report) ->
        AlertDialog(
            onDismissRequest = { diagnosticsPreview = null },
            title = { Text(stringResource(R.string.diagnostics_review_title)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(stringResource(R.string.diagnostics_review_explanation))
                    Text(report, style = MaterialTheme.typography.bodySmall)
                    diagnosticsError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { DiagnosticsExporter.shareDiagnostics(context, file) }
                        .onSuccess { diagnosticsPreview = null }
                        .onFailure { diagnosticsError = resources.getString(R.string.diagnostics_share_failed) }
                }) { Text(stringResource(R.string.diagnostics_share)) }
            },
            dismissButton = { TextButton(onClick = { diagnosticsPreview = null }) { Text(stringResource(R.string.history_cancel)) } }
        )
    }

    if (backupDialog) {
        AlertDialog(
            onDismissRequest = {
                if (archiveCreating) return@AlertDialog
                backupDialog = false
                backupPassphrase = ""
                archiveError = null
            },
            title = { Text(stringResource(R.string.archive_export_title)) },
            text = {
                Column(modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.archive_export_explanation))
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = backupPassphrase,
                        onValueChange = { backupPassphrase = it },
                        label = { Text(stringResource(R.string.archive_passphrase)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    archiveError?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = backupPassphrase.length >= 12 && !archiveCreating,
                    onClick = {
                        val password = backupPassphrase
                        archiveCreating = true
                        archiveError = null
                        scope.launch {
                            try {
                                createAndShareArchive(
                                    create = { viewModel.createEncryptedArchiveFile(context, password) },
                                    share = { backupFile ->
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        backupFile
                                    )
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/octet-stream"
                                        putExtra(Intent.EXTRA_SUBJECT, "NotiFlow Encrypted Archive")
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        clipData = ClipData.newRawUri("NotiFlow Encrypted Archive", uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    val chooser = Intent.createChooser(sendIntent, resources.getString(R.string.archive_export_share)).apply {
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(chooser)
                                    }
                                )
                                backupPassphrase = ""
                                backupDialog = false
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                archiveError = if (error is ArchiveShareException)
                                    resources.getString(R.string.archive_share_failed)
                                else archiveErrorMessage(resources, error, exporting = true)
                            } finally {
                                archiveCreating = false
                            }
                        }
                    }
                ) { Text(stringResource(if (archiveCreating) R.string.archive_export_creating else R.string.archive_export_create)) }
            },
            dismissButton = {
                TextButton(
                    enabled = !archiveCreating,
                    onClick = {
                        backupDialog = false
                        backupPassphrase = ""
                        archiveError = null
                    }
                ) { Text(stringResource(R.string.history_cancel)) }
            }
        )
    }

    if (restoreDialog) {
        AlertDialog(
            onDismissRequest = {
                if (restoring) return@AlertDialog
                restoreDialog = false
                restorePassphrase = ""
                preparedArchive = null
                restoreError = null
            },
            title = { Text(stringResource(if (preparedArchive == null) R.string.archive_open_title else R.string.archive_review)) },
            text = {
                Column(modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    val preview = preparedArchive
                    if (preview == null) {
                        Text(stringResource(R.string.archive_open_explanation))
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = restorePassphrase,
                            onValueChange = { restorePassphrase = it },
                            label = { Text(stringResource(R.string.archive_passphrase)) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        val date = preview.createdAt?.let { SimpleDateFormat.getDateTimeInstance().format(Date(it)) } ?: stringResource(R.string.archive_unknown)
                        Text(stringResource(R.string.archive_preview, preview.version, date, preview.notificationCount, preview.vipRuleCount, preview.automationRuleCount))
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.archive_scope))
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.archive_merge_explanation))
                    }
                    restoreError?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = (preparedArchive != null || restorePassphrase.isNotBlank()) && !restoring,
                    onClick = {
                        val preview = preparedArchive
                        restoring = true
                        restoreError = null
                        scope.launch {
                            if (preview == null) {
                                val uri = restoreUri
                                if (uri == null) {
                                    restoreError = resources.getString(R.string.archive_select_first)
                                } else {
                                    runCatching { viewModel.prepareEncryptedArchive(context, uri, restorePassphrase) }
                                        .onSuccess { preparedArchive = it; restorePassphrase = "" }
                                        .onFailure { restoreError = archiveErrorMessage(resources, it, exporting = false) }
                                }
                            } else {
                                runCatching { viewModel.restorePreparedArchive(preview) }
                                    .onSuccess { summary ->
                                        preparedArchive = null
                                        restoreDialog = false
                                        restoreMessage = resources.getString(R.string.archive_restore_success, summary.notificationsImported, summary.vipRulesImported, summary.automationRulesImported) +
                                            if (summary.reminderRecoveryRequested) "\n" + resources.getString(R.string.archive_reminder_retry) else ""
                                    }
                                    .onFailure { error ->
                                        if (error is CancellationException) throw error
                                        restoreError = if (error is com.premraj.notiflow.data.HistoryClearedDuringRestoreException) {
                                            resources.getString(R.string.history_restore_conflict)
                                        } else {
                                            resources.getString(R.string.history_restore_partial)
                                        }
                                    }
                            }
                            restoring = false
                        }
                    }
                ) { Text(stringResource(if (restoring) R.string.archive_wait else if (preparedArchive == null) R.string.archive_review else R.string.archive_restore_entry)) }
            },
            dismissButton = {
                TextButton(
                    enabled = !restoring,
                    onClick = {
                        restoreDialog = false
                        restorePassphrase = ""
                        preparedArchive = null
                        restoreError = null
                    }
                ) { Text(stringResource(R.string.history_cancel)) }
            }
        )
    }

    if (mediaActionConfirmClear) {
        AlertDialog(
            onDismissRequest = { mediaActionConfirmClear = false },
            title = { Text("Delete all saved media?") },
            text = {
                Text(stringResource(R.string.media_delete_all_explanation))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearSavedMedia()
                        mediaActionConfirmClear = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { mediaActionConfirmClear = false }) { Text("Cancel") }
            }
        )
    }

    if (ruleDialog) {
        val dismissRuleDialog = {
            ruleDialog = false
            ruleKeyword = ""
            rulePackage = null
            ruleAction = AutomationAction.HIGH_PRIORITY
            ruleAppMenu = false
        }
        val preview by produceState<RuleMatchPreview?>(null, notificationRevision, ruleKeyword, rulePackage) {
            value = null
            if (ruleKeyword.isNotBlank()) {
                delay(200)
                val (count, examples) = viewModel.previewAutomationRule(ruleKeyword, rulePackage)
                value = RuleMatchPreview(count, examples)
            }
        }
        AlertDialog(
            onDismissRequest = dismissRuleDialog,
            modifier = Modifier.imePadding(),
            properties = DialogProperties(decorFitsSystemWindows = false),
            title = { Text(stringResource(R.string.rule_new)) },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.rule_explanation))
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = ruleKeyword,
                        onValueChange = { ruleKeyword = it },
                        label = { Text(stringResource(R.string.rule_keyword)) },
                        placeholder = { Text(stringResource(R.string.rule_example)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Box {
                        OutlinedButton(
                            onClick = { ruleAppMenu = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(rulePackage?.let { appNames[it] ?: it } ?: stringResource(R.string.rule_any_app))
                        }
                        DropdownMenu(
                            expanded = ruleAppMenu,
                            onDismissRequest = { ruleAppMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.rule_any_app)) },
                                onClick = {
                                    rulePackage = null
                                    ruleAppMenu = false
                                }
                            )
                            observedApps.forEach { (packageName, appName) ->
                                DropdownMenuItem(
                                    text = { Text(appName) },
                                    onClick = {
                                        rulePackage = packageName
                                        ruleAppMenu = false
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.rule_action), style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AutomationAction.entries) { action ->
                            FilterChip(
                                selected = ruleAction == action,
                                onClick = { ruleAction = action },
                                label = { Text(stringResource(automationActionLabel(action))) }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(automationActionDescription(ruleAction)) + " " + stringResource(R.string.rule_action_scope),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.rule_precedence),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.rule_preview), style = MaterialTheme.typography.labelLarge)
                    Text(
                        when {
                            ruleKeyword.isBlank() -> stringResource(R.string.rule_preview_enter)
                            preview == null -> stringResource(R.string.rule_preview_checking)
                            preview!!.count == 0 -> stringResource(R.string.rule_preview_none)
                            else -> stringResource(R.string.rule_preview_count, preview!!.count)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    preview?.examples.orEmpty().forEach { item ->
                        val title = if (prefs.hideSensitivePreviews && com.premraj.notiflow.intelligence.sensitivePreviewKind(item) != null) stringResource(R.string.rule_preview_hidden) else item.displayTitle
                        Text("• ${item.appName}: $title", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = ruleKeyword.isNotBlank(),
                    onClick = {
                        viewModel.addAutomationRule(ruleKeyword, rulePackage, ruleAction)
                        dismissRuleDialog()
                    }
                ) { Text(stringResource(R.string.rule_create)) }
            },
            dismissButton = {
                TextButton(
                    onClick = dismissRuleDialog
                ) { Text(stringResource(R.string.history_cancel)) }
            }
        )
    }

    val settingsList = rememberLazyListState()
    Scaffold(
        topBar = { ScreenBar(stringResource(R.string.screen_settings), onBack) }
    ) { padding ->
        LazyColumn(
            state = settingsList,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                ScreenPanel {
                    Text(stringResource(R.string.settings_shortcuts), style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            R.string.settings_appearance,
                            R.string.settings_capture_rules,
                            R.string.settings_privacy_short,
                            R.string.settings_storage_backups
                        ).forEachIndexed { index, label ->
                            androidx.compose.material3.AssistChip(
                                onClick = { scope.launch { settingsList.scrollToItem(index + 2) } },
                                label = { Text(stringResource(label)) }
                            )
                        }
                    }
                }
            }
            item {
                DestinationRow(
                    title = stringResource(R.string.wb_home),
                    icon = Icons.Outlined.MonitorHeart,
                    onClick = onOpenWellbeing,
                    subtitle = stringResource(R.string.settings_wellbeing_detail)
                )
            }
            item {
                SettingsGroup(icon = Icons.Outlined.Palette, title = stringResource(R.string.settings_appearance_digest)) {
                    Column {
                        Text("Theme mode", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = prefs.appThemeMode == mode,
                                    onClick = { viewModel.setAppThemeMode(mode) },
                                    label = { Text(mode.label, fontWeight = FontWeight.SemiBold) }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                    SettingSwitch(
                        title = "Use dynamic colors",
                        subtitle = "Apply wallpaper-derived Material You colors on supported devices.",
                        checked = prefs.useDynamicColors,
                        onChecked = viewModel::setUseDynamicColors
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                    SettingSwitch(
                        title = "Daily scheduled digest",
                        subtitle = "Collect low-priority promotions and social updates into a daily digest.",
                        checked = prefs.digestEnabled,
                        onChecked = viewModel::setDigestEnabled
                    )

                    if (prefs.digestEnabled) {
                        Column {
                            Text("Delivery time", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val presets = listOf(8 to "Morning (8 AM)", 15 to "Afternoon (3 PM)", 19 to "Evening (7 PM)")
                                items(presets) { (hour, label) ->
                                    FilterChip(
                                        selected = prefs.digestHour == hour && prefs.digestMinute == 0,
                                        onClick = { viewModel.setDigestTime(hour, 0) },
                                        label = { Text(label) }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = prefs.digestMinute != 0 || prefs.digestHour !in listOf(8, 15, 19),
                                        onClick = {
                                            TimePickerDialog(
                                                context,
                                                { _, h, m -> viewModel.setDigestTime(h, m) },
                                                prefs.digestHour,
                                                prefs.digestMinute,
                                                false
                                            ).show()
                                        },
                                        label = { Text("Custom: " + formatTime(prefs.digestHour, prefs.digestMinute)) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Group 2: Capture & Focus
            item {
                SettingsGroup(icon = Icons.Outlined.Notifications, title = stringResource(R.string.capture_group)) {
                    SettingStatusRow(
                        title = stringResource(R.string.capture_access_title),
                        detail = when {
                            !listenerEnabled -> stringResource(R.string.capture_access_off)
                            !isServiceConnected -> stringResource(R.string.capture_access_disconnected)
                            else -> stringResource(R.string.capture_access_connected)
                        },
                        positive = listenerEnabled && isServiceConnected,
                        actionButton = {
                            if (!listenerEnabled) {
                                Button(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text(stringResource(R.string.capture_access_grant)) }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text(stringResource(R.string.capture_access_review)) }
                            }
                        }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                    Column {
                        Text(stringResource(R.string.capture_excluded_count, prefs.excludedPackages().size), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.capture_excluded_explanation), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(onClick = { exclusionDialog = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.capture_excluded_manage))
                        }
                    }

                    if (!reminderAlertsEnabled) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                        SettingStatusRow(
                            title = stringResource(R.string.capture_reminders_disabled),
                            detail = if (!postGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                                stringResource(R.string.capture_reminders_permission)
                            else stringResource(R.string.capture_reminders_channel),
                            positive = false,
                            actionButton = {
                                OutlinedButton(
                                    onClick = {
                                        if (!postGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            postPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text(stringResource(if (!postGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) R.string.capture_allow_alerts else R.string.capture_open_alert_settings)) }
                            }
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                    Column {
                        Text("Quiet categories", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Auto-dismiss from Android status shade after NotiFlow captures them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val quietable = listOf(NotificationCategory.PROMOTION, NotificationCategory.SPAM, NotificationCategory.SOCIAL)
                            items(quietable) { cat ->
                                val quiet = cat in prefs.quietCategories()
                                FilterChip(
                                    selected = quiet,
                                    onClick = { viewModel.setQuietCategory(cat, !quiet) },
                                    label = { Text(cat.label) }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                    // VIP Rules
                    Column {
                        val vipRules = prefs.vipRules().toList()
                        var vipAppMenu by remember { mutableStateOf(false) }
                        val unconfiguredApps = remember(observedApps, vipRules) {
                            observedApps.filter { (pkg, _) -> pkg !in vipRules && !vipRules.any { r -> r.startsWith("$pkg|") } }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("VIP Rules (${vipRules.size})", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            "VIP contacts/apps stay high priority and are shielded from quiet dismissal.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (vipRules.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            vipRules.forEach { rule ->
                                val pkg = rule.substringBefore('|')
                                val sender = rule.substringAfter('|', "").takeIf { it.isNotBlank() }
                                val appTitle = appNames[pkg] ?: pkg
                                val displayLabel = if (sender != null) "$sender · $appTitle" else appTitle
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        displayLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { viewModel.removeVipRule(rule) }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Remove VIP", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        if (unconfiguredApps.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Box {
                                OutlinedButton(
                                    onClick = { vipAppMenu = true },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Add VIP app")
                                }
                                DropdownMenu(
                                    expanded = vipAppMenu,
                                    onDismissRequest = { vipAppMenu = false }
                                ) {
                                    unconfiguredApps.forEach { (pkg, appName) ->
                                        DropdownMenuItem(
                                            text = { Text(appName) },
                                            onClick = {
                                                viewModel.setVipApp(pkg, true)
                                                vipAppMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                    // Automation Rules
                    Column {
                        val rules = prefs.automationRules()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(R.string.rule_count, rules.size), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            stringResource(R.string.rule_list_explanation),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (rules.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            rules.forEach { rule ->
                                val ruleToggleDescription = stringResource(R.string.rule_toggle_description, rule.keyword)
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("“${rule.keyword}”", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            listOfNotNull(
                                                stringResource(automationActionLabel(rule.action)),
                                                rule.packageName?.let { appNames[it] ?: it } ?: stringResource(R.string.rule_any_app)
                                            ).joinToString(" · "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = rule.enabled,
                                        modifier = Modifier.semantics { contentDescription = ruleToggleDescription },
                                        onCheckedChange = { viewModel.setAutomationRuleEnabled(rule.id, it) }
                                    )
                                    IconButton(onClick = { viewModel.removeAutomationRule(rule.id) }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.rule_delete_description, rule.keyword), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { ruleDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text(stringResource(R.string.rule_add)) }
                    }
                }
            }

            // Group 3: Privacy & Security
            item {
                SettingsGroup(icon = Icons.Outlined.PrivacyTip, title = stringResource(R.string.privacy_settings_group)) {
                    SettingSwitch(
                        title = stringResource(R.string.privacy_settings_copy_title),
                        subtitle = stringResource(R.string.privacy_settings_copy_description),
                        checked = prefs.autoCopyOtp,
                        onChecked = viewModel::setAutoCopyOtp
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                    SettingSwitch(
                        title = stringResource(R.string.privacy_settings_previews_title),
                        subtitle = stringResource(R.string.privacy_settings_previews_description),
                        checked = prefs.hideSensitivePreviews,
                        onChecked = viewModel::setHideSensitivePreviews
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                    SettingSwitch(
                        title = stringResource(R.string.privacy_settings_expenses_title),
                        subtitle = stringResource(R.string.privacy_settings_expenses_description),
                        checked = prefs.expenseTrackerEnabled,
                        onChecked = viewModel::setExpenseTrackerEnabled
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                    SettingSwitch(
                        title = stringResource(R.string.privacy_settings_lock_title),
                        subtitle = stringResource(if (deviceSecure) R.string.privacy_settings_lock_description else R.string.privacy_settings_lock_unavailable),
                        checked = prefs.appLockEnabled,
                        enabled = deviceSecure,
                        onChecked = viewModel::setAppLockEnabled
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                    SettingSwitch(
                        title = stringResource(R.string.privacy_settings_cleanup_title),
                        subtitle = stringResource(R.string.privacy_settings_cleanup_description),
                        checked = prefs.autoCleanupEnabled,
                        onChecked = viewModel::setAutoCleanup
                    )

                    if (prefs.autoCleanupEnabled) {
                        Column {
                            Text(stringResource(R.string.privacy_settings_retention), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text(stringResource(R.string.privacy_settings_retention_details), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf(7, 30, 90, 180)) { days ->
                                    FilterChip(
                                        selected = prefs.retentionDays == days,
                                        onClick = { viewModel.setRetentionDays(days) },
                                        label = { Text(stringResource(R.string.privacy_settings_days, days)) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { viewModel.runCleanupNow() },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) { Text(stringResource(R.string.privacy_settings_clean_now)) }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                    OutlinedButton(
                        onClick = onOpenPrivacy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Outlined.PrivacyTip, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.privacy_settings_policy))
                    }
                }
            }

            // Group 4: Advanced & Diagnostics
            item {
                SettingsGroup(icon = Icons.Outlined.Storage, title = stringResource(R.string.settings_storage_backups)) {
                    // WhatsApp Media Saver
                    Column {
                        val mediaStats = viewModel.savedMediaStats.collectAsStateWithLifecycle().value
                        val vmMediaMessage = viewModel.mediaScanMessage.collectAsStateWithLifecycle().value
                        val mediaStopping by viewModel.mediaStopping.collectAsStateWithLifecycle()
                        val permissionReady = MediaSaver.hasMediaReadAccess(context)
                        val statusText = when {
                            mediaStopping -> stringResource(R.string.media_stopping)
                            prefs.saveMediaEnabled && !permissionReady -> "Media saving is enabled but photo/video permission is revoked."
                            mediaPermissionDenied -> "Photo/video access was denied. Grant permission in Android settings."
                            else -> vmMediaMessage
                        }

                        SettingSwitch(
                            title = stringResource(R.string.media_save_title),
                            subtitle = stringResource(R.string.media_save_subtitle),
                            checked = prefs.saveMediaEnabled,
                            enabled = !mediaStopping,
                            onChecked = { requested ->
                                if (requested) {
                                    mediaDisclosure = true
                                } else {
                                    viewModel.setSaveMediaEnabled(false)
                                    mediaPermissionDenied = false
                                }
                            }
                        )

                        if (prefs.saveMediaEnabled || mediaStats.first > 0 || statusText != null) {
                            Spacer(Modifier.height(6.dp))
                            SettingStatusRow(
                                title = "Saved media files",
                                detail = if (mediaStats.first == 0) "0 files" else "${mediaStats.first} files · ${formatBytes(mediaStats.second)}",
                                positive = mediaStats.first > 0
                            )
                            if (statusText != null) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    statusText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (statusText.startsWith("Media saving is enabled") || statusText.startsWith("Photo/video")) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                            }
                            if (mediaPermissionDenied || (prefs.saveMediaEnabled && !permissionReady)) {
                                Spacer(Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    android.net.Uri.parse("package:${context.packageName}")
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text(stringResource(R.string.media_open_settings)) }
                            }
                            Spacer(Modifier.height(8.dp))
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (prefs.saveMediaEnabled) {
                                    OutlinedButton(
                                        onClick = { mediaActionScanBusy = true },
                                        enabled = permissionReady && !mediaActionScanBusy && !mediaStopping,
                                        shape = RoundedCornerShape(12.dp)
                                    ) { Text(if (mediaActionScanBusy) "Scanning…" else "Scan now") }
                                }

                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = onOpenSavedMedia, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.media_saved_title))
                        }
                        TextButton(
                            enabled = mediaStats.first > 0,
                            onClick = { mediaActionConfirmClear = true },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) { Text(stringResource(R.string.media_clear_all)) }
                    }
                    HorizontalDivider()
                    SettingStatusRow(
                        title = "Local App Storage",
                        detail = "${storage.first} notifications stored · ${formatBytes(storage.second)}",
                        positive = storage.first > 0
                    )

                    Spacer(Modifier.height(4.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { backupDialog = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text(stringResource(R.string.archive_export_entry)) }

                        OutlinedButton(
                            onClick = { restoreLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text(stringResource(R.string.archive_restore_entry)) }
                    }

                    restoreMessage?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                    // Service connection & diagnostics
                    val connectionText = when {
                        !listenerEnabled -> stringResource(R.string.capture_status_revoked)
                        isServiceConnected && captureHealth.latestProcessingFailed -> stringResource(R.string.capture_processing_attention)
                        isServiceConnected -> stringResource(R.string.capture_status_connected)
                        else -> stringResource(R.string.capture_status_disconnected)
                    }
                    val connectionPositive = listenerEnabled && isServiceConnected && !captureHealth.latestProcessingFailed
                    SettingStatusRow(
                        title = stringResource(R.string.capture_service_status),
                        detail = connectionText,
                        positive = connectionPositive
                    )

                    val lastCapturedText = if (captureHealth.lastCapturedAt <= 0L) {
                        stringResource(R.string.capture_never_recorded)
                    } else {
                        java.text.DateFormat.getDateTimeInstance().format(Date(captureHealth.lastCapturedAt))
                    }
                    Text(
                        stringResource(R.string.capture_last_notification, lastCapturedText),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (captureHealth.lastIssueAt > 0L) {
                        Text(
                            stringResource(R.string.capture_last_issue,
                                java.text.DateFormat.getDateTimeInstance().format(Date(captureHealth.lastIssueAt))),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (captureHealth.latestProcessingFailed) {
                        Text(stringResource(R.string.capture_processing_warning),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val rebindRequested = NotiFlowNotificationListener.requestRebindSafely(context)
                                rebindStatusMessage = if (rebindRequested) {
                                    R.string.capture_reconnect_requested
                                } else {
                                    R.string.capture_reconnect_failed
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.capture_reconnect))
                        }

                        OutlinedButton(
                            onClick = {
                                exportingDiagnostics = true
                                diagnosticsError = null
                                scope.launch {
                                    runCatching {
                                        val file = DiagnosticsExporter.exportDiagnosticsToFile(context)
                                        val report = withContext(Dispatchers.IO) { file.readText(Charsets.UTF_8) }
                                        diagnosticsPreview = file to report
                                    }.onFailure {
                                        if (it is CancellationException) throw it
                                        diagnosticsError = resources.getString(R.string.diagnostics_prepare_failed)
                                    }
                                    exportingDiagnostics = false
                                }
                            },
                            enabled = !exportingDiagnostics,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (exportingDiagnostics) R.string.diagnostics_preparing else R.string.diagnostics_entry))
                        }
                    }

                    rebindStatusMessage?.let { msg ->
                        Text(stringResource(msg), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }

                    diagnosticsError?.let { message ->
                        Text(message, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }

                    Text(
                        stringResource(R.string.diagnostics_privacy_notice),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )

                    // Learned preferences
                    val learned = prefs.learnedPreferences()
                    if (learned.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                        Column {
                            Text("Learned Corrections (${learned.size})", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            learned.take(15).forEach { rule ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(rule.packageName, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            listOfNotNull(rule.sender, rule.category?.label, rule.priority?.label).joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { viewModel.removeLearnedPreference(rule.key) }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Delete rule", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                    // Danger zone
                    OutlinedButton(
                        onClick = { clearConfirm = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.history_delete_button))
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content
            )
        }
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChecked: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onChecked(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onChecked, enabled = enabled)
    }
}

@Composable
private fun SettingStatusRow(
    title: String,
    detail: String,
    positive: Boolean,
    actionButton: (@Composable () -> Unit)? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MetaPill(
                text = stringResource(if (positive) R.string.capture_status_ready else R.string.capture_status_attention),
                emphasized = positive,
                isWarning = !positive
            )
        }
        if (actionButton != null) {
            Spacer(Modifier.height(8.dp))
            actionButton()
        }
    }
}

private fun formatTime(hour: Int, minute: Int): String {
    val suffix = if (hour >= 12) "PM" else "AM"
    val h = when (val normalized = hour % 12) { 0 -> 12; else -> normalized }
    return String.format(Locale.US, "%d:%02d %s", h, minute, suffix)
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
