package com.premraj.notiflow.wellbeing.shortvideo

data class ModeCheckpoint(val sequence: Long, val pkg: String, val mode: String,
    val startMs: Long, val endMs: Long)

/** Only confirmed consecutive observations contribute time. No downtime is backfilled. */
class VideoModeClock {
    private var pkg: String? = null
    private var mode = VideoMode.UNKNOWN
    private var lastTick = 0L
    private var lastWall = 0L
    private var startWall = 0L
    private var startTick = 0L
    private var sequence = 0L
    fun close() { pkg = null; mode = VideoMode.UNKNOWN }
    fun sample(app: String, observed: VideoMode, elapsed: Long, wall: Long): ModeCheckpoint? {
        if (observed != VideoMode.SHORT && observed != VideoMode.NORMAL) { close(); return null }
        val delta = elapsed - lastTick
        val continuous = pkg == app && mode == observed && delta in 1..1500 &&
            kotlin.math.abs((wall - lastWall) - delta) <= 250
        if (!continuous) { sequence++; startWall = wall; startTick = elapsed }
        pkg = app; mode = observed; lastTick = elapsed; lastWall = wall
        return if (continuous) ModeCheckpoint(sequence, app, observed.name, startWall,
            startWall + elapsed - startTick) else null
    }
}
