package com.premraj.notiflow.wellbeing.reports

import com.premraj.notiflow.wellbeing.domain.UsageSlice
import com.premraj.notiflow.wellbeing.domain.LocalHourBoundary
import java.time.*
import kotlin.math.roundToInt

enum class ReportPeriod { DAILY, WEEKLY, MONTHLY }
enum class ReportTip { APP_LIMIT, PURPOSE, WIND_DOWN, KEEP_EVENING, SHORT_CAP, SESSION_BREAK, SMALL_GOAL }
object ReportTips {
    fun select(apps: List<ReportApp>, nightMs: Long, shortCount: Int, longestMs: Long): List<ReportTip> = listOf(
        if (apps.any { !it.productive }) ReportTip.APP_LIMIT else ReportTip.PURPOSE,
        if (nightMs > 0) ReportTip.WIND_DOWN else ReportTip.KEEP_EVENING,
        if (shortCount >= 30) ReportTip.SHORT_CAP else if (longestMs >= 30 * 60_000) ReportTip.SESSION_BREAK else ReportTip.SMALL_GOAL)
}
data class ReportWindow(val period: ReportPeriod, val start: LocalDate, val end: LocalDate) {
    fun previous(): ReportWindow = when (period) {
        ReportPeriod.DAILY -> copy(start = start.minusDays(1), end = start)
        ReportPeriod.WEEKLY -> copy(start = start.minusWeeks(1), end = start)
        ReportPeriod.MONTHLY -> copy(start = start.minusMonths(1), end = start)
    }
    companion object {
        fun completed(period: ReportPeriod, today: LocalDate): ReportWindow {
            val end = when (period) { ReportPeriod.DAILY -> today; ReportPeriod.WEEKLY -> today.with(DayOfWeek.MONDAY); ReportPeriod.MONTHLY -> today.withDayOfMonth(1) }
            val start = when (period) { ReportPeriod.DAILY -> end.minusDays(1); ReportPeriod.WEEKLY -> end.minusWeeks(1); ReportPeriod.MONTHLY -> end.minusMonths(1) }
            return ReportWindow(period, start, end)
        }
    }
}
data class ReportApp(val pkg: String, val label: String, val millis: Long, val productive: Boolean)
data class ReportVideo(val pkg: String, val count: Int, val legacyCount: Int = 0, val unverifiedCount: Int = 0) {
    init { require(count >= 0 && legacyCount >= 0 && unverifiedCount >= 0 && legacyCount.toLong() + unverifiedCount <= count) }
    val currentCount get() = count - legacyCount - unverifiedCount
}
data class ReportData(
    val window: ReportWindow, val zone: String, val generatedAt: Long,
    val totalMs: Long, val productiveMs: Long, val apps: List<ReportApp>,
    val videos: List<ReportVideo>, val pickups: Int, val unlocks: Int,
    val longestMs: Long, val nightMs: Long, val changePercent: Double?, val score: Int?,
    val tips: List<String>, val dailyMs: List<Long>, val heatMs: List<Long>, val observedDays: Int,
    val previousDays: Int, val blockedAttempts: Long = 0,
    val formatVersion: Int = 2, val countQualityKnown: Boolean = true, val coverageKnown: Boolean = true
) {
    val days get() = java.time.temporal.ChronoUnit.DAYS.between(window.start, window.end).toInt()
    val wasteApps get() = apps.filterNot { it.productive }.take(5)
}
object ReportEngine {
    fun build(window: ReportWindow, zone: ZoneId, input: List<UsageSlice>,
        labels: Map<String, String>, productive: Set<String>, videos: List<ReportVideo>,
        pickups: Int, unlocks: Int, observedDays: Int, previousDays: Int,
        previousTotal: Long?, generatedAt: Long = System.currentTimeMillis(), blockedAttempts: Long = 0): ReportData {
        val start = window.start.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = window.end.atStartOfDay(zone).toInstant().toEpochMilli()
        val slices = input.mapNotNull { s -> val a = maxOf(start, s.start); val b = minOf(end, s.end)
            if (b > a) UsageSlice(s.packageName, a, b) else null }.sortedBy { it.start }
        val apps = slices.groupBy { it.packageName }.map { (pkg, rows) ->
            ReportApp(pkg, labels[pkg] ?: pkg, rows.sumOf { it.end - it.start }, pkg in productive)
        }.sortedByDescending { it.millis }
        val total = apps.sumOf { it.millis }
        val useful = apps.filter { it.productive }.sumOf { it.millis }
        val days = java.time.temporal.ChronoUnit.DAYS.between(window.start, window.end).toInt()
        val trend = LongArray(days)
        val heat = LongArray(7 * 24)
        var night = 0L
        slices.forEach { s ->
            var at = s.start
            while (at < s.end) {
                val local = Instant.ofEpochMilli(at).atZone(zone)
                val stop = minOf(s.end, LocalHourBoundary.after(at, zone))
                val duration = stop - at
                val day = java.time.temporal.ChronoUnit.DAYS.between(window.start, local.toLocalDate()).toInt()
                trend[day] += duration
                heat[(local.dayOfWeek.value - 1) * 24 + local.hour] += duration
                if (local.hour >= 22 || local.hour < 6) night += duration
                at = stop
            }
        }
        var longest = 0L; var sessionStart = 0L; var sessionEnd = Long.MIN_VALUE
        slices.forEach { s ->
            if (sessionEnd == Long.MIN_VALUE || s.start > sessionEnd + 1000) sessionStart = s.start
            sessionEnd = maxOf(if (s.start > sessionEnd + 1000) s.start else sessionEnd, s.end)
            longest = maxOf(longest, sessionEnd - sessionStart)
        }
        val complete = observedDays == days
        val previousWindow = window.previous()
        val expectedPrevious = java.time.temporal.ChronoUnit.DAYS.between(previousWindow.start, previousWindow.end).toInt()
        val change = if (complete && previousDays == expectedPrevious && previousTotal != null && previousTotal > 0)
            (total - previousTotal) * 100.0 / previousTotal else null
        val score = if (!complete || total <= 0) null else {
            val dailyMinutes = total / 60_000.0 / days
            (100 - ((dailyMinutes - 120).coerceAtLeast(0.0) / 6).coerceAtMost(40.0)
                - ((total - useful) * 25.0 / total) - (night * 25.0 / total)
                - (longest / 60_000.0 / 12).coerceAtMost(10.0)).roundToInt().coerceIn(0, 100)
        }
        // Retain the legacy text field for existing stored reports; presentation uses these same choices.
        val tips = ReportTips.select(apps, night, videos.sumOf { it.currentCount }, longest).map { tip -> when (tip) {
            ReportTip.APP_LIMIT -> "Try a daily limit for ${apps.first { !it.productive }.label}; it leads your unproductive app time."
            ReportTip.PURPOSE -> "Keep a deliberate purpose for your most-used apps."
            ReportTip.WIND_DOWN -> "Schedule a phone-free wind-down before 22:00; late-night use was observed."
            ReportTip.KEEP_EVENING -> "Protect your current evening routine with a consistent bedtime."
            ReportTip.SHORT_CAP -> "Try a short-video cap and replace a scrolling break with a walk."
            ReportTip.SESSION_BREAK -> "Break long sessions with a brief stretch or breathing pause."
            ReportTip.SMALL_GOAL -> "Choose one small screen-time goal for the next period."
        } }
        return ReportData(window, zone.id, generatedAt, total, useful, apps, videos, pickups, unlocks,
            longest, night, change, score, tips, trend.toList(), heat.toList(), observedDays, previousDays, blockedAttempts)
    }
}
