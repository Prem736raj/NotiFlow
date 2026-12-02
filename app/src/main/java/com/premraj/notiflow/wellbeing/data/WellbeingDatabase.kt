package com.premraj.notiflow.wellbeing.data

import androidx.room.*

@Entity(tableName = "usage_sessions", primaryKeys = ["packageName", "startMs"], indices = [Index("startMs")])
data class UsageSession(val packageName: String, val startMs: Long, val endMs: Long)
@Entity(tableName = "daily_stats")
data class DailyStats(@PrimaryKey val day: String, val startMs: Long, val endMs: Long, val totalMs: Long)
@Entity(tableName = "device_events", primaryKeys = ["timestamp", "kind"])
data class DeviceEvent(val timestamp: Long, val kind: String)

@Dao
abstract class WellbeingDao {
    @Query("SELECT * FROM usage_sessions WHERE startMs >= :start AND startMs < :end ORDER BY startMs")
    abstract suspend fun sessions(start: Long, end: Long): List<UsageSession>
    @Query("DELETE FROM usage_sessions WHERE startMs >= :start AND startMs < :end")
    abstract suspend fun deleteSessions(start: Long, end: Long)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putSessions(items: List<UsageSession>)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putStats(stats: DailyStats)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun record(event: DeviceEvent)
    @Query("SELECT * FROM device_events WHERE timestamp >= :start AND timestamp < :end")
    abstract suspend fun deviceEvents(start: Long, end: Long): List<DeviceEvent>
    @Query("SELECT * FROM daily_stats WHERE startMs >= :start AND startMs < :end")
    abstract suspend fun days(start: Long, end: Long): List<DailyStats>
    @Query("DELETE FROM usage_sessions") abstract suspend fun clearSessions()
    @Query("DELETE FROM daily_stats") abstract suspend fun clearStats()
    @Query("DELETE FROM device_events") abstract suspend fun clearEvents()
    @Query("DELETE FROM wellbeing_reports") abstract suspend fun clearReports()
    @Query("DELETE FROM wellbeing_baseline") abstract suspend fun clearBaseline()
    @Transaction
    open suspend fun replaceDay(stats: DailyStats, sessions: List<UsageSession>) {
        deleteSessions(stats.startMs, stats.endMs)
        putSessions(sessions)
        putStats(stats)
    }
    @Transaction
    open suspend fun clear() { clearSessions(); clearStats(); clearEvents(); clearReports(); clearBaseline() }
}

@Database(entities = [UsageSession::class, DailyStats::class, DeviceEvent::class,
    com.premraj.notiflow.wellbeing.shortvideo.ShortVideoEvent::class,
    com.premraj.notiflow.wellbeing.shortvideo.VideoModeSession::class,
    com.premraj.notiflow.wellbeing.reports.StoredReport::class,
    com.premraj.notiflow.wellbeing.protection.BlockCount::class,
    com.premraj.notiflow.wellbeing.extras.BaselineRecord::class], version = 5, exportSchema = true)
abstract class WellbeingDatabase : RoomDatabase() {
    abstract fun dao(): WellbeingDao
    abstract fun shortVideoDao(): com.premraj.notiflow.wellbeing.shortvideo.ShortVideoDao
    abstract fun reports(): com.premraj.notiflow.wellbeing.reports.ReportDao
    abstract fun blocks(): com.premraj.notiflow.wellbeing.protection.BlockDao
    abstract fun insights(): com.premraj.notiflow.wellbeing.extras.InsightDao
    companion object {
        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS wellbeing_baseline (id INTEGER NOT NULL PRIMARY KEY, startDay TEXT NOT NULL, endDay TEXT NOT NULL, zone TEXT NOT NULL, totalMs INTEGER NOT NULL, savedAt INTEGER NOT NULL)")
            }
        }
        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS blocks (day TEXT NOT NULL, reason TEXT NOT NULL, count INTEGER NOT NULL, PRIMARY KEY(day,reason))")
            }
        }
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS wellbeing_reports (reportKey TEXT NOT NULL PRIMARY KEY, createdAt INTEGER NOT NULL, payload TEXT NOT NULL)")
            }
        }
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS short_video_events (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, packageName TEXT NOT NULL, timestamp INTEGER NOT NULL, kind TEXT NOT NULL, detectorVersion INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_short_video_events_timestamp ON short_video_events(timestamp)")
                db.execSQL("CREATE TABLE IF NOT EXISTS video_mode_sessions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, packageName TEXT NOT NULL, mode TEXT NOT NULL, startMs INTEGER NOT NULL, endMs INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_video_mode_sessions_startMs ON video_mode_sessions(startMs)")
            }
        }
    }
}
