package com.premraj.notiflow.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VipOperationGateTest {
    @Test
    fun ruleChangeWaitsForCaptureAndReconcilesItsRow() = runBlocking {
        val gate = VipOperationGate()
        var vipRule = false
        var savedVip = false
        val snapshotTaken = CompletableDeferred<Unit>()
        val finishCapture = CompletableDeferred<Unit>()
        val capture = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.run {
                val snapshot = vipRule
                snapshotTaken.complete(Unit)
                finishCapture.await()
                savedVip = snapshot
            }
        }
        snapshotTaken.await()
        val edit = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.runCommitted { vipRule = true; savedVip = vipRule }
        }
        finishCapture.complete(Unit)
        capture.join()
        edit.join()
        assertTrue(vipRule)
        assertTrue(savedVip)
        gate.run { savedVip = vipRule }
        assertEquals(vipRule, savedVip)
    }

    @Test
    fun cancellationCannotInterruptAnAlreadyStartedRuleReconciliation() = runBlocking {
        val gate = VipOperationGate()
        var rule = false
        var reconciled = false
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val edit = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.runCommitted {
                rule = true
                started.complete(Unit)
                finish.await()
                reconciled = rule
            }
        }
        started.await()
        edit.cancel()
        assertFalse(reconciled)
        finish.complete(Unit)
        edit.join()
        assertTrue(reconciled)

        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val owner = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.run { held.complete(Unit); release.await() }
        }
        held.await()
        var waitingEditRan = false
        val waitingEdit = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.runCommitted { waitingEditRan = true }
        }
        waitingEdit.cancelAndJoin()
        release.complete(Unit)
        owner.join()
        assertFalse(waitingEditRan)
    }
}
