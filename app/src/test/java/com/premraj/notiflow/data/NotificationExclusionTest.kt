package com.premraj.notiflow.data

import com.premraj.notiflow.testutil.FakeSharedPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationExclusionTest {
    @Test
    fun overlappingClearIsRejectedWithoutEndingTheFirstClear() = runBlocking {
        val gate = CaptureExclusionGate(UserPreferences(FakeSharedPreferences()))
        assertTrue(gate.beginHistoryClear())
        val generation = gate.captureGeneration()
        assertFalse(gate.beginHistoryClear())
        assertEquals(generation, gate.captureGeneration())
        assertTrue(runCatching { gate.restoreGeneration() }.exceptionOrNull() is HistoryClearedDuringRestoreException)
        gate.clearHistory { }
        assertEquals(generation, gate.restoreGeneration())
        assertTrue(gate.beginHistoryClear())
        gate.clearHistory { }
    }

    @Test
    fun restoreStartedDuringClearIsRejectedEvenBeforeClearGetsReminderLock() = runBlocking {
        val gate = CaptureExclusionGate(UserPreferences(FakeSharedPreferences()))
        val reminderGate = ReminderOperationGate()
        val release = CompletableDeferred<Unit>()
        val holder = launch(start = CoroutineStart.UNDISPATCHED) { reminderGate.run { release.await() } }
        gate.beginHistoryClear()
        val clear = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.clearHistory { reminderGate.run { } }
        }
        assertTrue(runCatching { gate.restoreGeneration() }.exceptionOrNull() is HistoryClearedDuringRestoreException)
        release.complete(Unit)
        holder.join()
        clear.join()
        val generation = gate.restoreGeneration()
        var restored = false
        gate.restoreIfHistoryUnchanged(generation, reminderGate) { restored = true }
        assertTrue(restored)
    }

    @Test
    fun cancelledClearReleasesRestoreBarrier() = runBlocking {
        val gate = CaptureExclusionGate(UserPreferences(FakeSharedPreferences()))
        val finishCapture = CompletableDeferred<Unit>()
        val capture = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.processIfAllowed("com.example.app", gate.captureGeneration()) { finishCapture.await() }
        }
        gate.beginHistoryClear()
        val clear = launch(start = CoroutineStart.UNDISPATCHED) { gate.clearHistory { } }
        assertTrue(runCatching { gate.restoreGeneration() }.exceptionOrNull() is HistoryClearedDuringRestoreException)
        clear.cancelAndJoin()
        gate.restoreGeneration()
        finishCapture.complete(Unit)
        capture.join()
    }

    @Test
    fun deleteConfirmationRejectsRestoreAlreadyWaitingForReminderGate() = runBlocking {
        val captureGate = CaptureExclusionGate(UserPreferences(FakeSharedPreferences()))
        val reminderGate = ReminderOperationGate()
        val release = CompletableDeferred<Unit>()
        val holder = launch(start = CoroutineStart.UNDISPATCHED) { reminderGate.run { release.await() } }
        val generation = captureGate.captureGeneration()
        var imported = false
        val restore = async(start = CoroutineStart.UNDISPATCHED) {
            runCatching { captureGate.restoreIfHistoryUnchanged(generation, reminderGate) { imported = true } }
        }
        captureGate.beginHistoryClear()
        val clear = launch(start = CoroutineStart.UNDISPATCHED) {
            captureGate.clearHistory { reminderGate.run { imported = false } }
        }
        release.complete(Unit)
        holder.join()
        assertTrue(restore.await().exceptionOrNull() is HistoryClearedDuringRestoreException)
        clear.join()
        assertFalse(imported)
        captureGate.restoreIfHistoryUnchanged(captureGate.captureGeneration(), reminderGate) { imported = true }
        assertTrue(imported)
    }

    @Test
    fun deletionWaitsForActiveRestoreAndClearsItsImportedRows() = runBlocking {
        val captureGate = CaptureExclusionGate(UserPreferences(FakeSharedPreferences()))
        val reminderGate = ReminderOperationGate()
        val release = CompletableDeferred<Unit>()
        val rows = mutableListOf("existing")
        val restore = launch(start = CoroutineStart.UNDISPATCHED) {
            captureGate.restoreIfHistoryUnchanged(captureGate.captureGeneration(), reminderGate) {
                release.await()
                rows += "imported"
            }
        }
        captureGate.beginHistoryClear()
        val clear = launch(start = CoroutineStart.UNDISPATCHED) {
            captureGate.clearHistory { reminderGate.run { rows.clear() } }
        }
        assertFalse(clear.isCompleted)
        release.complete(Unit)
        restore.join()
        clear.join()
        assertTrue(rows.isEmpty())
    }

    @Test
    fun exclusionsPersistAcrossPreferenceInstancesAndCanBeReversedIndividually() {
        val storage = FakeSharedPreferences()
        val preferences = UserPreferences(storage)
        preferences.setExcludedPackage("com.example.private", true)
        preferences.setExcludedPackage("com.example.other", true)

        val reopened = UserPreferences(storage)
        assertEquals(setOf("com.example.private", "com.example.other"), reopened.excludedPackages())
        reopened.setExcludedPackage("com.example.private", false)
        assertEquals(setOf("com.example.other"), preferences.excludedPackages())
    }

    @Test
    fun exclusionWaitsForInFlightCaptureAndRejectsQueuedPosts() = runBlocking {
        val preferences = UserPreferences(FakeSharedPreferences())
        val gate = CaptureExclusionGate(preferences)
        val started = CompletableDeferred<Unit>()
        val finishCapture = CompletableDeferred<Unit>()
        val saved = mutableListOf<String>()
        val generation = gate.captureGeneration()

        val inFlight = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.processIfAllowed("com.example.private", generation) {
                started.complete(Unit)
                finishCapture.await()
                saved += "in-flight"
            }
        }
        started.await()
        val exclusion = async(start = CoroutineStart.UNDISPATCHED) {
            gate.setExcluded("com.example.private", true)
        }
        val queued = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.processIfAllowed("com.example.private", generation) { saved += "queued" }
        }

        assertFalse(exclusion.isCompleted)
        finishCapture.complete(Unit)
        inFlight.join()
        exclusion.await()
        queued.join()

        assertTrue("com.example.private" in preferences.excludedPackages())
        assertEquals(listOf("in-flight"), saved)
        gate.processIfAllowed("com.example.other", generation) { saved += "other" }
        gate.setExcluded("com.example.private", false)
        gate.processIfAllowed("com.example.private", generation) { saved += "allowed again" }
        assertEquals(listOf("in-flight", "other", "allowed again"), saved)
    }

    @Test
    fun clearingHistoryDiscardsOlderQueuedEventsAndAllowsNewEvents() = runBlocking {
        val gate = CaptureExclusionGate(UserPreferences(FakeSharedPreferences()))
        val oldGeneration = gate.captureGeneration()
        val finishCapture = CompletableDeferred<Unit>()
        val saved = mutableListOf<String>()
        val inFlight = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.processIfAllowed("com.example.app", oldGeneration) {
                finishCapture.await()
                saved += "in-flight"
            }
        }
        val queued = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.processIfAllowed("com.example.app", oldGeneration) { saved += "old queued" }
        }
        gate.beginHistoryClear()
        val clearing = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.clearHistory { saved.clear() }
        }
        val newGeneration = gate.captureGeneration()
        val afterClear = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.processIfAllowed("com.example.app", newGeneration) { saved += "new" }
        }
        finishCapture.complete(Unit)
        inFlight.join()
        queued.join()
        clearing.join()
        afterClear.join()
        assertEquals(listOf("new"), saved)
        // A callback delayed before queueing is also rejected after the clear.
        gate.processIfAllowed("com.example.app", oldGeneration) { saved += "delayed old" }
        assertEquals(listOf("new"), saved)
    }
}
