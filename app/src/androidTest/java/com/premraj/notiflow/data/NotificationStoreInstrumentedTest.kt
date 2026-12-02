package com.premraj.notiflow.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.premraj.notiflow.work.WorkScheduler
import com.premraj.notiflow.intelligence.LocalIntelligence
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationStoreInstrumentedTest {
    @Test
    fun failedDatabaseOpenDuringStartupDoesNotPreventLaterReads() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "startup-retry-${java.util.UUID.randomUUID()}.db"
        fun setVersion(version: Int) {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { it.version = version }
        }
        try {
            setVersion(Int.MAX_VALUE)
            val store = NotificationStore(context, name)
            withTimeout(10_000L) { store.initialLoadComplete.first { it } }
            assertTrue(readNotificationData("Load test history") { store.historyCounts() }.isFailure)
            setVersion(0)
            assertEquals(0, store.historyCounts().all)
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun ignoredNotificationUpdateIsReportedAndDoesNotPretendToCapture() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "capture-failure-${java.util.UUID.randomUUID()}.db"
        val store = NotificationStore(context, name)
        store.initialLoadComplete.first { it }
        val classification = ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.NORMAL, 0.8f)
        val first = IncomingNotification("same-key", "example.chat", "Chat", "Original", null, null, 1000L)
        val id = store.upsertIncoming(first, classification, false, false)
        val db = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        try {
            db.execSQL("CREATE TRIGGER ignore_update BEFORE UPDATE ON notifications BEGIN SELECT RAISE(IGNORE); END")
            val failure = runCatching {
                store.upsertIncomingWithResult(first.copy(title = "Changed"), classification, false, false)
            }
            assertTrue(failure.isFailure)
            assertEquals("Original", store.get(id)!!.title)
            db.execSQL("DROP TRIGGER ignore_update")
            assertEquals(id, store.upsertIncoming(first.copy(title = "Changed"), classification, false, false))
            assertEquals("Changed", store.get(id)!!.title)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun expenseWriteFailureKeepsNotificationAndPriorExpense() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "expense-failure-${java.util.UUID.randomUUID()}.db"
        val store = NotificationStore(context, name)
        store.initialLoadComplete.first { it }
        val classification = ClassificationResult(NotificationCategory.PAYMENT, NotificationPriority.NORMAL, 0.8f)
        fun incoming(key: String, amount: Int) = IncomingNotification(
            key, "example.bank", "Bank", "Payment", "Rs $amount.00 debited from A/C XX1234 via UPI", null, 1000L
        )
        val db = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        try {
            val first = store.upsertIncomingWithResult(incoming("existing", 100), classification, false, true)
            assertFalse(first.expenseProcessingFailed)
            assertEquals(100.0, store.allItems().single().expenseTransaction!!.amount, 0.0)
            db.execSQL("CREATE TRIGGER reject_expense BEFORE INSERT ON expense_transactions BEGIN SELECT RAISE(ABORT, 'simulated expense failure'); END")

            val newAlert = store.upsertIncomingWithResult(incoming("new", 200), classification, false, true)
            assertTrue(newAlert.expenseProcessingFailed)
            assertEquals("new", store.get(newAlert.id)!!.notificationKey)
            assertEquals(1, store.expenseCount())

            val updated = store.upsertIncomingWithResult(incoming("existing", 500), classification, false, true)
            assertEquals(first.id, updated.id)
            assertTrue(updated.expenseProcessingFailed)
            val existing = store.allItems().single { it.id == first.id }
            assertTrue(existing.body!!.contains("500"))
            assertEquals(100.0, existing.expenseTransaction!!.amount, 0.0)

            db.execSQL("DROP TRIGGER reject_expense")
            val retry = store.upsertIncomingWithResult(incoming("new", 200), classification, false, true)
            assertFalse(retry.expenseProcessingFailed)
            assertEquals(newAlert.id, retry.id)
            assertEquals(2, store.expenseCount())
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun revisionSignalsChangesEvenWhenListSnapshotDoesNotChange() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        val initial = store.revision.value
        store.delete(-1)
        assertTrue(store.allItems().isEmpty())
        assertTrue(store.revision.value > initial)
        val id = store.upsertIncoming(
            IncomingNotification("revision", "example.chat", "Chat", "Hello", null, null, 1000),
            ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.NORMAL, 0.8f), false, false
        )
        val afterInsert = store.revision.value
        store.setState(id, NotificationState.DONE)
        assertTrue(store.revision.value > afterInsert)
        val afterEdit = store.revision.value
        store.clearAll()
        assertTrue(store.revision.value > afterEdit)
        assertTrue(store.allItems().isEmpty())
    }

    @Test
    fun allPagesIncludeActiveAndLaterInPostedOrderAcrossTies() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        val classification = ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.NORMAL, 0.8f)
        suspend fun add(key: String, time: Long): Long = store.upsertIncoming(
            IncomingNotification(key, "example.chat", "Chat", key, null, null, time),
            classification, isVip = false, expenseTrackingEnabled = false
        )
        val old = add("old", 100)
        val later = add("later", 200).also { store.setState(it, NotificationState.LATER) }
        val active = add("active", 200)
        val done = add("done", 300).also { store.setState(it, NotificationState.DONE) }
        val found = mutableListOf<Long>()
        var cursor: HistoryCursor? = null
        do {
            val page = store.historyPage(HomeSection.ALL, cursor, limit = 1)
            found.addAll(page.items.map { it.id })
            cursor = page.next
        } while (cursor != null)
        assertEquals(listOf(active, later, old), found)
        assertTrue(done !in found)
    }

    @Test
    fun pagedHistoryAndSearchAttachOnlyTheirMatchingExpenses() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        suspend fun add(key: String, time: Long, amount: Int?) = store.upsertIncoming(
            IncomingNotification(key, "example.bank", "Bank", key,
                amount?.let { "Rs $it.00 debited from A/C XX1234 via UPI" }, null, time),
            ClassificationResult(NotificationCategory.PAYMENT, NotificationPriority.NORMAL, 0.8f),
            isVip = false, expenseTrackingEnabled = true
        )
        val older = add("older", 100, 100)
        val plain = add("plain", 200, null)
        val newer = add("newer", 300, 300)
        val first = store.historyPage(HomeSection.ALL, null, limit = 2)
        assertEquals(listOf(newer, plain), first.items.map { it.id })
        assertEquals(300.0, first.items[0].expenseTransaction!!.amount, 0.001)
        assertEquals(null, first.items[1].expenseTransaction)
        val second = store.historyPage(HomeSection.ALL, first.next, limit = 2)
        assertEquals(listOf(older), second.items.map { it.id })
        assertEquals(100.0, second.items.single().expenseTransaction!!.amount, 0.001)
        val search = store.searchPage(null, limit = 2) { it.id != plain }
        assertEquals(listOf(newer, older), search.items.map { it.id })
        assertEquals(listOf(300.0, 100.0), search.items.map { it.expenseTransaction!!.amount })
        assertTrue(store.searchPage(null) { false }.items.isEmpty())
    }

    @Test
    fun streamedInsightsMatchFullHistoryAcrossRangesAndBoundaries() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        val now = System.currentTimeMillis()
        val today = com.premraj.notiflow.intelligence.InsightsAnalyzer.startOfRange(InsightsTimeRange.TODAY, now)
        val week = com.premraj.notiflow.intelligence.InsightsAnalyzer.startOfRange(InsightsTimeRange.LAST_7_DAYS, now)
        suspend fun add(key: String, at: Long, app: String, category: NotificationCategory) = store.upsertIncoming(
            IncomingNotification(key, "example.$key", app, key, null, null, at),
            ClassificationResult(category, NotificationPriority.NORMAL, 0.8f), false, false
        )
        add("today", today, "Chat", NotificationCategory.MESSAGE)
        add("now", now, "Bank", NotificationCategory.PAYMENT)
        add("future", now + 1, "Future", NotificationCategory.OTHER)
        add("week", week, "Chat", NotificationCategory.MESSAGE)
        val pinnedOld = add("beforeweek", week - 1, "Bank", NotificationCategory.PAYMENT)
        store.setPinned(pinnedOld, true)
        val history = store.allItems()
        for (range in InsightsTimeRange.entries) {
            assertEquals(com.premraj.notiflow.intelligence.InsightsAnalyzer.computeInsights(history, range, now),
                store.insights(range, now))
            val snapshot = store.insightsSnapshot(range, now)
            assertEquals(store.insights(range, now), snapshot.insights)
            assertEquals(history.firstOrNull { it.appName == snapshot.insights.appDistributions.firstOrNull()?.first }?.packageName,
                snapshot.topAppPackage)
        }
    }

    @Test
    fun widgetAggregateMatchesPriorityRulesAtOtpBoundary() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        val now = 2_000_000L
        assertEquals(WidgetCounts(0, 0, 0), store.widgetCounts(now))
        suspend fun add(key: String, priority: NotificationPriority, category: NotificationCategory = NotificationCategory.MESSAGE,
                        timestamp: Long = now, vip: Boolean = false): Long = store.upsertIncoming(
            IncomingNotification(key, "example.chat", "Chat", key, null, null, timestamp),
            ClassificationResult(category, priority, 0.8f), isVip = vip, expenseTrackingEnabled = false
        )
        add("low", NotificationPriority.LOW)
        store.setPinned(add("pinned-low", NotificationPriority.LOW), true)
        add("vip-low", NotificationPriority.LOW, vip = true)
        add("fresh-otp", NotificationPriority.HIGH, NotificationCategory.OTP, now - 900_000)
        add("expired-otp", NotificationPriority.HIGH, NotificationCategory.OTP, now - 900_001)
        store.setState(add("later", NotificationPriority.NORMAL), NotificationState.LATER)
        store.setState(add("archived", NotificationPriority.HIGH), NotificationState.ARCHIVED)
        add("inactive", NotificationPriority.HIGH)
        store.markRemoved("inactive", removedBySource = false)
        store.setPinned(add("pinned-inactive", NotificationPriority.HIGH), true)
        store.markRemoved("pinned-inactive", removedBySource = false)
        val items = store.allItems()
        val pending = items.filter {
            it.state == NotificationState.ACTIVE && (it.isActiveOnSystem || it.pinned) &&
                (LocalIntelligence.effectivePriority(it, now) != NotificationPriority.LOW || it.pinned)
        }
        val expected = WidgetCounts(pending.size,
            pending.count { LocalIntelligence.effectivePriority(it, now) == NotificationPriority.HIGH },
            items.count { it.state == NotificationState.LATER })
        assertEquals(WidgetCounts(5, 3, 1), expected)
        assertEquals(expected, store.widgetCounts(now))
        val snapshot = store.insightsSnapshot(InsightsTimeRange.TODAY, now)
        assertEquals(items.count { it.state == NotificationState.ACTIVE &&
            (LocalIntelligence.effectivePriority(it, now) == NotificationPriority.HIGH || it.pinned) },
            snapshot.importantWaiting)
        assertEquals(items.count { it.state == NotificationState.LATER }, snapshot.remindersWaiting)
        val topName = snapshot.insights.appDistributions.firstOrNull()?.first
        assertEquals(items.firstOrNull { it.appName == topName }?.packageName, snapshot.topAppPackage)

        val start = now - 100_000
        val end = now + 100_000
        store.setReminder(add("before-day", NotificationPriority.NORMAL), start - 1)
        store.setReminder(add("start-day", NotificationPriority.NORMAL), start)
        store.setReminder(add("end-day", NotificationPriority.NORMAL), end)
        store.setReminder(add("after-day", NotificationPriority.NORMAL), end + 1)
        val rows = store.allItems()
        val current = rows.filter { it.state == NotificationState.ACTIVE && (it.isActiveOnSystem || it.pinned) &&
            (LocalIntelligence.effectivePriority(it, now) != NotificationPriority.LOW || it.pinned) }
        val later = rows.filter { it.state == NotificationState.LATER }
        val expectedDashboard = HomeDashboardCounts(
            now = current.size, later = later.size,
            digest = rows.count { it.state == NotificationState.ACTIVE &&
                LocalIntelligence.effectivePriority(it, now) == NotificationPriority.LOW },
            important = current.count { LocalIntelligence.effectivePriority(it, now) == NotificationPriority.HIGH },
            dueToday = later.count { it.remindAt != null && it.remindAt in start..end },
            overdue = later.count { it.remindAt != null && it.remindAt < start },
            scheduled = later.count { it.remindAt != null },
            due = later.count { it.remindAt != null && it.remindAt <= now },
            total = rows.size,
            nextPriorityExpiry = now + 1
        )
        assertEquals(expectedDashboard, store.homeDashboardCounts(now, start, end))
    }

    @Test
    fun historyPagesPreserveSectionMembershipAndTiedUpdateOrder() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "test-${java.util.UUID.randomUUID()}.db"
        val store = NotificationStore(context, name)
        store.initialLoadComplete.first { it }
        val classification = ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.NORMAL, 0.8f)
        suspend fun add(key: String) = store.upsertIncoming(
            IncomingNotification(key, "example.chat", "Chat", key, null, null, 1000),
            classification, isVip = false, expenseTrackingEnabled = false
        )
        val done = add("done").also { store.setState(it, NotificationState.DONE) }
        val archived = add("archived").also { store.setState(it, NotificationState.ARCHIVED) }
        val removed = add("removed").also { store.markRemoved("removed", removedBySource = true) }
        val pinned = add("pinned").also { store.setPinned(it, true); store.markRemoved("pinned", removedBySource = false) }
        add("active")
        assertEquals(HistoryCounts(history = 3, removed = 1, all = 3), store.historyCounts())
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("UPDATE notifications SET updated_at=12345")
        }
        val found = mutableListOf<Long>()
        var cursor: HistoryCursor? = null
        do {
            val page = store.historyPage(HomeSection.HISTORY, cursor, limit = 1)
            found.addAll(page.items.map { it.id })
            cursor = page.next
        } while (cursor != null)
        assertEquals(listOf(done, archived, removed).sortedDescending(), found)
        assertTrue(pinned !in found)
        assertEquals(listOf(removed), store.historyPage(HomeSection.DELETED, null).items.map { it.id })
    }

    @Test
    fun rulePreviewCountsAllMatchesAndLimitsExamples() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        repeat(5) { index ->
            store.upsertIncoming(IncomingNotification("rule$index", "example.bank", "Bank", "Invoice $index", null, null, index.toLong()),
                ClassificationResult(NotificationCategory.OTHER, NotificationPriority.NORMAL, 0.8f), false, false)
        }
        store.upsertIncoming(IncomingNotification("other", "example.other", "Other", "Invoice", null, null, 10),
            ClassificationResult(NotificationCategory.OTHER, NotificationPriority.NORMAL, 0.8f), false, false)
        val (count, examples) = store.previewAutomationRule("invoice", "example.bank")
        assertEquals(5, count)
        assertEquals(3, examples.size)
        assertTrue(examples.all { it.packageName == "example.bank" })
        assertEquals(0, store.previewAutomationRule("unmatched", null).first)
    }

    @Test
    fun nowPagesRespectPriorityExpirationFocusAndTies() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        val now = 2_000_000L
        suspend fun add(key: String, at: Long, priority: NotificationPriority, category: NotificationCategory = NotificationCategory.MESSAGE, vip: Boolean = false) =
            store.upsertIncoming(IncomingNotification(key, "example.$key", key, key, null, null, at),
                ClassificationResult(category, priority, 0.8f), vip, false)
        val pinned = add("pinned", 100, NotificationPriority.LOW).also { store.setPinned(it, true) }
        val fresh = add("fresh", now - 900_000, NotificationPriority.HIGH, NotificationCategory.OTP)
        val expired = add("expired", now - 900_001, NotificationPriority.HIGH, NotificationCategory.OTP)
        val high1 = add("high1", 200, NotificationPriority.HIGH)
        val high2 = add("high2", 200, NotificationPriority.HIGH)
        val normal = add("normal", 300, NotificationPriority.NORMAL)
        val vip = add("vip", 150, NotificationPriority.LOW, vip = true)
        add("low", 400, NotificationPriority.LOW)
        add("removed", 500, NotificationPriority.HIGH).also { store.markRemoved("removed") }
        suspend fun ids(focus: Boolean): List<Long> {
            val result = mutableListOf<Long>()
            var cursor: HistoryCursor? = null
            do {
                val page = store.historyPage(HomeSection.NOW, cursor, limit = 1, now = now, focusOnHigh = focus)
                result.addAll(page.items.map { it.id })
                cursor = page.next
            } while (cursor != null)
            return result
        }
        assertEquals(listOf(pinned, fresh, high2, high1, vip, expired, normal), ids(false))
        assertEquals(listOf(pinned, fresh, high2, high1, vip), ids(true))
        assertEquals(store.allItems().size, store.homeDashboardCounts(now, 0, now).total)
    }

    @Test
    fun digestAndLaterPagesPreserveMembershipAndStableTies() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        suspend fun add(key: String, at: Long, vip: Boolean = false) = store.upsertIncoming(
            IncomingNotification(key, "example.$key", "Example", key, null, null, at),
            ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.LOW, 0.8f), vip, false
        )
        val d1 = add("digest1", 100)
        val d2 = add("digest2", 100).also { store.setPinned(it, true) }
        val d3 = add("digest3", 90)
        add("vip", 110, true)
        add("done", 120).also { store.setState(it, NotificationState.DONE) }
        val l1 = add("later1", 100).also { store.setReminder(it, 1000) }
        val l2 = add("later2", 100).also { store.setPinned(it, true); store.setReminder(it, 1000) }
        val l3 = add("later3", 90).also { store.setReminder(it, 2000) }
        val l4 = add("later4", 80).also { store.setState(it, NotificationState.LATER) }
        val l5 = add("later5", 80).also { store.setState(it, NotificationState.LATER); store.setPinned(it, true) }
        suspend fun ids(section: HomeSection): List<Long> {
            val result = mutableListOf<Long>()
            var cursor: HistoryCursor? = null
            do {
                val page = store.historyPage(section, cursor, limit = 1)
                result.addAll(page.items.map { it.id })
                cursor = page.next
            } while (cursor != null)
            return result
        }
        assertEquals(listOf(d2, d1, d3), ids(HomeSection.DIGEST))
        assertEquals(listOf(l2, l1, l3, l5, l4), ids(HomeSection.LATER))
    }

    @Test
    fun upgradingVersionFiveAddsHistoryIndexAndPreservesRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "test-${java.util.UUID.randomUUID()}.db"
        val original = NotificationStore(context, name)
        original.initialLoadComplete.first { it }
        val id = original.upsertIncoming(
            IncomingNotification("upgrade", "example.chat", "Chat", "Saved", null, null, 1000),
            ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.NORMAL, 0.8f),
            isVip = false, expenseTrackingEnabled = false
        )
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("DROP INDEX idx_notifications_updated")
            it.version = 5
        }
        val upgraded = NotificationStore(context, name)
        upgraded.initialLoadComplete.first { it }
        assertEquals("Saved", upgraded.get(id)?.title)
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            assertEquals(6, db.version)
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='index' AND name='idx_notifications_updated'", null).use {
                assertTrue(it.moveToFirst())
            }
        }
    }

    @Test
    fun searchAppliesStructuredConstraintsBeforePaging() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        val source = "com.example.chat'quoted"
        suspend fun add(key: String, timestamp: Long, category: NotificationCategory, pkg: String = source): Long =
            store.upsertIncoming(
                IncomingNotification(key, pkg, "Chat", key, null, null, timestamp),
                ClassificationResult(category, NotificationPriority.NORMAL, 0.8f),
                isVip = false, expenseTrackingEnabled = false
            )
        val wanted = add("wanted", 200, NotificationCategory.MESSAGE)
        add("before", 199, NotificationCategory.MESSAGE)
        add("end", 300, NotificationCategory.MESSAGE)
        add("other-category", 250, NotificationCategory.PAYMENT)
        add("other-source", 250, NotificationCategory.MESSAGE, "com.example.other")
        val done = add("done", 250, NotificationCategory.MESSAGE)
        store.setState(done, NotificationState.DONE)
        val constraints = NotificationSearchConstraints(
            fromInclusive = 200, untilExclusive = 300,
            categories = listOf(NotificationCategory.MESSAGE),
            states = listOf(NotificationState.ACTIVE), packageName = source
        )
        val page = store.searchPage(null, constraints = constraints) { true }
        assertEquals(listOf(wanted), page.items.map { it.id })
        assertEquals(null, page.next)
        val conflicting = store.searchPage(null, constraints = constraints.copy(
            categories = listOf(NotificationCategory.MESSAGE, NotificationCategory.PAYMENT)
        )) { true }
        assertTrue(conflicting.items.isEmpty())
    }

    @Test
    fun searchPagesFindSparseMatchesAcrossBatchesAndTiedTimestamps() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        val classification = ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.NORMAL, 0.8f)
        val expected = mutableSetOf<Long>()
        repeat(150) { index ->
            val id = store.upsertIncoming(
                IncomingNotification(
                    key = "page-$index", packageName = "com.example.chat", appName = "Chat",
                    title = if (index % 3 == 0) "match" else "other", body = null,
                    sender = null, postedAt = 1_000L
                ), classification, isVip = false, expenseTrackingEnabled = false
            )
            if (index % 3 == 0) expected.add(id)
        }
        val seen = mutableListOf<Long>()
        var cursor: SearchCursor? = null
        do {
            val page = store.searchPage(cursor, limit = 7) { it.title == "match" }
            assertTrue(page.items.size <= 7)
            seen.addAll(page.items.map { it.id })
            cursor = page.next
        } while (cursor != null)
        assertEquals(expected, seen.toSet())
        assertEquals(expected.size, seen.size)
        assertEquals(seen.sortedDescending(), seen)
    }

    @Test
    fun textPrefilterPreservesUnicodeLabelsAndPagination() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        val classification = ClassificationResult(NotificationCategory.MESSAGE, NotificationPriority.NORMAL, 0.8f)
        repeat(145) { index ->
            store.upsertIncoming(
                IncomingNotification("unicode-$index", "example.chat", if (index % 2 == 0) "Café" else "Chat",
                    if (index % 13 == 0) "नमस्ते Kotlin" else "Other", null,
                    if (index % 17 == 0) "Alice" else null, 1000L),
                classification, isVip = false, expenseTrackingEnabled = false
            )
        }
        for (tokens in listOf(listOf("नमस्ते", "kotlin"), listOf("café", "direct message"),
            listOf("example.chat other"), listOf("other direct message"), listOf("alice"), listOf("absent"))) {
            suspend fun collect(prefilter: Boolean): List<Long> {
                val result = mutableListOf<Long>()
                var cursor: SearchCursor? = null
                do {
                    val page = store.searchPage(cursor, limit = 3,
                        constraints = NotificationSearchConstraints(textTokens = if (prefilter) tokens else emptyList())) {
                        prefilter || matchesNotificationText(tokens, it.appName, it.packageName, it.title, it.body, it.sender, it.category)
                    }
                    result.addAll(page.items.map { it.id })
                    cursor = page.next
                } while (cursor != null)
                return result
            }
            assertEquals(collect(false), collect(true))
        }
    }

    @Test
    fun searchScansMultipleBatchesAcrossLargeTimestampTies() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "test-${java.util.UUID.randomUUID()}.db"
        val store = NotificationStore(context, name)
        store.initialLoadComplete.first { it }
        val db = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        try {
            db.beginTransaction()
            try {
                repeat(1600) { index ->
                    db.execSQL(
                        "INSERT INTO notifications (notification_key, package_name, app_name, title, posted_at, updated_at, category, priority) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                        arrayOf<Any>("scan-$index", "example.chat", "Chat", if (index in setOf(0, 129, 1025, 1199, 1599)) "match" else "other", if (index < 800) 1000L else 999L, 1000L, "MESSAGE", "NORMAL")
                    )
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            val seen = mutableListOf<String>()
            var cursor: SearchCursor? = null
            do {
                val page = store.searchPage(cursor, limit = 2) { it.title == "match" }
                seen.addAll(page.items.map { it.notificationKey })
                cursor = page.next
            } while (cursor != null)
            assertEquals(listOf("scan-129", "scan-0", "scan-1599", "scan-1199", "scan-1025"), seen)
            assertTrue(store.searchPage(null) { it.title == "absent" }.items.isEmpty())
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun concurrentSameKeyUpsertsReuseOneStableRowId() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }

        val classification = ClassificationResult(
            category = NotificationCategory.MESSAGE,
            priority = NotificationPriority.NORMAL,
            confidence = 0.8f
        )
        val ids = coroutineScope {
            (0 until 100).map { update ->
                async(Dispatchers.Default) {
                    store.upsertIncoming(
                        incoming = IncomingNotification(
                            key = "same-notification-key",
                            packageName = "com.example.chat",
                            appName = "Example Chat",
                            title = "Update $update",
                            body = "Message $update",
                            sender = "Sender",
                            postedAt = 1_000_000L + update
                        ),
                        classification = classification,
                        isVip = false,
                        expenseTrackingEnabled = false
                    )
                }
            }.awaitAll()
        }

        assertEquals(1, ids.toSet().size)
        assertEquals(1, store.allItems().count { it.notificationKey == "same-notification-key" })
        assertEquals(ids.first(), store.get(ids.first())?.id)
    }

    @Test
    fun repostClearsPreviousSourceRemovalFlag() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        store.clearAll()

        val classification = ClassificationResult(
            category = NotificationCategory.MESSAGE,
            priority = NotificationPriority.NORMAL,
            confidence = 0.8f
        )
        val firstId = store.upsertIncoming(
            incoming = IncomingNotification(
                key = "reposted-key",
                packageName = "com.example.chat",
                appName = "Example Chat",
                title = "First",
                body = "First message",
                sender = "Sender",
                postedAt = 1_000_000L
            ),
            classification = classification,
            isVip = false,
            expenseTrackingEnabled = false
        )

        store.markRemoved("reposted-key", removedBySource = true)
        assertEquals(true, store.get(firstId)?.isRemovedBySource)

        val secondId = store.upsertIncoming(
            incoming = IncomingNotification(
                key = "reposted-key",
                packageName = "com.example.chat",
                appName = "Example Chat",
                title = "Second",
                body = "Reposted message",
                sender = "Sender",
                postedAt = 2_000_000L
            ),
            classification = classification,
            isVip = false,
            expenseTrackingEnabled = false
        )

        assertEquals(firstId, secondId)
        assertEquals(false, store.get(secondId)?.isRemovedBySource)
        assertEquals(true, store.get(secondId)?.isActiveOnSystem)
    }

    @Test
    fun cancelReminderKeepsTaskInLaterWithoutPostingOldAlert() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        store.clearAll()
        val id = store.upsertIncoming(
            incoming = IncomingNotification(
                key = "cancel-reminder-later",
                packageName = "com.example.delivery",
                appName = "Delivery",
                title = "Follow up on parcel",
                body = "Needs action",
                sender = null,
                postedAt = System.currentTimeMillis()
            ),
            classification = ClassificationResult(
                category = NotificationCategory.DELIVERY,
                priority = NotificationPriority.NORMAL,
                confidence = 0.8f
            ),
            isVip = false,
            expenseTrackingEnabled = false
        )

        val dueAt = System.currentTimeMillis() + TimeUnit.HOURS.toMillis(1)
        store.setReminder(id, dueAt)
        store.setReminder(id, null)
        assertEquals(NotificationState.LATER, store.get(id)?.state)
        assertEquals(null, store.get(id)?.remindAt)
        assertEquals(false, store.deliverReminderIfCurrent(id, dueAt) {
            throw AssertionError("Canceled reminder must never post")
        })
    }

    @Test
    fun cleanupPreservesFollowUpsAndVipAcrossAllRetentionRules() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        store.clearAll()

        suspend fun createExpired(
            key: String,
            category: NotificationCategory,
            ageDays: Long,
            state: NotificationState = NotificationState.ACTIVE,
            vip: Boolean = false
        ): Long {
            val id = store.upsertIncoming(
                incoming = IncomingNotification(
                    key = key,
                    packageName = "com.example.$key",
                    appName = "Synthetic",
                    title = "Follow-up test",
                    body = "No sensitive content",
                    sender = null,
                    postedAt = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(ageDays)
                ),
                classification = ClassificationResult(
                    category = category,
                    priority = NotificationPriority.NORMAL,
                    confidence = 0.8f
                ),
                isVip = vip,
                expenseTrackingEnabled = false
            )
            store.markRemoved(key)
            if (state != NotificationState.ACTIVE) store.setState(id, state)
            return id
        }

        val protectedIds = listOf(
            createExpired("later-message", NotificationCategory.MESSAGE, 60, NotificationState.LATER),
            createExpired("later-otp", NotificationCategory.OTP, 3, NotificationState.LATER),
            createExpired("later-promotion", NotificationCategory.PROMOTION, 16, NotificationState.LATER),
            createExpired("later-delivery", NotificationCategory.DELIVERY, 23, NotificationState.LATER),
            createExpired("vip-message", NotificationCategory.MESSAGE, 60, vip = true)
        )
        val disposableIds = listOf(
            createExpired("expired-message", NotificationCategory.MESSAGE, 60),
            createExpired("expired-otp", NotificationCategory.OTP, 3),
            createExpired("expired-promotion", NotificationCategory.PROMOTION, 16),
            createExpired("expired-delivery", NotificationCategory.DELIVERY, 23)
        )

        assertEquals(4, store.cleanup(30))
        protectedIds.forEach { id -> assertTrue("Protected item $id disappeared", store.get(id) != null) }
        disposableIds.forEach { id -> assertEquals(null, store.get(id)) }
    }

    @Test
    fun expensePagesAndTotalsCoverFiltersRangesAndTiedTimestamps() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test-${java.util.UUID.randomUUID()}.db"
        val store = NotificationStore(context, dbName)
        store.initialLoadComplete.first { it }
        context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null).use { db ->
            db.beginTransaction()
            try {
                repeat(85) { index ->
                    db.execSQL(
                        "INSERT INTO expense_transactions (notification_id, amount, transaction_type, expense_category, timestamp) VALUES (?, ?, ?, ?, ?)",
                        arrayOf<Any>(index + 1, 10.0, if (index % 2 == 0) "DEBIT" else "CREDIT", "FOOD", if (index < 80) 1000L else 500L)
                    )
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
        val summary = store.getExpenseSummary(1000L, 1000L)
        assertEquals(40, summary.debitCount)
        assertEquals(40, summary.creditCount)
        assertEquals(400.0, summary.totalDebit, 0.001)
        assertEquals(400.0, summary.totalCredit, 0.001)
        assertEquals(400.0, summary.categoryBreakdown.getValue(ExpenseCategory.FOOD), 0.001)

        for (type in listOf(null, TransactionType.DEBIT, TransactionType.CREDIT)) {
            val ids = mutableListOf<Long>()
            var cursor: ExpenseCursor? = null
            do {
                val page = store.expensePage(1000L, 1000L, type, cursor, limit = 7)
                assertTrue(page.items.size <= 7)
                ids.addAll(page.items.map { it.id })
                assertTrue(page.items.all { type == null || it.transactionType == type })
                cursor = page.next
            } while (cursor != null)
            assertEquals(if (type == null) 80 else 40, ids.size)
            assertEquals(ids.size, ids.toSet().size)
            assertEquals(ids.sortedDescending(), ids)
        }
        assertEquals(5, store.expensePage(0L, 999L, null, null).items.size)
    }

    @Test
    fun cleanupRetainsFinancialHistoryWhenSourceNotificationsExpire() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        store.clearAll()

        suspend fun createPayment(
            key: String,
            category: NotificationCategory,
            daysOld: Long,
            amount: Int,
            vip: Boolean = false,
            later: Boolean = false,
            active: Boolean = false
        ): Long {
            val id = store.upsertIncoming(
                incoming = IncomingNotification(
                    key = key,
                    packageName = "com.example.bank",
                    appName = "Synthetic Bank",
                    title = "Transaction successful",
                    body = "Rs $amount.00 debited from A/C XX1234 via UPI",
                    sender = null,
                    postedAt = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(daysOld)
                ),
                classification = ClassificationResult(category, NotificationPriority.NORMAL, 0.8f),
                isVip = vip,
                expenseTrackingEnabled = true
            )
            if (!active) store.markRemoved(key)
            if (later) store.setState(id, NotificationState.LATER)
            return id
        }

        val expired = setOf(
            createPayment("expense-old-message", NotificationCategory.MESSAGE, 60, 100),
            createPayment("expense-old-otp", NotificationCategory.OTP, 3, 200),
            createPayment("expense-old-promo", NotificationCategory.PROMOTION, 16, 300),
            createPayment("expense-old-delivery", NotificationCategory.DELIVERY, 23, 400)
        )
        val kept = setOf(
            createPayment("expense-later-otp", NotificationCategory.OTP, 3, 500, later = true),
            createPayment("expense-vip-old", NotificationCategory.MESSAGE, 60, 600, vip = true),
            createPayment("expense-recent", NotificationCategory.PAYMENT, 1, 700),
            createPayment("expense-still-active", NotificationCategory.PAYMENT, 60, 800, active = true)
        )

        assertEquals(8, store.expenseCount())
        assertEquals(4, store.cleanup(30))
        expired.forEach { assertEquals(null, store.get(it)) }
        kept.forEach { assertTrue(store.get(it) != null) }
        // The privacy policy promises that automatic notification cleanup does not
        // silently erase financial history. Expenses remain until explicit deletion.
        assertEquals(8, store.expenseCount())

        val summary = store.getExpenseSummary()
        assertEquals(8, summary.debitCount)
        assertEquals(3600.0, summary.totalDebit, 0.001)
        assertEquals(expired + kept, store.expensePage(0L, Long.MAX_VALUE, null, null).items.map { it.notificationId }.toSet())

        // A user deleting a still-present notification explicitly also deletes its
        // linked expense; both records are removed together.
        val manuallyDeletedId = kept.first()
        store.delete(manuallyDeletedId)
        assertEquals(null, store.get(manuallyDeletedId))
        assertEquals(7, store.expenseCount())
        assertTrue(store.expensePage(0L, Long.MAX_VALUE, null, null).items.none { it.notificationId == manuallyDeletedId })
        assertEquals(3100.0, store.getExpenseSummary().totalDebit, 0.001)
    }

    @Test
    fun clearAllRemovesFinancialHistoryRetainedAfterNotificationCleanup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        store.clearAll()

        val id = store.upsertIncoming(
            incoming = IncomingNotification(
                key = "legacy-orphaned-expense",
                packageName = "com.example.bank",
                appName = "Synthetic Bank",
                title = "Transaction successful",
                body = "Rs 950.00 debited from A/C XX1234 via UPI",
                sender = null,
                postedAt = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(90)
            ),
            classification = ClassificationResult(NotificationCategory.PAYMENT, NotificationPriority.NORMAL, 0.8f),
            isVip = false,
            expenseTrackingEnabled = true
        )
        assertEquals(1, store.expenseCount())
        store.markRemoved("legacy-orphaned-expense")
        assertEquals(1, store.cleanup(30))
        assertEquals(null, store.get(id))
        assertEquals(1, store.expenseCount())
        assertEquals(950.0, store.getExpenseSummary().totalDebit, 0.001)
        store.clearAll()
        assertEquals(0, store.expenseCount())
        assertTrue(store.allItems().isEmpty())
        assertEquals(0, store.getExpenseSummary().debitCount)
    }

    @Test
    fun deliveredReminderRemainsInLaterAndDoesNotOverwriteReschedule() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        store.clearAll()
        val id = store.upsertIncoming(
            incoming = IncomingNotification(
                key = "follow-up-reminder",
                packageName = "com.example.delivery",
                appName = "Delivery",
                title = "Package update",
                body = "Delivery pending",
                sender = null,
                postedAt = 1_000_000L
            ),
            classification = ClassificationResult(
                category = NotificationCategory.DELIVERY,
                priority = NotificationPriority.NORMAL,
                confidence = 0.8f
            ),
            isVip = false,
            expenseTrackingEnabled = false
        )

        store.setReminder(id, 1_000_000L)
        store.setReminder(id, 2_000_000L)
        assertEquals(false, store.markReminderDelivered(id, 1_000_000L))
        assertEquals(2_000_000L, store.get(id)?.remindAt)

        assertEquals(true, store.markReminderDelivered(id, 2_000_000L))
        assertEquals(NotificationState.LATER, store.get(id)?.state)
        assertEquals(null, store.get(id)?.remindAt)
        assertEquals(false, store.markReminderDelivered(id, 2_000_000L))
    }

    @Test
    fun staleOrFailedReminderDeliveryNeverConsumesCurrentSchedule() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        store.clearAll()
        val id = store.upsertIncoming(
            incoming = IncomingNotification(
                key = "atomic-delivery-reminder",
                packageName = "com.example.delivery",
                appName = "Delivery",
                title = "Package update",
                body = "Delivery pending",
                sender = null,
                postedAt = 1_000_000L
            ),
            classification = ClassificationResult(
                category = NotificationCategory.DELIVERY,
                priority = NotificationPriority.NORMAL,
                confidence = 0.8f
            ),
            isVip = false,
            expenseTrackingEnabled = false
        )

        var posted = 0
        store.setReminder(id, 1_000_000L)
        store.setReminder(id, 2_000_000L)
        assertEquals(false, store.deliverReminderIfCurrent(id, 1_000_000L) { posted++ })
        assertEquals(0, posted)
        assertEquals(2_000_000L, store.get(id)?.remindAt)

        try {
            store.deliverReminderIfCurrent(id, 2_000_000L) {
                posted++
                throw IllegalStateException("Simulated posting failure")
            }
            throw AssertionError("Expected simulated posting failure")
        } catch (expected: IllegalStateException) {
            assertEquals("Simulated posting failure", expected.message)
        }
        assertEquals(2_000_000L, store.get(id)?.remindAt)

        assertEquals(true, store.deliverReminderIfCurrent(id, 2_000_000L) {
            posted++
            assertEquals("Package update", it.displayTitle)
        })
        assertEquals(2, posted)
        assertEquals(NotificationState.LATER, store.get(id)?.state)
        assertEquals(null, store.get(id)?.remindAt)
        assertEquals(false, store.deliverReminderIfCurrent(id, 2_000_000L) { posted++ })
        assertEquals(2, posted)
    }

    @Test
    fun undoRestoresExactWorkflowStateAndClearsNewReminder() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        store.clearAll()
        val id = store.upsertIncoming(
            incoming = IncomingNotification(
                key = "undo-workflow-reminder",
                packageName = "com.example.chat",
                appName = "Example Chat",
                title = "Follow up",
                body = "Follow up later",
                sender = null,
                postedAt = 1_000_000L
            ),
            classification = ClassificationResult(
                category = NotificationCategory.MESSAGE,
                priority = NotificationPriority.NORMAL,
                confidence = 0.8f
            ),
            isVip = false,
            expenseTrackingEnabled = false
        )

        // A previously delivered reminder leaves the entry in Later with no due time.
        store.setState(id, NotificationState.LATER)
        val previous = requireNotNull(store.get(id))
        assertEquals(null, previous.remindAt)

        val newReminderAt = System.currentTimeMillis() + 60_000L
        store.setReminder(id, newReminderAt)
        store.restoreWorkflowState(id, previous.state, previous.remindAt)
        assertEquals(NotificationState.LATER, store.get(id)?.state)
        assertEquals(null, store.get(id)?.remindAt)
        assertEquals(false, store.deliverReminderIfCurrent(id, newReminderAt) {
            throw AssertionError("Undo must prevent posting the canceled reminder")
        })

        // Undo of Done also reinstates the original scheduled follow-up.
        store.setReminder(id, newReminderAt)
        store.setState(id, NotificationState.DONE)
        store.restoreWorkflowState(id, NotificationState.LATER, newReminderAt)
        assertEquals(NotificationState.LATER, store.get(id)?.state)
        assertEquals(newReminderAt, store.get(id)?.remindAt)

        store.setState(id, NotificationState.DONE)
        store.restoreWorkflowState(id, NotificationState.ACTIVE, null)
        assertEquals(NotificationState.ACTIVE, store.get(id)?.state)
        assertEquals(null, store.get(id)?.remindAt)
    }

    @Test
    fun startupRestoreKeepsMatchingWorkAndReplacesObsoleteDueTime() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NotificationStore(context, "test-${java.util.UUID.randomUUID()}.db")
        store.initialLoadComplete.first { it }
        store.clearAll()
        val scheduler = WorkScheduler(context, UserPreferences(context))
        val workManager = WorkManager.getInstance(context)
        val id = store.upsertIncoming(
            incoming = IncomingNotification(
                key = "restore-work-version",
                packageName = "com.example.delivery",
                appName = "Delivery",
                title = "Package due",
                body = "Follow-up",
                sender = null,
                postedAt = System.currentTimeMillis()
            ),
            classification = ClassificationResult(
                category = NotificationCategory.DELIVERY,
                priority = NotificationPriority.NORMAL,
                confidence = 0.8f
            ),
            isVip = false,
            expenseTrackingEnabled = false
        )

        try {
            val firstAt = System.currentTimeMillis() + TimeUnit.HOURS.toMillis(2)
            store.setReminder(id, firstAt)
            scheduler.scheduleReminder(id, firstAt)
            val first = awaitReminderWork(workManager, id, firstAt)

            // A normal app restart must preserve the same queued worker.
            assertEquals(listOf(PendingReminder(id, firstAt)), store.pendingReminders())
            scheduler.restorePendingReminders(store.pendingReminders())
            val unchanged = awaitReminderWork(workManager, id, firstAt)
            assertEquals(first.id, unchanged.id)

            // Simulate a crash between saving a reschedule and enqueuing its work.
            val secondAt = firstAt + TimeUnit.HOURS.toMillis(1)
            store.setReminder(id, secondAt)
            assertEquals(listOf(PendingReminder(id, secondAt)), store.pendingReminders())
            scheduler.restorePendingReminders(store.pendingReminders())
            val replacement = awaitReminderWork(workManager, id, secondAt)
            assertNotEquals(first.id, replacement.id)
            assertTrue(replacement.tags.contains("notiflow-reminder-version-$id-$secondAt"))

            // Recovery holds its snapshot while a user reschedules. The user's
            // newer time must win rather than being replaced by stale recovery.
            val gate = ReminderOperationGate()
            val snapshotReady = CompletableDeferred<Unit>()
            val finishRecovery = CompletableDeferred<Unit>()
            val thirdAt = secondAt + TimeUnit.HOURS.toMillis(1)
            val recovering = launch {
                gate.run {
                    val snapshot = store.pendingReminders()
                    snapshotReady.complete(Unit)
                    finishRecovery.await()
                    scheduler.restorePendingReminders(snapshot)
                }
            }
            snapshotReady.await()
            val editing = launch(start = CoroutineStart.UNDISPATCHED) {
                gate.run {
                    store.setReminder(id, thirdAt)
                    scheduler.scheduleReminder(id, thirdAt)
                }
            }
            finishRecovery.complete(Unit)
            recovering.join()
            editing.join()
            val latest = awaitReminderWork(workManager, id, thirdAt)
            assertEquals(thirdAt, store.get(id)?.remindAt)
            assertTrue(latest.tags.contains("notiflow-reminder-version-$id-$thirdAt"))
            store.setReminder(id, null)
            assertTrue(store.pendingReminders().isEmpty())
        } finally {
            scheduler.cancelReminder(id)
            store.delete(id)
        }
    }

    private fun awaitReminderWork(workManager: WorkManager, id: Long, atMillis: Long): WorkInfo {
        val expectedTag = "notiflow-reminder-version-$id-$atMillis"
        repeat(40) {
            val match = workManager.getWorkInfosForUniqueWork("notiflow-reminder-$id")
                .get(5, TimeUnit.SECONDS)
                .firstOrNull { !it.state.isFinished && expectedTag in it.tags }
            if (match != null) return match
            Thread.sleep(50)
        }
        throw AssertionError("No active reminder work with the expected due-time tag")
    }
}
