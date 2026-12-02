package com.premraj.notiflow.wellbeing.shortvideo

/** Two stable service samples are required; an index change restarts settling as well. */
class VideoObservationGate {
    private var candidate: Triple<String, VideoSurface, Int?>? = null
    private var since = 0L
    fun reset() { candidate = null }
    fun settled(pkg: String, surface: VideoSurface, index: Int?, now: Long): Boolean {
        val next = Triple(pkg, surface, index)
        if (candidate != next) { candidate = next; since = now }
        return now - since >= 450
    }
}
