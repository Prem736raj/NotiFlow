package com.premraj.notiflow.service

/** Serializes manual and automatic requests using elapsed time, not the user-adjustable clock. */
internal class ListenerRebindGate(
    private val automaticCooldownMs: Long = 60_000L,
    private val manualCooldownMs: Long = 5_000L,
    private val maxAutomaticAttempts: Int = 3
) {
    private var lastAttempt: Long? = null
    private var automaticAttempts = 0

    @Synchronized
    fun tryAutomatic(now: Long): Boolean {
        if (automaticAttempts >= maxAutomaticAttempts || inCooldown(now, automaticCooldownMs)) return false
        lastAttempt = now
        automaticAttempts++
        return true
    }

    @Synchronized
    fun tryManual(now: Long): Boolean {
        if (inCooldown(now, manualCooldownMs)) return false
        lastAttempt = now
        automaticAttempts = 0
        return true
    }

    @Synchronized
    fun onConnected() { automaticAttempts = 0 }

    private fun inCooldown(now: Long, cooldown: Long): Boolean =
        lastAttempt?.let { now - it < cooldown } ?: false
}
