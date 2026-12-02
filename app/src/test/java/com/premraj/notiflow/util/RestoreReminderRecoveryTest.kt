package com.premraj.notiflow.util

import com.premraj.notiflow.data.ReminderOperationGate
import com.premraj.notiflow.work.ReminderRecoveryCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreReminderRecoveryTest {
    @Test
    fun partialRestoreFailureRequestsRecoveryAfterReleasingReminderGate() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val gate = ReminderOperationGate()
            val recovered = CompletableDeferred<Boolean>()
            var importedReminder = false
            val coordinator = ReminderRecoveryCoordinator(scope, onFailure = { throw it }) {
                gate.run { recovered.complete(importedReminder) }
            }
            val original = IllegalStateException("preferences unavailable")
            val failure = runCatching {
                gate.run {
                    restoreWithReminderRecovery(
                        restore = { importedReminder = true; throw original },
                        reconcile = { error("must not reconcile an incomplete restore inline") },
                        requestRecovery = { coordinator.request(afterFailure = true) }
                    )
                }
            }.exceptionOrNull()
            assertSame(original, failure)
            assertTrue(withTimeout(1_000) { recovered.await() })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun schedulingFailureRequestsRetryWithoutLosingRestoreResult() = runBlocking {
        var requests = 0
        val result = restoreWithReminderRecovery(
            restore = { 3 },
            reconcile = { throw IllegalStateException("scheduler unavailable") },
            requestRecovery = { requests++ }
        )
        assertEquals(3 to true, result)
        assertEquals(1, requests)
    }

    @Test
    fun cancellationRequestsRecoveryAndPropagates() = runBlocking {
        var requests = 0
        val cancelled = CancellationException("cancelled")
        val result = runCatching {
            restoreWithReminderRecovery(
                restore = { 3 },
                reconcile = { throw cancelled },
                requestRecovery = { requests++ }
            )
        }
        assertSame(cancelled, result.exceptionOrNull())
        assertEquals(1, requests)
    }

    @Test
    fun successfulRestoreDoesNotRequestRetry() = runBlocking {
        var requested = false
        val result = restoreWithReminderRecovery(
            restore = { 3 },
            reconcile = {},
            requestRecovery = { requested = true }
        )
        assertEquals(3 to false, result)
        assertFalse(requested)
    }
}
