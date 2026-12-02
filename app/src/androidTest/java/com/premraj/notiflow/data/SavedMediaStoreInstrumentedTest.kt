package com.premraj.notiflow.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SavedMediaStoreInstrumentedTest {

    private fun sampleSavedMedia(hash: String, originalUri: String = "content://media/external/images/$hash") =
        SavedMedia(
            id = 0L,
            packageName = "com.whatsapp",
            displayName = "IMG-$hash.jpg",
            kind = SavedMediaKind.IMAGE,
            mimeType = "image/jpeg",
            sizeBytes = 12_345L,
            contentHash = hash,
            savedPath = "/data/saved_media/$hash.jpg",
            originalUri = originalUri,
            capturedAt = 1_760_000_000_000L,
            savedAt = 1_760_000_100_000L,
            notificationId = null
        )

    @Test
    fun unexpectedInsertFailureIsReportedAndCanBeRetried() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "media-failure-${java.util.UUID.randomUUID()}.db"
        val store = NotificationStore(context, database)
        store.initialLoadComplete.first { it }
        val db = context.openOrCreateDatabase(database, Context.MODE_PRIVATE, null)
        try {
            db.execSQL("CREATE TRIGGER reject_media BEFORE INSERT ON saved_media BEGIN SELECT RAISE(ABORT, 'simulated failure'); END")
            val failure = runCatching { store.insertSavedMedia(sampleSavedMedia("failed-insert")) }
            assertTrue(failure.isFailure)
            assertTrue(store.savedMediaItems().isEmpty())
            db.execSQL("DROP TRIGGER reject_media")
            assertTrue(store.insertSavedMedia(sampleSavedMedia("failed-insert")) > 0L)
            assertEquals(1, store.savedMediaItems().size)
        } finally {
            db.close()
            context.deleteDatabase(database)
        }
    }

    @Test
    fun untrackedCleanupKeepsReferencedFilesAndReportsFailures() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = java.io.File(context.cacheDir, "orphan-test-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        val tracked = java.io.File(directory, "tracked.jpg").apply { writeText("tracked") }
        val orphan = java.io.File(directory, "orphan.jpg").apply { writeText("orphan") }
        val failed = java.io.File(directory, "failed.jpg").apply { writeText("failed") }
        val nested = java.io.File(directory, "unexpected").apply { mkdirs() }
        val nestedFile = java.io.File(nested, "do-not-remove").apply { writeText("nested") }
        try {
            val result = MediaSaver.deleteUntrackedCopies(directory, listOf(tracked.path)) { path ->
                if (path == failed.canonicalPath) false else java.io.File(path).delete()
            }
            assertEquals(MediaDeleteResult(1, 2), result)
            assertTrue(tracked.exists())
            assertTrue(!orphan.exists())
            assertTrue(failed.exists())
            assertTrue(nestedFile.exists())
            nestedFile.delete()
            nested.delete()
            assertEquals(MediaDeleteResult(1, 0), MediaSaver.deleteUntrackedCopies(directory, listOf(tracked.path)) {
                java.io.File(it).delete()
            })
            assertTrue(tracked.exists())
        } finally {
            tracked.delete()
            orphan.delete()
            failed.delete()
            nestedFile.delete()
            nested.delete()
            directory.delete()
        }
    }

    @Test
    fun clearAllRetriesTrackedFailuresAndAlsoRemovesOrphans() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "test-${java.util.UUID.randomUUID()}.db"
        val store = NotificationStore(context, database)
        store.initialLoadComplete.first { it }
        val directory = java.io.File(context.cacheDir, "clear-test-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        val tracked = java.io.File(directory, "tracked.jpg").apply { writeText("tracked") }
        val orphan = java.io.File(directory, "orphan.jpg").apply { writeText("orphan") }
        try {
            val id = store.insertSavedMedia(sampleSavedMedia("clear-tracked").copy(savedPath = tracked.path))
            val result = MediaSaver.deleteSavedCopies(context, store, includeUntracked = true, directory = directory) { path ->
                if (java.io.File(path).canonicalPath == tracked.canonicalPath) false else java.io.File(path).delete()
            }
            assertEquals(MediaDeleteResult(1, 1), result)
            assertTrue(!orphan.exists())
            assertTrue(tracked.exists())
            assertEquals(listOf(id), store.savedMediaItems().map { it.id })

            val retry = MediaSaver.deleteSavedCopies(context, store, includeUntracked = true, directory = directory) {
                java.io.File(it).let { file -> !file.exists() || file.delete() }
            }
            assertEquals(MediaDeleteResult(1, 0), retry)
            assertTrue(store.savedMediaItems().isEmpty())
            assertTrue(!tracked.exists())
        } finally {
            tracked.delete()
            orphan.delete()
            directory.delete()
            context.deleteDatabase(database)
        }
    }

    @Test
    fun insertSavedMediaPersistsRowAcrossRefreshAndDedupesByHash() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }

        val rowId = store.insertSavedMedia(sampleSavedMedia("persist-hash-1"))
        // The transaction must commit: -1 means the row was rejected, a rollback would
        // keep refreshSavedMediaFromDb() empty and break the viewer forever.
        assertTrue("insertSavedMedia must return a positive rowId, got $rowId", rowId > 0L)

        val rows = store.savedMediaItems()
        assertEquals(1, rows.size)
        assertEquals("persist-hash-1", rows.first().contentHash)

        val (count, bytes) = store.savedMediaStats()
        assertEquals(1, count)
        assertEquals(12_345L, bytes)

        // Re-inserting the same hash must be rejected without duplicating.
        val duplicateRowId = store.insertSavedMedia(sampleSavedMedia("persist-hash-1"))
        assertEquals(-1L, duplicateRowId)
        val duplicateUri = store.insertSavedMedia(
            sampleSavedMedia("different-hash", originalUri = "content://media/external/images/persist-hash-1")
        )
        assertEquals(-1L, duplicateUri)
        assertEquals(1, store.savedMediaItems().size)

        // Distinct hash inserts a second row.
        val secondRowId = store.insertSavedMedia(sampleSavedMedia("persist-hash-2"))
        assertTrue(secondRowId > 0L)
        assertEquals(2, store.savedMediaItems().size)

        // The low-level store operation removes only the requested row.
        store.deleteSavedMedia(rowId)
        assertEquals(listOf(secondRowId), store.savedMediaItems().map { it.id })
        store.deleteSavedMedia(secondRowId)
        assertEquals(0, store.savedMediaItems().size)
        assertTrue(store.savedMediaStats().first == 0)
    }

    @Test
    fun deletionRetainsFailedCopiesAndRetriesWithoutTouchingOtherFiles() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "test-${java.util.UUID.randomUUID()}.db"
        val store = NotificationStore(context, database)
        store.initialLoadComplete.first { it }
        val directory = MediaSaver.mediaDirectory(context)
        val first = java.io.File.createTempFile("delete-test-", ".jpg", directory).apply { writeText("first") }
        val second = java.io.File.createTempFile("delete-test-", ".jpg", directory).apply { writeText("second") }
        val outside = java.io.File.createTempFile("delete-test-outside-", ".jpg", context.cacheDir).apply { writeText("original") }
        try {
            val firstId = store.insertSavedMedia(sampleSavedMedia("delete-first").copy(savedPath = first.path))
            val secondId = store.insertSavedMedia(sampleSavedMedia("delete-second").copy(savedPath = second.path))
            val outsideId = store.insertSavedMedia(sampleSavedMedia("delete-outside").copy(savedPath = outside.path))

            val partial = MediaSaver.deleteSavedCopies(context, store) { path ->
                if (path == second.path || path == outside.path) false else java.io.File(path).delete()
            }
            assertEquals(MediaDeleteResult(1, 2), partial)
            assertEquals(setOf(secondId, outsideId), store.savedMediaItems().map { it.id }.toSet())
            assertTrue(!first.exists())
            assertTrue(second.exists())

            // A malformed/outside path is never deleted and its record remains retryable.
            val protected = MediaSaver.deleteSavedCopies(context, store, outsideId)
            assertEquals(MediaDeleteResult(0, 1), protected)
            assertTrue(outside.exists())

            // A retry removes the real private file before removing its row.
            assertEquals(MediaDeleteResult(1, 0), MediaSaver.deleteSavedCopies(context, store, secondId))
            assertTrue(!second.exists())
            // A copy already absent after interruption can safely finish its database cleanup.
            val missingId = store.insertSavedMedia(sampleSavedMedia("delete-missing").copy(savedPath = second.path))
            assertEquals(MediaDeleteResult(1, 0), MediaSaver.deleteSavedCopies(context, store, missingId))
            assertEquals(listOf(outsideId), store.savedMediaItems().map { it.id })
            assertTrue(firstId > 0)
        } finally {
            first.delete()
            second.delete()
            outside.delete()
            context.deleteDatabase(database)
        }
    }

    @Test
    fun insertSavedMediaLinksNotificationAndFindsByCaptureWindow() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }

        val classification = ClassificationResult(
            category = NotificationCategory.MESSAGE,
            priority = NotificationPriority.NORMAL,
            confidence = 0.8f
        )
        val notificationId = store.upsertIncoming(
            incoming = IncomingNotification(
                key = "media-linked-key",
                packageName = "com.whatsapp",
                appName = "WhatsApp",
                title = "Photo",
                body = "📷 Photo",
                sender = "Sender",
                postedAt = 1_760_000_000_000L
            ),
            classification = classification,
            isVip = false,
            expenseTrackingEnabled = false
        )

        val media = sampleSavedMedia("linked-hash-1").copy(notificationId = notificationId)
        val rowId = store.insertSavedMedia(media)
        assertTrue(rowId > 0L)

        val rows = store.savedMediaItems()
        assertEquals(1, rows.size)
        assertEquals(notificationId, rows.first().notificationId)

        val resolved = store.findNotificationIdForMedia("com.whatsapp", 1_760_000_000_000L)
        assertEquals(notificationId, resolved)

        // Deleting the notification row must not break media lookups (best-effort link).
        store.delete(notificationId)
        assertEquals(1, store.savedMediaItems().size)
    }
}
