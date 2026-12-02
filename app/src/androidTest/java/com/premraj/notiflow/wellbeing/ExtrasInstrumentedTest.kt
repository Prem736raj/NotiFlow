package com.premraj.notiflow.wellbeing

import android.app.UiAutomation
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.view.accessibility.AccessibilityNodeInfo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.premraj.notiflow.R
import com.premraj.notiflow.appGraph
import com.premraj.notiflow.data.AppThemeMode
import com.premraj.notiflow.wellbeing.data.*
import com.premraj.notiflow.wellbeing.extras.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExtrasInstrumentedTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    @Test fun liveCounterNotificationFollowsSavedLanguageAndKeepsStopAction() = runBlocking {
        val settings = ExtrasSettings(context); val before = settings.flow.first()
        val shorts = com.premraj.notiflow.wellbeing.shortvideo.ShortSettings(context)
        val previousShorts = shorts.options.first()
        val service = android.content.Intent(context, com.premraj.notiflow.wellbeing.shortvideo.LiveCounterService::class.java)
        var activity: ActivityScenario<HabitActivity>? = null
        try {
            settings.language("hi"); shorts.set("enabled", true)
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            if (android.os.Build.VERSION.SDK_INT >= 33) automation.executeShellCommand(
                "pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS").use {
                java.io.FileInputStream(it.fileDescriptor).use { input -> input.readBytes() }
            }
            activity = ActivityScenario.launch(HabitActivity::class.java)
            activity.onActivity { androidx.core.content.ContextCompat.startForegroundService(it, service) }
            val manager = context.getSystemService(android.app.NotificationManager::class.java)
            suspend fun title(expected: String): android.app.Notification = withTimeout(20_000) {
                while (true) {
                    val notice = manager.activeNotifications.firstOrNull { it.id == 6802 }?.notification
                    if (notice?.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() == expected) return@withTimeout notice
                    delay(100)
                }
                @Suppress("UNREACHABLE_CODE") error("No notification")
            }
            val hindi = title("छोटे वीडियो की गिनती · आज")
            assertEquals("गिनती बंद करें", hindi.actions.single().title.toString())
            settings.language("en")
            val english = title("Short-video counter · today")
            assertEquals("Stop counting", english.actions.single().title.toString())
            english.actions.single().actionIntent.send()
            withTimeout(10_000) { while (shorts.options.first().enabled) delay(100) }
        } finally {
            context.stopService(service); activity?.close()
            shorts.set("enabled", previousShorts.enabled); settings.language(before.language)
        }
    }
    @Test fun baselinePersistsAndUsageClearDeletesItWithoutLosingProtectionCounts() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, WellbeingDatabase::class.java).build()
        try {
            val settings = WellbeingSettings(context)
            val usage = WellbeingRepository(context, db.dao(), settings)
            val repo = InsightRepository(context, db, settings, usage)
            val today = LocalDate.now(); val zone = ZoneId.systemDefault()
            for (i in 1L..7) {
                val date = today.minusDays(i); val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
                val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                db.dao().replaceDay(DailyStats(date.toString(), start, end, 3_600_000),
                    listOf(UsageSession("synthetic.reader", start + 1000, start + 3_601_000)))
            }
            val unlock = today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() + 1000
            db.dao().record(DeviceEvent(unlock, "UNLOCK"))
            repo.saveBaseline(today)
            assertEquals(7 * 3_600_000L, db.insights().baseline()!!.totalMs)
            val read = repo.read(today)
            assertEquals(1, read.triggers.matchedUnlocks)
            assertEquals(6, read.recordedDays) // Seven completed baseline days; trigger window includes today instead of day -7.
            val startToday = today.atStartOfDay(zone).toInstant().toEpochMilli()
            db.dao().putStats(DailyStats(today.toString(), startToday, startToday + 1000, 0))
            assertEquals(7, repo.read(today).recordedDays)
            assertEquals(7 * 3_600_000L, db.insights().baseline()!!.totalMs)
            assertEquals(ReclaimedState.NEED_LATER_WEEK, read.reclaimed.state)
            db.dao().clearStats()
            try { repo.saveBaseline(today); fail("Incomplete week must not replace baseline") } catch (_: IllegalStateException) { }
            assertNotNull(db.insights().baseline())
            db.blocks().record(today.toString(), "DNS")
            usage.clear()
            assertNull(db.insights().baseline()); assertEquals(1L, db.blocks().history().first().single().count)
        } finally { db.close() }
    }
    @Test fun repositoryUsesFrozenBaselineAndRejectsPartialOrZeroComparisonWeeks() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, WellbeingDatabase::class.java).build()
        try {
            val settings = WellbeingSettings(context)
            val repo = InsightRepository(context, db, settings, WellbeingRepository(context, db.dao(), settings))
            val today = LocalDate.now(); val zone = ZoneId.systemDefault()
            suspend fun seed(end: LocalDate, total: Long) {
                for (i in 1L..7) {
                    val date = end.minusDays(i)
                    db.dao().putStats(DailyStats(date.toString(), date.atStartOfDay(zone).toInstant().toEpochMilli(),
                        date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), total))
                }
            }
            seed(today.minusDays(7), 3_600_000)
            repo.saveBaseline(today.minusDays(7))
            seed(today, 1_800_000)
            assertEquals(7 * 1_800_000L, repo.read(today).reclaimed.savedMs)
            val frozen = db.insights().baseline()!!
            seed(today, 7_200_000)
            assertEquals(-7 * 3_600_000L, repo.read(today).reclaimed.savedMs)
            assertEquals(frozen, db.insights().baseline())
            val yesterday = today.minusDays(1)
            val start = yesterday.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = today.atStartOfDay(zone).toInstant().toEpochMilli()
            db.dao().putStats(DailyStats(yesterday.toString(), start, end - 1, 1000))
            assertEquals(ReclaimedState.INCOMPLETE, repo.read(today).reclaimed.state)
            db.dao().putStats(DailyStats(yesterday.toString(), start, end, 0))
            assertEquals(ReclaimedState.INCOMPLETE, repo.read(today).reclaimed.state)
            seed(today, 1_800_000)
            db.insights().save(frozen.copy(zone = if (zone.id == "UTC") "Asia/Kolkata" else "UTC"))
            assertEquals(ReclaimedState.ZONE_CHANGED, repo.read(today).reclaimed.state)
        } finally { db.close() }
    }
    @Test fun versionFourUpgradeRetainsHistoryAndBaselineSurvivesDatabaseReopen() = runBlocking {
        val name = "extras-upgrade-${UUID.randomUUID()}.db"
        val baseline = BaselineRecord(startDay = "2026-10-12", endDay = "2026-10-19",
            zone = "Asia/Kolkata", totalMs = 25_200_000, savedAt = 100)
        // Frozen version-four schema: do not create the fixture using current migrations.
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
            listOf(
                "CREATE TABLE usage_sessions (packageName TEXT NOT NULL, startMs INTEGER NOT NULL, endMs INTEGER NOT NULL, PRIMARY KEY(packageName,startMs))",
                "CREATE INDEX index_usage_sessions_startMs ON usage_sessions(startMs)",
                "CREATE TABLE daily_stats (day TEXT NOT NULL PRIMARY KEY, startMs INTEGER NOT NULL, endMs INTEGER NOT NULL, totalMs INTEGER NOT NULL)",
                "CREATE TABLE device_events (timestamp INTEGER NOT NULL, kind TEXT NOT NULL, PRIMARY KEY(timestamp,kind))",
                "CREATE TABLE short_video_events (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, packageName TEXT NOT NULL, timestamp INTEGER NOT NULL, kind TEXT NOT NULL, detectorVersion INTEGER NOT NULL)",
                "CREATE INDEX index_short_video_events_timestamp ON short_video_events(timestamp)",
                "CREATE TABLE video_mode_sessions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, packageName TEXT NOT NULL, mode TEXT NOT NULL, startMs INTEGER NOT NULL, endMs INTEGER NOT NULL)",
                "CREATE INDEX index_video_mode_sessions_startMs ON video_mode_sessions(startMs)",
                "CREATE TABLE wellbeing_reports (reportKey TEXT NOT NULL PRIMARY KEY, createdAt INTEGER NOT NULL, payload TEXT NOT NULL)",
                "CREATE TABLE blocks (day TEXT NOT NULL, reason TEXT NOT NULL, count INTEGER NOT NULL, PRIMARY KEY(day,reason))"
            ).forEach(old::execSQL)
            old.execSQL("INSERT INTO usage_sessions VALUES ('synthetic.reader',10,20)")
            old.execSQL("INSERT INTO daily_stats VALUES ('2026-10-18',0,100,10)")
            old.execSQL("INSERT INTO device_events VALUES (12,'UNLOCK')")
            old.execSQL("INSERT INTO short_video_events VALUES (1,'synthetic.video',14,'SHORT',1)")
            old.execSQL("INSERT INTO video_mode_sessions VALUES (1,'synthetic.video','SHORT',10,20)")
            old.execSQL("INSERT INTO wellbeing_reports VALUES ('retained-report',15,'retained-payload')")
            old.execSQL("INSERT INTO blocks VALUES ('2026-10-18','DNS',2)")
            old.version = 4
        }
        fun open() = Room.databaseBuilder(context, WellbeingDatabase::class.java, name)
            .addMigrations(WellbeingDatabase.MIGRATION_4_5).build()
        try {
            open().let { db ->
                try {
                    assertNull(db.insights().baseline())
                    assertEquals("synthetic.reader", db.dao().sessions(0, 100).single().packageName)
                    assertEquals(10L, db.dao().days(0, 100).single().totalMs)
                    assertEquals("UNLOCK", db.dao().deviceEvents(0, 100).single().kind)
                    assertEquals(1, db.shortVideoDao().events(0).first().size)
                    assertEquals(1, db.shortVideoDao().sessions(0).first().size)
                    assertEquals("retained-payload", db.reports().get("retained-report")!!.payload)
                    assertEquals(2L, db.blocks().history().first().single().count)
                    db.insights().save(baseline)
                } finally { db.close() }
            }
            open().let { db ->
                try {
                    assertEquals(baseline, db.insights().baseline())
                    db.dao().clear()
                    assertNull(db.insights().baseline())
                    assertTrue(db.reports().history().first().isEmpty())
                    assertEquals(2L, db.blocks().history().first().single().count)
                    assertEquals(1, db.shortVideoDao().events(0).first().size)
                } finally { db.close() }
            }
        } finally { context.deleteDatabase(name) }
    }
    @Test fun languageAndHabitSurviveDataStoreReopenAndResourcesFormatBothLanguages() = runBlocking {
        val file = File(context.cacheDir, "extras-${UUID.randomUUID()}.preferences_pb")
        suspend fun open(body: suspend (ExtrasSettings) -> Unit) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try { body(ExtrasSettings(PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }))) }
            finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
        }
        try {
            open { it.language("hi"); it.habit(ReplacementHabit.READ) }
            open { assertEquals(ExtraOptions("hi", ReplacementHabit.READ), it.flow.first()) }
            val hi = WellbeingLocales.context(context, "hi"); val en = WellbeingLocales.context(context, "en")
            assertEquals("आदत की जगह नया कदम", hi.getString(R.string.wb_replace_habit))
            assertEquals("Replace the habit", en.getString(R.string.wb_replace_habit))
            assertTrue(hi.getString(R.string.wb_trigger_coverage, 2, 3).contains("अनलॉक"))
            assertTrue(en.getString(R.string.wb_trigger_coverage, 2, 3).contains("2 of 3"))
        } finally { file.delete() }
    }
    @Test fun hindiHabitScreenStartsBreathingAndPreservesActivityContextAndDarkPreference() = runBlocking {
        val automation = InstrumentationRegistry.getInstrumentation().getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val settings = ExtrasSettings(context); val old = settings.flow.first()
        val oldTheme = context.appGraph.preferences.appThemeMode
        var activity: ActivityScenario<HabitActivity>? = null
        @Suppress("DEPRECATION")
        fun find(text: String): AccessibilityNodeInfo? {
            fun visit(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
                if (node.text?.toString() == text || node.contentDescription?.toString() == text) return AccessibilityNodeInfo.obtain(node)
                if (depth > 25) return null
                for (i in 0 until minOf(node.childCount, 80)) {
                    val child = node.getChild(i) ?: continue
                    val found = visit(child, depth + 1); child.recycle()
                    if (found != null) return found
                }
                return null
            }
            val root = automation.rootInActiveWindow ?: return null
            return try { visit(root, 0) } finally { root.recycle() }
        }
        suspend fun await(text: String): AccessibilityNodeInfo = withTimeout(20_000) {
            var node = find(text)
            while (node == null) { delay(100); node = find(text) }
            node
        }
        try {
            settings.language("hi"); settings.habit(ReplacementHabit.BREATHE)
            context.appGraph.preferences.appThemeMode = AppThemeMode.DARK
            activity = ActivityScenario.launch(HabitActivity::class.java)
            activity.onActivity { assertSame(it, (WellbeingLocales.context(it, "hi") as ContextWrapper).baseContext) }
            await("आदत की जगह नया कदम")
            val start = await("शुरू करें")
            // Compose exposes the text as a child of the button's clickable semantics node.
            var target: AccessibilityNodeInfo? = start
            while (target != null && !target.isClickable) target = target.parent
            assertNotNull("Start must have a clickable button ancestor", target)
            assertTrue(target!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("साँस अंदर लें"); await("साँस बाहर छोड़ें")
            activity.recreate()
            await("फिर शुरू करें")
            assertEquals(AppThemeMode.DARK, context.appGraph.preferences.appThemeMode)
            if (InstrumentationRegistry.getArguments().getString("extrasPreview") == "true") {
                automation.takeScreenshot()?.let { bitmap ->
                    File(context.filesDir, "synthetic-hindi-habit.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
                }
            }
        } finally {
            activity?.close(); settings.language(old.language); settings.habit(old.habit)
            context.appGraph.preferences.appThemeMode = oldTheme
        }
    }
}
