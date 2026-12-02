package com.premraj.notiflow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.premraj.notiflow.R

/** A self-contained practice view. Its state is never passed to the app store or scheduler. */
@Composable
internal fun DemoInbox(onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var laterOnly by remember { mutableStateOf(false) }
    var laterIds by remember { mutableStateOf(emptySet<Int>()) }
    var practiceReminderIds by remember { mutableStateOf(emptySet<Int>()) }
    val samples = listOf(
        DemoSample(1, stringResource(R.string.demo_source_school), stringResource(R.string.demo_title_school), stringResource(R.string.demo_body_school)),
        DemoSample(2, stringResource(R.string.demo_source_delivery), stringResource(R.string.demo_title_delivery), stringResource(R.string.demo_body_delivery)),
        DemoSample(3, stringResource(R.string.demo_source_work), stringResource(R.string.demo_title_work), stringResource(R.string.demo_body_work))
    )
    val filtered = samples.filter { sample ->
        (!laterOnly || sample.id in laterIds) &&
            listOf(sample.source, sample.title, sample.body).any { it.contains(query.trim(), ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.demo_title)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.demo_disclosure), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    label = { Text(stringResource(R.string.demo_search)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Column {
                    TextButton(onClick = { laterOnly = false }) {
                        Text(stringResource(if (laterOnly) R.string.demo_all else R.string.demo_all_selected))
                    }
                    TextButton(onClick = { laterOnly = true }) {
                        Text(stringResource(if (laterOnly) R.string.demo_later_selected else R.string.demo_later))
                    }
                }
                if (filtered.isEmpty()) {
                    Text(stringResource(if (laterOnly && laterIds.isEmpty()) R.string.demo_later_empty else R.string.demo_no_match),
                        style = MaterialTheme.typography.bodySmall)
                }
                filtered.forEach { sample ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(sample.source, style = MaterialTheme.typography.labelMedium)
                            Text(sample.title, fontWeight = FontWeight.SemiBold)
                            Text(sample.body, style = MaterialTheme.typography.bodySmall)
                            if (sample.id in practiceReminderIds) {
                                Text(stringResource(R.string.demo_reminder_set), style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(onClick = {
                                if (sample.id in laterIds) {
                                    laterIds = laterIds - sample.id
                                    practiceReminderIds = practiceReminderIds - sample.id
                                } else laterIds = laterIds + sample.id
                            }) {
                                Text(stringResource(if (sample.id in laterIds) R.string.demo_remove_later else R.string.demo_move_later))
                            }
                            if (sample.id in laterIds && sample.id !in practiceReminderIds) {
                                TextButton(onClick = { practiceReminderIds = practiceReminderIds + sample.id }) {
                                    Text(stringResource(R.string.demo_try_reminder))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.capture_close)) } }
    )
}

private data class DemoSample(val id: Int, val source: String, val title: String, val body: String)
