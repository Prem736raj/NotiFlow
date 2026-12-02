package com.premraj.notiflow.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemGesturesPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.premraj.notiflow.R
import com.premraj.notiflow.data.MetricsTracker
import kotlinx.coroutines.launch
import kotlin.math.abs

private data class OnboardingPage(
    val title: String,
    val body: String
)

private val OnboardingPages = listOf(
    OnboardingPage(
        title = "Find important notifications",
        body = "Keep important alerts in view and follow up when you’re ready."
    )
)

private const val PAGE_PERMISSIONS = 1
private const val PAGE_COUNT = 2

@Composable
fun OnboardingScreen(
    listenerEnabled: Boolean,
    viewModel: NotiFlowViewModel,
    onOpenPrivacy: () -> Unit,
    onComplete: () -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        MetricsTracker.recordEvent(context, MetricsTracker.EVENT_DISCLOSURE_SHOWN)
    }

    var postGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        postGranted = it
    }

    val pagerState = rememberPagerState(pageCount = { PAGE_COUNT })
    val scope = rememberCoroutineScope()
    var detailsExpanded by remember { mutableStateOf(false) }
    var exclusionDialog by remember { mutableStateOf(false) }

    if (exclusionDialog) {
        NotificationExclusionDialog(viewModel = viewModel, onDismiss = { exclusionDialog = false })
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .systemGesturesPadding()
        ) {
            // Top row
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pagerState.currentPage > 0) {
                    IconButton(onClick = {
                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                    }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Previous")
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    if (pagerState.currentPage == PAGE_PERMISSIONS) "Set up NotiFlow" else "NotiFlow",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 18.dp)
                )
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f)
            ) { page ->
                val fraction = 1f - abs(pagerState.currentPageOffsetFraction).coerceIn(0f, 1f)
                if (page < PAGE_PERMISSIONS) {
                    IntroPage(
                        page = OnboardingPages[page],
                        fraction = fraction
                    )
                } else {
                    PermissionsPage(
                        listenerEnabled = listenerEnabled,
                        postGranted = postGranted,
                        detailsExpanded = detailsExpanded,
                        onToggleDetails = { detailsExpanded = !detailsExpanded },
                        onOpenPrivacy = onOpenPrivacy,
                        onManageExclusions = { exclusionDialog = true },
                        onEnableListener = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            }
                        },
                        onAllowAlerts = {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    )
                }
            }

            // Dots + CTA
            Column(Modifier.padding(horizontal = 28.dp)) {
                val onLast = pagerState.currentPage == PAGE_PERMISSIONS
                Button(
                    onClick = {
                        if (onLast) {
                            onComplete()
                        } else {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp),
                    shape = MaterialTheme.shapes.large
                ) {
                    Text(
                        if (onLast) {
                            if (listenerEnabled) "Open inbox" else "Continue without access"
                        } else "Set up my inbox",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (onLast) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "You can change these permissions in Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                } else {
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}

@Composable
private fun IntroPage(page: OnboardingPage, fraction: Float) {
    val scale = 0.8f + 0.2f * fraction
    val alpha = 0.35f + 0.65f * fraction

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                }
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.drawable.app_logo),
                contentDescription = null,
                modifier = Modifier.size(62.dp).clip(MaterialTheme.shapes.medium)
            )
        }

        Text(
            page.title,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center
        )
        Text(
            page.body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        ScreenPanel {
            Text(stringResource(R.string.demo_intro_label), style = MaterialTheme.typography.titleMedium)
            val accent = MaterialTheme.colorScheme.primary
            IntroPreviewRow(Icons.Outlined.Notifications, "Important", "See alerts worth a look", accent)
            IntroPreviewRow(Icons.Outlined.Schedule, "Later", "Set a reminder or save for later", accent)
            IntroPreviewRow(Icons.Outlined.Security, "Private inbox", "Choose which apps to capture", accent)
        }
    }
}

@Composable
private fun IntroPreviewRow(icon: ImageVector, title: String, subtitle: String, accent: Color) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                .background(accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = accent)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.CheckCircle, contentDescription = null,
                tint = Color(0xFF249C8A), modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun PermissionsPage(
    listenerEnabled: Boolean,
    postGranted: Boolean,
    detailsExpanded: Boolean,
    onToggleDetails: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onManageExclusions: () -> Unit,
    onEnableListener: () -> Unit,
    onAllowAlerts: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Get NotiFlow ready",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Choose the access you want to grant. You can change it later in Android settings.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))

        StepCard(
            title = "Notification access",
            icon = Icons.Outlined.Notifications,
            done = listenerEnabled
        ) {
            if (!listenerEnabled) {
                Text(
                    "NotiFlow reads notification titles, message text, and sender/app information to build your local inbox. This can include private messages, verification codes, and banking alerts. The inbox stores and processes this content on your device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onToggleDetails, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text(if (detailsExpanded) "Show less" else "More details")
                }
                if (detailsExpanded) {
                    Text(
                        "Capture starts after you grant access; earlier notifications cannot be recovered. You can exclude apps in NotiFlow and revoke access in Android settings. Expense parsing and OTP auto-copy are separate opt-in features.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = onOpenPrivacy, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                        Text("Read full Privacy Policy")
                    }
                }
                OutlinedButton(onClick = onManageExclusions, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Text("Choose apps to exclude")
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onEnableListener,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large
                ) {
                    Text("Enable notification access", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        StepCard(
            title = "NotiFlow alerts",
            icon = if (postGranted) Icons.Outlined.CheckCircle else Icons.Outlined.Schedule,
            done = postGranted
        ) {
            if (!postGranted) {
                Text(
                    "Optional. Allow this if you want scheduled reminder and digest alerts to appear on your phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onAllowAlerts,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Text("Allow NotiFlow alerts", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun StepCard(
    title: String,
    icon: ImageVector,
    done: Boolean,
    content: @Composable () -> Unit
) {
    ScreenPanel {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (done) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (done) Icons.Outlined.CheckCircle else icon,
                        contentDescription = null,
                        tint = if (done) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        if (done) "Enabled" else "Off",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (done) captureStatusColor(true) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (!done) {
                Spacer(Modifier.height(10.dp))
                content()
            }
        }
    }
}
