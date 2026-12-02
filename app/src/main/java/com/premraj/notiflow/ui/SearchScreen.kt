package com.premraj.notiflow.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.premraj.notiflow.data.NotificationCategory
import com.premraj.notiflow.R
import com.premraj.notiflow.data.NotificationItem
import com.premraj.notiflow.data.NotificationPriority
import com.premraj.notiflow.data.NotificationState
import com.premraj.notiflow.data.SearchCursor
import com.premraj.notiflow.data.NotificationSearchPage
import com.premraj.notiflow.data.NotificationSearchConstraints
import com.premraj.notiflow.intelligence.LocalIntelligence
import com.premraj.notiflow.intelligence.SearchIntent
import com.premraj.notiflow.intelligence.SearchInterpreter
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    notificationRevision: Long,
    searchPage: suspend (SearchCursor?, NotificationSearchConstraints, (NotificationItem) -> Boolean) -> NotificationSearchPage,
    searchApps: suspend () -> List<Pair<String, String>>,
    hideSensitive: Boolean,
    onBack: () -> Unit,
    onOpenNotification: (NotificationItem) -> Unit
) {
    val focusManager = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var manualCategory by rememberSaveable { mutableStateOf<NotificationCategory?>(null) }
    var manualPriority by rememberSaveable { mutableStateOf<NotificationPriority?>(null) }
    var manualState by rememberSaveable { mutableStateOf<NotificationState?>(null) }
    var manualApp by rememberSaveable { mutableStateOf<String?>(null) }

    val intent = remember(query) { SearchInterpreter.interpret(query) }
    var apps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var appsFailed by remember { mutableStateOf(false) }
    var appsRetryGeneration by remember { mutableStateOf(0) }
    LaunchedEffect(notificationRevision, appsRetryGeneration) {
        appsFailed = false
        try {
            apps = searchApps()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            appsFailed = true
        }
    }
    val hasManualFilters = manualCategory != null || manualPriority != null || manualState != null || manualApp != null
    var results by remember { mutableStateOf<List<NotificationItem>?>(null) }
    var nextCursor by remember { mutableStateOf<SearchCursor?>(null) }
    var pagesRequested by remember { mutableStateOf(1) }
    var loadingMore by remember { mutableStateOf(false) }
    var searchFailed by remember { mutableStateOf(false) }
    var retryGeneration by remember { mutableStateOf(0) }
    LaunchedEffect(query, notificationRevision, manualCategory, manualPriority, manualState, manualApp, retryGeneration) {
        results = null
        searchFailed = false
        nextCursor = null
        pagesRequested = 1
        loadingMore = false
        if (query.isNotBlank()) delay(150)
        val tokens = intent.freeText.split(' ').map { it.trim() }.filter { it.length >= 2 }
        val category = manualCategory
        val priority = manualPriority
        val state = manualState
        val app = manualApp
        val constraints = NotificationSearchConstraints(
            fromInclusive = intent.from,
            untilExclusive = intent.until,
            categories = listOfNotNull(intent.category, category),
            states = listOfNotNull(intent.state, state),
            packageName = app,
            textTokens = tokens
        )
        var loaded = 0
        snapshotFlow { pagesRequested }.collect { requested ->
            while (loaded < requested) {
                loadingMore = loaded > 0
                val page = try {
                    searchPage(nextCursor, constraints) { item ->
                        matchesSearch(item, intent, category, priority, state, app)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    searchFailed = true
                    loadingMore = false
                    break
                }
                results = results.orEmpty() + page.items
                nextCursor = page.next
                loaded++
                loadingMore = false
                if (page.next == null) break
            }
        }
    }

    Scaffold(
        topBar = { ScreenBar(stringResource(R.string.screen_search), onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding)
                .consumeWindowInsets(padding).imePadding(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        label = { Text(stringResource(R.string.search_notifications_hint)) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        )
                    )

                    if (query.isNotBlank()) {
                        LazyRow(
                            modifier = Modifier.padding(top = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            intent.category?.let { value -> item { MetaPill(value.label, emphasized = true) } }
                            intent.priority?.let { value -> item { MetaPill("${value.label} priority", emphasized = true) } }
                            intent.state?.let { value -> item { MetaPill(value.name.lowercase().replaceFirstChar(Char::uppercase)) } }
                            if (intent.from != null) item { MetaPill("Time understood") }
                            intent.amount?.let { value -> item { MetaPill("Amount ≈ ${value.toInt()}") } }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Filters", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        if (hasManualFilters) {
                            TextButton(onClick = {
                                manualCategory = null
                                manualPriority = null
                                manualState = null
                                manualApp = null
                            }) { Text(stringResource(R.string.search_clear_filters)) }
                        }
                    }

                    LazyRow(
                        modifier = Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            FilterChip(
                                selected = manualPriority == NotificationPriority.HIGH,
                                onClick = { manualPriority = if (manualPriority == NotificationPriority.HIGH) null else NotificationPriority.HIGH },
                                label = { Text("Important") },
                                shape = RoundedCornerShape(100.dp)
                            )
                        }
                        item {
                            FilterChip(
                                selected = manualPriority == NotificationPriority.LOW,
                                onClick = { manualPriority = if (manualPriority == NotificationPriority.LOW) null else NotificationPriority.LOW },
                                label = { Text("Low priority") },
                                shape = RoundedCornerShape(100.dp)
                            )
                        }
                        item {
                            FilterChip(
                                selected = manualState == NotificationState.LATER,
                                onClick = { manualState = if (manualState == NotificationState.LATER) null else NotificationState.LATER },
                                label = { Text("Later") },
                                shape = RoundedCornerShape(100.dp)
                            )
                        }
                        item {
                            FilterChip(
                                selected = manualState == NotificationState.ARCHIVED,
                                onClick = { manualState = if (manualState == NotificationState.ARCHIVED) null else NotificationState.ARCHIVED },
                                label = { Text("Archived") },
                                shape = RoundedCornerShape(100.dp)
                            )
                        }
                        item {
                            FilterChip(
                                selected = manualState == NotificationState.DONE,
                                onClick = { manualState = if (manualState == NotificationState.DONE) null else NotificationState.DONE },
                                label = { Text("Done") },
                                shape = RoundedCornerShape(100.dp)
                            )
                        }
                    }

                    LazyRow(
                        modifier = Modifier.padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val categories = listOf(
                            NotificationCategory.OTP,
                            NotificationCategory.PAYMENT,
                            NotificationCategory.DELIVERY,
                            NotificationCategory.MESSAGE,
                            NotificationCategory.WORK_STUDY,
                            NotificationCategory.PROMOTION
                        )
                        items(categories) { category ->
                            FilterChip(
                                selected = manualCategory == category,
                                onClick = { manualCategory = if (manualCategory == category) null else category },
                                label = { Text(category.label) },
                                shape = RoundedCornerShape(100.dp)
                            )
                        }
                    }

                    if (apps.isNotEmpty()) {
                        LazyRow(
                            modifier = Modifier.padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(apps, key = { it.first }) { (packageName, appName) ->
                                FilterChip(
                                    selected = manualApp == packageName,
                                    onClick = { manualApp = if (manualApp == packageName) null else packageName },
                                    label = { Text(appName) },
                                    shape = RoundedCornerShape(100.dp)
                                )
                            }
                        }
                    }
                    if (appsFailed) {
                        Text(stringResource(R.string.search_apps_failed), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { appsRetryGeneration++ }) {
                            Text(stringResource(R.string.search_try_again))
                        }
                    }
                }
            }

            item {
                Text(
                    text = if (searchFailed && results == null) stringResource(R.string.search_failed_title)
                    else if (results == null) "Searching…"
                    else if (query.isBlank() && !hasManualFilters) "Recent notifications"
                    else "${results!!.size}${if (nextCursor != null) "+" else ""} result${if (results!!.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            val displayedResults = results
            if (displayedResults == null && searchFailed) {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.search_failed_body), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { retryGeneration++ }) { Text(stringResource(R.string.search_try_again)) }
                    }
                }
            } else if (displayedResults == null) {
                // Keep the loading state distinct from a completed search with no matches.
            } else if (displayedResults.isEmpty()) {
                item {
                    val hasSearch = query.isNotBlank() || hasManualFilters
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(if (hasSearch) R.string.search_no_matches else R.string.search_empty_title),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(stringResource(if (hasSearch) R.string.search_no_matches_help else R.string.search_empty_help),
                            style = MaterialTheme.typography.bodyMedium)
                        if (hasManualFilters) {
                            val active = listOfNotNull(
                                manualCategory?.label,
                                manualPriority?.label,
                                manualState?.name?.lowercase()?.replaceFirstChar(Char::uppercase),
                                manualApp?.let { selected -> apps.firstOrNull { it.first == selected }?.second ?: selected }
                            ).joinToString(" · ")
                            Text(stringResource(R.string.search_active_filters, active),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (hasSearch) TextButton(onClick = {
                            query = ""
                            manualCategory = null
                            manualPriority = null
                            manualState = null
                            manualApp = null
                        }) { Text(stringResource(R.string.search_clear_everything)) }
                    }
                }
            } else {
                items(displayedResults, key = { it.id }) { item ->
                    NotificationCard(
                        item = item,
                        hideSensitive = hideSensitive,
                        onClick = { onOpenNotification(item) },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
                if (searchFailed) {
                    item {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            Text(stringResource(R.string.search_more_failed), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { retryGeneration++ }) { Text(stringResource(R.string.search_try_again)) }
                        }
                    }
                } else if (nextCursor != null) {
                    item {
                        TextButton(
                            onClick = { pagesRequested++ },
                            enabled = !loadingMore,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) { Text(if (loadingMore) "Loading…" else "Load more") }
                    }
                }
            }
        }
    }
}

private fun matchesSearch(
    item: NotificationItem,
    intent: SearchIntent,
    manualCategory: NotificationCategory?,
    manualPriority: NotificationPriority?,
    manualState: NotificationState?,
    manualApp: String?
): Boolean {
    if (intent.from != null && item.postedAt < intent.from) return false
    if (intent.until != null && item.postedAt >= intent.until) return false
    if (intent.category != null && item.category != intent.category) return false
    if (intent.priority != null && LocalIntelligence.effectivePriority(item) != intent.priority) return false
    if (intent.state != null && item.state != intent.state) return false
    if (manualCategory != null && item.category != manualCategory) return false
    if (manualPriority != null && LocalIntelligence.effectivePriority(item) != manualPriority) return false
    if (manualState != null && item.state != manualState) return false
    if (manualApp != null && item.packageName != manualApp) return false
    if (intent.amount != null) {
        val actual = item.amountHint ?: return false
        val tolerance = max(2.0, intent.amount * 0.05)
        if (abs(actual - intent.amount) > tolerance) return false
    }

    return true
}

