package com.premraj.notiflow.wellbeing.capture

enum class CaptureIssue { NONE, START, STORAGE, QUEUE }
enum class CaptureHealth { OFF, PERMISSION, INTERRUPTED, OBSERVING, ERROR }
data class CapturePreferences(val requested: Boolean = false, val heartbeat: Long = 0,
    val issue: CaptureIssue = CaptureIssue.NONE, val refreshedAt: Long = 0, val restarted: Boolean = false)

/** Observation is opt-in. Restarts never manufacture screen-on/unlock events. */
object CapturePolicy {
    fun mayObserve(consent: Boolean, access: Boolean, requested: Boolean) = consent && access && requested
    fun health(consent: Boolean, access: Boolean, prefs: CapturePreferences, running: Boolean, now: Long): CaptureHealth = when {
        !consent || !access -> CaptureHealth.PERMISSION
        !prefs.requested -> CaptureHealth.OFF
        prefs.issue != CaptureIssue.NONE -> CaptureHealth.ERROR
        !running || prefs.heartbeat <= 0 || now - prefs.heartbeat !in 0..90_000L -> CaptureHealth.INTERRUPTED
        else -> CaptureHealth.OBSERVING
    }
}
