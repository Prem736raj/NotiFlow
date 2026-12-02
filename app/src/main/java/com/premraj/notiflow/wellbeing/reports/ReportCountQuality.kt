package com.premraj.notiflow.wellbeing.reports

import com.premraj.notiflow.wellbeing.shortvideo.ShortVideoEvent

/** Semantics v2 matches the corrected counter. Keep older events; never guess repairs. */
object ReportCountQuality {
    const val COUNT_VERSION = 2
    fun summarize(events: List<ShortVideoEvent>, start: Long, end: Long, supported: List<String>): List<ReportVideo> {
        val own = events.filter { it.kind == "SHORT" && it.timestamp >= start && it.timestamp < end }.groupBy { it.packageName }
        return (supported + own.keys).distinct().map { pkg ->
            val rows = own[pkg].orEmpty()
            ReportVideo(pkg, rows.size, rows.count { it.detectorVersion < COUNT_VERSION }, rows.count { it.detectorVersion > COUNT_VERSION })
        }
    }
}
