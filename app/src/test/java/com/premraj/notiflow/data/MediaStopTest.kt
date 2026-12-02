package com.premraj.notiflow.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaStopTest {
    @Test
    fun oldScanGenerationStaysInvalidAfterReenable() {
        val gate = MediaOperationGate()
        val old = gate.snapshot()
        assertTrue(gate.isCurrent(old))
        gate.invalidate()
        val reenabled = gate.snapshot()
        assertFalse(gate.isCurrent(old))
        assertTrue(gate.isCurrent(reenabled))
    }

    @Test
    fun stopWaitsForAnActiveOperationAndQueuedWorkCanObserveOptOut() = runBlocking {
        val gate = MediaOperationGate()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var enabled = true
        val oldGeneration = gate.snapshot()
        var savedAfterDisable = false
        val running = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.run { started.complete(Unit); release.await() }
        }
        started.await()
        val queued = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.run { if (enabled && gate.isCurrent(oldGeneration)) savedAfterDisable = true }
        }
        gate.invalidate()
        enabled = false
        val stopped = async(start = CoroutineStart.UNDISPATCHED) { gate.awaitIdle() }
        assertFalse(stopped.isCompleted)
        // A new opt-in must not revive the request queued before opt-out.
        enabled = true
        release.complete(Unit)
        running.join()
        queued.join()
        stopped.await()
        assertFalse(savedAfterDisable)
    }

    @Test
    fun optOutDuringBlockingReadDoesNotWriteThatChunk() {
        var enabled = true
        val input = object : ByteArrayInputStream(ByteArray(100_000) { 7 }) {
            var reads = 0
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val count = super.read(buffer, offset, length)
                if (++reads == 2) enabled = false
                return count
            }
        }
        val output = ByteArrayOutputStream()
        val result = copyMediaStream(input, output, MessageDigest.getInstance("SHA-256"), 200_000) { enabled }
        assertTrue(result.stopped)
        assertFalse(result.overLimit)
        assertEquals(65_536L, result.bytes)
        assertEquals(65_536, output.size())
    }

    @Test
    fun copyStillHonorsSizeLimitAndCopiesWhenEnabled() {
        val limited = ByteArrayOutputStream()
        val over = copyMediaStream(ByteArrayInputStream(ByteArray(8)), limited, MessageDigest.getInstance("SHA-256"), 7) { true }
        assertTrue(over.overLimit)
        assertEquals(0, limited.size())
        val output = ByteArrayOutputStream()
        val completed = copyMediaStream(ByteArrayInputStream(byteArrayOf(1, 2, 3)), output, MessageDigest.getInstance("SHA-256"), 3) { true }
        assertFalse(completed.stopped)
        assertFalse(completed.overLimit)
        assertEquals(3L, completed.bytes)
        assertEquals(listOf<Byte>(1, 2, 3), output.toByteArray().toList())
    }
}
