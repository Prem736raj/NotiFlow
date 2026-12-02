package com.premraj.notiflow.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SelectedDeletionInstrumentedTest {
    @Test fun failedBulkDeletionRollsBackExpensesAndPreservesUnselectedItems() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "selected-delete-${UUID.randomUUID()}.db"
        val store = NotificationStore(context, name)
        store.initialLoadComplete.first { it }
        val classification = ClassificationResult(NotificationCategory.PAYMENT, NotificationPriority.NORMAL, 0.8f)
        suspend fun add(key: String, amount: Int) = store.upsertIncoming(
            IncomingNotification(key, "example.bank", "Bank", "Payment", "Rs $amount.00 debited from A/C XX1234 via UPI", null, 1000),
            classification, false, true
        )
        val first = add("first", 100)
        val second = add("second", 200)
        val untouched = add("untouched", 300)
        val db = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        try {
            assertEquals(3, store.expenseCount())
            db.execSQL("CREATE TRIGGER reject_selected_delete BEFORE DELETE ON notifications WHEN OLD.id = $second BEGIN SELECT RAISE(ABORT, 'simulated deletion failure'); END")
            assertTrue(runCatching { store.bulkDelete(listOf(first, second)) }.isFailure)
            assertEquals(setOf(first, second, untouched), store.allItems().map { it.id }.toSet())
            assertEquals(3, store.expenseCount())
            db.execSQL("DROP TRIGGER reject_selected_delete")
            store.bulkDelete(listOf(first, second))
            assertEquals(listOf(untouched), store.allItems().map { it.id })
            assertEquals(1, store.expenseCount())
            assertEquals(300.0, store.allItems().single().expenseTransaction!!.amount, 0.0)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
    @Test fun ignoredDeletesRollBackSingleBulkAndClearWithoutLosingLinkedExpenses() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "ignored-delete-${UUID.randomUUID()}.db"
        val store = NotificationStore(context, name)
        store.initialLoadComplete.first { it }
        val classification = ClassificationResult(NotificationCategory.PAYMENT, NotificationPriority.NORMAL, 0.8f)
        suspend fun add(key: String) = store.upsertIncoming(
            IncomingNotification(key, "example.bank", "Bank", "Payment", "Rs 100.00 debited from A/C XX1234 via UPI", null, 1000),
            classification, false, true
        )
        val first = add("first")
        val second = add("second")
        val db = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        try {
            db.execSQL("CREATE TRIGGER ignore_notification_delete BEFORE DELETE ON notifications WHEN OLD.id = $second BEGIN SELECT RAISE(IGNORE); END")
            assertTrue(runCatching { store.delete(second) }.isFailure)
            assertTrue(runCatching { store.bulkDelete(listOf(first, second)) }.isFailure)
            assertTrue(runCatching { store.clearAll() }.isFailure)
            assertEquals(setOf(first, second), store.allItems().map { it.id }.toSet())
            assertEquals(2, store.expenseCount())
            db.execSQL("DROP TRIGGER ignore_notification_delete")
            db.execSQL("CREATE TRIGGER ignore_expense_delete BEFORE DELETE ON expense_transactions WHEN OLD.notification_id = $second BEGIN SELECT RAISE(IGNORE); END")
            assertTrue(runCatching { store.delete(second) }.isFailure)
            assertTrue(runCatching { store.bulkDelete(listOf(first, second)) }.isFailure)
            assertTrue(runCatching { store.clearAll() }.isFailure)
            assertEquals(setOf(first, second), store.allItems().map { it.id }.toSet())
            assertEquals(2, store.expenseCount())
            db.execSQL("DROP TRIGGER ignore_expense_delete")
            store.delete(-1) // Missing entries are a valid no-op.
            store.clearAll()
            assertTrue(store.allItems().isEmpty())
            assertEquals(0, store.expenseCount())
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun ignoredBulkUpdatesRollbackAndLeaveUnselectedItemsUntouched() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "ignored-bulk-update-${UUID.randomUUID()}.db"
        val store = NotificationStore(context, name)
        store.initialLoadComplete.first { it }
        val classification = ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.NORMAL, 0.8f)
        suspend fun add(key: String) = store.upsertIncoming(
            IncomingNotification(key, "example.chat", "Chat", key, null, null, 1000), classification, false, false
        )
        val first = add("first")
        val second = add("second")
        val untouched = add("untouched")
        val db = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        try {
            db.execSQL("CREATE TRIGGER ignore_bulk_update BEFORE UPDATE ON notifications WHEN OLD.id = $second BEGIN SELECT RAISE(IGNORE); END")
            assertTrue(runCatching { store.bulkSetState(listOf(first, second), NotificationState.DONE) }.isFailure)
            assertTrue(runCatching { store.bulkSetReminder(listOf(first, second), 5000) }.isFailure)
            assertTrue(store.allItems().all { it.state == NotificationState.ACTIVE && it.remindAt == null })
            db.execSQL("DROP TRIGGER ignore_bulk_update")
            store.bulkSetReminder(listOf(first, second), 5000)
            assertEquals(NotificationState.LATER, store.get(first)!!.state)
            assertEquals(5000L, store.get(second)!!.remindAt)
            assertEquals(NotificationState.ACTIVE, store.get(untouched)!!.state)
            store.bulkSetState(listOf(first, second), NotificationState.DONE)
            assertEquals(NotificationState.DONE, store.get(first)!!.state)
            assertEquals(null, store.get(first)!!.remindAt)
            assertEquals(NotificationState.ACTIVE, store.get(untouched)!!.state)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

}
