package com.premraj.notiflow.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

class HistoryClearedDuringRestoreException : IllegalStateException()

/** Serializes exclusion changes with processing that can save notification content. */
class CaptureExclusionGate(private val preferences: UserPreferences) {
    private val mutex = Mutex()
    private val historyGeneration = AtomicLong(0)
    private val historyStateLock = Any()
    private var historyClearInProgress = false

    /** Stamp events as they arrive, before they enter the listener's queue. */
    fun captureGeneration(): Long = historyGeneration.get()

    /** Invalidate queued events immediately when the user confirms deletion. */
    fun beginHistoryClear(): Boolean = synchronized(historyStateLock) {
        if (historyClearInProgress) return@synchronized false
        historyClearInProgress = true
        historyGeneration.incrementAndGet()
        true
    }

    /** Reject a restore initiated while a confirmed clear has not finished. */
    fun restoreGeneration(): Long = synchronized(historyStateLock) {
        if (historyClearInProgress) throw HistoryClearedDuringRestoreException()
        historyGeneration.get()
    }

    suspend fun processIfAllowed(packageName: String, generation: Long, process: suspend () -> Unit) {
        mutex.withLock {
            if (generation == historyGeneration.get() && packageName !in preferences.excludedPackages()) process()
        }
    }

    suspend fun setExcluded(packageName: String, excluded: Boolean) {
        mutex.withLock { preferences.setExcludedPackage(packageName, excluded) }
    }

    /** Wait for in-flight capture and prevent a new capture during deletion. */
    suspend fun clearHistory(clear: suspend () -> Unit) {
        try {
            mutex.withLock { clear() }
        } finally {
            synchronized(historyStateLock) { historyClearInProgress = false }
        }
    }

    /** Check after acquiring the same reminder gate used by history deletion. */
    suspend fun <T> restoreIfHistoryUnchanged(
        generation: Long,
        reminderGate: ReminderOperationGate,
        restore: suspend () -> T
    ): T = reminderGate.run {
        synchronized(historyStateLock) {
            if (historyClearInProgress || generation != historyGeneration.get()) {
                throw HistoryClearedDuringRestoreException()
            }
        }
        restore()
    }
}
