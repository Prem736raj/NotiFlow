package com.premraj.notiflow.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.premraj.notiflow.appGraph
import com.premraj.notiflow.data.MediaSaver
import kotlinx.coroutines.CancellationException

class MediaScanWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val graph = applicationContext.appGraph
        if (!graph.preferences.saveMediaEnabled) return Result.success()
        return try {
            val result = MediaSaver.scan(applicationContext, graph.store, graph.preferences)
            if (!result.disabled && !result.missingPermission && (result.failures > 0 || result.truncated)) {
                Result.retry()
            } else {
                Result.success()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
