package com.premraj.notiflow.wellbeing

import android.app.UiAutomation
import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.R
import com.premraj.notiflow.appGraph
import com.premraj.notiflow.data.AppThemeMode
import com.premraj.notiflow.wellbeing.extras.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrivacyAcceptanceTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val automation get() = InstrumentationRegistry.getInstrumentation()
        .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    @Suppress("DEPRECATION")
    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun visit(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
            if (predicate(node)) return AccessibilityNodeInfo.obtain(node)
            if (depth > 30) return null
            for (i in 0 until minOf(node.childCount, 100)) {
                val child = node.getChild(i) ?: continue
                val result = visit(child, depth + 1); child.recycle()
                if (result != null) return result
            }
            return null
        }
        val root = automation.rootInActiveWindow ?: return null
        return try { visit(root, 0) } finally { root.recycle() }
    }
    @Suppress("DEPRECATION")
    private fun visible(text: String): Boolean = find {
        fun normalized(value: String?) = value.orEmpty().replace(Regex("\\s+"), " ").trim()
        it.isVisibleToUser && (normalized(it.text?.toString()).contains(normalized(text)) ||
            normalized(it.contentDescription?.toString()) == normalized(text))
    }?.let { it.recycle(); true } ?: false
    private fun screenshot(name: String) {
        automation.takeScreenshot()?.let { bitmap ->
            java.io.File(context.filesDir, name).outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }; bitmap.recycle()
        }
    }
    private suspend fun await(text: String) {
        try { withTimeout(20_000) { while (!visible(text)) delay(100) } }
        catch (timeout: TimeoutCancellationException) {
            screenshot("privacy-timeout.png"); throw AssertionError("Missing visible action: $text", timeout)
        }
    }
    @Suppress("DEPRECATION")
    private fun click(text: String) {
        var node = find { it.isVisibleToUser && (it.text?.toString() == text || it.contentDescription?.toString() == text) }
        while (node != null && !node.isClickable) {
            val parent = node.parent; node.recycle(); node = parent
        }
        assertNotNull("Clickable: $text", node)
        try { assertTrue(node!!.performAction(AccessibilityNodeInfo.ACTION_CLICK)) } finally { node?.recycle() }
    }
    @Suppress("DEPRECATION")
    private suspend fun scrollTo(text: String) {
        repeat(120) {
            if (visible(text)) return
            val node = find { it.isScrollable && it.isVisibleToUser }
            val bounds = android.graphics.Rect()
            try { node?.getBoundsInScreen(bounds) } finally { node?.recycle() }
            if (!bounds.isEmpty) {
                // Full-page accessibility scrolls can skip a short heading in an oversized
                // LazyColumn item. Small, overlapping gestures retain every intervening label.
                val x = bounds.exactCenterX()
                val y = bounds.bottom - bounds.height() * .15f
                val distance = bounds.height() * .25f
                val start = android.os.SystemClock.uptimeMillis()
                for (step in 0..6) {
                    val action = if (step == 0) android.view.MotionEvent.ACTION_DOWN else android.view.MotionEvent.ACTION_MOVE
                    val event = android.view.MotionEvent.obtain(start, android.os.SystemClock.uptimeMillis(), action, x, y - distance * step / 6, 0)
                        .apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
                    try { assertTrue("Touch gesture step $step", automation.injectInputEvent(event, true)) } finally { event.recycle() }
                    delay(25)
                }
                // Pause at the end so releasing the finger does not fling past short headings.
                delay(150)
                for (action in listOf(android.view.MotionEvent.ACTION_MOVE, android.view.MotionEvent.ACTION_UP)) {
                    val event = android.view.MotionEvent.obtain(start, android.os.SystemClock.uptimeMillis(), action, x, y - distance, 0)
                        .apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
                    try { assertTrue("Touch release action $action", automation.injectInputEvent(event, true)) } finally { event.recycle() }
                }
            }
            delay(100)
        }
        await(text)
    }
    @Test fun actualSettingsAndWellbeingRoutesShowSavedLanguageAndOfflinePolicyInBothThemes() = runBlocking {
        val preferences = context.appGraph.preferences
        val onboarding = preferences.onboardingComplete
        val lock = preferences.appLockEnabled
        val theme = preferences.appThemeMode
        val settings = ExtrasSettings(context); val old = settings.flow.first()
        org.junit.Assume.assumeTrue("Keep an existing device credential gate and onboarding state intact",
            InstrumentationRegistry.getArguments().getString("preserveUserSecurity") != "true" || onboarding && !lock)
        try {
            preferences.onboardingComplete = true; preferences.appLockEnabled = false
            for ((language, mode) in listOf("en" to AppThemeMode.LIGHT, "hi" to AppThemeMode.AMOLED)) {
                settings.language(language); preferences.appThemeMode = mode
                val local = WellbeingLocales.context(context, language)
                val activity = ActivityScenario.launch(MainActivity::class.java)
                try {
                    val settingsTitle = context.getString(R.string.screen_settings)
                    val wellbeingTitle = context.getString(R.string.wb_home)
                    await(settingsTitle); click(settingsTitle)
                    await(wellbeingTitle); click(wellbeingTitle)
                    await(local.getString(R.string.wb_home))
                    val title = local.getString(R.string.wb_privacy_title)
                    println("Privacy acceptance: $language Wellbeing entry")
                    scrollTo(title); click(title)
                    await(local.getString(R.string.wb_privacy_heading))
                    screenshot("privacy-$language-top.png")
                    scrollTo(local.getString(R.string.wb_privacy_network_heading))
                    scrollTo(local.getString(R.string.wb_privacy_dns))
                    screenshot("privacy-$language-dns.png")
                    scrollTo(local.getString(R.string.wb_privacy_partner))
                    assertTrue(visible(local.getString(R.string.wb_privacy_partner)))
                    scrollTo(local.getString(R.string.wb_privacy_offline))
                    assertTrue(visible(local.getString(R.string.wb_privacy_email)))
                    click(local.getString(R.string.wb_privacy_back))
                    scrollTo(title)
                    assertTrue(automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
                    await(wellbeingTitle)
                    val policyEntry = context.getString(R.string.privacy_settings_policy)
                    scrollTo(policyEntry); click(policyEntry)
                    println("Privacy acceptance: $language Settings entry and recreation")
                    await(local.getString(R.string.wb_privacy_heading))
                    activity.recreate()
                    await(local.getString(R.string.wb_privacy_heading))
                    assertEquals(mode, preferences.appThemeMode)
                    click(local.getString(R.string.wb_privacy_back))
                    await(settingsTitle)
                } finally { activity.close() }
            }
        } finally {
            settings.language(old.language); preferences.onboardingComplete = onboarding
            preferences.appLockEnabled = lock; preferences.appThemeMode = theme
        }
    }
}
