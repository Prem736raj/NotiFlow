package com.premraj.notiflow.work

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Coalesces recovery requests, including requests received during an attempt. */
internal class ReminderRecoveryCoordinator(
    scope: CoroutineScope,
    private val onFailure: (Exception) -> Unit,
    private val wait: suspend (Long) -> Unit = { delay(it) },
    private val recover: suspend () -> Unit
) {
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val lock = Any()
    private var generation = 0L
    private val _retrying = MutableStateFlow(false)
    val retrying = _retrying.asStateFlow()

    init {
        scope.launch {
            for (request in requests) {
                val attemptGeneration = synchronized(lock) { generation }
                retryRecovery(onFailure = { error ->
                    _retrying.value = true
                    onFailure(error)
                }, wait = wait, operation = recover)
                synchronized(lock) {
                    if (generation == attemptGeneration) _retrying.value = false
                }
            }
        }
    }

    fun request(afterFailure: Boolean = false) {
        synchronized(lock) {
            generation++
            if (afterFailure) _retrying.value = true
            requests.trySend(Unit)
        }
    }
}
