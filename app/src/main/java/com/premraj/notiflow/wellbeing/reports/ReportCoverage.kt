package com.premraj.notiflow.wellbeing.reports

import com.premraj.notiflow.wellbeing.data.DailyStats
import java.time.LocalDate
import java.time.ZoneId

/** Validated full calendar records, not a guarantee that Android retained every event. */
object ReportCoverage {
    fun completeDays(window: ReportWindow, zone: ZoneId, rows: List<DailyStats>): Int =
        rows.groupBy { it.day }.count { (key, group) ->
            val day = runCatching { LocalDate.parse(key) }.getOrNull()
            val row = group.singleOrNull()
            if (day == null || row == null || day < window.start || day >= window.end) false
            else {
                val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
                val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                row.startMs == start && row.endMs == end && row.totalMs in 0..(end - start)
            }
        }
}
