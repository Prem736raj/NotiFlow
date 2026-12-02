package com.premraj.notiflow.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import com.premraj.notiflow.intelligence.ExpenseParser
import com.premraj.notiflow.intelligence.InsightsAnalyzer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

data class PendingReminder(val notificationId: Long, val remindAt: Long)
internal data class IncomingWriteResult(val id: Long, val expenseProcessingFailed: Boolean)
data class SearchCursor(val postedAt: Long, val id: Long)
data class NotificationSearchPage(val items: List<NotificationItem>, val next: SearchCursor?)
data class HistoryCursor(val sortAt: Long, val id: Long, val pinned: Boolean = false, val postedAt: Long = 0L, val high: Boolean = false)
data class HistoryPage(val items: List<NotificationItem>, val next: HistoryCursor?)
data class WidgetCounts(val pending: Int, val high: Int, val later: Int)
data class HistoryCounts(val history: Int, val removed: Int, val all: Int)
data class HomeDashboardCounts(
    val now: Int = 0, val later: Int = 0, val digest: Int = 0, val important: Int = 0,
    val dueToday: Int = 0, val overdue: Int = 0, val scheduled: Int = 0, val due: Int = 0,
    val total: Int = 0, val nextPriorityExpiry: Long? = null
)

/** Replace one entry in an already sorted snapshot, placing it after equal entries. */
internal fun <T> replaceSorted(
    items: List<T>, replacement: T, sameEntry: (T) -> Boolean, order: Comparator<T>
): List<T> {
    val result = ArrayList<T>(items.size + 1)
    var inserted = false
    for (item in items) {
        if (sameEntry(item)) continue
        if (!inserted && order.compare(replacement, item) < 0) {
            result.add(replacement)
            inserted = true
        }
        result.add(item)
    }
    if (!inserted) result.add(replacement)
    return result
}
data class NotificationSearchConstraints(
    val fromInclusive: Long? = null,
    val untilExclusive: Long? = null,
    val categories: List<NotificationCategory> = emptyList(),
    val states: List<NotificationState> = emptyList(),
    val packageName: String? = null,
    // These tokens are mandatory text matches; the caller's predicate remains authoritative.
    val textTokens: List<String> = emptyList()
)

fun matchesNotificationText(tokens: List<String>, appName: String, packageName: String,
    title: String?, body: String?, sender: String?, category: NotificationCategory): Boolean {
    if (tokens.isEmpty()) return true
    val text = listOfNotNull(appName, packageName, title, body, sender, category.label)
        .joinToString(" ").lowercase()
    return tokens.all { it in text }
}

class NotificationStore(context: Context, databaseName: String = DB_NAME) {
    private val helper = Db(context.applicationContext, databaseName)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()


    private val _savedMedia = MutableStateFlow<List<SavedMedia>>(emptyList())
    val savedMedia: StateFlow<List<SavedMedia>> = _savedMedia.asStateFlow()

    private val _initialLoadComplete = MutableStateFlow(false)
    val initialLoadComplete: StateFlow<Boolean> = _initialLoadComplete.asStateFlow()

    private val mutationMutex = Mutex()

    init {
        scope.launch {
            try {
                readNotificationData("Load saved media") {
                    mutationMutex.withLock {
                        refreshFromDb()
                        refreshSavedMediaFromDb()
                    }
                }
            } finally {
                _initialLoadComplete.value = true
            }
        }
    }

    suspend fun upsertIncoming(
        incoming: IncomingNotification,
        classification: ClassificationResult,
        isVip: Boolean,
        expenseTrackingEnabled: Boolean
    ): Long = upsertIncomingWithResult(incoming, classification, isVip, expenseTrackingEnabled).id

    internal suspend fun upsertIncomingWithResult(
        incoming: IncomingNotification,
        classification: ClassificationResult,
        isVip: Boolean,
        expenseTrackingEnabled: Boolean
    ): IncomingWriteResult = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            val db = helper.writableDatabase
            db.beginTransaction()
            var expenseProcessingFailed = false
            val id = try {
                val existing = findByKey(db, incoming.key)
                val now = System.currentTimeMillis()
                val values = ContentValues().apply {
                    put("notification_key", incoming.key)
                    put("package_name", incoming.packageName)
                    put("app_name", incoming.appName)
                    putNullable("title", incoming.title)
                    putNullable("body", incoming.body)
                    putNullable("sender", incoming.sender)
                    put("posted_at", existing?.postedAt ?: incoming.postedAt)
                    put("updated_at", now)
                    putNull("removed_at")
                    put("is_active", 1)
                    put("category", if (existing?.categoryOverridden == true) existing.category.name else classification.category.name)
                    put("priority", if (existing?.priorityOverridden == true) existing.priority.name else classification.priority.name)
                    put("confidence", classification.confidence)
                    put("category_overridden", if (existing?.categoryOverridden == true) 1 else 0)
                    put("priority_overridden", if (existing?.priorityOverridden == true) 1 else 0)
                    put("state", existing?.state?.name ?: NotificationState.ACTIVE.name)
                    if (existing?.remindAt != null) put("remind_at", existing.remindAt) else putNull("remind_at")
                    put("pinned", if (existing?.pinned == true) 1 else 0)
                    put("is_vip", if (isVip) 1 else 0)
                    put("read", if (existing?.read == true) 1 else 0)
                    classification.amountHint?.let { put("amount_hint", it) } ?: existing?.amountHint?.let { put("amount_hint", it) }
                    // A fresh post for the same notification key is active again, so any
                    // prior source-removal marker belongs to the previous lifecycle.
                    put("is_removed_by_source", 0)
                }

                val rowId = if (existing == null) {
                    db.insertOrThrow(TABLE, null, values)
                } else {
                    check(db.update(TABLE, values, "id=?", arrayOf(existing.id.toString())) == 1) {
                        "Notification update did not persist"
                    }
                    existing.id
                }

                if (expenseTrackingEnabled) {
                    // An optional parser/write must not discard a captured alert.
                    // A savepoint also restores an existing expense if REPLACE fails.
                    db.execSQL("SAVEPOINT optional_expense")
                    try {
                        val parsedExpense = ExpenseParser.parse(
                            title = incoming.title,
                            body = incoming.body,
                            packageName = incoming.packageName,
                            appName = incoming.appName,
                            notificationId = rowId,
                            timestamp = incoming.postedAt
                        )
                        if (parsedExpense != null) {
                            val expValues = ContentValues().apply {
                                put("notification_id", rowId)
                                put("amount", parsedExpense.amount)
                                put("transaction_type", parsedExpense.transactionType.name)
                                putNullable("merchant_or_party", parsedExpense.merchantOrParty)
                                putNullable("account_ref", parsedExpense.accountRef)
                                if (parsedExpense.balanceAfter != null) put("balance_after", parsedExpense.balanceAfter) else putNull("balance_after")
                                put("expense_category", parsedExpense.expenseCategory.name)
                                put("timestamp", incoming.postedAt)
                            }
                            check(db.insertWithOnConflict(TABLE_EXPENSES, null, expValues, SQLiteDatabase.CONFLICT_REPLACE) > 0L) {
                                "Could not save derived expense"
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        db.execSQL("ROLLBACK TO SAVEPOINT optional_expense")
                        expenseProcessingFailed = true
                    } finally {
                        db.execSQL("RELEASE SAVEPOINT optional_expense")
                    }
                }
                db.setTransactionSuccessful()
                rowId
            } finally {
                db.endTransaction()
            }
            notifyItemChanged()
            IncomingWriteResult(id, expenseProcessingFailed)
        }
    }

