package com.premraj.notiflow.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.premraj.notiflow.data.SavedMedia
import com.premraj.notiflow.R
import com.premraj.notiflow.data.SavedMediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedMediaScreen(
    viewModel: NotiFlowViewModel,
    onOpenNotification: (Long) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val media by viewModel.savedMedia.collectAsStateWithLifecycle()
    val message = viewModel.mediaScanMessage.collectAsStateWithLifecycle().value
    var clearConfirm by remember { mutableStateOf(false) }

    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.US) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ScreenBar(stringResource(R.string.media_saved_title), onBack) {
            if (media.isNotEmpty()) {
                TextButton(onClick = { clearConfirm = true }) {
                    Text(stringResource(R.string.media_saved_delete_all))
                }
            }
        }

        message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        if (clearConfirm) {
            AlertDialog(
                onDismissRequest = { clearConfirm = false },
                title = { Text("Delete all saved media?") },
                text = {
                    Text(stringResource(R.string.media_delete_all_explanation))
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.clearSavedMedia()
                            clearConfirm = false
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) { Text("Delete") }
                },
                dismissButton = {
                    TextButton(onClick = { clearConfirm = false }) { Text("Cancel") }
                }
            )
        }

        if (media.isEmpty()) {
            EmptyState(
                stringResource(R.string.media_saved_empty),
                stringResource(R.string.media_saved_empty_description),
                Icons.Outlined.Image
            )
        } else {
            Text(
                stringResource(R.string.media_saved_description),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = if (LocalDensity.current.fontScale >= 1.5f) 160.dp else 124.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(media, key = { it.id }) { item ->
                    val onOpenLinked = item.notificationId?.let { linkedId ->
                        { onOpenNotification(linkedId) }
                    }
                    SavedMediaTile(
                        item = item,
                        dateLabel = dateFormat.format(Date(item.capturedAt)),
                        onClick = { openSavedMedia(context, item) },
                        onDelete = { viewModel.deleteSavedMedia(item.id) },
                        onOpenLinked = onOpenLinked
                    )
                }
            }
        }
    }
}

@Composable
private fun SavedMediaTile(
    item: SavedMedia,
    dateLabel: String,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onOpenLinked: (() -> Unit)? = null
) {
    var preview by remember(item.id) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(item.id, item.savedPath) {
        preview = withContext(Dispatchers.IO) { decodePreview(File(item.savedPath), item.kind) }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier.clickable(onClick = onClick)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            ) {
                val image = preview
                if (image != null) {
                    androidx.compose.foundation.Image(
                        bitmap = image,
                        contentDescription = item.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (item.kind == SavedMediaKind.VIDEO) Icons.Outlined.PlayCircle else Icons.Outlined.Image,
                        contentDescription = item.displayName,
                        tint = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(40.dp)
                    )
                }
                if (item.kind == SavedMediaKind.VIDEO) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier
                            .padding(6.dp)
                            .size(22.dp)
                            .align(Alignment.BottomStart)
                    ) {
                        Icon(
                            Icons.Outlined.PlayCircle,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.padding(3.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .size(30.dp)
                ) {
                    Icon(
                        Icons.Outlined.Delete,
                        contentDescription = "Delete saved media",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${item.formattedSize} · $dateLabel",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                onOpenLinked?.let { open ->
                    Text(
                        "Open linked alert",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .clickable(onClick = open)
                    )
                }
            }
        }
    }
}

private fun decodePreview(file: File, kind: SavedMediaKind): ImageBitmap? = runCatching {
    if (!file.isFile) return@runCatching null
    if (kind == SavedMediaKind.VIDEO) {
        val decoder = android.media.MediaMetadataRetriever()
        try {
            decoder.setDataSource(file.absolutePath)
            val frame = decoder.getFrameAtTime(
                0,
                android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            ) ?: return@runCatching null
            val widthLimit = 640
            val bitmap = if (frame.width > widthLimit) {
                val scaled = Bitmap.createScaledBitmap(
                    frame,
                    widthLimit,
                    (frame.height * (widthLimit.toFloat() / frame.width)).toInt().coerceAtLeast(1),
                    true
                )
                if (scaled != frame) frame.recycle()
                scaled
            } else {
                frame
            }
            return@runCatching bitmap.asImageBitmap()
        } finally {
            decoder.release()
        }
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
    val sampleSize = Integer.highestOneBit(
        maxOf(bounds.outWidth / 640, bounds.outHeight / 640, 1)
    ).coerceAtLeast(1)
    val options = BitmapFactory.Options().apply {
        inSampleSize = if (sampleSize >= 1) sampleSize else 1
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    BitmapFactory.decodeFile(file.absolutePath, options)?.asImageBitmap()
}.getOrNull()

private fun openSavedMedia(context: android.content.Context, item: SavedMedia) {
    runCatching {
        val file = File(item.savedPath)
        require(file.isFile)
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType ?: "application/octet-stream")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open ${item.displayName}"))
    }
}
