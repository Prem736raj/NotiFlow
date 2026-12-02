package com.premraj.notiflow.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class ListenerRebindGateTest {
    @Test fun manualAndAutomaticRequestsShareCooldown() {
        val gate = ListenerRebindGate()
        assertTrue(gate.tryAutomatic(0))
        assertFalse(gate.tryManual(4_999))
        assertTrue(gate.tryManual(5_000))
        assertFalse(gate.tryAutomatic(64_999))
        assertTrue(gate.tryAutomatic(65_000))
    }

    @Test fun automaticAttemptsAreBoundedAndConnectionResetsLimit() {
        val gate = ListenerRebindGate()
        assertTrue(gate.tryAutomatic(0))
        assertTrue(gate.tryAutomatic(60_000))
        assertTrue(gate.tryAutomatic(120_000))
        assertFalse(gate.tryAutomatic(180_000))
        gate.onConnected()
        assertTrue(gate.tryAutomatic(180_000))
    }

    @Test fun concurrentRequestsCannotBothPassCooldown() {
        val gate = ListenerRebindGate()
        val ready = CountDownLatch(20)
        val start = CountDownLatch(1)
        val passed = AtomicInteger()
        val threads = List(20) {
            Thread {
                ready.countDown()
                start.await()
                if (gate.tryManual(1_000)) passed.incrementAndGet()
            }.apply { start() }
        }
        ready.await()
        start.countDown()
        threads.forEach { it.join() }
        assertEquals(1, passed.get())
    }
}
