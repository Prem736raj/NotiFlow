package com.premraj.notiflow.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.premraj.notiflow.data.ClassificationResult
import com.premraj.notiflow.data.IncomingNotification
import com.premraj.notiflow.data.NotificationCategory
import com.premraj.notiflow.data.NotificationPriority
import com.premraj.notiflow.data.NotificationState
import com.premraj.notiflow.data.PendingReminder
import com.premraj.notiflow.data.NotificationStore
import com.premraj.notiflow.data.UserPreferences
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupRestorerInstrumentedTest {
    @Test
    fun encryptedRestoreKeepsDuplicatesAndReconcilesImportedReminderIds() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "archive-integration-${UUID.randomUUID()}"
        val sourceName = "$name-source.db"
        val targetName = "$name-target.db"
        val source = NotificationStore(context, sourceName)
        val target = NotificationStore(context, targetName)
        val preferences = UserPreferences(context.getSharedPreferences(name, Context.MODE_PRIVATE))
        val file = java.io.File.createTempFile("restore-integration-", ".enc", context.cacheDir)
        val password = "correct horse battery staple"
        source.initialLoadComplete.first { it }
        target.initialLoadComplete.first { it }
        val classification = ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.NORMAL, 0.8f)
        try {
            val duplicateSourceId = source.upsertIncoming(
                IncomingNotification("shared", "example.chat", "Chat", "Old title", "body", null, 1000L),
                classification, false, false
            )
            val sourceId = source.upsertIncoming(
                IncomingNotification("pending", "example.chat", "Chat", "Future task", "body", null, 2000L),
                classification, false, false
            )
            val importedAt = System.currentTimeMillis() + 7_200_000L
            source.setReminder(sourceId, importedAt)
            // Use a different local ID for the imported item and preserve the
            // target's newer version of an existing key and reminder.
            val duplicateTargetId = target.upsertIncoming(
                IncomingNotification("shared", "example.chat", "Chat", "Current title", "body", null, 3000L),
                classification, false, false
            )
            target.upsertIncoming(
                IncomingNotification("target-only", "example.other", "Other", "Keep", "body", null, 4000L),
                classification, false, false
            )
            val existingAt = importedAt + 3_600_000L
            target.setReminder(duplicateTargetId, existingAt)
            source.withArchiveSnapshot { count, rows ->
                BackupExporter.writeStreamingBackup(file, rows, count, emptySet(), emptyList(), password)
            }
            val payload = file.readText()
            val tampered = payload.toCharArray().apply {
                val index = size / 2
                this[index] = if (this[index] == 'A') 'B' else 'A'
            }.concatToString()
            assertTrue(runCatching { BackupExporter.prepareArchive(payload, "wrong password") }.isFailure)
            assertTrue(runCatching { BackupExporter.prepareArchive(tampered, password) }.isFailure)
            assertEquals(setOf("shared", "target-only"), target.allItems().map { it.notificationKey }.toSet())
            assertEquals(existingAt, target.get(duplicateTargetId)!!.remindAt)

            val prepared = BackupExporter.prepareArchive(payload, password)
            var reconciliation: List<PendingReminder> = emptyList()
            var recoveryRequested = false
            val (counts, retry) = restoreWithReminderRecovery(
                restore = { restoreArchiveData(prepared.root, target, preferences) },
                reconcile = { reconciliation = target.pendingReminders() },
                requestRecovery = { recoveryRequested = true }
            )
            assertEquals(1, counts.notifications)
            assertFalse(retry)
            assertFalse(recoveryRequested)
            val imported = target.allItems().single { it.notificationKey == "pending" }
            assertTrue(imported.id != sourceId)
            assertEquals(NotificationState.LATER, imported.state)
            assertEquals(importedAt, imported.remindAt)
            assertEquals("Current title", target.get(duplicateTargetId)!!.title)
            assertEquals(setOf(PendingReminder(imported.id, importedAt), PendingReminder(duplicateTargetId, existingAt)), reconciliation.toSet())
            assertEquals(0, restoreArchiveData(prepared.root, target, preferences).notifications)
            assertEquals(3, target.allItems().size)
            assertTrue(duplicateSourceId > 0)
        } finally {
            file.delete()
            context.deleteDatabase(sourceName)
            context.deleteDatabase(targetName)
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
    @Test
    fun unexpectedConstraintFailureRollsBackWholeNotificationBatch() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "restore-rollback-${UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        val id = store.upsertIncoming(
            IncomingNotification("existing", "com.example.chat", "Chat", "Keep", "body", null, 1000L),
            ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.NORMAL, 0.8f), false, false
        )
        val existing = store.get(id)!!

        // SQLite stores NaN as NULL, violating the confidence NOT NULL constraint.
        // The valid row before it must not survive an unsuccessful batch.
        val failure = runCatching {
            store.importNotifications(listOf(
                existing.copy(title = "Duplicate must not replace"),
                existing.copy(notificationKey = "valid-new"),
                existing.copy(notificationKey = "invalid-new", confidence = Float.NaN)
            ))
        }
        assertTrue("An unrelated constraint failure must be reported", failure.isFailure)
        val rows = store.allItems()
        assertEquals(1, rows.size)
        assertEquals("Keep", rows.single().title)
    }

    @Test
    fun legacyNullTextFieldsRestoreAsMissingOnAndroid() {
        val root = org.json.JSONObject("""{"notifications":[{"posted_at":1,"package":null,"notification_key":null,"title":null}],"automation_rules":[{"id":null,"keyword":"invoice","package":null,"action":"PIN"}]}""")
        val item = BackupExporter.notificationItemsFromArchive(root).single()
        assertEquals("unknown", item.packageName)
        assertEquals("restored:unknown:1:0", item.notificationKey)
        assertEquals(null, item.title)
        val rule = BackupExporter.automationRulesFromArchive(root).single()
        assertEquals("restored-rule-0", rule.id)
        assertEquals(null, rule.packageName)
    }

    @Test
    fun databaseSnapshotStreamsToCompatibleEncryptedArchive() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "snapshot-${UUID.randomUUID()}"
        val store = NotificationStore(context, "$name.db")
        store.initialLoadComplete.first { it }
        val classification = ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.NORMAL, 0.8f)
        repeat(3) { index ->
            store.upsertIncoming(
                IncomingNotification("key-$index", "com.example.chat", "Chat", "नमस्ते $index", "body \"quoted\"", null, 1000L + index),
                classification, false, false
            )
        }
        val file = java.io.File.createTempFile("snapshot-test-", ".enc", context.cacheDir)
        try {
            store.withArchiveSnapshot { count, rows ->
                BackupExporter.writeStreamingBackup(file, rows, count, setOf("com.example.chat|"), emptyList(), "correct horse battery staple")
            }
            val prepared = BackupExporter.prepareArchive(file.readText(), "correct horse battery staple")
            assertEquals(3, prepared.notificationCount)
            assertEquals(setOf("key-0", "key-1", "key-2"), BackupExporter.notificationItemsFromArchive(prepared.root).map { it.notificationKey }.toSet())
            assertTrue(BackupExporter.notificationItemsFromArchive(prepared.root).any { it.title == "नमस्ते 1" && it.body == "body \"quoted\"" })
        } finally { file.delete() }
    }

    @Test
    fun restoreReconcilesVipForExistingAndImportedRowsWithoutReplacingDuplicates() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "restore-${UUID.randomUUID()}"
        val store = NotificationStore(context, "$name.db")
        val preferences = UserPreferences(context.getSharedPreferences(name, Context.MODE_PRIVATE))
        store.initialLoadComplete.first { it }
        val classification = ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.NORMAL, 0.8f)
        val existingId = store.upsertIncoming(
            IncomingNotification("existing", "com.example.chat", "Chat", "Current title", "body", "Mom", 1000L),
            classification, false, false
        )
        val otherId = store.upsertIncoming(
            IncomingNotification("other", "com.example.other", "Other", "Other", "body", null, 1100L),
            classification, true, false
        )
        preferences.setVip("com.example.current", null, true)
        val existing = store.get(existingId)!!
        val archivedDuplicate = existing.copy(title = "Outdated title")
        val archivedNew = existing.copy(notificationKey = "imported", title = "Imported", isVip = false)
        val currentRuleMatch = existing.copy(notificationKey = "current-rule", packageName = "com.example.current", isVip = false)
        val payload = BackupExporter.createEncryptedBackup(
            listOf(archivedDuplicate, archivedNew, currentRuleMatch),
            setOf("com.example.chat|Mom"),
            "correct horse battery staple"
        )
        val root = BackupExporter.decryptBackup(payload, "correct horse battery staple").getOrThrow()

        val result = restoreArchiveData(root, store, preferences)
        val rows = store.allItems().associateBy { it.notificationKey }
        assertEquals(2, result.notifications)
        assertEquals(1, result.vipRules)
        assertEquals("Current title", rows.getValue("existing").title)
        assertTrue(rows.getValue("existing").isVip)
        assertTrue(rows.getValue("imported").isVip)
        assertTrue(rows.getValue("current-rule").isVip)
        assertFalse(store.get(otherId)!!.isVip)

        val repeated = restoreArchiveData(root, store, preferences)
        assertEquals(0, repeated.notifications)
        assertEquals(0, repeated.vipRules)
    }
}
