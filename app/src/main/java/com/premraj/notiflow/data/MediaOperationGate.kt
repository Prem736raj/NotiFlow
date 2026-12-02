package com.premraj.notiflow.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

/** Serializes scans and deletions and lets opt-out wait for an active operation. */
internal class MediaOperationGate {
    private val mutex = Mutex()
    private val generation = AtomicLong()

    fun snapshot(): Long = generation.get()
    fun invalidate() { generation.incrementAndGet() }
    fun isCurrent(snapshot: Long): Boolean = generation.get() == snapshot

    suspend fun <T> run(operation: suspend () -> T): T = mutex.withLock { operation() }

    suspend fun awaitIdle() = mutex.withLock { }
}
