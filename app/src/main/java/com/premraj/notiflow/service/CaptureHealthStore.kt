package com.premraj.notiflow.service

import android.content.SharedPreferences

/** Coarse local health metadata only; never stores notification content or error details. */
data class CaptureHealth(
    val lastCapturedAt: Long = 0L,
    val lastIssueAt: Long = 0L,
    val issueCount: Long = 0L,
    val latestProcessingFailed: Boolean = false
)

internal class CaptureHealthStore(private val preferences: SharedPreferences) {
    fun read(): CaptureHealth = CaptureHealth(
        lastCapturedAt = preferences.getLong("last_capture_millis", 0L).coerceAtLeast(0L),
        lastIssueAt = preferences.getLong("last_issue_millis", 0L).coerceAtLeast(0L),
        issueCount = preferences.getLong("processing_issue_count", 0L).coerceAtLeast(0L),
        latestProcessingFailed = preferences.getBoolean("latest_processing_failed", false)
    )

    fun recordCapture(at: Long): CaptureHealth {
        preferences.edit().putLong("last_capture_millis", at.coerceAtLeast(0L))
            .putBoolean("latest_processing_failed", false).apply()
        return read()
    }

    fun recordIssue(at: Long): CaptureHealth {
        val previous = read().issueCount
        preferences.edit().putLong("last_issue_millis", at.coerceAtLeast(0L))
            .putLong("processing_issue_count", if (previous == Long.MAX_VALUE) previous else previous + 1)
            .putBoolean("latest_processing_failed", true).apply()
        return read()
    }
}
