package com.premraj.notiflow.wellbeing.reduction

import com.premraj.notiflow.wellbeing.shortvideo.*

/** No identities or content: only persisted mode intervals and accepted v2 impressions. */
object ReductionEvidence {
    fun healthy(enabled: Boolean, connected: Boolean, storageError: String?): Boolean =
        enabled && connected && storageError == null

    fun inShort(pkg: String, active: ActiveVideoSurface?, now: Long, healthy: Boolean): Boolean =
        healthy && VideoDetectors.all.any { it.packageName == pkg } && active?.pkg == pkg &&
            active.mode == VideoMode.SHORT && now - active.sampledAt in 0..2000

    fun shortCount(events: List<ShortVideoEvent>, pkg: String, start: Long, now: Long): Int =
        events.count { it.packageName == pkg && it.kind == "SHORT" && it.detectorVersion == 2 && it.timestamp in start..now }

    fun doomCount(events: List<ShortVideoEvent>, pkg: String, active: ActiveVideoSurface?,
        session: VideoModeSession?, now: Long, interruptedAt: Long, healthy: Boolean): Int {
        if (!inShort(pkg, active, now, healthy) || session == null || active?.sessionId != session.id ||
            session.packageName != pkg || session.mode != "SHORT" || session.endMs <= session.startMs ||
            now - session.endMs !in 0..2000) return 0
        // A newer run can commit while a caller is reading the previous live snapshot.
        // Never include impressions beyond this exact persisted checkpoint.
        return shortCount(events, pkg, maxOf(session.startMs, now - 600_000, interruptedAt), minOf(now, session.endMs))
    }

    /** Rollbacks suppress repeat alerts until the recorded wall time is reached again. */
    fun mayAlert(last: Long?, now: Long): Boolean = last == null || now - last >= 600_000
}
