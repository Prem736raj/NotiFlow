package com.premraj.notiflow.service

import com.premraj.notiflow.testutil.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureHealthStoreTest {
    @Test
    fun issueAndLaterCapturePersistWithoutErasingIssueHistory() {
        val preferences = FakeSharedPreferences()
        preferences.edit().putLong("last_capture_millis", 100L).apply()
        val store = CaptureHealthStore(preferences)
        assertEquals(100L, store.read().lastCapturedAt)
        val failed = store.recordIssue(200L)
        assertTrue(failed.latestProcessingFailed)
        assertEquals(1L, failed.issueCount)
        // A clock change must not prevent a later successful event clearing the warning.
        val success = store.recordCapture(150L)
        assertFalse(success.latestProcessingFailed)
        assertEquals(150L, success.lastCapturedAt)
        assertEquals(200L, success.lastIssueAt)
        assertEquals(1L, success.issueCount)
        assertEquals(success, CaptureHealthStore(preferences).read())
        assertEquals(
            setOf("last_capture_millis", "last_issue_millis", "processing_issue_count", "latest_processing_failed"),
            preferences.all.keys
        )
    }

    @Test
    fun issueCountSaturatesAndNeverWrapsNegative() {
        val preferences = FakeSharedPreferences()
        preferences.edit().putLong("processing_issue_count", Long.MAX_VALUE).apply()
        val state = CaptureHealthStore(preferences).recordIssue(10L)
        assertEquals(Long.MAX_VALUE, state.issueCount)
        assertTrue(state.latestProcessingFailed)
    }
}
