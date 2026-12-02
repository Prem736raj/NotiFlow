package com.premraj.notiflow.wellbeing.reduction

import com.premraj.notiflow.wellbeing.data.WellbeingDatabase
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Singleton
class GoalRepository @Inject constructor(private val db: WellbeingDatabase, private val settings: ReductionSettings) {
    suspend fun read(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis()): GoalProgress = withContext(Dispatchers.IO) {
        val rows = db.dao().days(today.minusDays(370).atStartOfDay(zone).toInstant().toEpochMilli(),
            today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()).mapNotNull { row ->
            runCatching { GoalDay(LocalDate.parse(row.day), row.startMs, row.endMs, row.totalMs) }.getOrNull()
        }
        GoalEngine.calculate(today, zone, rows, settings.options.first().weeklyReduction, nowMs)
    }
}
