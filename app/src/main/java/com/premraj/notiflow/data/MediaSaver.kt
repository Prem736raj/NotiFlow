package com.premraj.notiflow.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.premraj.notiflow.appGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

data class MediaScanResult(
    val scanned: Int = 0,
    val saved: Int = 0,
    val duplicates: Int = 0,
    val skippedSize: Int = 0,
    val failures: Int = 0,
    val savedBytes: Long = 0L,
    val truncated: Boolean = false,
    val disabled: Boolean = false,
    val missingPermission: Boolean = false
) {
    val summary: String
        get() = when {
            disabled -> "Media saving is off"
            missingPermission -> "Media saving needs photo and video permission"
            failures > 0 -> "Saved $saved new file(s); $failures scan or copy operation(s) failed. Try scanning again."
            truncated -> "Saved $saved new file(s). Scan limit reached; scan again for remaining items."
            scanned == 0 -> "No new WhatsApp media found"
            saved == 0 && duplicates == 0 -> "No new WhatsApp media found"
            saved == 0 -> "All ${scanned} recent items were already saved"
            else -> "Saved $saved new file(s) ($duplicates already in NotiFlow)"
        }
}

data class MediaDeleteResult(val removed: Int, val failed: Int)

object MediaSaver {

    private val operationGate = MediaOperationGate()
    private val observerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private const val SCAN_LIMIT = 1500
    private const val MAX_FILE_BYTES = 100L * 1024 * 1024
    private const val RECENT_WINDOW_SECONDS = 2L * 24 * 60 * 60
    private const val HOST_FILTER = "%/com.whatsapp%"

    val observedUris = listOf(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    )

    fun hasMediaReadAccess(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val images = granted(context, Manifest.permission.READ_MEDIA_IMAGES)
            val videos = granted(context, Manifest.permission.READ_MEDIA_VIDEO)
            val partial = granted(context, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
            return (images && videos) || partial
        }
        return granted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun requestedPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    internal fun isRelevantPath(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val normalized = path.replace('\\', '/')
        if (!(normalized.contains("/com.whatsapp/") || normalized.contains("/com.whatsapp.w4b/"))) return false
        if (normalized.contains("/.")) return false
        val segments = normalized.lowercase(Locale.ROOT).split('/')
        if (segments.any { it.startsWith("whatsapp stickers") }) return false
        val fileName = segments.lastOrNull().orEmpty()
        if (fileName.isBlank() || fileName.startsWith(".")) return false
        if (fileName.endsWith(".tmp") || fileName.endsWith(".part")) return false
        return true
    }

    internal fun extensionFor(mimeType: String?): String = when (mimeType?.lowercase(Locale.ROOT)) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/jpeg" -> "jpg"
        "video/mp4" -> "mp4"
        "video/3gpp" -> "3gp"
        "video/webm" -> "webm"
        "audio/mp4" -> "m4a"
        else -> "bin"
    }

    internal fun sanitizedBaseName(displayName: String): String {
        val base = displayName.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
        return base.take(60).takeIf { it.isNotBlank() } ?: "media"
    }

    internal fun hostPackageOf(path: String): String = when {
        path.contains("/com.whatsapp.w4b/") -> "com.whatsapp.w4b"
        else -> "com.whatsapp"
    }

    internal fun mediaDirectory(context: Context): File =
        File(context.applicationContext.filesDir, "saved_media").apply { mkdirs() }

    /** Wait until an active scan or deletion has finished before reporting stop complete. */
    suspend fun awaitIdle() = operationGate.awaitIdle()

    /** Invalidate older requests before changing the persisted consent setting. */
    fun requestStop(preferences: UserPreferences) {
        operationGate.invalidate()
        preferences.saveMediaEnabled = false
    }

    suspend fun scan(context: Context, store: NotificationStore, preferences: UserPreferences): MediaScanResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val scanContext = currentCoroutineContext()
        val generation = operationGate.snapshot()
        if (!preferences.saveMediaEnabled) {
            return@withContext MediaScanResult(disabled = true)
        }
        if (!hasMediaReadAccess(appContext)) {
            return@withContext MediaScanResult(missingPermission = true)
        }

