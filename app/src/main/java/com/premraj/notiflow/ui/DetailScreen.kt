package com.premraj.notiflow.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.CalendarContract
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.premraj.notiflow.R
import com.premraj.notiflow.data.NotificationCategory
import com.premraj.notiflow.data.NotificationItem
import com.premraj.notiflow.data.NotificationPriority
import com.premraj.notiflow.data.NotificationState
import com.premraj.notiflow.data.TransactionType
import com.premraj.notiflow.intelligence.ActionExtractor
import com.premraj.notiflow.intelligence.SmartAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    item: NotificationItem,
    hideSensitive: Boolean,
    autoCopyOtp: Boolean,
    onBack: () -> Unit,
    onStateChange: (NotificationState) -> Unit,
    onSetReminder: (Long?) -> Unit,
    onCategoryChange: (NotificationCategory) -> Unit,
    onPriorityChange: (NotificationPriority) -> Unit,
    onPinnedChange: (Boolean) -> Unit,
    onVipChange: (Boolean) -> Unit,
    onDelete: suspend () -> Unit,
    onRemoveExpense: () -> Unit = {},
    onOpenOriginal: () -> Boolean
) {
    val context = LocalContext.current
    val platformLocale = LocalLocale.current.platformLocale
    val dark = LocalNotiFlowDarkTheme.current
    var categoryMenu by remember { mutableStateOf(false) }
    var priorityMenu by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteFailed by remember { mutableStateOf(false) }
    val deleteScope = rememberCoroutineScope()
    var pendingUrl by remember(item.id) { mutableStateOf<SmartAction.OpenUrl?>(null) }
    var showSensitiveContent by remember(item.id, hideSensitive) { mutableStateOf(!hideSensitive) }
    val smartActions = remember(item.id, item.title, item.body, item.category, item.state) { ActionExtractor.extract(item) }
    val extractedOtp = remember(item.id, item.title, item.body) { ActionExtractor.extractOtpCode(item.title, item.body) }
    val previewMasked = hideSensitive && !showSensitiveContent &&
        com.premraj.notiflow.intelligence.sensitivePreviewKind(item, extractedOtp != null) != null
    val filteredSmartActions = remember(smartActions, extractedOtp) {
        smartActions.filter { action ->
            if (extractedOtp != null && action is SmartAction.CopyCode) false
            else if (action is SmartAction.CreateReminder) false
            else true
        }
    }
    val categoryStyle = getCategoryStyle(item.category)

    if (deleteConfirm) {
        AlertDialog(
            onDismissRequest = {
                if (!deleting) {
                    if (deleteFailed) onBack() else deleteConfirm = false
                }
            },
            title = { Text(stringResource(R.string.history_single_title), fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(stringResource(R.string.history_single_explanation))
                    if (deleteFailed) Text(stringResource(R.string.history_single_failure), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !deleting,
                    onClick = {
                        if (deleteFailed) {
                            onBack()
                        } else {
                            deleting = true
                            deleteScope.launch {
                                try {
                                    onDelete()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    deleteFailed = true
                                } finally {
                                    deleting = false
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(if (deleteFailed) R.string.history_check_history else if (deleting) R.string.history_deleting else R.string.history_selected_delete)) }
            },
            dismissButton = {
                if (!deleteFailed) TextButton(enabled = !deleting, onClick = { deleteConfirm = false }) { Text(stringResource(R.string.history_cancel)) }
            }
        )
    }

    pendingUrl?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingUrl = null },
            title = { Text("Open external link?") },
            text = {
                Column {
                    Text("This link came from a notification. Check the destination before opening it.")
                    Spacer(Modifier.height(8.dp))
                    Text("Destination: ${Uri.parse(action.url).host.orEmpty()}", fontWeight = FontWeight.SemiBold)
                    Text(
                        action.url,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 4,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingUrl = null
                    executeSmartAction(context, item, action)
                }) { Text("Open link") }
            },
            dismissButton = { TextButton(onClick = { pendingUrl = null }) { Text("Cancel") } }
        )
    }

    Scaffold(
        topBar = {
            ScreenBar(
                stringResource(R.string.screen_notification_detail),
                onBack = onBack
            ) {
                IconButton(onClick = { onPinnedChange(!item.pinned) }) {
                    Icon(
                        Icons.Outlined.PushPin,
                        contentDescription = if (item.pinned) "Unpin" else "Pin",
                        tint = if (item.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { onVipChange(!item.isVip) }) {
                    Icon(
                        Icons.Outlined.Star,
                        contentDescription = if (item.isVip) "Remove VIP" else "Make VIP",
                        tint = if (item.isVip) captureStatusColor(false) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Dedicated Hero OTP Card if OTP code is found
            if (extractedOtp != null && !previewMasked) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (dark) Color(0xFF064E3B).copy(alpha = 0.6f) else Color(0xFFD1FAE5)
                        ),
                        border = BorderStroke(1.5.dp, Color(0xFF10B981).copy(alpha = 0.7f))
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Key,
                                    contentDescription = null,
                                    tint = Color(0xFF10B981),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Verification code",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        letterSpacing = 1.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = if (dark) Color(0xFF6EE7B7) else Color(0xFF047857)
                                )
                            }

                            Spacer(Modifier.height(8.dp))

                            val formattedOtp = remember(extractedOtp) {
                                when {
                                    extractedOtp.length == 8 -> extractedOtp.chunked(4).joinToString(" ")
                                    extractedOtp.length == 6 -> extractedOtp.chunked(3).joinToString(" ")
                                    extractedOtp.length == 4 -> extractedOtp.chunked(2).joinToString(" ")
                                    extractedOtp.length % 3 == 0 -> extractedOtp.chunked(3).joinToString(" ")
                                    extractedOtp.length % 2 == 0 -> extractedOtp.chunked(extractedOtp.length / 2).joinToString(" ")
                                    else -> extractedOtp
                                }
                            }

                            BoxWithConstraints(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                val baseFontSize = when {
                                    extractedOtp.length <= 4 -> 34.sp
                                    extractedOtp.length <= 6 -> 28.sp
                                    extractedOtp.length <= 8 -> 22.sp
                                    else -> 18.sp
                                }
                                val effectiveFontSize = if (maxWidth < 280.dp) (baseFontSize.value * 0.85f).sp else baseFontSize

                                Text(
                                    text = formattedOtp,
                                    style = TextStyle(
                                        fontSize = effectiveFontSize,
                                        fontWeight = FontWeight.Black,
                                        fontFamily = FontFamily.Monospace,
                                        letterSpacing = if (extractedOtp.length <= 6) 2.5.sp else 1.sp,
                                        textAlign = TextAlign.Center
                                    ),
                                    color = if (dark) Color(0xFFECFDF5) else Color(0xFF064E3B),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }

                            Spacer(Modifier.height(8.dp))

                            Text(
                                text = if (autoCopyOtp) {
                                    "Auto-copy is on."
                                } else {
                                    "Copy the code when you need it."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (dark) Color(0xFF6EE7B7).copy(alpha = 0.85f) else Color(0xFF047857)
                            )

                            Spacer(Modifier.height(14.dp))

                            Button(
                                onClick = { copyOtpToClipboard(context, extractedOtp) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.tertiary,
                                    contentColor = MaterialTheme.colorScheme.onTertiary
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (autoCopyOtp) "Copy again" else "Copy code", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Source-app removal card. Android does not prove a remote sender deleted a message.
            if (item.isRemovedBySource) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = (if (dark) Color(0xFF7F1D1D) else Color(0xFFFEE2E2)).copy(alpha = 0.5f)
                        ),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, if (dark) Color(0xFFEF4444) else Color(0xFFF87171))
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Security,
                                    contentDescription = null,
                                    tint = Color(0xFFEF4444),
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Removed by source app",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        letterSpacing = 1.2.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = if (dark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "The source app canceled this notification after NotiFlow captured it. Android does not reveal whether a remote sender used “Delete for everyone”.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Smart Expense Receipt Card
            if (item.expenseTransaction != null && !previewMasked) {
                val exp = item.expenseTransaction
                val isDebit = exp.transactionType == TransactionType.DEBIT
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = (if (isDebit) Color(0xFFEF4444) else Color(0xFF10B981)).copy(alpha = 0.12f)
                        ),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, (if (isDebit) Color(0xFFEF4444) else Color(0xFF10B981)).copy(alpha = 0.35f))
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            FlowRow(
                                itemVerticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Column {
                                        Text(
                                            if (isDebit) "Debit Transaction" else "Credit Received",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isDebit) (if (dark) Color(0xFFFCA5A5) else Color(0xFFB91C1C))
                                            else (if (dark) Color(0xFF6EE7B7) else Color(0xFF047857))
                                        )
                                        Text(
                                            exp.expenseCategory.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Text(
                                    text = (if (isDebit) "- " else "+ ") + String.format(platformLocale, "₹%,.2f", exp.amount),
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFamily = FontFamily.SansSerif
                                    ),
                                    color = if (isDebit) (if (dark) Color(0xFFF87171) else Color(0xFFDC2626))
                                    else (if (dark) Color(0xFF34D399) else Color(0xFF059669))
                                )
                            }

                            if (!exp.merchantOrParty.isNullOrBlank() || !exp.accountRef.isNullOrBlank() || exp.balanceAfter != null) {
                                Spacer(Modifier.height(14.dp))
                                HorizontalDivider(color = (if (isDebit) Color(0xFFEF4444) else Color(0xFF10B981)).copy(alpha = 0.2f))
                                Spacer(Modifier.height(12.dp))

                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    exp.merchantOrParty?.let { party ->
                                        Column {
                                            Text("Party / Merchant", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(party, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    exp.accountRef?.let { acc ->
                                        Column {
                                            Text("Account / Card", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(acc, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                    exp.balanceAfter?.let { bal ->
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text("Balance After", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(String.format(platformLocale, "₹%,.2f", bal), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Amount", exp.amount.toString()))
                                        Toast.makeText(context, "Amount copied: ₹${exp.amount}", Toast.LENGTH_SHORT).show()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isDebit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Copy Amount", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // Main Notification Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                ) {
                    Column(Modifier.padding(22.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppBadge(item.appName)
                            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                                Text(
                                    text = item.appName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.postedAt)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            // Category pill badge
                            Surface(
                                shape = RoundedCornerShape(100.dp),
                                color = categoryStyle.containerColor
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        categoryStyle.icon,
                                        contentDescription = null,
                                        tint = categoryStyle.onContainerColor,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        categoryStyle.shortLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = categoryStyle.onContainerColor
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        Text(
                            text = visibleTitle(item, previewMasked, extractedOtp != null),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )

                        Spacer(Modifier.height(10.dp))

                        if (previewMasked) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showSensitiveContent = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.Security,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Tap to reveal the message",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else if (item.body.isNullOrBlank()) {
                            Text(
                                text = stringResource(R.string.capture_content_unavailable),
                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.capture_content_unavailable_explanation),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = item.body,
                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(Modifier.height(16.dp))

                        // Shade status indicator pill
                        Surface(
                            shape = RoundedCornerShape(100.dp),
                            color = if (item.isActiveOnSystem) MaterialTheme.colorScheme.tertiaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (item.isActiveOnSystem) MaterialTheme.colorScheme.onTertiaryContainer
                                            else MaterialTheme.colorScheme.outline
                                        )
                                )
                                Text(
                                    text = if (item.isActiveOnSystem) "Active in Android"
                                    else "Dismissed in Android",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (item.isActiveOnSystem) MaterialTheme.colorScheme.onTertiaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Quick Actions
            if (filteredSmartActions.isNotEmpty() && !previewMasked) {
                item {
                    Text("Suggested actions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(filteredSmartActions, key = { it.label + it.hashCode() }) { action ->
                            val icon = when (action) {
                                is SmartAction.CopyCode -> Icons.Outlined.ContentCopy
                                is SmartAction.OpenUrl -> Icons.AutoMirrored.Outlined.OpenInNew
                                is SmartAction.Call -> Icons.Outlined.Call
                                is SmartAction.OpenMap -> Icons.Outlined.Place
                                is SmartAction.AddCalendar -> Icons.Outlined.Event
                                SmartAction.CreateReminder -> Icons.Outlined.Schedule
                            }
                            OutlinedButton(
                                onClick = {
                                    if (action is SmartAction.OpenUrl) {
                                        pendingUrl = action
                                    } else if (action is SmartAction.CreateReminder) {
                                        showDateTimePicker(context) { onSetReminder(it) }
                                    } else {
                                        executeSmartAction(context, item, action)
                                    }
                                },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(action.label, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }

            // Triage & Actions
            item {
                Text("Manage notification", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                if (item.state == NotificationState.DONE || item.state == NotificationState.ARCHIVED) {
                    Button(
                        onClick = { onStateChange(NotificationState.ACTIVE) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Restore to inbox")
                    }
                } else {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onStateChange(NotificationState.DONE) },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Done")
                        }
                        OutlinedButton(
                            onClick = { showDateTimePicker(context) { onSetReminder(it) } },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Outlined.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (item.state == NotificationState.LATER) "Reschedule" else "Remind later")
                        }
                        OutlinedButton(
                            onClick = { onStateChange(NotificationState.ARCHIVED) },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Archive")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.reminder_timing_explanation),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (item.remindAt != null) {
                    Spacer(Modifier.height(10.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                    ) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "Reminder: ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.remindAt))}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { onSetReminder(null) }) { Text("Cancel") }
                        }
                    }
                }
            }

            // Understand & Classify
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Text("Classification and rules", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box {
                                OutlinedButton(
                                    onClick = { categoryMenu = true },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(categoryStyle.icon, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(item.category.label)
                                }
                                DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                                    NotificationCategory.entries.forEach { category ->
                                        DropdownMenuItem(
                                            text = { Text(category.label) },
                                            onClick = { categoryMenu = false; onCategoryChange(category) }
                                        )
                                    }
                                }
                            }
                            Box {
                                OutlinedButton(
                                    onClick = { priorityMenu = true },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("${item.priority.label} priority")
                                }
                                DropdownMenu(expanded = priorityMenu, onDismissRequest = { priorityMenu = false }) {
                                    NotificationPriority.entries.forEach { priority ->
                                        DropdownMenuItem(
                                            text = { Text(priority.label) },
                                            onClick = { priorityMenu = false; onPriorityChange(priority) }
                                        )
                                    }
                                }
                            }
                        }
                        val explanation = when {
                            item.isVip -> "Important because sender/app is marked as VIP."
                            item.priorityOverridden -> "Priority set by your saved custom rule."
                            item.category == NotificationCategory.OTP -> "High priority: 2FA / verification code detected."
                            item.category == NotificationCategory.PAYMENT -> "High priority: Bank transaction or payment alert detected."
                            item.category == NotificationCategory.PROMOTION -> "Low priority: Promotional offer or discount keyword pattern detected."
                            item.category == NotificationCategory.SPAM -> "Low priority: Spam or low-value content pattern detected."
                            item.priority == NotificationPriority.HIGH -> "High priority: Timely alert deserving immediate attention."
                            item.priority == NotificationPriority.LOW -> "Low priority: Noise contained for scheduled digest."
                            else -> "Normal priority: Standard notification."
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(
                                    text = "Why this classification?",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = explanation,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Confidence: ${(item.confidence * 100).toInt()}% • On-device rules engine",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }

                        // Direct 1-tap correction actions
                        val hasCorrections = item.priority != NotificationPriority.HIGH ||
                            item.category == NotificationCategory.PROMOTION ||
                            item.category == NotificationCategory.SPAM ||
                            item.expenseTransaction != null

                        if (hasCorrections) {
                            Text("Direct corrections", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (item.priority != NotificationPriority.HIGH) {
                                    item {
                                        OutlinedButton(
                                            onClick = { onPriorityChange(NotificationPriority.HIGH) },
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Text("Always treat as Important")
                                        }
                                    }
                                }
                                if (item.category == NotificationCategory.PROMOTION || item.category == NotificationCategory.SPAM) {
                                    item {
                                        OutlinedButton(
                                            onClick = { onCategoryChange(NotificationCategory.MESSAGE) },
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Text("Not a promotion")
                                        }
                                    }
                                }
                                if (item.expenseTransaction != null) {
                                    item {
                                        OutlinedButton(
                                            onClick = onRemoveExpense,
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Text("Not an expense")
                                        }
                                    }
                                }
                            }
                        }

                        if (item.categoryOverridden || item.priorityOverridden) {
                            Text(
                                "Your manual adjustments are saved and applied to future notifications from this app.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 10.dp)
                            )
                        }
                    }
                }
            }

            // Source & Local Data
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Text("Source app and data", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = {
                                    if (!onOpenOriginal()) Toast.makeText(context, "Original notification has expired", Toast.LENGTH_SHORT).show()
                                },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open original")
                            }
                            OutlinedButton(
                                onClick = { deleteConfirm = true },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) {
                                Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.history_single_action))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "${item.packageName}\nStored on this device in app-private SQLite. Encrypted archives are available when exporting.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private fun showDateTimePicker(context: Context, onSelected: (Long) -> Unit) {
    val initial = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1) }
    DatePickerDialog(
        context,
        { _, year, month, day ->
            TimePickerDialog(
                context,
                { _, hour, minute ->
                    val selected = Calendar.getInstance().apply {
                        set(year, month, day, hour, minute, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    if (selected.timeInMillis > System.currentTimeMillis()) {
                        onSelected(selected.timeInMillis)
                    } else {
                        Toast.makeText(context, "Choose a future date and time", Toast.LENGTH_SHORT).show()
                    }
                },
                initial.get(Calendar.HOUR_OF_DAY),
                initial.get(Calendar.MINUTE),
                false
            ).show()
        },
        initial.get(Calendar.YEAR),
        initial.get(Calendar.MONTH),
        initial.get(Calendar.DAY_OF_MONTH)
    ).apply {
        datePicker.minDate = System.currentTimeMillis() - 60_000L
    }.show()
}

private fun executeSmartAction(context: Context, item: NotificationItem, action: SmartAction) {
    val intent = when (action) {
        is SmartAction.CopyCode -> {
            copyOtpToClipboard(context, action.code)
            return
        }
        is SmartAction.OpenUrl -> Intent(Intent.ACTION_VIEW, Uri.parse(action.url))
        is SmartAction.Call -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:${action.phone}"))
        is SmartAction.OpenMap -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(action.address)}"))
        is SmartAction.AddCalendar -> Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, item.displayTitle)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, action.startAt)
        }
        SmartAction.CreateReminder -> return
    }
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "No compatible app found", Toast.LENGTH_SHORT).show() }
}

