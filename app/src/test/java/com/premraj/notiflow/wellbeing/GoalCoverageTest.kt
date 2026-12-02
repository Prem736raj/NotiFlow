package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.reduction.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class GoalCoverageTest {
    private val today = LocalDate.of(2026, 10, 29)
    private val zone = ZoneId.of("Asia/Kolkata")
    private val monday = today.with(DayOfWeek.MONDAY)
    private val now = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private fun day(date: LocalDate, used: Long = 100_000, z: ZoneId = zone) = GoalDay(date,
        date.atStartOfDay(z).toInstant().toEpochMilli(),
        date.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli(), used)
    private val baseline get() = (1L..7L).map { day(monday.minusDays(it)) }
    private fun calculate(rows: List<GoalDay>) = GoalEngine.calculate(today, zone, rows, 15, now)

    @Test fun positivePartialBaselineCannotCreateTarget() {
        val rows = baseline.toMutableList()
        rows[0] = rows[0].copy(endMs = rows[0].endMs - 1)
        assertNull(calculate(rows).baselineDailyMs)
        assertNull(calculate(rows).targetDailyMs)
        assertEquals(0, calculate(rows).streak)
    }
    @Test fun partialYesterdayBreaksStreakButRetainsObservedWeekUse() {
        val yesterday = day(today.minusDays(1), 80_000)
        val result = calculate(baseline + day(monday, 70_000) + day(monday.plusDays(1), 75_000) +
            yesterday.copy(endMs = yesterday.endMs - 3_600_000) + day(today, 25_000).copy(endMs = now))
        assertEquals(85_000L, result.targetDailyMs)
        assertEquals(0, result.streak)
        assertEquals(250_000L, result.weekUsedMs)
    }
    @Test fun todayDoesNotEarnBadgeAndMissingYesterdayBreaksStreak() {
        val result = calculate(baseline + day(monday, 70_000) + day(today, 30_000).copy(endMs = now))
        assertEquals(0, result.streak)
        assertEquals(100_000L, result.weekUsedMs)
        assertEquals("Build your first streak", result.badge)
    }
    @Test fun duplicateOrMismatchedBaselineIsUnknown() {
        val row = baseline.first()
        for (invalid in listOf(baseline + row,
            baseline.drop(1) + row.copy(startMs = row.startMs + 1),
            baseline.drop(1) + row.copy(endMs = row.endMs + 1),
            baseline.drop(1) + row.copy(totalMs = -1),
            baseline.drop(1) + row.copy(totalMs = row.endMs - row.startMs + 1))) {
            assertNull(calculate(invalid).targetDailyMs)
        }
    }
    @Test fun futureAndOverlongTodayRowsDoNotInventUsage() {
        for (invalid in listOf(day(today, 1).copy(endMs = now + 1), day(today.plusDays(1), 1),
            day(today, 1).copy(endMs = day(today, 1).startMs),
            day(today, now - day(today).startMs + 1).copy(endMs = now))) {
            assertEquals(0L, calculate(baseline + invalid).weekUsedMs)
        }
    }
    @Test fun calendarBoundariesAcceptLongDstDaysAndRejectDifferentZone() {
        for ((z, date, hours) in listOf(Triple(ZoneId.of("America/New_York"), LocalDate.of(2026, 11, 1), 25.0),
            Triple(ZoneId.of("Australia/Lord_Howe"), LocalDate.of(2026, 4, 5), 24.5))) {
            val next = date.plusDays(1)
            val end = next.atTime(12, 0).atZone(z).toInstant().toEpochMilli()
            val rows = (1L..7L).map { day(next.minusDays(it), z = z) }
            assertEquals((hours * 3_600_000).toLong(), rows.first().endMs - rows.first().startMs)
            assertEquals(100_000L, GoalEngine.calculate(next, z, rows, 15, end).baselineDailyMs)
            assertNull(GoalEngine.calculate(next, ZoneId.of("UTC"), rows, 15, end).baselineDailyMs)
        }
    }
}
