package com.premraj.notiflow.wellbeing.reports

import android.content.Context
import androidx.room.*
import com.premraj.notiflow.wellbeing.data.*
import com.premraj.notiflow.wellbeing.domain.*
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.*
import java.time.*

@Entity(tableName = "wellbeing_reports")
data class StoredReport(@PrimaryKey val reportKey: String, val createdAt: Long, val payload: String)
@Dao interface ReportDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(report: StoredReport)
    @Query("SELECT * FROM wellbeing_reports ORDER BY createdAt DESC LIMIT 120") fun history(): Flow<List<StoredReport>>
    @Query("SELECT * FROM wellbeing_reports WHERE reportKey = :key LIMIT 1") suspend fun get(key: String): StoredReport?
    @Query("DELETE FROM wellbeing_reports") suspend fun clear()
}
object ReportCodec {
    fun encode(r: ReportData): String = JSONObject().apply {
        put("formatVersion", r.formatVersion); put("countVersion", ReportCountQuality.COUNT_VERSION); put("countQualityKnown", r.countQualityKnown)
        put("coverageVersion", if (r.coverageKnown) 1 else 0)
        put("period", r.window.period.name); put("start", r.window.start.toString()); put("end", r.window.end.toString())
        put("zone", r.zone); put("generated", r.generatedAt); put("total", r.totalMs); put("productive", r.productiveMs)
        put("pickups", r.pickups); put("unlocks", r.unlocks); put("longest", r.longestMs); put("night", r.nightMs)
        put("change", r.changePercent ?: JSONObject.NULL); put("score", r.score ?: JSONObject.NULL)
        put("observed", r.observedDays); put("previousDays", r.previousDays)
        put("blockedAttempts", r.blockedAttempts)
        put("apps", JSONArray().apply { r.apps.forEach { a -> put(JSONObject().apply {
            put("pkg", a.pkg); put("label", a.label); put("ms", a.millis); put("productive", a.productive)
        }) } })
        put("videos", JSONArray().apply { r.videos.forEach { a -> put(JSONObject().apply { put("pkg", a.pkg); put("count", a.count); put("legacy", a.legacyCount); put("unverified", a.unverifiedCount) }) } })
        put("tips", JSONArray(r.tips)); put("daily", JSONArray(r.dailyMs)); put("heat", JSONArray(r.heatMs))
    }.toString()
    fun decode(text: String): ReportData {
        val o = JSONObject(text)
        val version = o.optInt("formatVersion", 1)
        require(version in 1..2) { "Unsupported report format" }
        val qualityKnown = version == 2 && o.optInt("countVersion", 0) == ReportCountQuality.COUNT_VERSION && o.optBoolean("countQualityKnown", false)
        val coverageKnown = o.optInt("coverageVersion", 0) == 1
        fun longs(key: String): List<Long> = o.getJSONArray(key).let { a -> List(a.length()) { a.getLong(it) } }
        val apps = o.getJSONArray("apps").let { a -> List(a.length()) { i -> a.getJSONObject(i).let {
            ReportApp(it.getString("pkg"), it.getString("label"), it.getLong("ms"), it.getBoolean("productive"))
        } } }
        val videos = o.getJSONArray("videos").let { a -> List(a.length()) { i -> a.getJSONObject(i).let { ReportVideo(it.getString("pkg"), it.getInt("count"), if (qualityKnown) it.getInt("legacy") else 0, if (qualityKnown) it.getInt("unverified") else 0) } } }
        return ReportData(ReportWindow(ReportPeriod.valueOf(o.getString("period")), LocalDate.parse(o.getString("start")), LocalDate.parse(o.getString("end"))),
            o.getString("zone"), o.getLong("generated"), o.getLong("total"), o.getLong("productive"), apps, videos,
            o.getInt("pickups"), o.getInt("unlocks"), o.getLong("longest"), o.getLong("night"),
            if (!coverageKnown || o.isNull("change")) null else o.getDouble("change"), if (!coverageKnown || o.isNull("score")) null else o.getInt("score"),
            o.getJSONArray("tips").let { a -> List(a.length()) { a.getString(it) } }, longs("daily"), longs("heat"), o.getInt("observed"), o.getInt("previousDays"), o.optLong("blockedAttempts", 0), version, qualityKnown, coverageKnown)
    }
}
@Singleton
class ReportRepository @Inject constructor(@ApplicationContext private val context: Context,
    private val db: WellbeingDatabase, private val settings: WellbeingSettings) {
    private val mutex = Mutex()
    val history = db.reports().history()
    suspend fun load(key: String): ReportData? = withContext(Dispatchers.IO) {
        db.reports().get(key)?.let { ReportCodec.decode(it.payload) }
    }
    suspend fun generate(period: ReportPeriod, today: LocalDate = LocalDate.now()): ReportData = withContext(Dispatchers.IO) {
        mutex.withLock {
            val zone = ZoneId.systemDefault()
            val window = ReportWindow.completed(period, today)
            val previous = window.previous()
            fun epoch(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val start = epoch(window.start); val end = epoch(window.end); val before = epoch(previous.start)
            val snapshot = db.withTransaction {
                Triple(db.dao().sessions(before, end), db.dao().days(before, end),
                    db.dao().deviceEvents(start, end) to db.shortVideoDao().reportEvents(start, end))
            }
            val labels = mutableMapOf<String, String>(); val productive = mutableSetOf<String>()
            snapshot.first.map { it.packageName }.distinct().forEach { pkg ->
                val info = runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
                labels[pkg] = info?.let { context.packageManager.getApplicationLabel(it).toString() } ?: pkg
                val fallback = when (info?.category) {
                    android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY -> AppCategory.PRODUCTIVE
                    android.content.pm.ApplicationInfo.CATEGORY_SOCIAL -> AppCategory.SOCIAL
                    android.content.pm.ApplicationInfo.CATEGORY_VIDEO -> AppCategory.VIDEO
                    android.content.pm.ApplicationInfo.CATEGORY_GAME -> AppCategory.GAMES
                    else -> AppCategory.OTHER
                }
                if (settings.productive(settings.category(pkg, fallback))) productive += pkg
            }
            val rows = snapshot.first.map { UsageSlice(it.packageName, it.startMs, it.endMs) }
            val blockRows = db.blocks().range(window.start.toString(), window.end.toString())
            val observed = ReportCoverage.completeDays(window, zone, snapshot.second)
            val oldDays = ReportCoverage.completeDays(previous, zone, snapshot.second)
            val oldTotal = rows.sumOf { (minOf(start, it.end) - maxOf(before, it.start)).coerceAtLeast(0) }
            val events = ReportCountQuality.summarize(snapshot.third.second, start, end,
                com.premraj.notiflow.wellbeing.shortvideo.VideoDetectors.all.map { it.packageName })
            val report = ReportEngine.build(window, zone, rows, labels, productive, events,
                snapshot.third.first.count { it.kind == "PICKUP" }, snapshot.third.first.count { it.kind == "UNLOCK" },
                observed, oldDays, oldTotal, blockedAttempts = blockRows.sumOf { it.count })
            db.withTransaction {
                check(db.dao().sessions(before, end) == snapshot.first) { "Usage history changed; regenerate the report." }
                check(db.dao().days(before, end) == snapshot.second) { "Usage coverage changed; regenerate the report." }
                check(db.dao().deviceEvents(start, end) == snapshot.third.first) { "Pickup history changed; regenerate the report." }
                check(db.shortVideoDao().reportEvents(start, end) == snapshot.third.second) { "Video history changed; regenerate the report." }
                check(db.blocks().range(window.start.toString(), window.end.toString()) == blockRows) { "Block history changed; regenerate the report." }
                db.reports().save(StoredReport(key(report.window, zone), report.generatedAt, ReportCodec.encode(report)))
            }
            report
        }
    }
    companion object { fun key(window: ReportWindow, zone: ZoneId) = "${window.period}:${window.start}:${zone.id}" }
}
