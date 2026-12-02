package com.premraj.notiflow.wellbeing.reports

import android.content.Context
import com.premraj.notiflow.R

/** Resolve at display/export time so a saved report follows the selected language. */
object ReportPresentation {
    fun period(period: ReportPeriod): Int = when (period) {
        ReportPeriod.DAILY -> R.string.wb_daily
        ReportPeriod.WEEKLY -> R.string.wb_weekly
        ReportPeriod.MONTHLY -> R.string.wb_monthly
    }
    fun duration(c: Context, ms: Long): String = c.getString(R.string.wb_duration, ms / 3_600_000, ms / 60_000 % 60)
    fun coverage(c: Context, r: ReportData) = if (r.coverageKnown)
        c.getString(R.string.wb_report_coverage, r.zone, r.observedDays, r.days)
        else c.getString(R.string.wb_report_coverage_unknown)
    fun total(c: Context, r: ReportData) = c.getString(R.string.wb_report_total, duration(c, r.totalMs))
    fun split(c: Context, r: ReportData) = c.getString(R.string.wb_report_split, duration(c, r.productiveMs), duration(c, r.totalMs - r.productiveMs))
    fun pickups(c: Context, r: ReportData) = c.getString(R.string.wb_report_pickups, r.pickups, r.unlocks)
    fun blocked(c: Context, r: ReportData) = c.getString(R.string.wb_report_blocked, r.blockedAttempts)
    fun sessions(c: Context, r: ReportData) = c.getString(R.string.wb_report_sessions, duration(c, r.longestMs), duration(c, r.nightMs))
    fun change(c: Context, r: ReportData) = c.getString(R.string.wb_report_change, r.changePercent?.let {
        c.getString(R.string.wb_report_percent, it)
    } ?: c.getString(R.string.wb_report_unknown))
    fun score(c: Context, r: ReportData) = c.getString(R.string.wb_report_score,
        r.score?.let { c.getString(R.string.wb_score_value, it) } ?: c.getString(R.string.wb_report_unknown))
    fun quality(c: Context, r: ReportData): String = c.getString(when {
        !r.countQualityKnown -> R.string.wb_report_quality_unknown
        r.videos.any { it.legacyCount > 0 || it.unverifiedCount > 0 } -> R.string.wb_report_quality_mixed
        else -> R.string.wb_report_quality_current
    })
    fun video(c: Context, r: ReportData, v: ReportVideo): String = if (r.countQualityKnown)
        c.getString(R.string.wb_report_video_quality, v.pkg, v.count, v.currentCount, v.legacyCount, v.unverifiedCount)
        else c.getString(R.string.wb_report_video_unknown, v.pkg, v.count)
    fun tips(c: Context, r: ReportData): List<String> = ReportTips.select(r.apps, r.nightMs, if (r.countQualityKnown) r.videos.sumOf { it.currentCount } else 0, r.longestMs).map { tip ->
        val id = when (tip) {
            ReportTip.APP_LIMIT -> R.string.wb_tip_app
            ReportTip.PURPOSE -> R.string.wb_tip_purpose
            ReportTip.WIND_DOWN -> R.string.wb_tip_wind_down
            ReportTip.KEEP_EVENING -> R.string.wb_tip_evening
            ReportTip.SHORT_CAP -> R.string.wb_tip_short_cap
            ReportTip.SESSION_BREAK -> R.string.wb_tip_session
            ReportTip.SMALL_GOAL -> R.string.wb_tip_goal
        }
        if (tip == ReportTip.APP_LIMIT) c.getString(id, r.apps.first { !it.productive }.label) else c.getString(id)
    }
}
