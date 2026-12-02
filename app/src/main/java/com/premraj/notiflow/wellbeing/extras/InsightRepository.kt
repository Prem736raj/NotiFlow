package com.premraj.notiflow.wellbeing.extras

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.room.*
import com.premraj.notiflow.wellbeing.data.*
import com.premraj.notiflow.wellbeing.domain.*
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import java.time.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Entity(tableName = "wellbeing_baseline")
data class BaselineRecord(@PrimaryKey val id: Int = 1, val startDay: String, val endDay: String,
    val zone: String, val totalMs: Long, val savedAt: Long) {
    fun value() = UsageBaseline(LocalDate.parse(startDay), LocalDate.parse(endDay), zone, totalMs)
}
@Dao interface InsightDao {
    @Query("SELECT * FROM wellbeing_baseline WHERE id = 1") suspend fun baseline(): BaselineRecord?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(row: BaselineRecord)
    @Query("DELETE FROM wellbeing_baseline") suspend fun clear()
    @Query("SELECT * FROM usage_sessions WHERE endMs > :start AND startMs < :end ORDER BY startMs")
    suspend fun sessions(start: Long, end: Long): List<UsageSession>
}
data class InsightSnapshot(val triggers: TriggerInsights, val labels: Map<String, String>,
    val candidate: UsageBaseline?, val baseline: UsageBaseline?, val reclaimed: ReclaimedTime, val usageAccess: Boolean, val recordedDays: Int = 0)

@Singleton
class InsightRepository @Inject constructor(@ApplicationContext private val context: Context,
    private val db: WellbeingDatabase, private val settings: WellbeingSettings, private val usage: WellbeingRepository) {
    private fun List<DailyStats>.insightDays() = map { InsightDay(LocalDate.parse(it.day), it.startMs, it.endMs, it.totalMs) }
    suspend fun read(today: LocalDate = LocalDate.now(), now: Long = System.currentTimeMillis()): InsightSnapshot = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        fun epoch(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val from = epoch(today.minusDays(7)); val start = epoch(today.minusDays(6))
        val until = minOf(now, epoch(today.plusDays(1)))
        val snapshot = db.withTransaction {
            Triple(db.insights().sessions(start, until), db.dao().deviceEvents(start, until),
                db.dao().days(from, epoch(today.plusDays(1))) to db.insights().baseline())
        }
        val excluded = mutableSetOf(context.packageName, "android", "com.android.systemui", "com.android.settings",
            "com.android.permissioncontroller", "com.google.android.permissioncontroller")
        @Suppress("DEPRECATION")
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .mapTo(excluded) { it.activityInfo.packageName }
        val labels = mutableMapOf<String, String>(); val unproductive = mutableSetOf<String>()
        snapshot.first.map { it.packageName }.distinct().forEach { pkg ->
            val info = runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
            labels[pkg] = info?.let { context.packageManager.getApplicationLabel(it).toString() } ?: pkg
            val fallback = when (info?.category) {
                ApplicationInfo.CATEGORY_PRODUCTIVITY -> AppCategory.PRODUCTIVE
                ApplicationInfo.CATEGORY_SOCIAL -> AppCategory.SOCIAL
                ApplicationInfo.CATEGORY_VIDEO -> AppCategory.VIDEO
                ApplicationInfo.CATEGORY_GAME -> AppCategory.GAMES
                else -> AppCategory.OTHER
            }
            if (!settings.productive(settings.category(pkg, fallback))) unproductive += pkg
        }
        val days = snapshot.third.first.insightDays(); val baseline = snapshot.third.second?.value()
        InsightSnapshot(InsightEngine.triggers(snapshot.first.map { UsageSlice(it.packageName, it.startMs, it.endMs) },
            snapshot.second.filter { it.kind == "UNLOCK" }.map { it.timestamp }, excluded, unproductive, start, until, zone),
            labels, InsightEngine.baseline(today, zone, days), baseline, InsightEngine.reclaimed(today, zone, days, baseline),
            settings.consent() && usage.hasAccess(), InsightEngine.recordedDays(today, zone, days))
    }
    suspend fun saveBaseline(today: LocalDate = LocalDate.now()) = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        db.withTransaction {
            val days = db.dao().days(today.minusDays(7).atStartOfDay(zone).toInstant().toEpochMilli(),
                today.atStartOfDay(zone).toInstant().toEpochMilli()).insightDays()
            val value = checkNotNull(InsightEngine.baseline(today, zone, days)) { "Incomplete baseline week" }
            db.insights().save(BaselineRecord(startDay = value.start.toString(), endDay = value.end.toString(), zone = value.zone,
                totalMs = value.totalMs, savedAt = System.currentTimeMillis()))
        }
    }
    suspend fun removeBaseline() = db.insights().clear()
}
