package com.premraj.notiflow.wellbeing

import android.app.UiAutomation
import android.content.*
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.premraj.notiflow.R
import com.premraj.notiflow.appGraph
import com.premraj.notiflow.data.AppThemeMode
import com.premraj.notiflow.wellbeing.extras.*
import com.premraj.notiflow.wellbeing.protection.ProtectionBlockedActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HabitAcceptanceTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val automation get() = InstrumentationRegistry.getInstrumentation()
        .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    @Suppress("DEPRECATION")
    private fun findAny(texts: Set<String>): AccessibilityNodeInfo? {
        fun visit(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
            if (node.text?.toString() in texts || node.contentDescription?.toString() in texts)
                return AccessibilityNodeInfo.obtain(node)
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
    private fun find(text: String) = findAny(setOf(text))
    private suspend fun await(text: String) {
        try { withTimeout(20_000) { while (find(text) == null) delay(100) } }
        catch (timeout: TimeoutCancellationException) {
            automation.takeScreenshot()?.let { bitmap ->
                java.io.File(context.filesDir, "habit-await-timeout.png").outputStream().use {
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }; bitmap.recycle()
            }
            throw AssertionError("Timed out waiting for visible text: $text", timeout)
        }
    }
    private fun click(text: String) {
        var node = find(text)
        while (node != null && !node.isClickable) node = node.parent
        assertNotNull("Clickable action: $text", node)
        assertTrue(node!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }
    @Test fun readAndWalkTimersSurviveBackgroundAndRotationInBothLanguages() = runBlocking {
        val settings = ExtrasSettings(context); val old = settings.flow.first()
        val theme = context.appGraph.preferences.appThemeMode
        try {
            for ((habit, language, mode) in listOf(Triple(ReplacementHabit.READ, "en", AppThemeMode.LIGHT),
                Triple(ReplacementHabit.WALK, "hi", AppThemeMode.AMOLED))) {
                settings.habit(habit); settings.language(language)
                context.appGraph.preferences.appThemeMode = mode
                val local = WellbeingLocales.context(context, language)
                val activity = ActivityScenario.launch<HabitActivity>(Intent(context, HabitActivity::class.java).putExtra("returnHome", true))
                try {
                    await(local.getString(R.string.wb_habit_duration, habit.seconds))
                    await(local.getString(R.string.wb_start)); click(local.getString(R.string.wb_start))
                    await(local.getString(R.string.wb_restart))
                    activity.moveToState(Lifecycle.State.CREATED)
                    delay(2200)
                    activity.moveToState(Lifecycle.State.RESUMED)
                    activity.recreate()
                    await(local.getString(R.string.wb_restart))
                    val progressed = (0 until habit.seconds).map { local.getString(R.string.wb_seconds_remaining, it) }.toSet()
                    withTimeout(15_000) { while (findAny(progressed) == null) delay(100) }
                    assertEquals(mode, context.appGraph.preferences.appThemeMode)
                    if (InstrumentationRegistry.getArguments().getString("extrasPreview") == "true") {
                        automation.takeScreenshot()?.let { bitmap ->
                            java.io.File(context.filesDir, "habit-${habit.name.lowercase()}-$language.png").outputStream().use {
                                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                            }; bitmap.recycle()
                        }
                    }
                    assertTrue(automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
                    withTimeout(15_000) { while (activity.state != Lifecycle.State.DESTROYED) delay(100) }
                } finally { activity.close() }
            }
        } finally { settings.habit(old.habit); settings.language(old.language); context.appGraph.preferences.appThemeMode = theme }
    }
    @Test fun protectionPauseOpensPreferredWalkAndBackReturnsHome() = runBlocking {
        val settings = ExtrasSettings(context); val old = settings.flow.first()
        var pause: ActivityScenario<ProtectionBlockedActivity>? = null
        try {
            settings.habit(ReplacementHabit.WALK); settings.language("en")
            pause = ActivityScenario.launch(ProtectionBlockedActivity::class.java)
            val local = WellbeingLocales.context(context, "en")
            val action = local.getString(R.string.wb_habit_action, local.getString(R.string.wb_walk))
            await(action); click(action)
            await(local.getString(R.string.wb_habit_duration, 180))
            assertTrue(automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
            withTimeout(15_000) {
                while (automation.rootInActiveWindow?.packageName?.toString().let { it == null || it == context.packageName }) delay(100)
            }
        } finally { pause?.close(); settings.habit(old.habit); settings.language(old.language) }
    }
}