    suspend fun updateClassification(id: Long, classification: ClassificationResult) = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            val existing = getInternal(helper.readableDatabase, id) ?: return@withLock
            val values = ContentValues().apply {
                if (!existing.categoryOverridden) put("category", classification.category.name)
                if (!existing.priorityOverridden) put("priority", classification.priority.name)
                put("confidence", classification.confidence)
                classification.amountHint?.let { put("amount_hint", it) }
            }
            helper.writableDatabase.update(TABLE, values, "id=?", arrayOf(id.toString()))
            notifyItemChanged()
        }
    }

    suspend fun markRemoved(notificationKey: String, removedBySource: Boolean = false) = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            val db = helper.writableDatabase
            val existing = findByKey(db, notificationKey) ?: return@withLock
            val values = ContentValues().apply {
                put("is_active", 0)
                put("removed_at", System.currentTimeMillis())
                put("updated_at", System.currentTimeMillis())
                if (removedBySource) put("is_removed_by_source", 1)
            }
            db.update(TABLE, values, "id=?", arrayOf(existing.id.toString()))
            notifyItemChanged()
        }
    }

    suspend fun setState(id: Long, state: NotificationState) = update(id) {
        put("state", state.name)
        if (state != NotificationState.LATER) putNull("remind_at")
    }

    /** Apply capture rules only while the item is still active, under the same
     * mutation lock as user state edits. Archive takes precedence over pin. */
    suspend fun applyAutomationActionsIfActive(id: Long, pin: Boolean, archive: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!pin && !archive) return@withContext false
        mutationMutex.withLock {
            val values = ContentValues().apply {
                if (archive) {
                    put("state", NotificationState.ARCHIVED.name)
                    putNull("remind_at")
                } else {
                    put("pinned", 1)
                }
                put("updated_at", System.currentTimeMillis())
            }
            val selection = if (archive) "id=? AND state=?" else "id=? AND state=? AND pinned=0"
            val changed = helper.writableDatabase.update(
                TABLE, values, selection, arrayOf(id.toString(), NotificationState.ACTIVE.name)
            ) > 0
            if (changed) notifyItemChanged()
            changed
        }
    }

    suspend fun setReminder(id: Long, remindAt: Long?) = update(id) {
        if (remindAt == null) {
            putNull("remind_at")
            // Cancel the scheduled alert without discarding the user's Later task.
        } else {
            put("remind_at", remindAt)
            put("state", NotificationState.LATER.name)
        }
    }

    /** Restore an Undo snapshot atomically, including an explicitly absent reminder. */
    suspend fun restoreWorkflowState(id: Long, state: NotificationState, remindAt: Long?) = update(id) {
        put("state", state.name)
        if (state == NotificationState.LATER && remindAt != null) {
            put("remind_at", remindAt)
        } else {
            putNull("remind_at")
        }
    }

    /**
     * A posted reminder stays in Later until the user explicitly completes it.
     * A conditional update protects a new schedule or state change made while
     * the old worker was posting its notification.
     */
    suspend fun markReminderDelivered(id: Long, expectedAt: Long): Boolean = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            markReminderDeliveredLocked(id, expectedAt)
        }
    }

    /**
     * Serialize posting with reminder edits. A worker that read an old reminder
     * must not post a stale alert after a user reschedules or completes it.
     * If posting throws, keep the reminder pending for WorkManager's retry.
     */
    suspend fun deliverReminderIfCurrent(
        id: Long,
        requestedAt: Long?,
        post: (NotificationItem) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            val item = getInternal(helper.readableDatabase, id) ?: return@withLock false
            val dueAt = item.remindAt ?: return@withLock false
            if (item.state != NotificationState.LATER ||
                (requestedAt != null && requestedAt != dueAt) ||
                dueAt > System.currentTimeMillis()
            ) return@withLock false

            post(item)
            markReminderDeliveredLocked(id, dueAt)
        }
    }

    private fun markReminderDeliveredLocked(id: Long, expectedAt: Long): Boolean {
        val values = ContentValues().apply {
            putNull("remind_at")
            put("updated_at", System.currentTimeMillis())
        }
        val changed = helper.writableDatabase.update(
            TABLE,
            values,
            "id=? AND state=? AND remind_at=?",
            arrayOf(id.toString(), NotificationState.LATER.name, expectedAt.toString())
        ) > 0
        if (changed) notifyItemChanged()
        return changed
    }

    suspend fun setCategory(id: Long, category: NotificationCategory, userOverride: Boolean = true) = update(id) {
        put("category", category.name)
        put("category_overridden", if (userOverride) 1 else 0)
    }

    suspend fun setPriority(id: Long, priority: NotificationPriority, userOverride: Boolean = true) = update(id) {
        put("priority", priority.name)
        put("priority_overridden", if (userOverride) 1 else 0)
    }

    suspend fun setVip(id: Long, vip: Boolean) = update(id) { put("is_vip", if (vip) 1 else 0) }
    suspend fun setRead(id: Long, read: Boolean) = update(id) { put("read", if (read) 1 else 0) }
    suspend fun setPinned(id: Long, pinned: Boolean) = update(id) { put("pinned", if (pinned) 1 else 0) }

    suspend fun delete(id: Long) = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                deleteExpectedRows(db, TABLE_EXPENSES, "notification_id=?", arrayOf(id.toString()))
                deleteExpectedRows(db, TABLE, "id=?", arrayOf(id.toString()))
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            _revision.value++
        }
    }

    private fun updateExpectedNotification(db: SQLiteDatabase, id: Long, values: ContentValues) {
        val args = arrayOf(id.toString())
        val exists = db.rawQuery("SELECT 1 FROM $TABLE WHERE id=?", args).use { it.moveToFirst() }
        val updated = db.update(TABLE, values, "id=?", args)
        if (exists && updated != 1) throw SQLiteException("Notification update was not applied")
    }

    suspend fun bulkSetState(ids: Collection<Long>, state: NotificationState) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        mutationMutex.withLock {
            val db = helper.writableDatabase
            val values = ContentValues().apply {
                put("state", state.name)
                if (state != NotificationState.LATER) putNull("remind_at")
                put("updated_at", System.currentTimeMillis())
            }
            db.beginTransaction()
            try {
                ids.distinct().forEach { id ->
                    updateExpectedNotification(db, id, values)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            refreshFromDb()
        }
    }

    suspend fun bulkSetReminder(ids: Collection<Long>, remindAt: Long) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        mutationMutex.withLock {
            val db = helper.writableDatabase
            val values = ContentValues().apply {
                put("state", NotificationState.LATER.name)
                put("remind_at", remindAt)
                put("updated_at", System.currentTimeMillis())
            }
            db.beginTransaction()
            try {
                ids.distinct().forEach { id ->
                    updateExpectedNotification(db, id, values)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            refreshFromDb()
        }
    }

    suspend fun bulkDelete(ids: Collection<Long>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        mutationMutex.withLock {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                ids.distinct().forEach { id ->
                    deleteExpectedRows(db, TABLE_EXPENSES, "notification_id=?", arrayOf(id.toString()))
                    deleteExpectedRows(db, TABLE, "id=?", arrayOf(id.toString()))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            refreshFromDb()
        }
    }

    /** Called inside a write transaction. Missing rows are fine; ignored deletes are not. */
    private fun deleteExpectedRows(db: SQLiteDatabase, table: String, selection: String?, args: Array<String>?) {
        val where = selection?.let { " WHERE $it" }.orEmpty()
        val expected = db.rawQuery("SELECT COUNT(*) FROM $table$where", args).use { cursor ->
            check(cursor.moveToFirst())
            cursor.getLong(0)
        }
        val deleted = db.delete(table, selection, args).toLong()
        if (deleted != expected) throw SQLiteException("Deletion did not remove all expected rows")
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                deleteExpectedRows(db, TABLE_EXPENSES, null, null)
                deleteExpectedRows(db, TABLE, null, null)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            _revision.value++
        }
    }

    // ----- Saved media (photos/videos copied from WhatsApp's shared storage) -----

    suspend fun savedMediaCount(): Int = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_SAVED_MEDIA", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
    }

    suspend fun hasSavedMediaForUri(originalUri: String): Boolean = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            "SELECT 1 FROM $TABLE_SAVED_MEDIA WHERE original_uri=? LIMIT 1",
            arrayOf(originalUri)
        ).use { it.moveToFirst() }
    }

    suspend fun hasSavedMediaForHash(contentHash: String): Boolean = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            "SELECT 1 FROM $TABLE_SAVED_MEDIA WHERE content_hash=? LIMIT 1",
            arrayOf(contentHash)
        ).use { it.moveToFirst() }
    }

    suspend fun insertSavedMedia(media: SavedMedia): Long = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            val db = helper.writableDatabase
            db.beginTransaction()
            val rowId = try {
                val duplicate = db.rawQuery(
                    "SELECT 1 FROM $TABLE_SAVED_MEDIA WHERE content_hash=? OR original_uri=? LIMIT 1",
                    arrayOf(media.contentHash, media.originalUri)
                ).use { it.moveToFirst() }
                if (duplicate) {
                    db.setTransactionSuccessful()
                    return@withLock -1L
                }
                val values = ContentValues().apply {
                    put("package_name", media.packageName)
                    put("display_name", media.displayName)
                    put("kind", media.kind.name)
                    put("mime_type", media.mimeType)
                    put("size_bytes", media.sizeBytes)
                    put("content_hash", media.contentHash)
                    put("saved_path", media.savedPath)
                    put("original_uri", media.originalUri)
                    put("captured_at", media.capturedAt)
                    put("saved_at", media.savedAt)
                    if (media.notificationId != null) {
                        put("notification_id", media.notificationId)
                    } else {
                        putNull("notification_id")
                    }
                }
                // Ignore only known duplicates. Other database failures must reach
                // the scan so it retains its retry watermark.
                val inserted = db.insertOrThrow(TABLE_SAVED_MEDIA, null, values)
                db.setTransactionSuccessful()
                inserted
            } finally {
                db.endTransaction()
            }
            refreshSavedMediaFromDb()
            rowId
        }
    }

    suspend fun savedMediaItems(): List<SavedMedia> = withContext(Dispatchers.IO) {
        querySavedMedia()
    }

    suspend fun savedMediaStats(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            "SELECT COUNT(*), COALESCE(SUM(size_bytes),0) FROM $TABLE_SAVED_MEDIA",
            null
        ).use {
            if (it.moveToFirst()) it.getInt(0) to it.getLong(1) else 0 to 0L
        }
    }

    suspend fun findNotificationIdForMedia(packageName: String, capturedAtMillis: Long): Long? =
        withContext(Dispatchers.IO) {
            val window = 24 * 60 * 60_000L
            helper.readableDatabase.rawQuery(
                """
                SELECT id FROM $TABLE
                WHERE package_name=?
                  AND posted_at BETWEEN ? AND ?
                ORDER BY ABS(posted_at - ?) ASC
                LIMIT 1
                """.trimIndent(),
                arrayOf(
                    packageName,
                    (capturedAtMillis - window).toString(),
                    (capturedAtMillis + window).toString(),
                    capturedAtMillis.toString()
                )
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
        }

    internal suspend fun deleteSavedMedia(id: Long) = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            helper.writableDatabase.delete(TABLE_SAVED_MEDIA, "id=?", arrayOf(id.toString()))
            refreshSavedMediaFromDb()
        }
    }

    private fun refreshSavedMediaFromDb() {
        _savedMedia.value = querySavedMedia()
    }

    private fun querySavedMedia(): List<SavedMedia> =
        helper.readableDatabase.query(
            TABLE_SAVED_MEDIA,
            null,
            null,
            null,
            null,
            null,
            "captured_at DESC"
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.toSavedMedia()) }
        }

    suspend fun get(id: Long): NotificationItem? = withContext(Dispatchers.IO) {
        getInternal(helper.readableDatabase, id)
    }

    suspend fun observedApps(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            "SELECT package_name, MAX(app_name) FROM $TABLE GROUP BY package_name ORDER BY MAX(app_name) COLLATE NOCASE",
            null
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getString(1))
            }
        }
    }

    suspend fun itemsSince(timestamp: Long): List<NotificationItem> =
        itemsBetween(timestamp, System.currentTimeMillis())

    suspend fun allItems(): List<NotificationItem> = withContext(Dispatchers.IO) {
        query()
    }

    /** The count and rows belong to the same database snapshot; the sequence must not escape [block]. */
    suspend fun <T> withArchiveSnapshot(block: (Int, Sequence<NotificationItem>) -> T): T = withContext(Dispatchers.IO) {
        val job = coroutineContext
        val db = helper.readableDatabase
        db.beginTransactionNonExclusive()
        try {
            val count = db.rawQuery("SELECT COUNT(*) FROM $TABLE", null).use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0)
            }
            db.query(TABLE, null, null, null, null, null, "posted_at DESC, id DESC").use { cursor ->
                val items = sequence {
                    while (cursor.moveToNext()) {
                        job.ensureActive()
                        yield(cursor.toItem(null))
                    }
                }
                val result = block(count, items)
                db.setTransactionSuccessful()
                result
            }
        } finally {
            db.endTransaction()
        }
    }

    /** Match the widget's effective-priority rules without loading notification bodies. */
    suspend fun widgetCounts(now: Long = System.currentTimeMillis()): WidgetCounts = withContext(Dispatchers.IO) {
        val pending = "state='ACTIVE' AND (is_active=1 OR pinned=1) AND (is_vip=1 OR priority!='LOW' OR pinned=1)"
        val high = "(is_vip=1 OR (priority='HIGH' AND (category!='OTP' OR ? - posted_at<=900000)))"
        helper.readableDatabase.rawQuery(
            "SELECT COALESCE(SUM(CASE WHEN $pending THEN 1 ELSE 0 END),0), " +
                "COALESCE(SUM(CASE WHEN $pending AND $high THEN 1 ELSE 0 END),0), " +
                "COALESCE(SUM(CASE WHEN state='LATER' THEN 1 ELSE 0 END),0) FROM $TABLE",
            arrayOf(now.toString())
        ).use { cursor ->
            cursor.moveToFirst()
            WidgetCounts(cursor.getInt(0), cursor.getInt(1), cursor.getInt(2))
        }
    }

    suspend fun historyCounts(): HistoryCounts = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            "SELECT COUNT(CASE WHEN state IN ('DONE','ARCHIVED') OR (is_active=0 AND state='ACTIVE' AND pinned=0) THEN 1 END), " +
                "COUNT(CASE WHEN is_removed_by_source=1 THEN 1 END), " +
                "COUNT(CASE WHEN state IN ('ACTIVE','LATER') THEN 1 END) FROM $TABLE", null
        ).use { cursor ->
            cursor.moveToFirst()
            HistoryCounts(cursor.getInt(0), cursor.getInt(1), cursor.getInt(2))
        }
    }

    /** Counts match the Now, Later and Digest membership and local-day reminder boundaries. */
    suspend fun homeDashboardCounts(now: Long, startOfToday: Long, endOfToday: Long): HomeDashboardCounts =
        withContext(Dispatchers.IO) {
            val active = "state='ACTIVE'"
            val high = "(is_vip=1 OR (priority='HIGH' AND (category!='OTP' OR ? - posted_at<=900000)))"
            val pending = "$active AND (is_active=1 OR pinned=1) AND (is_vip=1 OR priority!='LOW' OR pinned=1)"
            helper.readableDatabase.rawQuery(
                "SELECT COUNT(CASE WHEN $pending THEN 1 END), " +
                    "COUNT(CASE WHEN state='LATER' THEN 1 END), " +
                    "COUNT(CASE WHEN $active AND is_vip=0 AND priority='LOW' THEN 1 END), " +
                    "COUNT(CASE WHEN $pending AND $high THEN 1 END), " +
                    "COUNT(CASE WHEN state='LATER' AND remind_at>=? AND remind_at<=? THEN 1 END), " +
                    "COUNT(CASE WHEN state='LATER' AND remind_at<? THEN 1 END), " +
                    "COUNT(CASE WHEN state='LATER' AND remind_at IS NOT NULL THEN 1 END), " +
                    "COUNT(CASE WHEN state='LATER' AND remind_at<=? THEN 1 END), COUNT(*), " +
                    "MIN(CASE WHEN state='ACTIVE' AND (is_active=1 OR pinned=1) AND is_vip=0 " +
                    "AND priority='HIGH' AND category='OTP' AND posted_at>=? THEN posted_at+900001 END) FROM $TABLE",
                arrayOf(now.toString(), startOfToday.toString(), endOfToday.toString(),
                    startOfToday.toString(), now.toString(), (now - 900_000L).toString())
            ).use { c ->
                c.moveToFirst()
                HomeDashboardCounts(c.getInt(0), c.getInt(1), c.getInt(2), c.getInt(3),
                    c.getInt(4), c.getInt(5), c.getInt(6), c.getInt(7), c.getInt(8),
                    if (c.isNull(9)) null else c.getLong(9))
            }
        }

    /** Stream the narrow projection so insights do not materialize the notification history. */
    suspend fun insights(range: InsightsTimeRange, now: Long = System.currentTimeMillis()): NotificationInsights =
        withContext(Dispatchers.IO) {
            val accumulator = InsightsAnalyzer.Accumulator(range)
            helper.readableDatabase.query(TABLE, arrayOf("posted_at", "app_name", "category"),
                "posted_at>=? AND posted_at<=?",
                arrayOf(InsightsAnalyzer.startOfRange(range, now).toString(), now.toString()),
                null, null, "pinned DESC, posted_at DESC").use { cursor ->
                while (cursor.moveToNext()) {
                    coroutineContext.ensureActive()
                    accumulator.add(cursor.getLong(0), cursor.getString(1),
                        enumOrDefault(cursor.getString(2), NotificationCategory.OTHER))
                }
            }
            accumulator.result()
        }

    /** Read dashboard suggestions with the same priority and ordering as the history list. */
    suspend fun insightsSnapshot(range: InsightsTimeRange, now: Long = System.currentTimeMillis()): InsightsSnapshot =
        withContext(Dispatchers.IO) {
            val stats = insights(range, now)
            val db = helper.readableDatabase
            val counts = db.rawQuery(
                "SELECT COUNT(CASE WHEN state='ACTIVE' AND (pinned=1 OR is_vip=1 OR " +
                    "(priority='HIGH' AND (category!='OTP' OR ? - posted_at<=900000))) THEN 1 END), " +
                    "COUNT(CASE WHEN state='LATER' THEN 1 END) FROM $TABLE",
                arrayOf(now.toString())
            ).use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0) to cursor.getInt(1)
            }
            val topPackage = stats.appDistributions.firstOrNull()?.first?.let { appName ->
                db.query(TABLE, arrayOf("package_name"), "app_name=?", arrayOf(appName),
                    null, null, "pinned DESC, posted_at DESC", "1").use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }
            InsightsSnapshot(stats, counts.first, counts.second, topPackage)
        }

    suspend fun historyPage(section: HomeSection, after: HistoryCursor?, limit: Int = 40,
        now: Long = System.currentTimeMillis(), focusOnHigh: Boolean = false): HistoryPage =
        withContext(Dispatchers.IO) {
            require(section in setOf(HomeSection.HISTORY, HomeSection.DELETED, HomeSection.ALL, HomeSection.DIGEST, HomeSection.LATER, HomeSection.NOW))
            require(limit in 1..100)
            val db = helper.readableDatabase
            val high = "(is_vip=1 OR (priority='HIGH' AND (category!='OTP' OR posted_at >= ${now - 900_000L})))"
            val where = when (section) {
                HomeSection.NOW -> "state='ACTIVE' AND (is_active=1 OR pinned=1) AND " +
                    "(is_vip=1 OR priority!='LOW' OR pinned=1)" +
                    if (focusOnHigh) " AND (pinned=1 OR $high)" else ""
                HomeSection.HISTORY -> "(state IN (?, ?) OR (is_active=0 AND state=? AND pinned=0))"
                HomeSection.ALL -> "state IN (?, ?)"
                HomeSection.DIGEST -> "state='ACTIVE' AND is_vip=0 AND priority='LOW'"
                HomeSection.LATER -> "state='LATER'"
                else -> "is_removed_by_source=1"
            }
            val args = when (section) {
                HomeSection.HISTORY -> mutableListOf(NotificationState.DONE.name, NotificationState.ARCHIVED.name, NotificationState.ACTIVE.name)
                HomeSection.ALL -> mutableListOf(NotificationState.ACTIVE.name, NotificationState.LATER.name)
                else -> mutableListOf()
            }
            val selection: String
            val order: String
            when (section) {
                HomeSection.NOW -> {
                    order = "pinned DESC, $high DESC, posted_at DESC, id DESC"
                    selection = if (after == null) where else {
                        args.addAll(listOf(if (after.pinned) "1" else "0", if (after.pinned) "1" else "0",
                            if (after.high) "1" else "0", if (after.high) "1" else "0",
                            after.sortAt.toString(), after.sortAt.toString(), after.id.toString()))
                        "$where AND (pinned<? OR (pinned=? AND ($high<CAST(? AS INTEGER) OR " +
                            "($high=CAST(? AS INTEGER) AND (posted_at<? OR (posted_at=? AND id<?))))))"
                    }
                }
                HomeSection.LATER -> {
                    val sort = "COALESCE(remind_at, 9223372036854775807)"
                    order = "$sort ASC, pinned DESC, posted_at DESC, id DESC"
                    selection = if (after == null) where else {
                        args.addAll(listOf(after.sortAt.toString(), after.sortAt.toString(),
                            if (after.pinned) "1" else "0", if (after.pinned) "1" else "0",
                            after.postedAt.toString(), after.postedAt.toString(), after.id.toString()))
                        "$where AND ($sort>CAST(? AS INTEGER) OR ($sort=CAST(? AS INTEGER) AND (pinned<? OR (pinned=? AND " +
                            "(posted_at<? OR (posted_at=? AND id<?))))))"
                    }
                }
                HomeSection.DIGEST -> {
                    order = "posted_at DESC, pinned DESC, id DESC"
                    selection = if (after == null) where else {
                        args.addAll(listOf(after.sortAt.toString(), after.sortAt.toString(),
                            if (after.pinned) "1" else "0", if (after.pinned) "1" else "0", after.id.toString()))
                        "$where AND (posted_at<? OR (posted_at=? AND (pinned<? OR (pinned=? AND id<?))))"
                    }
                }
                else -> {
                    val sort = if (section == HomeSection.ALL) "posted_at" else "updated_at"
                    order = "$sort DESC, id DESC"
                    selection = if (after == null) where else {
                        args.addAll(listOf(after.sortAt.toString(), after.sortAt.toString(), after.id.toString()))
                        "$where AND ($sort<? OR ($sort=? AND id<?))"
                    }
                }
            }
            val rows = db.query(TABLE, null, selection, args.toTypedArray(), null, null,
                order, (limit + 1).toString()).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.toItem(null)) }
            }
            val items = attachExpenses(db, rows.take(limit))
            val next = if (rows.size > limit) items.last().let {
                val sortAt = when (section) {
                    HomeSection.ALL, HomeSection.DIGEST, HomeSection.NOW -> it.postedAt
                    HomeSection.LATER -> it.remindAt ?: Long.MAX_VALUE
                    else -> it.updatedAt
                }
                HistoryCursor(sortAt, it.id, it.pinned, it.postedAt,
                    com.premraj.notiflow.intelligence.LocalIntelligence.effectivePriority(it, now) == NotificationPriority.HIGH)
            } else null
            HistoryPage(items, next)
        }

    /** Count rule matches without retaining history; return at most three recent examples. */
    suspend fun previewAutomationRule(keyword: String, packageName: String?): Pair<Int, List<NotificationItem>> =
        withContext(Dispatchers.IO) {
            val rule = AutomationRule("preview", keyword, packageName, AutomationAction.PIN)
            val examples = ArrayList<NotificationItem>(3)
            var count = 0
            helper.readableDatabase.query(TABLE, null, null, null, null, null, "updated_at DESC, id DESC").use { cursor ->
                while (cursor.moveToNext()) {
                    coroutineContext.ensureActive()
                    val item = cursor.toItem(null)
                    if (AutomationEngine.evaluate(listOf(rule), item.packageName, item.title, item.body, item.sender).matched) {
                        count++
                        if (examples.size < 3) examples.add(item)
                    }
                }
            }
            count to examples
        }

    /** Scan in bounded, stable-key batches; keep only the requested matches in memory. */
    suspend fun searchPage(
        after: SearchCursor?,
        limit: Int = 40,
        constraints: NotificationSearchConstraints = NotificationSearchConstraints(),
        matches: (NotificationItem) -> Boolean
    ): NotificationSearchPage = withContext(Dispatchers.IO) {
        require(limit in 1..100)
        val db = helper.readableDatabase
        val found = ArrayList<NotificationItem>(limit)
        val asciiToken = constraints.textTokens.filter { token ->
            token.isNotEmpty() && token.all { it in ' '..'~' }
        }.maxByOrNull { it.length }
        var cursor = after
        while (true) {
            coroutineContext.ensureActive()
            // Stop the first filtered query as soon as it can fill the requested page.
            val batchSize = if (asciiToken != null && cursor == after) limit else 128
            val clauses = mutableListOf<String>()
            val args = mutableListOf<String>()
            fun constrain(clause: String, value: String) { clauses.add(clause); args.add(value) }
            constraints.fromInclusive?.let { constrain("posted_at>=?", it.toString()) }
            constraints.untilExclusive?.let { constrain("posted_at<?", it.toString()) }
            constraints.categories.forEach { constrain("category=?", it.name) }
            constraints.states.forEach { constrain("state=?", it.name) }
            constraints.packageName?.let { constrain("package_name=?", it) }
            // SQLite lower() handles ASCII. Pass through other text for Kotlin's Unicode matching.
            asciiToken?.let { constrain(ASCII_SEARCH_CANDIDATE, it) }
            cursor?.let {
                // The leading bound lets SQLite seek into the posted-at index for each batch.
                clauses.add("(posted_at<=? AND (posted_at<? OR id<?))")
                args.addAll(listOf(it.postedAt.toString(), it.postedAt.toString(), it.id.toString()))
            }
            val selection = clauses.takeIf { it.isNotEmpty() }?.joinToString(" AND ")
            var scanned = 0
            db.query(TABLE, null, selection, args.toTypedArray(), null, null, "posted_at DESC, id DESC", batchSize.toString()).use { rows ->
                while (rows.moveToNext()) {
                    coroutineContext.ensureActive()
                    scanned++
                    cursor = SearchCursor(rows.getLong(rows.col("posted_at")), rows.getLong(rows.col("id")))
                    if (constraints.textTokens.isNotEmpty() && !matchesNotificationText(
                            constraints.textTokens, rows.getString(rows.col("app_name")),
                            rows.getString(rows.col("package_name")), rows.getNullableString("title"),
                            rows.getNullableString("body"), rows.getNullableString("sender"),
                            enumOrDefault(rows.getString(rows.col("category")), NotificationCategory.OTHER)
                        )) continue
                    val item = rows.toItem(null)
                    if (matches(item)) {
                        found.add(item)
                        if (found.size == limit) break
                    }
                }
            }
            if (found.size == limit) return@withContext NotificationSearchPage(attachExpenses(db, found), cursor)
            if (scanned < batchSize) return@withContext NotificationSearchPage(attachExpenses(db, found), null)
        }
        @Suppress("UNREACHABLE_CODE")
        NotificationSearchPage(found, null)
    }

    /** Read only the fields needed by WorkManager reconciliation. */
    suspend fun pendingReminders(): List<PendingReminder> = withContext(Dispatchers.IO) {
        helper.readableDatabase.query(
            TABLE, arrayOf("id", "remind_at"), "state=? AND remind_at IS NOT NULL",
            arrayOf(NotificationState.LATER.name), null, null, null
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(PendingReminder(cursor.getLong(0), cursor.getLong(1)))
            }
        }
    }

    suspend fun itemsBetween(
        sinceExclusive: Long,
        untilInclusive: Long,
        pageSize: Int = 500
    ): List<NotificationItem> = withContext(Dispatchers.IO) {
        require(pageSize > 0) { "pageSize must be positive" }
        val db = helper.readableDatabase
        val result = mutableListOf<NotificationItem>()
        var beforePostedAt: Long? = null
        var beforeId: Long? = null
        while (true) {
            val selection: String
            val args: Array<String>
            if (beforePostedAt == null || beforeId == null) {
                selection = "posted_at>? AND posted_at<=?"
                args = arrayOf(sinceExclusive.toString(), untilInclusive.toString())
            } else {
                selection = "posted_at>? AND posted_at<=? AND (posted_at<? OR (posted_at=? AND id<?))"
                args = arrayOf(sinceExclusive.toString(), untilInclusive.toString(), beforePostedAt.toString(), beforePostedAt.toString(), beforeId.toString())
            }
            val page = db.query(TABLE, null, selection, args, null, null, "posted_at DESC, id DESC", pageSize.toString()).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.toItem(null)) }
            }
            if (page.isEmpty()) break
            result += page
            val last = page.last()
            beforePostedAt = last.postedAt
            beforeId = last.id
            if (page.size < pageSize) break
        }
        result
    }

    suspend fun cleanup(retentionDays: Int): Int = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            val now = System.currentTimeMillis()
            val retentionCutoff = now - retentionDays * 86_400_000L
            // Later is a user-managed follow-up queue even after its reminder is
            // delivered or canceled. VIP items are also intentionally retained.
            val removable = "posted_at<? AND pinned=0 AND is_vip=0 AND state!=? AND remind_at IS NULL AND is_active=0"
            val later = NotificationState.LATER.name
            var count = helper.writableDatabase.delete(TABLE, removable, arrayOf(retentionCutoff.toString(), later))
            val otpCutoff = now - 2 * 86_400_000L
            count += helper.writableDatabase.delete(TABLE, "$removable AND category=?", arrayOf(otpCutoff.toString(), later, NotificationCategory.OTP.name))
            val lowValueCutoff = now - minOf(retentionDays, 14) * 86_400_000L
            count += helper.writableDatabase.delete(TABLE, "$removable AND category IN (?,?)", arrayOf(lowValueCutoff.toString(), later, NotificationCategory.PROMOTION.name, NotificationCategory.SPAM.name))
            val deliveryCutoff = now - minOf(retentionDays, 21) * 86_400_000L
            count += helper.writableDatabase.delete(TABLE, "$removable AND category=?", arrayOf(deliveryCutoff.toString(), later, NotificationCategory.DELIVERY.name))
            refreshFromDb()
            count
        }
    }

    suspend fun storageStats(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val count = helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
        count to helper.databaseName.let { _ ->
            runCatching { helper.writableDatabase.path?.let { java.io.File(it).length() } ?: 0L }.getOrDefault(0L)
        }
    }

    suspend fun findRecentMessage(
        packageName: String,
        sender: String?,
        withinMillis: Long = 12 * 60 * 60 * 1000L
    ): NotificationItem? = withContext(Dispatchers.IO) {
        val db = helper.readableDatabase
        val since = System.currentTimeMillis() - withinMillis
        val selection = if (sender.isNullOrBlank()) {
            "package_name = ? AND posted_at >= ? AND body IS NOT NULL AND body != '' AND is_removed_by_source = 0"
        } else {
            "package_name = ? AND (sender = ? OR title = ?) AND posted_at >= ? AND body IS NOT NULL AND body != '' AND is_removed_by_source = 0"
        }
        val args = if (sender.isNullOrBlank()) {
            arrayOf(packageName, since.toString())
        } else {
            arrayOf(packageName, sender, sender, since.toString())
        }
        db.query(
            TABLE,
            null,
            selection,
            args,
            null,
            null,
            "posted_at DESC",
            "1"
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.toItem(null) else null
        }
    }

    suspend fun importNotifications(items: List<NotificationItem>): Int = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            val db = helper.writableDatabase
            var imported = 0
            db.beginTransaction()
            try {
                items.forEach { item ->
                    // Only an existing key is a duplicate. CONFLICT_IGNORE also
                    // suppresses unrelated constraint failures, which would
                    // otherwise make a partial import look successful.
                    val alreadyPresent = db.query(
                        TABLE, arrayOf("id"), "notification_key=?", arrayOf(item.notificationKey),
                        null, null, null, "1"
                    ).use { it.moveToFirst() }
                    if (alreadyPresent) return@forEach
                    val values = ContentValues().apply {
                        put("notification_key", item.notificationKey)
                        put("package_name", item.packageName)
                        put("app_name", item.appName)
                        putNullable("title", item.title)
                        putNullable("body", item.body)
                        putNullable("sender", item.sender)
                        put("posted_at", item.postedAt)
                        put("updated_at", item.updatedAt)
                        item.removedAt?.let { put("removed_at", it) } ?: putNull("removed_at")
                        put("is_active", if (item.isActiveOnSystem) 1 else 0)
                        put("category", item.category.name)
                        put("priority", item.priority.name)
                        put("confidence", item.confidence)
                        put("category_overridden", if (item.categoryOverridden) 1 else 0)
                        put("priority_overridden", if (item.priorityOverridden) 1 else 0)
                        put("state", item.state.name)
                        item.remindAt?.let { put("remind_at", it) } ?: putNull("remind_at")
                        put("pinned", if (item.pinned) 1 else 0)
                        put("is_vip", if (item.isVip) 1 else 0)
                        put("read", if (item.read) 1 else 0)
                        item.amountHint?.let { put("amount_hint", it) } ?: putNull("amount_hint")
                        put("is_removed_by_source", if (item.isRemovedBySource) 1 else 0)
                    }
                    db.insertOrThrow(TABLE, null, values)
                    imported++
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            refreshFromDb()
            imported
        }
    }

    suspend fun deleteExpenseByNotificationId(notificationId: Long) = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            helper.writableDatabase.delete(TABLE_EXPENSES, "notification_id=?", arrayOf(notificationId.toString()))
            refreshFromDb()
        }
    }

    suspend fun expenseCount(): Int = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_EXPENSES", null).use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }
    }

    suspend fun getExpenseSummary(since: Long = 0L, until: Long = Long.MAX_VALUE): ExpenseSummary =
        withContext(Dispatchers.IO) {
            var totalDebit = 0.0
            var totalCredit = 0.0
            var debitCount = 0
            var creditCount = 0
            val categoryMap = mutableMapOf<ExpenseCategory, Double>()

            helper.readableDatabase.rawQuery(
                "SELECT transaction_type, expense_category, SUM(amount), COUNT(*) FROM $TABLE_EXPENSES " +
                    "WHERE timestamp >= ? AND timestamp <= ? GROUP BY transaction_type, expense_category",
                arrayOf(since.toString(), until.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val type = enumOrDefault(cursor.getString(0), TransactionType.DEBIT)
                    val category = enumOrDefault(cursor.getString(1), ExpenseCategory.GENERAL)
                    val amount = cursor.getDouble(2)
                    val count = cursor.getInt(3)
                    if (type == TransactionType.DEBIT) {
                        totalDebit += amount
                        debitCount += count
                        categoryMap[category] = categoryMap.getOrDefault(category, 0.0) + amount
                    } else {
                        totalCredit += amount
                        creditCount += count
                    }
                }
            }

            ExpenseSummary(
                totalDebit = totalDebit,
                totalCredit = totalCredit,
                netBalanceDiff = totalCredit - totalDebit,
                debitCount = debitCount,
                creditCount = creditCount,
                categoryBreakdown = categoryMap
            )
        }

    suspend fun expensePage(
        since: Long, until: Long, type: TransactionType?, after: ExpenseCursor?, limit: Int = 40
    ): ExpensePage = withContext(Dispatchers.IO) {
        require(limit in 1..100)
        val where = mutableListOf("timestamp >= ?", "timestamp <= ?")
        val args = mutableListOf(since.toString(), until.toString())
        if (type != null) {
            // Unknown persisted types have historically been displayed as debits.
            where += if (type == TransactionType.CREDIT) "transaction_type = ?" else "transaction_type != ?"
            args += TransactionType.CREDIT.name
        }
        if (after != null) {
            where += "(timestamp < ? OR (timestamp = ? AND id < ?))"
            args += listOf(after.timestamp.toString(), after.timestamp.toString(), after.id.toString())
        }
        val rows = queryExpenses(where.joinToString(" AND "), args.toTypedArray(), "timestamp DESC, id DESC", limit + 1)
        val items = rows.take(limit)
        ExpensePage(items, if (rows.size > limit) items.last().let { ExpenseCursor(it.timestamp, it.id) } else null)
    }

    suspend fun synchronizeVipFlags(rules: Set<String>) = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            val db = helper.writableDatabase
            if (rules.isEmpty()) {
                val values = ContentValues().apply {
                    put("is_vip", 0)
                    put("updated_at", System.currentTimeMillis())
                }
                if (db.update(TABLE, values, "is_vip=1", null) > 0) refreshFromDb()
                return@withLock
            }
            var changed = false
            db.beginTransaction()
            try {
                db.query(TABLE, arrayOf("id", "package_name", "sender", "is_vip"), null, null, null, null, null).use { cursor ->
                    val idIndex = cursor.getColumnIndexOrThrow("id")
                    val packageIndex = cursor.getColumnIndexOrThrow("package_name")
                    val senderIndex = cursor.getColumnIndexOrThrow("sender")
                    val vipIndex = cursor.getColumnIndexOrThrow("is_vip")
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idIndex)
                        val packageName = cursor.getString(packageIndex)
                        val sender = if (cursor.isNull(senderIndex)) null else cursor.getString(senderIndex)
                        val normalizedSender = sender.orEmpty().trim().lowercase()
                        val shouldBeVip = "$packageName|" in rules || "$packageName|$normalizedSender" in rules
                        val isVip = cursor.getInt(vipIndex) == 1
                        if (isVip != shouldBeVip) {
                            val values = ContentValues().apply {
                                put("is_vip", if (shouldBeVip) 1 else 0)
                                put("updated_at", System.currentTimeMillis())
                            }
                            changed = db.update(TABLE, values, "id=?", arrayOf(id.toString())) > 0 || changed
                        }
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            if (changed) refreshFromDb()
        }
    }

    private suspend fun update(id: Long, fill: ContentValues.() -> Unit) = withContext(Dispatchers.IO) {
        mutationMutex.withLock {
            val values = ContentValues().apply {
                fill()
                put("updated_at", System.currentTimeMillis())
            }
            helper.writableDatabase.update(TABLE, values, "id=?", arrayOf(id.toString()))
            notifyItemChanged()
        }
    }

    private fun findByKey(db: SQLiteDatabase, key: String): NotificationItem? {
        return db.query(TABLE, null, "notification_key=?", arrayOf(key), null, null, null, "1").use { cursor ->
            if (cursor.moveToFirst()) cursor.toItem(null) else null
        }
    }

    private fun getInternal(db: SQLiteDatabase, id: Long): NotificationItem? {
        val expense = queryExpenseByNotifId(db, id)
        return db.query(TABLE, null, "id=?", arrayOf(id.toString()), null, null, null, "1").use { cursor ->
            if (cursor.moveToFirst()) cursor.toItem(expense) else null
        }
    }

    private fun queryExpenseByNotifId(db: SQLiteDatabase, notifId: Long): ExpenseTransaction? {
        return db.query(TABLE_EXPENSES, null, "notification_id=?", arrayOf(notifId.toString()), null, null, null, "1").use { cursor ->
            if (cursor.moveToFirst()) cursor.toExpense() else null
        }
    }

    private fun queryExpenses(
        selection: String? = null,
        args: Array<String>? = null,
        order: String = "timestamp DESC",
        limit: Int? = null
    ): List<ExpenseTransaction> {
        return helper.readableDatabase.query(TABLE_EXPENSES, null, selection, args, null, null, order, limit?.toString()).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toExpense())
            }
        }
    }

    /** A page contains at most 100 IDs, safely below SQLite's bind parameter limit. */
    private fun attachExpenses(db: SQLiteDatabase, items: List<NotificationItem>): List<NotificationItem> {
        if (items.isEmpty()) return items
        val placeholders = List(items.size) { "?" }.joinToString(",")
        val expenses = db.query(TABLE_EXPENSES, null, "notification_id IN ($placeholders)",
            items.map { it.id.toString() }.toTypedArray(), null, null, null).use { cursor ->
            buildMap { while (cursor.moveToNext()) cursor.toExpense().let { put(it.notificationId, it) } }
        }
        return items.map { it.copy(expenseTransaction = expenses[it.id]) }
    }

    private fun query(
        selection: String? = null,
        args: Array<String>? = null,
        order: String = "pinned DESC, posted_at DESC",
        limit: Int? = null,
        expenses: List<ExpenseTransaction> = queryExpenses()
    ): List<NotificationItem> {
        val allExpenses = expenses.associateBy { it.notificationId }
        return helper.readableDatabase.query(TABLE, null, selection, args, null, null, order, limit?.toString()).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow("id"))
                    add(cursor.toItem(allExpenses[id]))
                }
            }
        }
    }

    private fun refreshFromDb() {
        _revision.value++
    }

    private fun notifyItemChanged() {
        // The revision invalidates database-backed views; rows are not retained in memory.
        _revision.value++
    }

    private fun Cursor.toExpense() = ExpenseTransaction(
        id = getLong(col("id")),
        notificationId = getLong(col("notification_id")),
        amount = getDouble(col("amount")),
        transactionType = enumOrDefault(getString(col("transaction_type")), TransactionType.DEBIT),
        merchantOrParty = getNullableString("merchant_or_party"),
        accountRef = getNullableString("account_ref"),
        balanceAfter = getNullableDouble("balance_after"),
        expenseCategory = enumOrDefault(getString(col("expense_category")), ExpenseCategory.GENERAL),
        timestamp = getLong(col("timestamp"))
    )

    private fun Cursor.toItem(expense: ExpenseTransaction?) = NotificationItem(
        id = getLong(col("id")),
        notificationKey = getString(col("notification_key")),
        packageName = getString(col("package_name")),
        appName = getString(col("app_name")),
        title = getNullableString("title"),
        body = getNullableString("body"),
        sender = getNullableString("sender"),
        postedAt = getLong(col("posted_at")),
        updatedAt = getLong(col("updated_at")),
        removedAt = getNullableLong("removed_at"),
        isActiveOnSystem = getInt(col("is_active")) == 1,
        category = enumOrDefault(getString(col("category")), NotificationCategory.OTHER),
        priority = enumOrDefault(getString(col("priority")), NotificationPriority.NORMAL),
        confidence = getFloat(col("confidence")),
        categoryOverridden = getInt(col("category_overridden")) == 1,
        priorityOverridden = getInt(col("priority_overridden")) == 1,
        state = enumOrDefault(getString(col("state")), NotificationState.ACTIVE),
        remindAt = getNullableLong("remind_at"),
        pinned = getInt(col("pinned")) == 1,
        isVip = getInt(col("is_vip")) == 1,
        read = getInt(col("read")) == 1,
        amountHint = getNullableDouble("amount_hint"),
        isRemovedBySource = getIntOrZero("is_removed_by_source") == 1,
        expenseTransaction = expense
    )

    private fun Cursor.col(name: String) = getColumnIndexOrThrow(name)
    private fun Cursor.getIntOrZero(name: String): Int = getColumnIndex(name).let { if (it >= 0) getInt(it) else 0 }
    private fun Cursor.getNullableString(name: String): String? = col(name).let { if (isNull(it)) null else getString(it) }
    private fun Cursor.getNullableLong(name: String): Long? = col(name).let { if (isNull(it)) null else getLong(it) }
    private fun Cursor.getNullableDouble(name: String): Double? = col(name).let { if (isNull(it)) null else getDouble(it) }

    private inline fun <reified T : Enum<T>> enumOrDefault(value: String?, fallback: T): T =
        value?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: fallback

    private fun ContentValues.putNullable(key: String, value: String?) {
        if (value == null) putNull(key) else put(key, value)
    }

    private fun Cursor.toSavedMedia(): SavedMedia {
        val id = getLong(col("id"))
        val kind = enumOrDefault(getNullableString("kind"), SavedMediaKind.IMAGE)
        return SavedMedia(
            id = id,
            packageName = getNullableString("package_name").orEmpty(),
            displayName = getNullableString("display_name").orEmpty(),
            kind = kind,
            mimeType = getNullableString("mime_type"),
            sizeBytes = getLongOrNull("size_bytes") ?: 0L,
            contentHash = getNullableString("content_hash").orEmpty(),
            savedPath = getNullableString("saved_path").orEmpty(),
            originalUri = getNullableString("original_uri").orEmpty(),
            capturedAt = getLongOrNull("captured_at") ?: 0L,
            savedAt = getLongOrNull("saved_at") ?: 0L,
            notificationId = getNullableLong("notification_id")
        )
    }

    private fun Cursor.getLongOrNull(name: String): Long? =
        getColumnIndex(name).takeIf { it >= 0 && !isNull(it) }?.let { getLong(it) }

    private class Db(context: Context, name: String) : SQLiteOpenHelper(context, name, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE $TABLE (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    notification_key TEXT NOT NULL UNIQUE,
                    package_name TEXT NOT NULL,
                    app_name TEXT NOT NULL,
                    title TEXT,
                    body TEXT,
                    sender TEXT,
                    posted_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL,
                    removed_at INTEGER,
                    is_active INTEGER NOT NULL DEFAULT 1,
                    category TEXT NOT NULL,
                    priority TEXT NOT NULL,
                    confidence REAL NOT NULL DEFAULT 0,
                    category_overridden INTEGER NOT NULL DEFAULT 0,
                    priority_overridden INTEGER NOT NULL DEFAULT 0,
                    state TEXT NOT NULL DEFAULT 'ACTIVE',
                    remind_at INTEGER,
                    pinned INTEGER NOT NULL DEFAULT 0,
                    is_vip INTEGER NOT NULL DEFAULT 0,
                    read INTEGER NOT NULL DEFAULT 0,
                    amount_hint REAL,
                    is_removed_by_source INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX idx_notifications_posted ON $TABLE(posted_at DESC)")
            db.execSQL("CREATE INDEX idx_notifications_package ON $TABLE(package_name)")
            db.execSQL("CREATE INDEX idx_notifications_state ON $TABLE(state)")
            db.execSQL("CREATE INDEX idx_notifications_category ON $TABLE(category)")
            db.execSQL("CREATE INDEX idx_notifications_source_removed ON $TABLE(is_removed_by_source)")
            db.execSQL("CREATE INDEX idx_notifications_updated ON $TABLE(updated_at DESC, id DESC)")

            createExpenseTable(db)
            createSavedMediaTable(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN is_deleted_by_sender INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_notifications_deleted ON $TABLE(is_deleted_by_sender)")
            }
            if (oldVersion < 3) {
                createExpenseTable(db)
            }
            if (oldVersion < 4) {
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN is_removed_by_source INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE $TABLE SET is_removed_by_source = is_deleted_by_sender WHERE is_deleted_by_sender = 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_notifications_source_removed ON $TABLE(is_removed_by_source)")
                db.execSQL("DROP INDEX IF EXISTS idx_notifications_deleted")
            }
            if (oldVersion < 5) {
                createSavedMediaTable(db)
            }
            if (oldVersion < 6) {
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_notifications_updated ON $TABLE(updated_at DESC, id DESC)")
            }
        }

        private fun createExpenseTable(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_EXPENSES (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    notification_id INTEGER NOT NULL UNIQUE,
                    amount REAL NOT NULL,
                    transaction_type TEXT NOT NULL,
                    merchant_or_party TEXT,
                    account_ref TEXT,
                    balance_after REAL,
                    expense_category TEXT NOT NULL,
                    timestamp INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_expenses_timestamp ON $TABLE_EXPENSES(timestamp DESC)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_expenses_type ON $TABLE_EXPENSES(transaction_type)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_expenses_category ON $TABLE_EXPENSES(expense_category)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_expenses_notif_id ON $TABLE_EXPENSES(notification_id)")
        }

        private fun createSavedMediaTable(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_SAVED_MEDIA (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    package_name TEXT NOT NULL,
                    display_name TEXT NOT NULL,
                    kind TEXT NOT NULL,
                    mime_type TEXT,
                    size_bytes INTEGER NOT NULL DEFAULT 0,
                    content_hash TEXT NOT NULL UNIQUE,
                    saved_path TEXT NOT NULL,
                    original_uri TEXT NOT NULL UNIQUE,
                    captured_at INTEGER NOT NULL,
                    saved_at INTEGER NOT NULL,
                    notification_id INTEGER
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_saved_media_captured ON $TABLE_SAVED_MEDIA(captured_at DESC)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_saved_media_package ON $TABLE_SAVED_MEDIA(package_name)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_saved_media_notification ON $TABLE_SAVED_MEDIA(notification_id)")
        }


    }

    private companion object {
        const val DB_NAME = "notiflow.db"
        const val DB_VERSION = 6
        const val TABLE = "notifications"
        const val TABLE_EXPENSES = "expense_transactions"
        const val TABLE_SAVED_MEDIA = "saved_media"

        private val SEARCH_TEXT = buildString {
            append("(app_name || ' ' || package_name")
            for (column in listOf("title", "body", "sender")) {
                append(" || COALESCE(' ' || $column, '')")
            }
            append(" || ' ' || CASE category")
            for (category in NotificationCategory.entries) {
                append(" WHEN '${category.name}' THEN ${DatabaseUtils.sqlEscapeString(category.label)}")
            }
            append(" ELSE ${DatabaseUtils.sqlEscapeString(NotificationCategory.OTHER.label)} END)")
        }
        private val ASCII_SEARCH_CANDIDATE =
            "(instr(lower($SEARCH_TEXT), ?) > 0 OR length(CAST($SEARCH_TEXT AS BLOB)) != length($SEARCH_TEXT))"
    }
}