        operationGate.run {
            // A queued scan may have been disabled or lost access while waiting.
            if (!preferences.saveMediaEnabled || !operationGate.isCurrent(generation)) return@run MediaScanResult(disabled = true)
            if (!hasMediaReadAccess(appContext)) return@run MediaScanResult(missingPermission = true)
            val watermarkSeconds = preferences.lastMediaScanWatermark
            val scanCutoffSeconds = System.currentTimeMillis() / 1000
            val floorSeconds = max(0L, watermarkSeconds - RECENT_WINDOW_SECONDS)
            var scanned = 0
            var saved = 0
            var duplicates = 0
            var skippedSize = 0
            var failures = 0
            var truncated = false
            var savedBytes = 0L
            var highestAdded = watermarkSeconds

            for (collection in observedUris) {
                if (!preferences.saveMediaEnabled || !operationGate.isCurrent(generation)) return@run MediaScanResult(disabled = true)
                if (!hasMediaReadAccess(appContext)) return@run MediaScanResult(missingPermission = true)
                val kind = if (collection == MediaStore.Video.Media.EXTERNAL_CONTENT_URI) {
                    SavedMediaKind.VIDEO
                } else {
                    SavedMediaKind.IMAGE
                }

                @Suppress("DEPRECATION")
                val projection = arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_ADDED,
                    MediaStore.MediaColumns.DATA
                )
                @Suppress("DEPRECATION")
                val selection =
                    "${MediaStore.MediaColumns.DATA} LIKE ? AND ${MediaStore.MediaColumns.DATE_ADDED} < ?"
                val args = arrayOf(HOST_FILTER, scanCutoffSeconds.toString())
                @Suppress("DEPRECATION")
                val order = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

                val cursorResult = try {
                    appContext.contentResolver.query(collection, projection, selection, args, order)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }

                if (cursorResult == null) {
                    failures += 1
                    continue
                }

                cursorResult.use { cursor ->
                    while (cursor.moveToNext()) {
                        scanContext.ensureActive()
                        if (!preferences.saveMediaEnabled || !operationGate.isCurrent(generation)) return@run MediaScanResult(disabled = true)
                        if (!hasMediaReadAccess(appContext)) return@run MediaScanResult(missingPermission = true)
                        if (saved >= SCAN_LIMIT) {
                            truncated = true
                            break
                        }
                        scanned += 1

                        val dateAdded = cursor.getLong(4)
                        highestAdded = max(highestAdded, dateAdded)
                        if (dateAdded <= floorSeconds) continue

                        @Suppress("DEPRECATION")
                        val path = cursor.getStringOrNull(5)
                        if (!isRelevantPath(path)) continue

                        val sourceUri = ContentUris.withAppendedId(collection, cursor.getLong(0)).toString()
                        if (store.hasSavedMediaForUri(sourceUri)) continue

                        val size = cursor.getLongOrNull(3) ?: 0L
                        if (size <= 0L || size > MAX_FILE_BYTES) {
                            skippedSize += 1
                            continue
                        }

                        val displayName = cursor.getStringOrNull(1)?.takeIf { it.isNotBlank() }
                            ?: path?.substringAfterLast('/') ?: "media"
                        val mimeType = cursor.getStringOrNull(2)
                        val capturedAtMillis = dateAdded * 1000L

                        val outcome = copyToPrivateStorage(
                            context = appContext,
                            store = store,
                            sourceUri = sourceUri,
                            packageName = hostPackageOf(path ?: ""),
                            displayName = displayName,
                            mimeType = mimeType,
                            kind = kind,
                            sizeBytes = size,
                            capturedAtMillis = capturedAtMillis,
                            isEnabled = {
                                scanContext.ensureActive()
                                preferences.saveMediaEnabled &&
                                    operationGate.isCurrent(generation) &&
                                    hasMediaReadAccess(appContext)
                            }
                        )
                        when (outcome) {
                            CopyOutcome.SAVED -> {
                                saved += 1
                                savedBytes += size
                            }
                            CopyOutcome.DUPLICATE -> duplicates += 1
                            CopyOutcome.FAILED -> failures += 1
                            CopyOutcome.STOPPED -> return@run if (!hasMediaReadAccess(appContext) &&
                                preferences.saveMediaEnabled && operationGate.isCurrent(generation))
                                MediaScanResult(missingPermission = true) else MediaScanResult(disabled = true)
                        }
                    }
                }
            }

