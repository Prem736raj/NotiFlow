package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.reduction.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ReductionPolicyTest {
    private val monday = LocalDate.of(2026, 10, 26)
    private val options = ReductionOptions(enabled = true, limits = listOf(AppLimit("video", 30, 20)))
    private fun decide(o: ReductionOptions = options, at: LocalDateTime = monday.atTime(12, 0), used: Long = 0,
        shorts: Int = 0, shortMode: Boolean = true, snooze: SnoozeState? = null, now: Long = 1000) =
        ReductionPolicy.decide(o, "video", at, now, used, shorts, shortMode, snooze)
    @Test fun capsApplyAtBoundaryAndShortCapsLeaveNormalModeAvailable() {
        assertNull(decide(used = 30 * 60_000 - 1, shorts = 19))
        assertEquals(LimitReason.DAILY_TIME, decide(used = 30 * 60_000)!!.reason)
        assertEquals(LimitReason.DAILY_SHORTS, decide(shorts = 20)!!.reason)
        assertNull(decide(shorts = 25, shortMode = false))
        assertNull(decide(options.copy(enabled = false), used = 60 * 60_000))
        assertNull(decide(options.copy(limits = emptyList()), shorts = 100))
    }
    @Test fun snoozeRequiresTenSecondsAndOnlyTwoSharedGrantsPerAppDay() {
        val decision = LimitDecision("video", LimitReason.DAILY_TIME)
        assertFalse(ReductionPolicy.canSnooze(decision, null, monday, 9999))
        assertTrue(ReductionPolicy.canSnooze(decision, null, monday, 10_000))
        val first = ReductionPolicy.snooze(null, monday, 1000)!!
        assertEquals(301_000L, first.untilMs)
        val second = ReductionPolicy.snooze(first, monday, 301_000)!!
        assertEquals(2, second.count)
        assertNull(ReductionPolicy.snooze(second, monday, 601_000))
        assertFalse(ReductionPolicy.canSnooze(decision, second, monday, 20_000))
        assertEquals(1, ReductionPolicy.snooze(second, monday.plusDays(1), 900_000)!!.count)
    }
    @Test fun snoozeExpiresExactlyAndDoesNotCarryIntoTomorrow() {
        val snooze = SnoozeState(monday.toString(), 1, 2000)
        assertNull(decide(used = 30 * 60_000, snooze = snooze, now = 1999))
        assertNotNull(decide(used = 30 * 60_000, snooze = snooze, now = 2000))
        assertNotNull(decide(at = monday.plusDays(1).atTime(0, 0), used = 30 * 60_000, snooze = snooze, now = 1000))
    }
    @Test fun overnightScheduleUsesStartDayAndExclusiveEnd() {
        val schedule = FocusSchedule("Bedtime", true, 22 * 60, 7 * 60, setOf(1), setOf("video"))
        assertFalse(schedule.active(monday.atTime(21, 59)))
        assertTrue(schedule.active(monday.atTime(22, 0)))
        assertTrue(schedule.active(monday.plusDays(1).atTime(6, 59)))
        assertFalse(schedule.active(monday.plusDays(1).atTime(7, 0)))
        assertFalse(schedule.active(monday.plusDays(1).atTime(22, 0)))
        assertFalse(schedule.copy(startMinute = 10, endMinute = 10).active(monday.atTime(0, 0)))
    }
    @Test fun schedulesOverrideSnoozesAndNeverOfferScheduleSnooze() {
        val o = options.copy(focus = FocusSchedule("Focus", true, 9 * 60, 17 * 60, setOf(1), setOf("video")))
        val d = decide(o, snooze = SnoozeState(monday.toString(), 1, 9000))!!
        assertEquals(LimitReason.FOCUS, d.reason)
        assertFalse(ReductionPolicy.canSnooze(d, null, monday, 15_000))
        assertNull(decide(o, at = monday.atTime(17, 0)))
        assertNull(decide(o.copy(focus = o.focus.copy(packages = setOf("other")))))
    }
    @Test fun baselineRequiresAllSevenDaysAndGoalAndBadgesUseCompletedDays() {
        val baseline = (1L..7L).associate { monday.minusDays(it) to 100_000L }
        val today = monday.plusDays(3)
        val current = (0L..2L).associate { monday.plusDays(it) to 80_000L }
        val zone = ZoneId.of("Asia/Kolkata")
        val now = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        fun calculate(days: Map<LocalDate, Long>) = GoalEngine.calculate(today, zone, days.map { (day, ms) ->
            GoalDay(day, day.atStartOfDay(zone).toInstant().toEpochMilli(),
                if (day == today) now else day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), ms)
        }, 15, now)
        val goal = calculate(baseline + current + (today to 300_000L))
        assertEquals(85_000L, goal.targetDailyMs)
        assertEquals(3, goal.streak)
        assertEquals("Three-day start", goal.badge)
        assertEquals(340_000L, goal.weekBudgetMs)
        assertEquals(540_000L, goal.weekUsedMs)
        assertNull(calculate(current).baselineDailyMs)
        assertNull(calculate(baseline + (monday.minusDays(1) to 0L)).targetDailyMs)
    }
    @Test fun ruleCodecPreservesSchedulesLimitsAndPreferences() {
        val original = options.copy(bedtime = FocusSchedule("Bedtime", true, 1380, 360, setOf(1, 3), setOf("video")), doomThreshold = 30)
        assertEquals(original, ReductionCodec.decode(ReductionCodec.encode(original)))
        assertEquals(ReductionOptions(), ReductionCodec.decode("invalid"))
    }
}
