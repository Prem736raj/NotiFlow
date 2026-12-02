package com.premraj.notiflow.wellbeing.shortvideo

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.*
import java.time.*
import com.premraj.notiflow.wellbeing.data.WellbeingDatabase

@Entity(tableName = "short_video_events", indices = [Index("timestamp")])
data class ShortVideoEvent(@PrimaryKey(autoGenerate = true) val id: Long = 0, val packageName: String,
    val timestamp: Long, val kind: String, val detectorVersion: Int = 1)
@Entity(tableName = "video_mode_sessions", indices = [Index("startMs")])
data class VideoModeSession(@PrimaryKey(autoGenerate = true) val id: Long = 0, val packageName: String,
    val mode: String, val startMs: Long, val endMs: Long)
@Dao
interface ShortVideoDao {
    @Insert suspend fun event(event: ShortVideoEvent)
    @Insert suspend fun session(session: VideoModeSession): Long
    @Query("UPDATE video_mode_sessions SET endMs = :end WHERE id = :id AND packageName = :pkg AND mode = :mode AND startMs = :start AND endMs <= :end")
    suspend fun checkpoint(id: Long, pkg: String, mode: String, start: Long, end: Long): Int
    @Query("SELECT * FROM short_video_events WHERE timestamp >= :since ORDER BY timestamp")
    fun events(since: Long): Flow<List<ShortVideoEvent>>
    @Query("SELECT * FROM video_mode_sessions WHERE endMs > :since")
    fun sessions(since: Long): Flow<List<VideoModeSession>>
    @Query("SELECT * FROM video_mode_sessions WHERE id = :id")
    suspend fun sessionById(id: Long): VideoModeSession?
    @Query("DELETE FROM short_video_events") suspend fun clearEvents()
    @Query("SELECT * FROM short_video_events WHERE timestamp >= :start AND timestamp < :end")
    suspend fun reportEvents(start: Long, end: Long): List<ShortVideoEvent>
    @Query("DELETE FROM video_mode_sessions") suspend fun clearSessions()
    @Transaction suspend fun clear() { clearEvents(); clearSessions() }
}
private val Context.shortPrefs by preferencesDataStore("short_video")
data class ShortOptions(val enabled: Boolean = false, val overlay: Boolean = false, val debug: Boolean = false)
@Singleton
class ShortSettings @Inject constructor(@ApplicationContext private val context: Context) {
    val options = context.shortPrefs.data.map { ShortOptions(it[booleanPreferencesKey("enabled")] == true,
        it[booleanPreferencesKey("overlay")] == true, it[booleanPreferencesKey("debug")] == true) }
    suspend fun set(key: String, value: Boolean) { context.shortPrefs.edit { it[booleanPreferencesKey(key)] = value } }
}
data class VideoTotals(val pkg: String, val today: Int, val week: Int, val month: Int,
    val longToday: Int, val shortMs: Long, val normalMs: Long, val legacyEvents: Boolean = false)
@Singleton
class ShortVideoRepository @Inject constructor(private val db: WellbeingDatabase,
    @ApplicationContext private val context: Context, private val settings: ShortSettings) {
    private val dao = db.shortVideoDao()
    private val writes = Mutex()
    @Volatile private var epoch = 0L
    val error = MutableStateFlow<String?>(null)
    val revision = MutableStateFlow(0L)
    /** Await durable writes before accepting the engine decision. No lossy in-memory queue. */
    suspend fun record(pkg: String, at: Long, decision: CounterDecision,
        checkpoint: ModeCheckpoint?, rowId: Long?): Long? {
        val capturedEpoch = epoch
        return writes.withLock {
            if (capturedEpoch != epoch || !settings.options.first().enabled) return@withLock null
            try {
                val result = db.withTransaction {
                    if (decision.short) dao.event(ShortVideoEvent(packageName = pkg, timestamp = at, kind = "SHORT", detectorVersion = 2))
                    if (decision.long) dao.event(ShortVideoEvent(packageName = pkg, timestamp = at, kind = "LONG", detectorVersion = 2))
                    checkpoint?.let { point ->
                        require(point.pkg == pkg && point.endMs > point.startMs)
                        if (rowId != null) {
                            check(dao.checkpoint(rowId, pkg, point.mode, point.startMs, point.endMs) == 1)
                            rowId
                        } else dao.session(VideoModeSession(packageName = pkg, mode = point.mode,
                            startMs = point.startMs, endMs = point.endMs))
                    } ?: rowId
                }
                error.value = null
                revision.value++
                runCatching { com.premraj.notiflow.wellbeing.reduction.WellbeingWidget.update(context) }
                result
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                error.value = "Local counter storage failed; totals may be incomplete."
                throw failure
            }
        }
    }
    suspend fun clear() = writes.withLock {
        // An observation already waiting for this lock belongs to the deleted history.
        epoch++
        try {
            db.withTransaction { dao.clear(); db.reports().clear() }
            error.value = null
            revision.value++
            runCatching { com.premraj.notiflow.wellbeing.reduction.WellbeingWidget.update(context, force = true) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error.value = "Local counter storage failed; totals may be incomplete." }
    }
    // A periodic UI tick recomputes local calendar boundaries across midnight/DST.
    @OptIn(ExperimentalCoroutinesApi::class)
    fun totals(): Flow<List<VideoTotals>> = flow {
        while (true) { val zone = ZoneId.systemDefault(); emit(LocalDate.now(zone) to zone); delay(30_000) }
    }.distinctUntilChanged().flatMapLatest { (date, zone) ->
        fun start(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val today = start(date)
        val week = start(date.with(java.time.DayOfWeek.MONDAY))
        val month = start(date.withDayOfMonth(1))
        val since = minOf(week, month)
        combine(dao.events(since), dao.sessions(today)) { events, sessions ->
            VideoTotalsCalculator.calculate(events, sessions, date, zone)
        }
    }
}
