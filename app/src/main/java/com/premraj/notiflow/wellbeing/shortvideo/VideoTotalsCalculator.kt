package com.premraj.notiflow.wellbeing.shortvideo

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

object VideoTotalsCalculator {
    fun calculate(events: List<ShortVideoEvent>, sessions: List<VideoModeSession>,
        date: LocalDate, zone: ZoneId): List<VideoTotals> {
        fun start(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val today = start(date)
        val tomorrow = start(date.plusDays(1))
        val week = start(date.with(DayOfWeek.MONDAY))
        val month = start(date.withDayOfMonth(1))
        return VideoDetectors.all.map { detector ->
            val own = events.filter { it.packageName == detector.packageName && it.timestamp < tomorrow }
            fun shorts(from: Long) = own.count { it.kind == "SHORT" && it.timestamp >= from }
            fun duration(mode: String) = sessions.filter { it.packageName == detector.packageName && it.mode == mode }
                .sumOf { (minOf(tomorrow, it.endMs) - maxOf(today, it.startMs)).coerceAtLeast(0) }
            VideoTotals(detector.packageName, shorts(today), shorts(week), shorts(month),
                own.count { it.kind == "LONG" && it.timestamp >= today }, duration("SHORT"), duration("NORMAL"),
                own.any { it.detectorVersion < 2 && it.timestamp >= minOf(week, month) })
        }
    }
}
