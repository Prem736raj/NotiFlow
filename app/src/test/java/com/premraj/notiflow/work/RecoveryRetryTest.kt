package com.premraj.notiflow.work

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryRetryTest {
    @Test
    fun retriesFailuresWithBoundedBackoffUntilSuccess() = runBlocking {
        var attempts = 0
        val waits = mutableListOf<Long>()
        val errors = mutableListOf<Exception>()
        retryRecovery(onFailure = errors::add, wait = { waits.add(it) }) {
            attempts++
            if (attempts <= 8) throw IllegalStateException("unavailable")
        }
        assertEquals(9, attempts)
        assertEquals(8, errors.size)
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L), waits)
    }

    @Test
    fun cancellationIsNotRetried() = runBlocking {
        var reported = false
        var cancelled = false
        try {
            retryRecovery(onFailure = { reported = true }, wait = { error("must not wait") }) {
                throw CancellationException("stop")
            }
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertTrue(!reported)
    }
}
