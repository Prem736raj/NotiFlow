package com.premraj.notiflow.work

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderRecoveryCoordinatorTest {
    @Test
    fun requestsDuringRecoveryAreCoalescedButNotLost() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val firstStarted = CompletableDeferred<Unit>()
            val finishFirst = CompletableDeferred<Unit>()
            val secondStarted = CompletableDeferred<Unit>()
            val finishSecond = CompletableDeferred<Unit>()
            var calls = 0
            val coordinator = ReminderRecoveryCoordinator(scope, onFailure = { throw it }) {
                calls++
                if (calls == 1) { firstStarted.complete(Unit); finishFirst.await() }
                if (calls == 2) { secondStarted.complete(Unit); finishSecond.await() }
            }
            coordinator.request()
            withTimeout(1_000) { firstStarted.await() }
            repeat(10) { coordinator.request(afterFailure = true) }
            finishFirst.complete(Unit)
            withTimeout(1_000) { secondStarted.await() }
            assertTrue(coordinator.retrying.value)
            finishSecond.complete(Unit)
            withTimeout(1_000) { coordinator.retrying.first { !it } }
            assertEquals(2, calls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun failureIsVisibleUntilRecoverySucceeds() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val waiting = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            var calls = 0
            val coordinator = ReminderRecoveryCoordinator(scope, onFailure = {}, wait = {
                waiting.complete(Unit)
                resume.await()
            }) {
                calls++
                if (calls == 1) throw IllegalStateException("unavailable")
            }
            coordinator.request()
            withTimeout(1_000) { waiting.await() }
            assertTrue(coordinator.retrying.value)
            resume.complete(Unit)
            withTimeout(1_000) { coordinator.retrying.first { !it } }
            assertEquals(2, calls)
        } finally {
            scope.cancel()
        }
    }
}
