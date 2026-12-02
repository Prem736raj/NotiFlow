package com.premraj.notiflow.data

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.max

internal enum class MediaCommitResult { SAVED, DUPLICATE, FAILED }

/**
 * Once a private file is renamed, finish its database insert before allowing
 * coroutine cancellation to interrupt the operation. A process crash can still
 * leave an untracked file; the explicit clear-all path handles those files.
 */
internal suspend fun commitMediaCopy(
    temporary: File,
    destination: File,
    isCommitted: suspend () -> Boolean,
    insert: suspend () -> Long
): MediaCommitResult {
    currentCoroutineContext().ensureActive()
    return withContext(NonCancellable) {
        if (destination.exists() || !temporary.renameTo(destination)) {
            temporary.delete()
            return@withContext MediaCommitResult.FAILED
        }
        suspend fun removeIfUncommitted() {
            // An insert may have committed before a later refresh failed.
            // When the database cannot be queried, preserve the file.
            val safeToRemove = try { !isCommitted() } catch (_: Exception) { false }
            if (safeToRemove) destination.delete()
        }
        try {
            if (insert() > 0L) MediaCommitResult.SAVED else {
                destination.delete()
                MediaCommitResult.DUPLICATE
            }
        } catch (cancelled: CancellationException) {
            removeIfUncommitted()
            throw cancelled
        } catch (_: Exception) {
            removeIfUncommitted()
            MediaCommitResult.FAILED
        }
    }
}

internal fun nextMediaScanWatermark(previous: Long, highest: Long, cutoff: Long, failures: Int, truncated: Boolean): Long =
    if (failures > 0 || truncated) previous else max(highest, cutoff - 60)
