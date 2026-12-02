package com.premraj.notiflow.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Orders rule changes and their inbox reconciliation with incoming notification writes. */
class VipOperationGate {
    private val mutex = Mutex()

    suspend fun <T> run(operation: suspend () -> T): T = mutex.withLock { operation() }

    /** Once a rule change begins, finish reconciling its persisted inbox flags. */
    suspend fun <T> runCommitted(operation: suspend () -> T): T =
        mutex.withLock { withContext(NonCancellable) { operation() } }
}
