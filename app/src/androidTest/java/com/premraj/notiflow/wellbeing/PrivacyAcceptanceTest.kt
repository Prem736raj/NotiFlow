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
    private var step = "init"
    @Suppress("DEPRECATION")
    private fun dumpUiSummary(): String {
        val root = automation.rootInActiveWindow ?: return "activeWindow=null"
        val labels = mutableListOf<String>()
        val queue = ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty() && labels.size < 40) {
            val node = queue.removeFirst()
            if (node.isVisibleToUser) {
                val text = node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                val desc = node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                val entry = listOfNotNull(text, desc?.let { "desc=$it" }).joinToString("/")
                if (entry.isNotEmpty()) labels += entry
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::addLast)
            node.recycle()
        }
        while (queue.isNotEmpty()) queue.removeFirst().recycle()
        val pkg = (automation.windows.firstOrNull { it.isActive }?.root ?: automation.rootInActiveWindow)?.let {
            val name = it.packageName?.toString(); it.recycle(); name
        }
        return "step=$step pkg=$pkg visible=${labels.distinct()}"
    }
    private suspend fun await(text: String) {
        try { withTimeout(20_000) { while (!visible(text)) delay(100) } }
        catch (timeout: TimeoutCancellationException) {
            screenshot("privacy-timeout.png")
            throw AssertionError("Missing visible action: $text (${dumpUiSummary()})", timeout)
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
            automation.executeShellCommand("input keyevent 224").close()
            automation.executeShellCommand("wm dismiss-keyguard").close()
            preferences.onboardingComplete = true; preferences.appLockEnabled = false
            for ((language, mode) in listOf("en" to AppThemeMode.LIGHT, "hi" to AppThemeMode.AMOLED)) {
                settings.language(language); preferences.appThemeMode = mode
                val local = WellbeingLocales.context(context, language)
                step = "$language:launch"
                val activity = ActivityScenario.launch(MainActivity::class.java)
                try {
                    val settingsTitle = context.getString(R.string.screen_settings)
                    val wellbeingTitle = context.getString(R.string.wb_home)
                    step = "$language:home-await-settings"
                    await(settingsTitle); click(settingsTitle)
                    step = "$language:settings-await-wellbeing"
                    await(wellbeingTitle); click(wellbeingTitle)
                    step = "$language:wellbeing-await-home"
                    await(local.getString(R.string.wb_home))
                    val title = local.getString(R.string.wb_privacy_title)
                    println("Privacy acceptance: $language Wellbeing entry")
                    step = "$language:wellbeing-open-privacy"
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
                    step = "$language:privacy-back-to-wellbeing"
                    click(local.getString(R.string.wb_privacy_back))
                    scrollTo(title)
                    step = "$language:wellbeing-global-back-to-settings"
                    assertTrue(automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
                    await(wellbeingTitle)
                    val policyEntry = context.getString(R.string.privacy_settings_policy)
                    step = "$language:settings-open-privacy"
                    scrollTo(policyEntry); click(policyEntry)
                    println("Privacy acceptance: $language Settings entry and recreation")
                    await(local.getString(R.string.wb_privacy_heading))
                    step = "$language:privacy-recreate"
                    activity.recreate()
                    await(local.getString(R.string.wb_privacy_heading))
                    assertEquals(mode, preferences.appThemeMode)
                    step = "$language:privacy-back-to-settings"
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
