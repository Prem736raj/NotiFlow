package com.premraj.notiflow.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.premraj.notiflow.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

// The Android framework package is a legitimate single-component exception.
// Other manually entered names must be fully qualified, although their existence
// cannot be verified when Android hides packages from this app.
internal fun isManualExclusionPackage(value: String): Boolean =
    value == "android" || value.matches(Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+"))

@Composable
internal fun NotificationExclusionDialog(viewModel: NotiFlowViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val observedApps by viewModel.observedApps.collectAsStateWithLifecycle()
    val prefVersion by viewModel.preferencesVersion.collectAsStateWithLifecycle()
    val changePending by viewModel.exclusionChangePending.collectAsStateWithLifecycle()
    val excluded = remember(prefVersion) { viewModel.preferences.excludedPackages() }
    var search by remember { mutableStateOf("") }
    var launchableApps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(context) {
        launchableApps = withContext(Dispatchers.IO) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            runCatching {
                context.packageManager.queryIntentActivities(intent, 0).map { info ->
                    info.activityInfo.packageName to info.loadLabel(context.packageManager).toString()
                }.distinctBy { it.first }
            }.getOrDefault(emptyList())
        }
        loading = false
    }

    val candidates = remember(launchableApps, observedApps, excluded, search) {
        (launchableApps + observedApps + excluded.map { it to it })
            .distinctBy { it.first }
            .filter { (pkg, name) ->
                pkg.contains(search.trim(), ignoreCase = true) || name.contains(search.trim(), ignoreCase = true)
            }
            .sortedWith(compareByDescending<Pair<String, String>> { it.first in excluded }
                .thenBy { it.second.lowercase(Locale.ROOT) })
    }
    val typedPackage = search.trim()
    val validPackage = isManualExclusionPackage(typedPackage)
    AlertDialog(
        onDismissRequest = { if (!changePending) onDismiss() },
        modifier = Modifier.imePadding(),
        properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(stringResource(R.string.exclusion_title)) },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text(stringResource(R.string.exclusion_explanation)) }
                item { OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text(stringResource(R.string.exclusion_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                ) }
                if (validPackage && typedPackage !in excluded && candidates.none { it.first == typedPackage }) {
                    item { TextButton(onClick = { viewModel.setExcludedPackage(typedPackage, true); search = "" }, enabled = !changePending) {
                        Text(stringResource(R.string.exclusion_add_package, typedPackage))
                    } }
                }
                if (candidates.isEmpty()) {
                    item { Text(stringResource(if (loading) R.string.exclusion_loading else R.string.exclusion_no_matches), style = MaterialTheme.typography.bodySmall) }
                } else {
                        items(candidates, key = { it.first }) { (pkg, name) ->
                            val isExcluded = pkg in excluded
                            val actionDescription = stringResource(if (isExcluded) R.string.exclusion_allow_description else R.string.exclusion_exclude_description, name)
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(name, style = MaterialTheme.typography.bodyMedium)
                                    if (name != pkg) Text(pkg, style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(
                                    onClick = { viewModel.setExcludedPackage(pkg, !isExcluded) },
                                    enabled = !changePending,
                                    modifier = Modifier.semantics {
                                        contentDescription = actionDescription
                                    }
                                ) { Text(stringResource(if (isExcluded) R.string.exclusion_allow else R.string.exclusion_exclude)) }
                            }
                        }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, enabled = !changePending) { Text(stringResource(if (changePending) R.string.exclusion_applying else R.string.exclusion_done)) } }
    )
}
