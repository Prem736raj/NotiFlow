package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.domain.*
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class UsageTimelineTest {
    private fun e(time: Long, pkg: String, kind: UsageKind) = UsageSignal(time, pkg, kind)
    @Test fun switchesDuplicatesAndUnrelatedPausesNeverDoubleCount() {
        val result = UsageTimeline.reconstruct(listOf(
            e(10, "a", UsageKind.RESUME), e(15, "a", UsageKind.RESUME),
            e(20, "b", UsageKind.RESUME), e(25, "a", UsageKind.PAUSE),
            e(30, "b", UsageKind.PAUSE)), 0, 40)
        assertEquals(listOf(UsageSlice("a", 10, 20), UsageSlice("b", 20, 30)), result)
    }
    @Test fun midnightCarryOverIsClippedAndScreenOffClosesSession() {
        val result = UsageTimeline.reconstruct(listOf(
            e(10, "a", UsageKind.RESUME), e(30, "", UsageKind.SCREEN_OFF)), 20, 50)
        assertEquals(listOf(UsageSlice("a", 20, 30)), result)
    }
    @Test fun shutdownDoesNotCountTimeUntilTheNextResume() {
        val result = UsageTimeline.reconstruct(listOf(
            e(0, "a", UsageKind.RESUME), e(10, "", UsageKind.SHUTDOWN),
            e(30, "b", UsageKind.RESUME)), 0, 40)
        assertEquals(20L, result.sumOf { it.end - it.start })
    }
    @Test fun foregroundAtQueryEndIsIncludedButFutureEventsAreIgnored() {
        assertEquals(listOf(UsageSlice("a", 5, 20)), UsageTimeline.reconstruct(listOf(
            e(5, "a", UsageKind.RESUME), e(30, "a", UsageKind.PAUSE)), 0, 20))
    }
    @Test fun emptyAndInvalidRangesDoNotInventUsage() {
        assertTrue(UsageTimeline.reconstruct(emptyList(), 0, 10).isEmpty())
        assertTrue(UsageTimeline.reconstruct(listOf(e(0, "a", UsageKind.RESUME)), 10, 0).isEmpty())
    }
    @Test fun hourlyChartSplitsAtLocalHourBoundaries() {
        val zone = ZoneId.of("Asia/Kolkata")
        val start = ZonedDateTime.of(2026, 10, 23, 10, 45, 0, 0, zone).toInstant().toEpochMilli()
        val buckets = UsageTimeline.hourly(listOf(UsageSlice("a", start, start + 30 * 60_000)), zone)
        assertEquals(15 * 60_000L, buckets[10])
        assertEquals(15 * 60_000L, buckets[11])
        assertEquals(30 * 60_000L, buckets.sum())
    }
    @Test fun springForwardDoesNotInventTheMissingHour() {
        val zone = ZoneId.of("America/New_York")
        val start = ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, zone).toInstant().toEpochMilli()
        val buckets = UsageTimeline.hourly(listOf(UsageSlice("a", start, start + 60 * 60_000)), zone)
        assertEquals(30 * 60_000L, buckets[1])
        assertEquals(0L, buckets[2])
        assertEquals(30 * 60_000L, buckets[3])
    }
    @Test fun repeatedFallBackHourAccumulatesBothOccurrences() {
        val zone = ZoneId.of("America/New_York")
        val start = ZonedDateTime.of(2026, 11, 1, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        val buckets = UsageTimeline.hourly(listOf(UsageSlice("a", start, start + 4 * 3_600_000)), zone)
        assertEquals(2 * 3_600_000L, buckets[1])
        assertEquals(4 * 3_600_000L, buckets.sum())
    }
    @Test(timeout = 2000) fun nonHourRollbackStillProducesCorrectDashboardHours() {
        val zone = ZoneId.of("Australia/Lord_Howe")
        val start = ZonedDateTime.of(2026, 4, 5, 1, 45, 0, 0, zone).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        val buckets = UsageTimeline.hourly(listOf(UsageSlice("a", start, start + 30 * 60_000)), zone)
        assertEquals(15 * 60_000L, buckets[1]); assertEquals(15 * 60_000L, buckets[2])
        assertEquals(30 * 60_000L, buckets.sum())
    }

}
