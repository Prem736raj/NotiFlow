package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.data.DailyStats
import com.premraj.notiflow.wellbeing.reports.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class ReportCoverageTest {
    private val zone = ZoneId.of("America/New_York")
    private val day = LocalDate.of(2026, 11, 1)
    private val window = ReportWindow(ReportPeriod.DAILY, day, day.plusDays(1))
    private val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
    private val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun row() = DailyStats(day.toString(), start, end, 60_000)
    @Test fun partialCurrentOrPreviousPeriodCannotEnableScoreOrComparison() {
        val partial = row().copy(endMs = start + 3_600_000)
        val coverage = ReportCoverage.completeDays(window, zone, listOf(partial))
        assertEquals(0, coverage)
        val slice = com.premraj.notiflow.wellbeing.domain.UsageSlice("a", start, start + 60_000)
        fun build(current: Int, previous: Int) = ReportEngine.build(window, zone, listOf(slice),
            emptyMap(), emptySet(), emptyList(), 0, 0, current, previous, 120_000)
        assertNull(build(coverage, 1).score); assertNull(build(coverage, 1).changePercent)
        assertNotNull(build(1, coverage).score); assertNull(build(1, coverage).changePercent)
    }
    @Test fun fullZeroRecordIsCoverageAndDstUsesActualDayLength() {
        assertEquals(25 * 3_600_000L, end - start)
        assertEquals(1, ReportCoverage.completeDays(window, zone, listOf(row().copy(totalMs = 0))))
        assertEquals(1, ReportCoverage.completeDays(window, zone, listOf(row().copy(totalMs = end - start))))
        assertEquals(0, ReportCoverage.completeDays(window, zone, listOf(row().copy(endMs = start + 86_400_000))))
    }
    @Test fun invalidDuplicateOutOfWindowAndWrongZoneRecordsAreExcluded() {
        for (rows in listOf(listOf(row(), row()), listOf(row().copy(day = "invalid")),
            listOf(row().copy(startMs = start + 1)), listOf(row().copy(totalMs = -1)),
            listOf(row().copy(totalMs = end - start + 1)), listOf(row().copy(day = day.minusDays(1).toString()))))
            assertEquals(0, ReportCoverage.completeDays(window, zone, rows))
        assertEquals(0, ReportCoverage.completeDays(window, ZoneId.of("Asia/Kolkata"), listOf(row())))
    }
}
