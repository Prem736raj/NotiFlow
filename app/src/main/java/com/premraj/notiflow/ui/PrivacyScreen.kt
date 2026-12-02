package com.premraj.notiflow.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.premraj.notiflow.R
import com.premraj.notiflow.wellbeing.extras.WellbeingLocale
import com.premraj.notiflow.wellbeing.extras.WellbeingPresentationViewModel
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val policyHeadings = setOf(
    R.string.wb_privacy_access_heading,
    R.string.wb_privacy_use_heading,
    R.string.wb_privacy_storage_heading,
    R.string.wb_privacy_network_heading,
    R.string.wb_privacy_controls_heading,
    R.string.wb_privacy_sharing_heading,
    R.string.wb_privacy_contact_heading)
private val policyContent = listOf(
    R.string.wb_privacy_intro,
    R.string.wb_privacy_access_heading,
    R.string.wb_privacy_notifications,
    R.string.wb_privacy_media_permission,
    R.string.wb_privacy_use_heading,
    R.string.wb_privacy_use,
    R.string.wb_privacy_storage_heading,
    R.string.wb_privacy_storage,
    R.string.wb_privacy_media_storage,
    R.string.wb_privacy_network_heading,
    R.string.wb_privacy_dns,
    R.string.wb_privacy_browser,
    R.string.wb_privacy_partner,
    R.string.wb_privacy_pin,
    R.string.wb_privacy_controls_heading,
    R.string.wb_privacy_insights,
    R.string.wb_privacy_limits,
    R.string.wb_privacy_reports,
    R.string.wb_privacy_video,
    R.string.wb_privacy_usage,
    R.string.wb_privacy_retention,
    R.string.wb_privacy_sharing_heading,
    R.string.wb_privacy_sharing,
    R.string.wb_privacy_contact_heading,
    R.string.wb_privacy_contact)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyScreen(onBack: () -> Unit, presentation: WellbeingPresentationViewModel = viewModel()) {
    val language by presentation.loadedLanguage.collectAsStateWithLifecycle()
    language?.let { WellbeingLocale(it) { PrivacyContent(onBack) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrivacyContent(onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    val context = LocalContext.current

    Scaffold(
        topBar = { ScreenBar(stringResource(R.string.wb_privacy_title), onBack, stringResource(R.string.wb_privacy_back)) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Text(
                    stringResource(R.string.wb_privacy_heading),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.wb_privacy_effective),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Separate lazy items keep every heading and paragraph addressable even
            // when the translated policy is much taller than the viewport.
            items(policyContent, key = { it }) { resource ->
                Text(stringResource(resource),
                    modifier = if (resource in policyHeadings) Modifier.semantics { heading() } else Modifier,
                    style = if (resource in policyHeadings) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                    fontWeight = if (resource in policyHeadings) FontWeight.SemiBold else null)
            }
            item {
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_SENDTO,
                                        Uri.parse("mailto:prem736raj@gmail.com")
                                    )
                                )
                            }
                        }
                    ) {
                        Text(stringResource(R.string.wb_privacy_email))
                    }
            }

            item {
                Text(
                    stringResource(R.string.wb_privacy_offline),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
