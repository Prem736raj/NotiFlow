package com.premraj.notiflow.data

import android.content.Context
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.premraj.notiflow.OptInInstrumentationTest
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Explicit opt-in; a diagnostic on synthetic data, not a release performance gate. */
@OptInInstrumentationTest
@RunWith(AndroidJUnit4::class)
class HistoryScaleInstrumentedTest {
    @Test
    fun measureSyntheticHistory() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("notiflowScale") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "scale-${UUID.randomUUID()}.db"
        val store = NotificationStore(context, name)
        store.initialLoadComplete.first { it }
        val now = System.currentTimeMillis()
        val db = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        try {
            var inserted = 0
            val sizes = if (InstrumentationRegistry.getArguments().getString("notiflowScale50k") == "true")
                listOf(50_000) else listOf(10_000, 50_000, 100_000)
            for (size in sizes) {
                db.beginTransaction()
                try {
                    db.compileStatement(
                        "INSERT INTO notifications (notification_key, package_name, app_name, title, body, posted_at, updated_at, category, priority, state, is_active) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
                    ).use { statement ->
                        for (index in inserted until size) {
                            statement.bindString(1, "synthetic-$index")
                            statement.bindString(2, "com.example.app${index % 12}")
                            statement.bindString(3, "Synthetic app ${index % 12}")
                            statement.bindString(4, if (index % 1000 == 0) "sparse-marker" else "Regular alert")
                            statement.bindString(5, "Synthetic notification content for history performance measurement.")
                            statement.bindLong(6, now - index * 1000L)
                            statement.bindLong(7, now - index * 1000L)
                            statement.bindString(8, "MESSAGE")
                            statement.bindString(9, if (index % 5 == 0) "HIGH" else "NORMAL")
                            statement.bindString(10, if (index % 8 == 0) "LATER" else "ACTIVE")
                            statement.bindLong(11, 1)
                            statement.executeInsert()
                        }
                    }
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
                inserted = size

                suspend fun measure(name: String, operation: suspend () -> Unit) {
                    operation() // warm-up; report individual hot samples rather than an unreliable p95
                    val samples = List(3) {
                        val start = SystemClock.elapsedRealtimeNanos()
                        operation()
                        (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
                    }
                    val status = Bundle().apply {
                        putString("scale", "rows=$size operation=$name warm_ms=${samples.joinToString(",") { "%.1f".format(java.util.Locale.US, it) }} process_pss_kib=${Debug.getPss()}")
                    }
                    InstrumentationRegistry.getInstrumentation().sendStatus(2, status)
                }

                measure("now_first_page") {
                    assertEquals(40, store.historyPage(HomeSection.NOW, null, now = now).items.size)
                }
                measure("all_first_page") {
                    assertEquals(40, store.historyPage(HomeSection.ALL, null, now = now).items.size)
                }
                measure("search_common") {
                    assertEquals(40, store.searchPage(null) { it.title == "Regular alert" }.items.size)
                }
                measure("search_sparse") {
                    val result = store.searchPage(null) { it.title == "sparse-marker" }
                    assertEquals(minOf(40, (size + 999) / 1000), result.items.size)
                }
                measure("search_no_match") {
                    assertTrue(store.searchPage(null) { it.title == "absent-marker" }.items.isEmpty())
                }
                for ((label, token, expected) in listOf(
                    Triple("search_text_common", "regular", 40),
                    Triple("search_text_sparse", "sparse-marker", minOf(40, (size + 999) / 1000)),
                    Triple("search_text_no_match", "absent-marker", 0)
                )) {
                    measure("${label}_unfiltered") {
                        val result = store.searchPage(null) {
                            matchesNotificationText(listOf(token), it.appName, it.packageName, it.title, it.body, it.sender, it.category)
                        }
                        assertEquals(expected, result.items.size)
                    }
                    measure(label) {
                        val result = store.searchPage(null, constraints = NotificationSearchConstraints(textTokens = listOf(token))) { true }
                        assertEquals(expected, result.items.size)
                    }
                }
            }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
