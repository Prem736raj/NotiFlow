package com.premraj.notiflow.wellbeing.protection

import androidx.room.*
import com.premraj.notiflow.wellbeing.data.WellbeingDatabase
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.*

@Entity(tableName = "blocks", primaryKeys = ["day", "reason"])
data class BlockCount(val day: String, val reason: String, val count: Long)
@Dao
abstract class BlockDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insert(row: BlockCount)
    @Query("UPDATE blocks SET count = count + 1 WHERE day = :day AND reason = :reason") abstract suspend fun increment(day: String, reason: String)
    @Transaction open suspend fun record(day: String, reason: String) { insert(BlockCount(day, reason, 0)); increment(day, reason) }
    @Query("SELECT * FROM blocks WHERE day >= :start AND day < :end ORDER BY day, reason") abstract suspend fun range(start: String, end: String): List<BlockCount>
    @Query("SELECT * FROM blocks ORDER BY day DESC") abstract fun history(): Flow<List<BlockCount>>
    @Query("DELETE FROM blocks") abstract suspend fun clear()
}
@Singleton
class BlockRepository @Inject constructor(private val db: WellbeingDatabase, private val settings: ProtectionSettings) {
    private val mutex = Mutex()
    private val recent = linkedMapOf<Int, Long>() // In-memory fingerprints only, removed after ten seconds.
    val counts = db.blocks().history()
    suspend fun record(reason: String, transientIdentity: String, now: Long = System.currentTimeMillis()) = mutex.withLock {
        require(reason in setOf("DNS", "BROWSER"))
        recent.entries.removeAll { now - it.value !in 0..10_000 }
        val key = transientIdentity.hashCode()
        if (recent.containsKey(key)) return@withLock
        if (recent.size >= 256) recent.remove(recent.keys.first())
        recent[key] = now
        db.blocks().record(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toString(), reason)
        settings.setLong("cleanSince", now)
    }
    suspend fun clear() = mutex.withLock {
        db.withTransaction { db.blocks().clear(); db.reports().clear() }; recent.clear(); settings.setLong("cleanSince", System.currentTimeMillis())
    }
}
