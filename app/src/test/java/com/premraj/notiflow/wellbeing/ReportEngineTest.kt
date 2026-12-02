package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.reports.*
import com.premraj.notiflow.wellbeing.domain.UsageSlice
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ReportEngineTest {
    @Test fun suggestionChoicesUseTheSamePrioritiesForEveryPresentationLanguage() {
        val app = ReportApp("social", "Social", 1, false)
        assertEquals(listOf(ReportTip.APP_LIMIT, ReportTip.WIND_DOWN, ReportTip.SHORT_CAP),
            ReportTips.select(listOf(app), 1, 30, 60 * 60_000))
        assertEquals(listOf(ReportTip.PURPOSE, ReportTip.KEEP_EVENING, ReportTip.SESSION_BREAK),
            ReportTips.select(emptyList(), 0, 29, 30 * 60_000))
        assertEquals(ReportTip.SMALL_GOAL, ReportTips.select(emptyList(), 0, 0, 0).last())
    }
    private val zone = ZoneId.of("Asia/Kolkata")
    private val window = ReportWindow(ReportPeriod.DAILY, LocalDate.of(2026, 10, 23), LocalDate.of(2026, 10, 24))
    private fun at(hour: Int) = window.start.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun build(rows: List<UsageSlice>, observed: Int = 1, previous: Long? = 3_600_000) =
        ReportEngine.build(window, zone, rows, mapOf("work" to "Work", "social" to "Social"), setOf("work"),
            listOf(ReportVideo("video", 40)), 12, 10, observed, 1, previous, 1)
    @Test fun totalsProductivityNightAndComparisonAgreeWithChartBuckets() {
        val r = build(listOf(UsageSlice("work", at(10), at(11)), UsageSlice("social", at(22), at(23))))
        assertEquals(7_200_000L, r.totalMs)
        assertEquals(3_600_000L, r.productiveMs)
        assertEquals(3_600_000L, r.nightMs)
        assertEquals(100.0, r.changePercent!!, 0.001)
        assertEquals(r.totalMs, r.dailyMs.sum())
        assertEquals(r.totalMs, r.heatMs.sum())
        assertEquals("social", r.wasteApps.single().pkg)
        assertEquals(3, r.tips.size)
        assertTrue(r.score!! in 0..100)
    }
    @Test fun incompleteHistoryAndZeroBaselineNeverInventPerfectHealthOrPercentages() {
        val r = build(listOf(UsageSlice("work", at(10), at(11))), observed = 0)
        assertNull(r.changePercent); assertNull(r.score)
        assertNull(build(emptyList(), previous = 0).changePercent)
        assertNull(build(emptyList()).score)
    }
    @Test fun continuousSessionSpansAppSwitchesButNotLargeGaps() {
        val r = build(listOf(UsageSlice("work", at(10), at(11)), UsageSlice("social", at(11), at(12)),
            UsageSlice("social", at(13), at(14))))
        assertEquals(2 * 3_600_000L, r.longestMs)
    }
    @Test fun slicesAreClippedToSelectedPeriod() {
        val start = at(0)
        val r = build(listOf(UsageSlice("social", start - 3_600_000, start + 3_600_000)))
        assertEquals(3_600_000L, r.totalMs)
        assertEquals(3_600_000L, r.nightMs)
    }
    @Test fun windowsHandleMondayAndLeapYearMonths() {
        val week = ReportWindow.completed(ReportPeriod.WEEKLY, LocalDate.of(2026, 10, 26))
        assertEquals(LocalDate.of(2026, 10, 19), week.start)
        assertEquals(LocalDate.of(2026, 10, 26), week.end)
        val month = ReportWindow.completed(ReportPeriod.MONTHLY, LocalDate.of(2024, 3, 1))
        assertEquals(LocalDate.of(2024, 2, 1), month.start)
        assertEquals(LocalDate.of(2024, 1, 1), month.previous().start)
    }
    @Test fun dstFallBackCountsElapsedHoursWithoutLosingChartTime() {
        val ny = ZoneId.of("America/New_York")
        val day = LocalDate.of(2026, 11, 1)
        val a = day.atStartOfDay(ny).toInstant().toEpochMilli()
        val b = day.plusDays(1).atStartOfDay(ny).toInstant().toEpochMilli()
        val r = ReportEngine.build(ReportWindow(ReportPeriod.DAILY, day, day.plusDays(1)), ny,
            listOf(UsageSlice("test", a, b)), emptyMap(), emptySet(), emptyList(), 0, 0, 1, 0, null)
        assertEquals(25 * 3_600_000L, r.totalMs)
        assertEquals(r.totalMs, r.heatMs.sum())
        assertEquals(2 * 3_600_000L, r.heatMs[6 * 24 + 1])
    }
    @Test fun codecRoundTripsAllMetricsAndUnavailableFields() {
        val r = build(listOf(UsageSlice("work", at(10), at(11))), observed = 0)
        assertEquals(r, ReportCodec.decode(ReportCodec.encode(r)))
    }
    @Test(timeout = 2000) fun halfHourRollbackKeepsReportTrendHeatmapAndNightTotalsConsistent() {
        val z = ZoneId.of("Australia/Lord_Howe"); val day = LocalDate.of(2026, 4, 5)
        val a = day.atStartOfDay(z).toInstant().toEpochMilli()
        val b = day.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
        val r = ReportEngine.build(ReportWindow(ReportPeriod.DAILY, day, day.plusDays(1)), z,
            listOf(UsageSlice("test", a, b)), emptyMap(), emptySet(), emptyList(), 0, 0, 1, 0, null)
        assertEquals(1470 * 60_000L, r.totalMs)
        assertEquals(r.totalMs, r.dailyMs.sum()); assertEquals(r.totalMs, r.heatMs.sum())
        assertEquals(90 * 60_000L, r.heatMs[6 * 24 + 1])
        assertEquals(510 * 60_000L, r.nightMs)
    }

}
