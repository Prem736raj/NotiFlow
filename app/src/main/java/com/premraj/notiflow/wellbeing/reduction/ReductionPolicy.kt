package com.premraj.notiflow.wellbeing.reduction

import java.time.*

data class AppLimit(val pkg: String, val minutes: Int = 0, val shorts: Int = 0)
data class FocusSchedule(val name: String, val enabled: Boolean = false, val startMinute: Int = 22 * 60,
    val endMinute: Int = 7 * 60, val days: Set<Int> = (1..7).toSet(), val packages: Set<String> = emptySet()) {
    // A cross-midnight schedule belongs to the day on which it starts.
    fun active(at: LocalDateTime): Boolean {
        if (!enabled || startMinute == endMinute || packages.isEmpty()) return false
        val minute = at.hour * 60 + at.minute
        return if (startMinute < endMinute) at.dayOfWeek.value in days && minute in startMinute until endMinute
        else (minute >= startMinute && at.dayOfWeek.value in days) ||
            (minute < endMinute && at.minusDays(1).dayOfWeek.value in days)
    }
}
data class ReductionOptions(val enabled: Boolean = false, val limits: List<AppLimit> = emptyList(),
    val focus: FocusSchedule = FocusSchedule("Focus", startMinute = 9 * 60, endMinute = 17 * 60),
    val bedtime: FocusSchedule = FocusSchedule("Bedtime"), val doomThreshold: Int = 20,
    val weeklyReduction: Int = 15)
enum class LimitReason { DAILY_TIME, DAILY_SHORTS, FOCUS, BEDTIME }
data class LimitDecision(val pkg: String, val reason: LimitReason)
data class SnoozeState(val day: String, val count: Int = 0, val untilMs: Long = 0)
object ReductionPolicy {
    fun decide(options: ReductionOptions, pkg: String, at: LocalDateTime, nowMs: Long,
        usedMs: Long, shortCount: Int, inShortMode: Boolean, snooze: SnoozeState?): LimitDecision? {
        if (!options.enabled) return null
        if (options.bedtime.active(at) && pkg in options.bedtime.packages) return LimitDecision(pkg, LimitReason.BEDTIME)
        if (options.focus.active(at) && pkg in options.focus.packages) return LimitDecision(pkg, LimitReason.FOCUS)
        val limit = options.limits.firstOrNull { it.pkg == pkg } ?: return null
        if (snooze?.day == at.toLocalDate().toString() && nowMs < snooze.untilMs) return null
        return when {
            limit.minutes > 0 && usedMs >= limit.minutes * 60_000L -> LimitDecision(pkg, LimitReason.DAILY_TIME)
            inShortMode && limit.shorts > 0 && shortCount >= limit.shorts -> LimitDecision(pkg, LimitReason.DAILY_SHORTS)
            else -> null
        }
    }
    fun canSnooze(decision: LimitDecision, state: SnoozeState?, day: LocalDate, pausedMs: Long): Boolean =
        pausedMs >= 10_000 && decision.reason in setOf(LimitReason.DAILY_TIME, LimitReason.DAILY_SHORTS) &&
            (if (state?.day == day.toString()) state.count else 0) < 2
    fun snooze(state: SnoozeState?, day: LocalDate, nowMs: Long): SnoozeState? {
        val count = if (state?.day == day.toString()) state.count else 0
        return if (count >= 2) null else SnoozeState(day.toString(), count + 1, nowMs + 300_000)
    }

}
data class GoalProgress(val baselineDailyMs: Long?, val targetDailyMs: Long?, val streak: Int,
    val badge: String, val weekUsedMs: Long, val weekBudgetMs: Long?)
data class GoalDay(val day: LocalDate, val startMs: Long, val endMs: Long, val totalMs: Long)
object GoalEngine {
    fun calculate(today: LocalDate, zone: ZoneId, rows: List<GoalDay>, reduction: Int,
        nowMs: Long = System.currentTimeMillis()): GoalProgress {
        // Stored totals alone cannot distinguish a partial refresh from a completed day.
        val recorded = rows.groupBy { it.day }.mapNotNull { (day, group) ->
            val row = group.singleOrNull() ?: return@mapNotNull null
            val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            if (day > today || row.startMs != start || row.endMs <= start ||
                row.endMs > minOf(end, nowMs) || row.totalMs !in 0..(row.endMs - start)) null
            else day to row
        }.toMap()
        val days = recorded.filter { (day, row) -> day < today &&
            row.endMs == day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        }.mapValues { it.value.totalMs }
        val monday = today.with(DayOfWeek.MONDAY)
        val baselineDays = (1L..7L).map { days[monday.minusDays(it)] }
        val baseline = if (baselineDays.all { it != null && it > 0 }) baselineDays.sumOf { it!! } / 7 else null
        val target = baseline?.let { it * (100 - reduction.coerceIn(1, 90)) / 100 }
        var streak = 0
        if (target != null) for (i in 1L..365L) {
            val value = days[today.minusDays(i)] ?: break
            if (value <= 0 || value > target) break
            streak++
        }
        val elapsedDays = java.time.temporal.ChronoUnit.DAYS.between(monday, today) + 1
        // Partial records still represent observed use, but never earn a completed-day badge.
        val used = recorded.filterKeys { it >= monday && it <= today }.values.sumOf { it.totalMs }
        return GoalProgress(baseline, target, streak, when {
            streak >= 30 -> "30-day balance"; streak >= 7 -> "Seven steady days"; streak >= 3 -> "Three-day start"; else -> "Build your first streak"
        }, used, target?.times(elapsedDays))
    }
}
