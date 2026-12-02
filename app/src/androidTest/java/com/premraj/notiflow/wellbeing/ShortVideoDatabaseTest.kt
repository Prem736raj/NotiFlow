package com.premraj.notiflow.wellbeing

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.premraj.notiflow.wellbeing.data.WellbeingDatabase
import com.premraj.notiflow.wellbeing.shortvideo.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ShortVideoDatabaseTest {
    @Test fun deletingHistoryInvalidatesSamplesQueuedBeforeTheDeleteEvenIfReenabled() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, WellbeingDatabase::class.java).build()
        val settings = ShortSettings(context); val previous = settings.options.first()
        try {
            settings.set("enabled", true)
            val repo = ShortVideoRepository(db, context, settings)
            val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
            val blocker = async { db.withTransaction { entered.complete(Unit); release.await() } }
            entered.await()
            // Hold the first writer at Room, then queue delete followed by an old observation.
            val first = async(start = CoroutineStart.UNDISPATCHED) {
                repo.record(ResourceDetector.YOUTUBE, 10, CounterDecision(short = true), null, null)
            }
            val clear = async(start = CoroutineStart.UNDISPATCHED) { repo.clear() }
            val stale = async(start = CoroutineStart.UNDISPATCHED) {
                repo.record(ResourceDetector.YOUTUBE, 20, CounterDecision(short = true), null, null)
            }
            release.complete(Unit)
            blocker.await(); first.await(); clear.await(); stale.await()
            assertTrue(db.shortVideoDao().events(0).first().isEmpty())
            // A fresh sample after deletion is permitted when the user has re-enabled counting.
            repo.record(ResourceDetector.YOUTUBE, 30, CounterDecision(short = true), null, null)
            assertEquals(30L, db.shortVideoDao().events(0).first().single().timestamp)
        } finally { db.close(); settings.set("enabled", previous.enabled) }
    }
    @Test fun checkpointsAndCountsSurviveDatabaseReopenWithoutDuplicateIntervals() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "short-checkpoint-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, WellbeingDatabase::class.java, name).build()
        val settings = ShortSettings(context)
        val previous = settings.options.first()
        var db = open()
        try {
            settings.set("enabled", true)
            val repo = ShortVideoRepository(db, context, settings)
            val first = ModeCheckpoint(1, ResourceDetector.YOUTUBE, "SHORT", 10_000, 10_500)
            val id = repo.record(ResourceDetector.YOUTUBE, 10_000, CounterDecision(short = true), first, null)!!
            repo.record(ResourceDetector.YOUTUBE, 10_500, CounterDecision(), first.copy(endMs = 11_000), id)
            repo.record(ResourceDetector.YOUTUBE, 10_500, CounterDecision(), first.copy(endMs = 11_000), id)
            db.close(); db = open()
            assertEquals(1, db.shortVideoDao().events(0).first().size)
            assertEquals(2, db.shortVideoDao().events(0).first().single().detectorVersion)
            val sessions = db.shortVideoDao().sessions(0).first()
            assertEquals(1, sessions.size)
            assertEquals(1000L, sessions.single().endMs - sessions.single().startMs)
            val afterRestart = ShortVideoRepository(db, context, settings)
            afterRestart.record(ResourceDetector.YOUTUBE, 30_000, CounterDecision(),
                ModeCheckpoint(1, ResourceDetector.YOUTUBE, "SHORT", 30_000, 30_500), null)
            assertEquals(1500L, db.shortVideoDao().sessions(0).first().sumOf { it.endMs - it.startMs })
            settings.set("enabled", false)
            afterRestart.clear()
            afterRestart.record(ResourceDetector.YOUTUBE, 40_000, CounterDecision(short = true), first, null)
            assertTrue(db.shortVideoDao().events(0).first().isEmpty())
            assertTrue(db.shortVideoDao().sessions(0).first().isEmpty())
        } finally {
            db.close(); context.deleteDatabase(name)
            settings.set("enabled", previous.enabled)
        }
    }
    @Test fun failedCheckpointRollsBackTheCountInTheSameTransaction() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, WellbeingDatabase::class.java).build()
        val settings = ShortSettings(context); val previous = settings.options.first()
        try {
            settings.set("enabled", true)
            val repo = ShortVideoRepository(db, context, settings)
            var failed = false
            try {
                repo.record(ResourceDetector.YOUTUBE, 10, CounterDecision(short = true),
                    ModeCheckpoint(1, ResourceDetector.YOUTUBE, "SHORT", 10, 20), 999)
            } catch (_: IllegalStateException) { failed = true }
            assertTrue(failed)
            assertNotNull(repo.error.value)
            assertTrue(db.shortVideoDao().events(0).first().isEmpty())
            repo.record(ResourceDetector.YOUTUBE, 10, CounterDecision(short = true),
                ModeCheckpoint(1, ResourceDetector.YOUTUBE, "SHORT", 10, 20), null)
            assertNull(repo.error.value)
            assertEquals(1, db.shortVideoDao().events(0).first().size)
        } finally { db.close(); settings.set("enabled", previous.enabled) }
    }
    @Test fun eventsAndModeSessionsPersistAndClearIndependentlyOfScreenTime() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, WellbeingDatabase::class.java).build()
        try {
            val dao = db.shortVideoDao()
            dao.event(ShortVideoEvent(packageName = "yt", timestamp = 10, kind = "SHORT"))
            dao.event(ShortVideoEvent(packageName = "ig", timestamp = 20, kind = "SHORT"))
            dao.event(ShortVideoEvent(packageName = "yt", timestamp = 30, kind = "LONG"))
            dao.session(VideoModeSession(packageName = "yt", mode = "SHORT", startMs = 10, endMs = 100))
            assertEquals(listOf("yt", "ig", "yt"), dao.events(0).first().map { it.packageName })
            assertEquals(1, dao.events(25).first().size)
            assertEquals(1, dao.sessions(50).first().size)
            dao.clearEvents(); dao.clearSessions()
            assertTrue(dao.events(0).first().isEmpty())
            assertTrue(dao.sessions(0).first().isEmpty())
        } finally { db.close() }
    }
    @Test fun migrationPreservesVersionOneUsageHistory() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "wellbeing-migration-test.db"
        context.deleteDatabase(name)
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("CREATE TABLE usage_sessions (packageName TEXT NOT NULL, startMs INTEGER NOT NULL, endMs INTEGER NOT NULL, PRIMARY KEY(packageName,startMs))")
            db.execSQL("CREATE INDEX index_usage_sessions_startMs ON usage_sessions(startMs)")
            db.execSQL("CREATE TABLE daily_stats (day TEXT NOT NULL PRIMARY KEY, startMs INTEGER NOT NULL, endMs INTEGER NOT NULL, totalMs INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE device_events (timestamp INTEGER NOT NULL, kind TEXT NOT NULL, PRIMARY KEY(timestamp,kind))")
            db.execSQL("INSERT INTO usage_sessions VALUES ('retained', 10, 20)")
            db.version = 1
        }
        val db = Room.databaseBuilder(context, WellbeingDatabase::class.java, name)
            .addMigrations(WellbeingDatabase.MIGRATION_1_2, WellbeingDatabase.MIGRATION_2_3, WellbeingDatabase.MIGRATION_3_4, WellbeingDatabase.MIGRATION_4_5).build()
        try {
            assertEquals("retained", db.dao().sessions(0, 100).single().packageName)
            db.shortVideoDao().event(ShortVideoEvent(packageName = "yt", timestamp = 30, kind = "SHORT"))
            assertEquals(1, db.shortVideoDao().events(0).first().size)
        } finally { db.close(); context.deleteDatabase(name) }
    }
}
