package com.premraj.notiflow.util

import kotlinx.coroutines.CancellationException

/** Recover scheduling even if restore fails after committing notification rows. */
internal suspend fun <T> restoreWithReminderRecovery(
    restore: suspend () -> T,
    reconcile: suspend () -> Unit,
    requestRecovery: () -> Unit
): Pair<T, Boolean> {
    val result = try {
        restore()
    } catch (error: Exception) {
        requestRecovery()
        throw error
    }
    val retryRequested = try {
        reconcile()
        false
    } catch (cancelled: CancellationException) {
        requestRecovery()
        throw cancelled
    } catch (_: Exception) {
        requestRecovery()
        true
    }
    return result to retryRequested
}
