package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.extras.*
import com.premraj.notiflow.wellbeing.domain.UsageSlice
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class InsightEngineTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val end = LocalDate.of(2026, 10, 24)
    private fun days(until: LocalDate = end, millis: Long = 3_600_000, atZone: ZoneId = zone) = (1L..7).map {
        val date = until.minusDays(it)
        InsightDay(date, date.atStartOfDay(atZone).toInstant().toEpochMilli(), date.plusDays(1).atStartOfDay(atZone).toInstant().toEpochMilli(), millis)
    }
    @Test fun unlocksSkipHomeAndFlickerButCountAlreadyVisibleApps() {
        val result = InsightEngine.triggers(listOf(UsageSlice("home", 0, 2000), UsageSlice("flicker", 2000, 2500),
            UsageSlice("social", 2500, 10_000), UsageSlice("reader", 20_000, 100_000)),
            listOf(1000, 1000, 21_000, 90_000), setOf("home"), setOf("social"), 0, 100_000, zone)
        assertEquals(3, result.observedUnlocks); assertEquals(3, result.matchedUnlocks)
        assertEquals(listOf(TriggerApp("reader", 2), TriggerApp("social", 1)), result.apps)
        assertEquals(7500L, result.hourlyUnproductiveMs.sum())
    }
    @Test fun attributionStopsAtNextUnlockAndAfterSixtySeconds() {
        val r = InsightEngine.triggers(listOf(UsageSlice("later", 90_000, 120_000)),
            listOf(1000, 50_000), emptySet(), emptySet(), 0, 120_000, zone)
        assertEquals(2, r.observedUnlocks); assertEquals(1, r.matchedUnlocks)
        assertEquals(1, r.apps.single().count)
        val late = InsightEngine.triggers(listOf(UsageSlice("late", 60_500, 80_000)), listOf(0), emptySet(), emptySet(), 0, 100_000, zone)
        assertEquals(0, late.matchedUnlocks)
    }
    @Test fun hourlyBucketsClipBoundariesAndPreserveDstElapsedTime() {
        val ny = ZoneId.of("America/New_York"); val date = LocalDate.of(2026, 11, 1)
        val a = date.atStartOfDay(ny).toInstant().toEpochMilli(); val b = date.plusDays(1).atStartOfDay(ny).toInstant().toEpochMilli()
        val r = InsightEngine.triggers(listOf(UsageSlice("social", a - 1000, b + 1000)), emptyList(), emptySet(), setOf("social"), a, b, ny)
        assertEquals(25 * 3_600_000L, r.hourlyUnproductiveMs.sum()); assertEquals(7_200_000L, r.hourlyUnproductiveMs[1])
    }
    @Test(timeout = 2000) fun halfHourRollbackAlwaysAdvancesAndAssignsRepeatedMinutesCorrectly() {
        val lordHowe = ZoneId.of("Australia/Lord_Howe")
        val a = LocalDateTime.of(2026, 4, 5, 1, 45).atZone(lordHowe).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        val b = LocalDateTime.of(2026, 4, 5, 2, 15).atZone(lordHowe).toInstant().toEpochMilli()
        val r = InsightEngine.triggers(listOf(UsageSlice("social", a, b)), emptyList(), emptySet(), setOf("social"), a, b, lordHowe)
        assertEquals(15 * 60_000L, r.hourlyUnproductiveMs[1])
        assertEquals(15 * 60_000L, r.hourlyUnproductiveMs[2])
        assertEquals(b - a, r.hourlyUnproductiveMs.sum())
    }
    @Test(timeout = 2000) fun nonHourSpringGapAndTwoHourRollbackPreserveElapsedTotals() {
        for ((id, date, expected) in listOf(Triple("Australia/Lord_Howe", LocalDate.of(2026, 10, 4), 1410L),
            Triple("Antarctica/Troll", LocalDate.of(2026, 10, 25), 1560L))) {
            val z = ZoneId.of(id)
            val a = date.atStartOfDay(z).toInstant().toEpochMilli()
            val b = date.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
            val r = InsightEngine.triggers(listOf(UsageSlice("social", a, b)), emptyList(), emptySet(), setOf("social"), a, b, z)
            assertEquals(expected * 60_000, r.hourlyUnproductiveMs.sum())
            assertTrue(r.hourlyUnproductiveMs.all { it >= 0 })
            assertEquals(60 * 60_000L, r.hourlyUnproductiveMs[0])
            assertEquals((if (id == "Antarctica/Troll") 120 else 60) * 60_000L, r.hourlyUnproductiveMs[1])
            assertEquals((if (id == "Antarctica/Troll") 120 else 30) * 60_000L, r.hourlyUnproductiveMs[2])
        }
    }
    @Test(timeout = 2000) fun wholeHalfHourRollbackDoesNotStealTimeFromMidnightBucket() {
        val z = ZoneId.of("Australia/Lord_Howe"); val date = LocalDate.of(2026, 4, 5)
        val a = date.atStartOfDay(z).toInstant().toEpochMilli()
        val b = date.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
        val r = InsightEngine.triggers(listOf(UsageSlice("social", a, b)), emptyList(), emptySet(), setOf("social"), a, b, z)
        assertEquals(60 * 60_000L, r.hourlyUnproductiveMs[0])
        assertEquals(90 * 60_000L, r.hourlyUnproductiveMs[1])
        assertEquals(60 * 60_000L, r.hourlyUnproductiveMs[2])
        assertEquals(1470 * 60_000L, r.hourlyUnproductiveMs.sum())
    }
    @Test fun recordedCoverageCountsPartialRowsButNeverClaimsCompleteness() {
        val start = end.atStartOfDay(zone).toInstant().toEpochMilli()
        val current = InsightDay(end, start, start + 1000, 0)
        assertEquals(7, InsightEngine.recordedDays(end, zone, days() + current))
        assertEquals(6, InsightEngine.recordedDays(end, zone, days()))
        assertEquals(0, InsightEngine.recordedDays(end, zone, emptyList()))
        assertEquals(0, InsightEngine.recordedDays(end, zone, listOf(current, current)))
        assertEquals(0, InsightEngine.recordedDays(end, zone, listOf(current.copy(totalMs = 1001))))
        assertNull(InsightEngine.baseline(end, zone, days().map { it.copy(totalMs = 0) } + current))
    }
    @Test fun baselineRequiresSevenCompletedUnambiguousDays() {
        val data = days()
        assertEquals(7 * 3_600_000L, InsightEngine.baseline(end, zone, data)!!.totalMs)
        assertNull(InsightEngine.baseline(end, zone, data.drop(1)))
        assertNull(InsightEngine.baseline(end, zone, data + data.first()))
        assertNull(InsightEngine.baseline(end, zone, data.mapIndexed { i, row -> if (i == 0) row.copy(endMs = row.endMs - 1) else row }))
        assertNull(InsightEngine.baseline(end, zone, days(millis = 0)))
    }
    @Test fun reclaimedTimeRejectsOverlappingWeeksAndGaps() {
        val baseline = InsightEngine.baseline(end, zone, days())!!
        assertEquals(ReclaimedState.NEED_LATER_WEEK, InsightEngine.reclaimed(end.plusDays(6), zone, days(), baseline).state)
        assertEquals(ReclaimedState.INCOMPLETE, InsightEngine.reclaimed(end.plusDays(7), zone, emptyList(), baseline).state)
        assertEquals(ReclaimedState.NO_BASELINE, InsightEngine.reclaimed(end, zone, days(), null).state)
    }
    @Test fun frozenBaselineSupportsRealSavingsAndExtraTimeWithoutClamping() {
        val baseline = InsightEngine.baseline(end, zone, days())!!
        val later = end.plusDays(7)
        assertEquals(7 * 1_800_000L, InsightEngine.reclaimed(later, zone, days(later, 1_800_000), baseline).savedMs)
        assertEquals(-7 * 3_600_000L, InsightEngine.reclaimed(later, zone, days(later, 7_200_000), baseline).savedMs)
        val changed = InsightEngine.reclaimed(later, ZoneId.of("UTC"), days(later), baseline)
        assertEquals(ReclaimedState.ZONE_CHANGED, changed.state); assertNull(changed.savedMs)
    }
    @Test fun completedDstWeekUsesCalendarBoundariesRatherThanFixed24HourDays() {
        val ny = ZoneId.of("America/New_York"); val until = LocalDate.of(2026, 11, 2)
        assertNotNull(InsightEngine.baseline(until, ny, days(until, atZone = ny)))
        assertNull(InsightEngine.baseline(until, zone, days(until, atZone = ny)))
    }
    @Test fun replacementTimerUsesFourInSixOutAndHandlesCompletion() {
        assertTrue(HabitClock.progress(ReplacementHabit.BREATHE, -10).inhale)
        assertTrue(HabitClock.progress(ReplacementHabit.BREATHE, 3999).inhale)
        assertFalse(HabitClock.progress(ReplacementHabit.BREATHE, 4000).inhale)
        assertTrue(HabitClock.progress(ReplacementHabit.BREATHE, 10_000).inhale)
        assertEquals(1, HabitClock.progress(ReplacementHabit.READ, 119_001).remainingSeconds)
        assertTrue(HabitClock.progress(ReplacementHabit.READ, 120_000).complete)
        assertEquals(0, HabitClock.progress(ReplacementHabit.WALK, Long.MAX_VALUE).remainingSeconds)
    }
}
