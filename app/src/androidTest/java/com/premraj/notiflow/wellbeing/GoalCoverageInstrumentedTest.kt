package com.premraj.notiflow.wellbeing

import android.content.Context
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.premraj.notiflow.wellbeing.data.*
import com.premraj.notiflow.wellbeing.reduction.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.*

@RunWith(AndroidJUnit4::class)
class GoalCoverageInstrumentedTest {
    @Test fun roomEndpointsReachGoalsAndRefreshCannotAwardPartialDayStreaks() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, WellbeingDatabase::class.java).build()
        val file = context.preferencesDataStoreFile("goal-coverage-${System.nanoTime()}")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settings = ReductionSettings(PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }))
        val today = LocalDate.of(2026, 10, 29)
        val monday = today.with(DayOfWeek.MONDAY)
        val zone = ZoneId.of("Asia/Kolkata")
        val now = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        fun row(date: LocalDate, used: Long) = DailyStats(date.toString(),
            date.atStartOfDay(zone).toInstant().toEpochMilli(),
            date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), used)
        val repository = GoalRepository(db, settings)
        try {
            for (i in 1L..7L) db.dao().putStats(row(monday.minusDays(i), 100_000))
            for (i in 0L..2L) db.dao().putStats(row(monday.plusDays(i), 80_000))
            db.dao().putStats(row(today, 30_000).copy(endMs = now))
            val initial = repository.read(today, zone, now)
            assertEquals(85_000L, initial.targetDailyMs)
            assertEquals(3, initial.streak)
            assertEquals(270_000L, initial.weekUsedMs)
            val yesterday = row(today.minusDays(1), 80_000)
            db.dao().putStats(yesterday.copy(endMs = yesterday.endMs - 1))
            assertEquals(0, repository.read(today, zone, now).streak)
            assertEquals(270_000L, repository.read(today, zone, now).weekUsedMs)
            val lastBaseline = row(monday.minusDays(1), 100_000)
            db.dao().putStats(lastBaseline.copy(endMs = lastBaseline.endMs - 1))
            assertNull(repository.read(today, zone, now).targetDailyMs)
            db.dao().putStats(lastBaseline)
            settings.update { it.copy(weeklyReduction = 30) }
            assertEquals(70_000L, repository.read(today, zone, now).targetDailyMs)
            db.dao().putStats(row(monday, 80_000).copy(day = "malformed"))
            assertEquals(270_000L, repository.read(today, zone, now).weekUsedMs)
            db.dao().clearStats()
            assertNull(repository.read(today, zone, now).baselineDailyMs)
        } finally {
            db.close(); scope.cancel(); scope.coroutineContext[Job]?.join(); file.delete()
        }
    }
}
