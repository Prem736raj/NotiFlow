package com.premraj.notiflow.wellbeing.reports

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.R
import com.premraj.notiflow.wellbeing.data.WellbeingSettings
import com.premraj.notiflow.wellbeing.extras.WellbeingLocales
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

class ReportNotifier(private val context: Context, private val settings: WellbeingSettings) {
    suspend fun post(report: ReportData): Boolean = delivery.withLock {
        if (!settings.consent() || !settings.reportNotifications()) return@withLock false
        val key = ReportRepository.key(report.window, ZoneId.of(report.zone))
        val oldKey = "${report.window.period}:${report.window.start}"
        if (settings.reportNotified(key) || settings.reportNotified(oldKey)) return@withLock false
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return@withLock false
        val manager = context.getSystemService(NotificationManager::class.java)
        val local = WellbeingLocales.saved(context)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,
            local.getString(R.string.wb_reports_wellbeing_reports), NotificationManager.IMPORTANCE_LOW))
        if (!manager.areNotificationsEnabled() || manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE)
            return@withLock false
        val open = PendingIntent.getActivity(context, 6803 + report.window.period.ordinal,
            openIntent(context, report), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Recheck opt-in immediately before posting. Never include usage values in the notification.
        if (!settings.consent() || !settings.reportNotifications()) return@withLock false
        manager.notify(6803 + report.window.period.ordinal, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notiflow)
            .setContentTitle(local.getString(R.string.wb_report_ready, local.getString(ReportPresentation.period(report.window.period))))
            .setContentText(local.getString(R.string.wb_report_ready_body))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build())
        settings.markReportNotified(key)
        true
    }
    companion object {
        const val CHANNEL = "wellbeing-reports"
        private val delivery = Mutex()
        fun openIntent(context: Context, report: ReportData) = Intent(context, MainActivity::class.java)
            .setAction("${context.packageName}.report.${report.window.period.name}")
            .putExtra(MainActivity.EXTRA_OPEN_REPORT, report.window.period.name)
            .putExtra(MainActivity.EXTRA_REPORT_KEY, ReportRepository.key(report.window, ZoneId.of(report.zone)))
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