            preferences.lastMediaScanWatermark = nextMediaScanWatermark(
                watermarkSeconds, highestAdded, scanCutoffSeconds, failures, truncated
            )
            MediaScanResult(
                scanned = scanned,
                saved = saved,
                duplicates = duplicates,
                skippedSize = skippedSize,
                failures = failures,
                truncated = truncated,
                savedBytes = savedBytes
            )
        }
    }

    private enum class CopyOutcome { SAVED, DUPLICATE, FAILED, STOPPED }

    private suspend fun copyToPrivateStorage(
        context: Context,
        store: NotificationStore,
        sourceUri: String,
        packageName: String,
        displayName: String,
        mimeType: String?,
        kind: SavedMediaKind,
        sizeBytes: Long,
        capturedAtMillis: Long,
        isEnabled: () -> Boolean
    ): CopyOutcome {
        val dir = mediaDirectory(context)
        val tempFile = File.createTempFile("notf_", ".tmp", dir)
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            var progress: MediaCopyProgress? = null

            val streamed: Boolean? = context.contentResolver.openInputStream(Uri.parse(sourceUri))?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    progress = copyMediaStream(input, output, digest, MAX_FILE_BYTES, isEnabled)
                    true
                }
            }

            val copied = progress
            if (copied?.stopped == true || !isEnabled()) {
                tempFile.delete()
                return CopyOutcome.STOPPED
            }
            if (streamed != true || copied == null || copied.overLimit || copied.bytes <= 0L) {
                tempFile.delete()
                return CopyOutcome.FAILED
            }

            val hash = digest.digest().joinToString(separator = "") { String.format(Locale.US, "%02x", it) }
            val hashShort = hash.take(12)
            val extension = runCatching { extensionFor(mimeType) }.getOrDefault("bin")
            val finalFile = File(dir, "${capturedAtMillis}_${hashShort}.${extension}")

            if (store.hasSavedMediaForHash(hash)) {
                tempFile.delete()
                return CopyOutcome.DUPLICATE
            }

            if (!isEnabled()) {
                tempFile.delete()
                return CopyOutcome.STOPPED
            }
            val linkedNotificationId = try {
                store.findNotificationIdForMedia(packageName, capturedAtMillis)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }

            if (!isEnabled()) {
                tempFile.delete()
                return CopyOutcome.STOPPED
            }
            val result = commitMediaCopy(tempFile, finalFile, isCommitted = { store.hasSavedMediaForHash(hash) }) {
                store.insertSavedMedia(
                    SavedMedia(
                        id = 0L,
                        packageName = packageName,
                        displayName = sanitizedBaseName(displayName) + "." + extension,
                        kind = kind,
                        mimeType = mimeType,
                        sizeBytes = copied.bytes,
                        contentHash = hash,
                        savedPath = finalFile.absolutePath,
                        originalUri = sourceUri,
                        capturedAt = capturedAtMillis,
                        savedAt = System.currentTimeMillis(),
                        notificationId = linkedNotificationId
                    )
                )
            }
            when (result) {
                MediaCommitResult.SAVED -> CopyOutcome.SAVED
                MediaCommitResult.DUPLICATE -> CopyOutcome.DUPLICATE
                MediaCommitResult.FAILED -> CopyOutcome.FAILED
            }
        } catch (cancelled: CancellationException) {
            tempFile.delete()
            throw cancelled
        } catch (_: Exception) {
            tempFile.delete()
            CopyOutcome.FAILED
        }
    }

    /**
     * Serialize deletion with scans. Keep database rows when file or database
     * removal fails so the user can retry, including after process interruption.
     */
    internal suspend fun deleteSavedCopies(
        context: Context,
        store: NotificationStore,
        id: Long? = null,
        includeUntracked: Boolean = false,
        directory: File = mediaDirectory(context),
        deleteFile: (String) -> Boolean = { deletePrivateCopy(context, it) }
    ): MediaDeleteResult = withContext(Dispatchers.IO) {
        operationGate.run {
            val rows = store.savedMediaItems().filter { id == null || it.id == id }
            var removed = 0
            var failed = 0
            for (row in rows) {
                try {
                    if (deleteFile(row.savedPath)) {
                        store.deleteSavedMedia(row.id)
                        removed++
                    } else {
                        failed++
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed++
                }
            }
            if (includeUntracked && id == null) {
                // Re-read remaining rows: failed deletions must never be swept.
                val remaining = store.savedMediaItems().map { it.savedPath }
                val untracked = deleteUntrackedCopies(directory, remaining, deleteFile)
                removed += untracked.removed
                failed += untracked.failed
            }
            MediaDeleteResult(removed, failed)
        }
    }

    /** Called only after explicit clear-all consent and while the scan lock is held. */
    internal fun deleteUntrackedCopies(
        directory: File,
        referencedPaths: List<String>,
        deleteFile: (String) -> Boolean
    ): MediaDeleteResult {
        val root = try { directory.canonicalFile } catch (_: Exception) { return MediaDeleteResult(0, 1) }
        val references = try {
            referencedPaths.map { File(it).canonicalPath }.toSet()
        } catch (_: Exception) {
            // An unknown reference must not cause an active copy to be deleted.
            return MediaDeleteResult(0, 1)
        }
        val files = root.listFiles() ?: return MediaDeleteResult(0, 1)
        var removed = 0
        var failed = 0
        for (entry in files) {
            try {
                val canonical = entry.canonicalFile
                // Do not follow links or recurse into unexpected directories.
                if (canonical.parentFile != root || canonical != entry.absoluteFile || !entry.isFile) {
                    failed++
                } else if (canonical.path !in references) {
                    if (deleteFile(canonical.path)) removed++ else failed++
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed++
            }
        }
        return MediaDeleteResult(removed, failed)
    }

    private fun deletePrivateCopy(context: Context, path: String): Boolean = try {
        val root = mediaDirectory(context).canonicalFile
        val file = File(path).canonicalFile
        // Never delete an original or an unexpected path from a damaged record.
        if (file.parentFile != root) false
        else if (!file.exists()) true
        else file.isFile && file.delete() && !file.exists()
    } catch (_: Exception) {
        false
    }

    fun createObserver(context: Context): ContentObserver {
        val appContext = context.applicationContext
        return object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                if (selfChange || uri == null) return
                observerScope.launch {
                    runCatching {
                        val graph = appContext.appGraph
                        scan(appContext, graph.store, graph.preferences)
                    }
                }
            }
        }
    }

    private fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun Cursor.getStringOrNull(index: Int): String? =
        if (index >= 0 && !isNull(index)) getString(index) else null

    private fun Cursor.getLongOrNull(index: Int): Long? =
        if (index >= 0 && !isNull(index)) getLong(index) else null
}
