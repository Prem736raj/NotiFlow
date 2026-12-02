package com.premraj.notiflow.wellbeing.ui

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.premraj.notiflow.R
import com.premraj.notiflow.ui.ScreenBar
import com.premraj.notiflow.ui.ScreenPanel

object BatterySettings {
    fun open(context: Context, battery: Boolean): Boolean {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
        val candidates = if (battery) listOf(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), details) else listOf(details)
        return candidates.any { intent ->
            try { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
            catch (_: android.content.ActivityNotFoundException) { false }
            catch (_: SecurityException) { false }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatteryGuidanceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    Scaffold(topBar = {
        ScreenBar(stringResource(R.string.wb_battery_help), onBack, stringResource(R.string.wb_back))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                ScreenPanel {
                    Text(stringResource(R.string.wb_battery_explanation))
                    OutlinedButton(onClick = { failed = !BatterySettings.open(context, true) }) {
                        Text(stringResource(R.string.wb_open_battery))
                    }
                }
            }
            item {
                ScreenPanel {
                    Text(stringResource(R.string.wb_battery_vendors))
                    OutlinedButton(onClick = { failed = !BatterySettings.open(context, false) }) {
                        Text(stringResource(R.string.wb_open_app_settings))
                    }
                    Text(stringResource(R.string.wb_battery_limits))
                    Text(stringResource(R.string.wb_capture_notifications))
                }
            }
            if (failed) item { Text(stringResource(R.string.wb_battery_settings_error), color = MaterialTheme.colorScheme.error) }
        }
    }
}
