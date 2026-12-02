package com.premraj.notiflow.wellbeing.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Process
import android.os.UserManager
import com.premraj.notiflow.wellbeing.domain.*
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class AppUsage(val packageName: String, val label: String, val durationMs: Long, val category: AppCategory)
data class WellbeingSnapshot(
    val apps: List<AppUsage> = emptyList(), val hourly: List<Long> = List(24) { 0L },
    val unlocks: Int = 0, val pickups: Int = 0,
    val productive: Set<AppCategory> = emptySet(), val collectedAt: Long = 0
) { val totalMs get() = apps.sumOf { it.durationMs } }

@Singleton
class WellbeingRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: WellbeingDao, val settings: WellbeingSettings
) {
    private val mutex = Mutex()
    fun hasAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }
    suspend fun refresh(date: LocalDate = LocalDate.now()): WellbeingSnapshot = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(settings.consent() && hasAccess()) { "Usage access is off. Enable it to see screen time." }
            check(context.getSystemService(UserManager::class.java).isUserUnlocked) { "Unlock your device to read usage history." }
            val zone = ZoneId.systemDefault()
            val today = date
            val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = minOf(System.currentTimeMillis(), today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            val signals = mutableListOf<UsageSignal>()
            val events = context.getSystemService(UsageStatsManager::class.java)
                .queryEvents(today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), end)
                ?: error("Android usage history is temporarily unavailable.")
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val kind = when (event.eventType) {
                    1 -> UsageKind.RESUME
                    2 -> UsageKind.PAUSE
                    16, 17 -> UsageKind.SCREEN_OFF
                    26, 27 -> UsageKind.SHUTDOWN // Startup also closes a stale session when shutdown was missed.
                    else -> null
                }
                if (kind != null) signals += UsageSignal(event.timeStamp, event.packageName.orEmpty(), kind)
            }
            val slices = UsageTimeline.reconstruct(signals, start, end)
            // Recheck after querying: never publish a stale dashboard after revocation.
            check(hasAccess() && settings.consent()) { "Usage access was disabled." }
            dao.replaceDay(DailyStats(today.toString(), start, end, slices.sumOf { it.end - it.start }),
                slices.map { UsageSession(it.packageName, it.start, it.end) })
            settings.usageRefreshed(System.currentTimeMillis())
            val apps = slices.groupBy { it.packageName }.map { (pkg, list) ->
                val info = runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
                val label = info?.let { context.packageManager.getApplicationLabel(it).toString() } ?: pkg
                val fallback = when (info?.category) {
                    ApplicationInfo.CATEGORY_SOCIAL -> AppCategory.SOCIAL
                    ApplicationInfo.CATEGORY_VIDEO -> AppCategory.VIDEO
                    ApplicationInfo.CATEGORY_GAME -> AppCategory.GAMES
                    ApplicationInfo.CATEGORY_PRODUCTIVITY -> AppCategory.PRODUCTIVE
                    else -> AppCategory.OTHER
                }
                AppUsage(pkg, label, list.sumOf { it.end - it.start }, settings.category(pkg, fallback))
            }.sortedByDescending { it.durationMs }
            val device = dao.deviceEvents(start, end)
            WellbeingSnapshot(apps, UsageTimeline.hourly(slices, zone),
                device.count { it.kind == "UNLOCK" }, device.count { it.kind == "PICKUP" },
                AppCategory.entries.filter { settings.productive(it) }.toSet(), end)
        }
    }
    suspend fun recordDevice(kind: String, at: Long) = mutex.withLock {
        require(kind in setOf("PICKUP", "UNLOCK"))
        if (settings.captureEnabled() && settings.consent() && hasAccess()) {
            dao.record(DeviceEvent(at, kind)); true
        } else false
    }
    suspend fun updateWidget() { com.premraj.notiflow.wellbeing.reduction.WellbeingWidget.update(context, force = true) }
    suspend fun clear() = mutex.withLock {
        dao.clear()
        settings.clearCaptureHistory()
        java.io.File(context.cacheDir, "wellbeing_reports").listFiles()?.filter { it.isFile }?.forEach { it.delete() }
    }
}
