package com.premraj.notiflow.util

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveSharingTest {
    @Test
    fun successfulLaunchKeepsFileForRecipient() = runBlocking {
        val file = File.createTempFile("archive-share-test-", ".enc")
        try {
            var shared: File? = null
            createAndShareArchive({ file }) { shared = it }
            assertSame(file, shared)
            assertTrue(file.exists())
        } finally {
            file.delete()
        }
    }

    @Test
    fun failedLaunchDiscardsTemporaryFileAndPreservesCause() = runBlocking {
        val file = File.createTempFile("archive-share-test-", ".enc")
        val error = IllegalStateException("chooser unavailable")
        try {
            val failure = runCatching { createAndShareArchive({ file }) { throw error } }.exceptionOrNull()
            assertTrue(failure is ArchiveShareException)
            assertSame(error, failure?.cause)
            assertFalse(file.exists())
        } finally {
            file.delete()
        }
    }

    @Test
    fun cancellationIsPropagatedAndTemporaryFileIsDiscarded() = runBlocking {
        val file = File.createTempFile("archive-share-test-", ".enc")
        val cancelled = CancellationException("cancelled")
        try {
            val failure = runCatching { createAndShareArchive({ file }) { throw cancelled } }.exceptionOrNull()
            assertSame(cancelled, failure)
            assertFalse(file.exists())
        } finally {
            file.delete()
        }
    }

    @Test
    fun creationFailureDoesNotAttemptSharing() = runBlocking {
        val error = IllegalStateException("storage full")
        var shared = false
        val failure = runCatching {
            createAndShareArchive({ throw error }) { shared = true }
        }.exceptionOrNull()
        assertSame(error, failure)
        assertFalse(shared)
    }
}
