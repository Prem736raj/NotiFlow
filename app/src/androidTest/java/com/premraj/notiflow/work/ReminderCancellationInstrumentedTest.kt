package com.premraj.notiflow.work

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.premraj.notiflow.data.UserPreferences
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReminderCancellationInstrumentedTest {
    @Test fun selectedCancellationCompletesAndPreservesOtherWork() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scheduler = WorkScheduler(context, UserPreferences(context))
        val manager = WorkManager.getInstance(context)
        // Unique IDs avoid interacting with the app's ordinary small SQLite IDs.
        val base = (UUID.randomUUID().mostSignificantBits and 0x1fffffffffffffffL) + 0x2000000000000000L
        val ids = listOf(base, base + 1, base + 2)
        val at = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(2)
        try {
            ids.forEach { scheduler.scheduleReminder(it, at) }
            scheduler.cancelRemindersAndWait(ids.take(2))
            ids.take(2).forEach { id ->
                val work = manager.getWorkInfosForUniqueWork("notiflow-reminder-$id").get(10, TimeUnit.SECONDS)
                assertTrue(work.isNotEmpty())
                assertTrue(work.all { it.state == WorkInfo.State.CANCELLED })
            }
            val other = manager.getWorkInfosForUniqueWork("notiflow-reminder-${ids[2]}").get(10, TimeUnit.SECONDS)
            assertEquals(1, other.count { !it.state.isFinished })
        } finally {
            scheduler.cancelRemindersAndWait(ids)
        }
    }
}
