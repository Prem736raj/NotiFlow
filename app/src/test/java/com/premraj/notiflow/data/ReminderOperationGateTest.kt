package com.premraj.notiflow.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ReminderOperationGateTest {
    @Test
    fun startedEditFinishesSchedulingButCancelledWaitingEditDoesNotRun() = runBlocking {
        val gate = ReminderOperationGate()
        var storedTime: Long? = null
        var scheduledTime: Long? = null
        val stored = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val edit = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.runCommitted {
                storedTime = 200L
                stored.complete(Unit)
                finish.await()
                scheduledTime = storedTime
            }
        }
        stored.await()
        edit.cancel()
        finish.complete(Unit)
        edit.join()
        assertEquals(200L, storedTime)
        assertEquals(storedTime, scheduledTime)

        val locked = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val owner = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.run { locked.complete(Unit); release.await() }
        }
        locked.await()
        var waitingEditRan = false
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.runCommitted { waitingEditRan = true }
        }
        waiting.cancelAndJoin()
        release.complete(Unit)
        owner.join()
        assertFalse(waitingEditRan)
    }

    @Test
    fun recoveryCannotReplaceANewerReminderOrRecreateItAfterDeletion() = runBlocking {
        val gate = ReminderOperationGate()
        var savedTime: Long? = 100L
        var scheduledTime: Long? = null
        val snapshotReady = CompletableDeferred<Unit>()
        val finishRecovery = CompletableDeferred<Unit>()

        val recovery = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.run {
                val snapshot = savedTime
                snapshotReady.complete(Unit)
                finishRecovery.await()
                scheduledTime = snapshot
            }
        }
        snapshotReady.await()
        val edit = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.run { savedTime = 200L; scheduledTime = 200L }
        }
        finishRecovery.complete(Unit)
        recovery.join()
        edit.join()
        assertEquals(200L, savedTime)
        assertEquals(200L, scheduledTime)

        gate.run { savedTime = null; scheduledTime = null }
        gate.run { scheduledTime = savedTime }
        assertEquals(null, scheduledTime)
    }
}
