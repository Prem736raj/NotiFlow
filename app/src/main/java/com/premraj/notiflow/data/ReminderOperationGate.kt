package com.premraj.notiflow.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Keeps a reminder's database change and its WorkManager change in one ordered operation. */
class ReminderOperationGate {
    private val mutex = Mutex()

    suspend fun <T> run(operation: suspend () -> T): T = mutex.withLock { operation() }

    /** Finish an accepted edit once it starts, even if its UI scope is cancelled. */
    suspend fun <T> runCommitted(operation: suspend () -> T): T =
        mutex.withLock { withContext(NonCancellable) { operation() } }
}
