package com.premraj.notiflow.wellbeing

import android.app.UiAutomation
import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.*
import androidx.room.Room
import androidx.test.core.app.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.R
import com.premraj.notiflow.data.AppThemeMode
import com.premraj.notiflow.ui.NotiFlowTheme
import com.premraj.notiflow.wellbeing.data.*
import com.premraj.notiflow.wellbeing.extras.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.*
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class InsightsScreenAcceptanceTest {
    @Test fun storedHistoryAndCollectionHealthRenderAndResumeReflectsDeletedHistory() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val automation = InstrumentationRegistry.getInstrumentation()
            .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val db = Room.inMemoryDatabaseBuilder(context, WellbeingDatabase::class.java).build()
        val file = File(context.cacheDir, "insights-ui-${UUID.randomUUID()}.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settings = WellbeingSettings(PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }))
        val usage = WellbeingRepository(context, db.dao(), settings)
        val repo = InsightRepository(context, db, settings, usage)
        val local = WellbeingLocales.context(context, "en")
        var activity: ActivityScenario<MainActivity>? = null
        @Suppress("DEPRECATION")
        fun node(text: String?, scroll: Boolean = false): AccessibilityNodeInfo? {
            fun visit(n: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
                if (if (scroll) n.isScrollable else n.text?.toString() == text || n.contentDescription?.toString() == text)
                    return AccessibilityNodeInfo.obtain(n)
                if (depth > 25) return null
                for (i in 0 until minOf(n.childCount, 80)) {
                    val child = n.getChild(i) ?: continue
                    val found = visit(child, depth + 1); child.recycle()
                    if (found != null) return found
                }
                return null
            }
            val root = automation.rootInActiveWindow ?: return null
            return try { visit(root, 0) } finally { root.recycle() }
        }
        suspend fun await(text: String, scroll: Boolean = false) {
            withTimeout(20_000) {
                while (node(text) == null) {
                    if (scroll) node(null, true)?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                    delay(100)
                }
            }
        }
        fun preview(name: String) {
            if (InstrumentationRegistry.getArguments().getString("extrasPreview") == "true") {
                automation.takeScreenshot()?.let { bitmap ->
                    File(context.filesDir, name).outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    bitmap.recycle()
                }
            }
        }
        try {
            val day = LocalDate.now().minusDays(1); val zone = ZoneId.systemDefault()
            val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            db.dao().replaceDay(DailyStats(day.toString(), start, end, 10_000),
                listOf(UsageSession("synthetic.reader", start + 1000, start + 11_000)))
            db.dao().record(DeviceEvent(start + 1000, "UNLOCK"))
            activity = ActivityScenario.launch(MainActivity::class.java)
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
                    InsightsViewModel::class.java -> InsightsViewModel(repo, usage)
                    WellbeingPresentationViewModel::class.java -> WellbeingPresentationViewModel(ExtrasSettings(context), context)
                    else -> error("Unexpected fixture ViewModel")
                } as T
            }
            activity.onActivity { owner ->
                val provider = ViewModelProvider(owner, factory)
                val vm = provider[InsightsViewModel::class.java]
                val presentation = provider[WellbeingPresentationViewModel::class.java]
                owner.setContent { NotiFlowTheme(AppThemeMode.LIGHT, false) {
                    WellbeingLocale("en") { InsightsScreen({}, vm, presentation) }
                } }
            }
            await(local.getString(R.string.wb_trigger_coverage, 1, 1))
            await(local.getString(R.string.wb_capture_permission))
            preview("insights-history-en.png")
            activity.moveToState(Lifecycle.State.CREATED)
            db.dao().clear()
            activity.moveToState(Lifecycle.State.RESUMED)
            await(local.getString(R.string.wb_trigger_coverage, 0, 0))
            await(local.getString(R.string.wb_insight_recorded_days, 0), scroll = true)
            preview("insights-empty-coverage-en.png")
            assertNull(db.insights().baseline())
        } finally {
            activity?.close(); db.close()
            scope.cancel(); scope.coroutineContext[Job]!!.join(); file.delete()
        }
    }
}
