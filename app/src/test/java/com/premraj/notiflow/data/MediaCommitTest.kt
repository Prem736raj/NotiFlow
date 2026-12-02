package com.premraj.notiflow.data

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaCommitTest {
    @Test
    fun databaseFailureIsNotReportedAsDuplicateAndRemovesTheNewCopy() = runBlocking {
        val dir = Files.createTempDirectory("media-commit-test").toFile()
        val temp = File(dir, "temporary").apply { writeText("content") }
        val dest = File(dir, "copy")
        try {
            assertEquals(MediaCommitResult.FAILED, commitMediaCopy(temp, dest, { false }) { throw IllegalStateException("database unavailable") })
            assertFalse(temp.exists())
            assertFalse(dest.exists())
        } finally { temp.delete(); dest.delete(); dir.delete() }
    }

    @Test
    fun duplicateRemovesNewCopyAndExistingDestinationIsNeverOverwritten() = runBlocking {
        val dir = Files.createTempDirectory("media-commit-test").toFile()
        val temp = File(dir, "temporary").apply { writeText("new") }
        val dest = File(dir, "copy")
        try {
            assertEquals(MediaCommitResult.DUPLICATE, commitMediaCopy(temp, dest, { false }) { -1L })
            assertFalse(dest.exists())
            temp.writeText("new")
            dest.writeText("original")
            var inserted = false
            assertEquals(MediaCommitResult.FAILED, commitMediaCopy(temp, dest, { false }) { inserted = true; 1L })
            assertFalse(inserted)
            assertEquals("original", dest.readText())
        } finally { temp.delete(); dest.delete(); dir.delete() }
    }

    @Test
    fun cancellationDuringInsertWaitsForConsistentFileAndRecord() = runBlocking {
        val dir = Files.createTempDirectory("media-commit-test").toFile()
        val temp = File(dir, "temporary").apply { writeText("content") }
        val dest = File(dir, "copy")
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var committed = false
        try {
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                commitMediaCopy(temp, dest, { committed }) {
                    entered.complete(Unit)
                    release.await()
                    committed = true
                    42L
                }
            }
            entered.await()
            job.cancel()
            assertFalse(job.isCompleted)
            release.complete(Unit)
            job.join()
            assertTrue(committed)
            assertTrue(dest.exists())
            assertFalse(temp.exists())
        } finally { temp.delete(); dest.delete(); dir.delete() }
    }

    @Test
    fun uncertainOrAlreadyCommittedInsertKeepsCopyForRecovery() = runBlocking {
        val dir = Files.createTempDirectory("media-commit-test").toFile()
        val temp = File(dir, "temporary").apply { writeText("content") }
        val dest = File(dir, "copy")
        try {
            assertEquals(MediaCommitResult.FAILED, commitMediaCopy(temp, dest, { true }) { throw IllegalStateException("refresh failed") })
            assertTrue(dest.exists())
            dest.delete()
            temp.writeText("content")
            assertEquals(MediaCommitResult.FAILED, commitMediaCopy(temp, dest, { throw IllegalStateException("cannot verify") }) {
                throw IllegalStateException("insert failed")
            })
            assertTrue(dest.exists())
        } finally { temp.delete(); dest.delete(); dir.delete() }
    }

    @Test
    fun incompleteScanDoesNotMoveRetryWatermark() {
        assertEquals(100L, nextMediaScanWatermark(100, 500, 700, failures = 1, truncated = false))
        assertEquals(100L, nextMediaScanWatermark(100, 500, 700, failures = 0, truncated = true))
        assertEquals(640L, nextMediaScanWatermark(100, 500, 700, failures = 0, truncated = false))
    }
}
