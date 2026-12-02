package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.shortvideo.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class VideoTotalsCalculatorTest {
    private val yt = ResourceDetector.YOUTUBE
    private val ig = "com.instagram.android"
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(day: String, zone: ZoneId = this.zone) = LocalDate.parse(day).atStartOfDay(zone).toInstant().toEpochMilli()
    @Test fun mondayAndMonthBoundariesRemainIndependentAndAppsNeverShareCounters() {
        val events = listOf(
            ShortVideoEvent(packageName = yt, timestamp = at("2026-09-30"), kind = "SHORT"),
            ShortVideoEvent(packageName = yt, timestamp = at("2026-10-01"), kind = "SHORT", detectorVersion = 2),
            ShortVideoEvent(packageName = yt, timestamp = at("2026-10-02"), kind = "SHORT", detectorVersion = 2),
            ShortVideoEvent(packageName = yt, timestamp = at("2026-10-03"), kind = "SHORT"),
            ShortVideoEvent(packageName = yt, timestamp = at("2026-10-02"), kind = "LONG"),
            ShortVideoEvent(packageName = ig, timestamp = at("2026-10-02"), kind = "SHORT", detectorVersion = 2))
        val totals = VideoTotalsCalculator.calculate(events, emptyList(), LocalDate.parse("2026-10-02"), zone)
        val youtube = totals.first { it.pkg == yt }
        assertEquals(listOf(1, 3, 2, 1), listOf(youtube.today, youtube.week, youtube.month, youtube.longToday))
        assertTrue(youtube.legacyEvents)
        val instagram = totals.first { it.pkg == ig }
        assertEquals(1, instagram.today)
        assertFalse(instagram.legacyEvents)
    }
    @Test fun intervalsAreClippedAtBothMidnightsWithoutNegativeDurations() {
        val start = at("2026-10-02"); val end = at("2026-10-03")
        val sessions = listOf(
            VideoModeSession(packageName = yt, mode = "SHORT", startMs = start - 1000, endMs = start + 500),
            VideoModeSession(packageName = yt, mode = "SHORT", startMs = end - 500, endMs = end + 1000),
            VideoModeSession(packageName = yt, mode = "SHORT", startMs = end + 1000, endMs = end + 2000),
            VideoModeSession(packageName = ig, mode = "NORMAL", startMs = start, endMs = start + 1234))
        val totals = VideoTotalsCalculator.calculate(emptyList(), sessions, LocalDate.parse("2026-10-02"), zone)
        assertEquals(1000L, totals.first { it.pkg == yt }.shortMs)
        assertEquals(1234L, totals.first { it.pkg == ig }.normalMs)
    }
    @Test fun daylightSavingDayUsesCalendarBoundariesAndTimezoneChangesMoveEvents() {
        val ny = ZoneId.of("America/New_York")
        val day = LocalDate.parse("2026-11-01")
        val start = at("2026-11-01", ny); val end = at("2026-11-02", ny)
        val full = VideoModeSession(packageName = yt, mode = "SHORT", startMs = start, endMs = end)
        assertEquals(25 * 3_600_000L, VideoTotalsCalculator.calculate(emptyList(), listOf(full), day, ny).first().shortMs)
        val event = ShortVideoEvent(packageName = yt, timestamp = at("2026-10-02") + 1000, kind = "SHORT")
        assertEquals(1, VideoTotalsCalculator.calculate(listOf(event), emptyList(), LocalDate.parse("2026-10-02"), zone).first().today)
        assertEquals(0, VideoTotalsCalculator.calculate(listOf(event), emptyList(), LocalDate.parse("2026-10-02"), ny).first().today)
    }
}
