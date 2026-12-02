package com.premraj.notiflow.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutomationActionInstrumentedTest {
    @Test fun delayedRuleActionsPreserveUserStateAndReminder() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-automation-${UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        val classification = ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.NORMAL, 0.8f)
        suspend fun add(key: String): Long = store.upsertIncoming(
            IncomingNotification(key, "example.chat", "Chat", key, null, null, 1000), classification, false, false
        )
        val later = add("later")
        val done = add("done")
        val pinned = add("pinned")
        val archived = add("archived")
        val reminderAt = System.currentTimeMillis() + 60_000
        store.setReminder(later, reminderAt)
        store.setState(done, NotificationState.DONE)

        assertFalse(store.applyAutomationActionsIfActive(later, pin = false, archive = true))
        assertFalse(store.applyAutomationActionsIfActive(later, pin = true, archive = false))
        assertFalse(store.applyAutomationActionsIfActive(done, pin = true, archive = false))
        assertEquals(NotificationState.LATER, store.get(later)!!.state)
        assertEquals(reminderAt, store.get(later)!!.remindAt)
        assertEquals(NotificationState.DONE, store.get(done)!!.state)
        assertTrue(store.applyAutomationActionsIfActive(pinned, pin = true, archive = false))
        assertTrue(store.get(pinned)!!.pinned)
        assertFalse(store.applyAutomationActionsIfActive(pinned, pin = true, archive = false))
        assertTrue(store.applyAutomationActionsIfActive(archived, pin = true, archive = true))
        assertEquals(NotificationState.ARCHIVED, store.get(archived)!!.state)
        assertFalse(store.get(archived)!!.pinned)
    }
}
