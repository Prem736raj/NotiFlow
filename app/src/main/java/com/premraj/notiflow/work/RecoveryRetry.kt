package com.premraj.notiflow.work

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Retry startup recovery without holding its lock between attempts. */
internal suspend fun retryRecovery(
    onFailure: (Exception) -> Unit,
    wait: suspend (Long) -> Unit = { delay(it) },
    operation: suspend () -> Unit
) {
    var delayMillis = 1_000L
    while (true) {
        try {
            operation()
            return
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            onFailure(error)
            wait(delayMillis)
            delayMillis = (delayMillis * 2).coerceAtMost(60_000L)
        }
    }
}
