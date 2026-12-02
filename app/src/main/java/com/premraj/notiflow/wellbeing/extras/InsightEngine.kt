package com.premraj.notiflow.wellbeing.extras

import com.premraj.notiflow.wellbeing.domain.UsageSlice
import com.premraj.notiflow.wellbeing.domain.LocalHourBoundary
import java.time.*

data class InsightDay(val date: LocalDate, val startMs: Long, val endMs: Long, val totalMs: Long)
data class UsageBaseline(val start: LocalDate, val end: LocalDate, val zone: String, val totalMs: Long)
data class TriggerApp(val pkg: String, val count: Int)
data class TriggerInsights(val apps: List<TriggerApp>, val observedUnlocks: Int, val matchedUnlocks: Int,
    val hourlyUnproductiveMs: List<Long>)
enum class ReclaimedState { NO_BASELINE, ZONE_CHANGED, NEED_LATER_WEEK, INCOMPLETE, READY }
data class ReclaimedTime(val state: ReclaimedState, val baselineMs: Long? = null, val currentMs: Long? = null) {
    val savedMs: Long? get() = if (state == ReclaimedState.READY) baselineMs!! - currentMs!! else null
}

/** Pure local estimates. An observed correlation does not identify a psychological cause. */
object InsightEngine {
    fun triggers(rows: List<UsageSlice>, unlockTimes: List<Long>, excluded: Set<String>,
        unproductive: Set<String>, start: Long, end: Long, zone: ZoneId): TriggerInsights {
        val slices = rows.mapNotNull { s ->
            val a = maxOf(start, s.start); val b = minOf(end, s.end)
            if (b > a && s.packageName !in excluded) UsageSlice(s.packageName, a, b) else null
        }.sortedBy { it.start }
        val unlocks = unlockTimes.distinct().filter { it in start until end }.sorted()
        val counts = mutableMapOf<String, Int>()
        var cursor = 0
        unlocks.forEachIndexed { i, at ->
            val limit = minOf(end, at + 60_000, unlocks.getOrNull(i + 1) ?: end)
            while (cursor < slices.size && slices[cursor].end <= at) cursor++
            var candidate = cursor
            while (candidate < slices.size && slices[candidate].start < limit) {
                val s = slices[candidate++]
                if (minOf(s.end, limit) - maxOf(at, s.start) >= 1000) {
                    counts[s.packageName] = (counts[s.packageName] ?: 0) + 1; break
                }
            }
        }
        val hours = LongArray(24)
        slices.filter { it.packageName in unproductive }.forEach { s ->
            var at = s.start
            while (at < s.end) {
                val local = Instant.ofEpochMilli(at).atZone(zone)
                val until = minOf(s.end, LocalHourBoundary.after(at, zone))
                hours[local.hour] += until - at; at = until
            }
        }
        return TriggerInsights(counts.map { TriggerApp(it.key, it.value) }.sortedWith(compareByDescending<TriggerApp> { it.count }.thenBy { it.pkg }),
            unlocks.size, counts.values.sum(), hours.toList())
    }
    /** Presence is coverage of stored rows, never proof of complete OS observation. */
    fun recordedDays(today: LocalDate, zone: ZoneId, days: List<InsightDay>): Int =
        days.groupBy { it.date }.count { (day, rows) ->
            val row = rows.singleOrNull()
            val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            day >= today.minusDays(6) && day <= today && row != null && row.startMs == start &&
                row.endMs in (start + 1)..end && row.totalMs in 0..(row.endMs - start)
        }
    /** Zero days are conservative unknowns: Android does not distinguish absent history from no use. */
    fun completeWeek(end: LocalDate, zone: ZoneId, days: List<InsightDay>): Long? {
        val byDay = days.groupBy { it.date }
        var total = 0L
        for (i in 1L..7) {
            val date = end.minusDays(i)
            val row = byDay[date]?.singleOrNull() ?: return null
            val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val finish = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            if (row.startMs != start || row.endMs != finish || row.totalMs <= 0 || row.totalMs > finish - start) return null
            total += row.totalMs
        }
        return total
    }
    fun baseline(end: LocalDate, zone: ZoneId, days: List<InsightDay>): UsageBaseline? =
        completeWeek(end, zone, days)?.let { UsageBaseline(end.minusDays(7), end, zone.id, it) }
    fun reclaimed(today: LocalDate, zone: ZoneId, days: List<InsightDay>, baseline: UsageBaseline?): ReclaimedTime {
        if (baseline == null) return ReclaimedTime(ReclaimedState.NO_BASELINE)
        if (baseline.zone != zone.id) return ReclaimedTime(ReclaimedState.ZONE_CHANGED, baseline.totalMs)
        if (today.minusDays(7) < baseline.end) return ReclaimedTime(ReclaimedState.NEED_LATER_WEEK, baseline.totalMs)
        val total = completeWeek(today, zone, days) ?: return ReclaimedTime(ReclaimedState.INCOMPLETE, baseline.totalMs)
        return ReclaimedTime(ReclaimedState.READY, baseline.totalMs, total)
    }
}

enum class ReplacementHabit(val seconds: Int) { BREATHE(60), READ(120), WALK(180) }
data class HabitProgress(val remainingSeconds: Int, val inhale: Boolean, val complete: Boolean)
object HabitClock {
    fun progress(habit: ReplacementHabit, elapsedMs: Long): HabitProgress {
        val elapsed = elapsedMs.coerceAtLeast(0)
        val remaining = ((habit.seconds * 1000L - elapsed).coerceAtLeast(0) + 999) / 1000
        return HabitProgress(remaining.toInt(), elapsed % 10_000 < 4000, remaining == 0L)
    }
}
