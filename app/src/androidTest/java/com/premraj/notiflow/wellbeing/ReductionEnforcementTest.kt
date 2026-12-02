package com.premraj.notiflow.wellbeing

import android.app.UiAutomation
import android.content.*
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.premraj.notiflow.OptInInstrumentationTest
import com.premraj.notiflow.wellbeing.data.WellbeingEntryPoint
import com.premraj.notiflow.wellbeing.reduction.*
import com.premraj.notiflow.wellbeing.shortvideo.*
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic persisted impressions exercise the real overlay, not third-party detector accuracy. Requires a supported short-video app installed on the target device/emulator. */
@OptInInstrumentationTest
@RunWith(AndroidJUnit4::class)
class ReductionEnforcementTest {
    @Test fun persistedShortCapSurvivesOverlaySamplingLossAndReleasesOnDetectorDisable() = runBlocking {
        val automation = InstrumentationRegistry.getInstrumentation()
            .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = ReductionSettings(context); val shortSettings = ShortSettings(context)
        val original = settings.options.first(); val originalShort = shortSettings.options.first()
        val oldConnected = ShortVideoAccessibilityService.connected.value
        val oldActive = ShortVideoAccessibilityService.activeSurface.value
        val db = EntryPointAccessors.fromApplication(context, WellbeingEntryPoint::class.java).database()
        fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .bufferedReader().use { it.readText().trim() }
        fun find(text: String): AccessibilityNodeInfo? = automation.rootInActiveWindow?.findAccessibilityNodeInfosByText(text)?.firstOrNull()
        suspend fun await(condition: () -> Boolean) { withTimeout(25_000) { while (!condition()) delay(100) } }
        val prior = shell("settings get secure enabled_accessibility_services").takeUnless { it == "null" }.orEmpty()
        val priorEnabled = shell("settings get secure accessibility_enabled")
        val component = "${context.packageName}/com.premraj.notiflow.wellbeing.reduction.ReductionAccessibilityService"
        val targetApp = (listOf(ResourceDetector.YOUTUBE) + VideoDetectors.all.map { it.packageName }).distinct().firstNotNullOfOrNull { candidate ->
            context.packageManager.getLaunchIntentForPackage(candidate)?.let { candidate to it }
        }
        assertNotNull("Synthetic enforcement fixture requires a supported short-video app (e.g., YouTube)", targetApp)
        val (pkg, launch) = targetApp!!
        runCatching { shell("pm grant $pkg android.permission.POST_NOTIFICATIONS") }
        val stamp = System.currentTimeMillis()
        try {
            settings.update { ReductionOptions(enabled = true, limits = listOf(AppLimit(pkg, shorts = 1)), doomThreshold = 0) }
            shortSettings.set("enabled", true)
            ShortVideoAccessibilityService.connected.value = true
            db.shortVideoDao().event(ShortVideoEvent(packageName = pkg, timestamp = stamp, kind = "SHORT", detectorVersion = 2))
            val activeServices = (prior.split(':').filter { it.isNotBlank() && it != component } + component).joinToString(":")
            if (component in prior.split(':') && !ReductionAccessibilityService.connected.value) {
                val withoutComponent = prior.split(':').filter { it.isNotBlank() && it != component }.joinToString(":")
                if (withoutComponent.isEmpty()) shell("settings delete secure enabled_accessibility_services")
                else shell("settings put secure enabled_accessibility_services $withoutComponent")
                delay(200)
            }
            shell("settings put secure enabled_accessibility_services $activeServices")
            shell("settings put secure accessibility_enabled 1")
            await { ReductionAccessibilityService.connected.value }
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            // Supply fresh, confirmed mode metadata until the actual service shows the panel.
            withTimeout(25_000) {
                while (find(context.getString(com.premraj.notiflow.R.string.wb_short_limit_hit)) == null) {
                    ShortVideoAccessibilityService.activeSurface.value = ActiveVideoSurface(pkg, VideoMode.SHORT, System.currentTimeMillis())
                    delay(200)
                }
            }
            ShortVideoAccessibilityService.activeSurface.value = null
            assertFalse(find("Snooze 5 minutes")!!.isEnabled)
            delay(3000) // Exceeds the 2-second sample freshness window.
            assertNotNull("Own overlay must not clear the confirmed cap", find(context.getString(com.premraj.notiflow.R.string.wb_short_limit_hit)))
            await { find("Review my limits")?.isEnabled == true }
            assertTrue(find("Snooze 5 minutes")!!.isEnabled)
            // Revocation/off must release even a latched panel.
            shortSettings.set("enabled", false)
            await { find(context.getString(com.premraj.notiflow.R.string.wb_short_limit_hit)) == null }
            // Re-enabled NORMAL mode must remain usable despite the persisted daily count.
            shortSettings.set("enabled", true)
            ShortVideoAccessibilityService.activeSurface.value = ActiveVideoSurface(pkg, VideoMode.NORMAL, System.currentTimeMillis())
            delay(3000)
            assertNull(find(context.getString(com.premraj.notiflow.R.string.wb_short_limit_hit)))
        } finally {
            // Remove exactly this fixture; preserve all other video history.
            db.openHelper.writableDatabase.execSQL("DELETE FROM short_video_events WHERE packageName = ? AND timestamp = ?", arrayOf<Any>(pkg, stamp))
            settings.update { original }; shortSettings.set("enabled", originalShort.enabled)
            ShortVideoAccessibilityService.connected.value = oldConnected
            ShortVideoAccessibilityService.activeSurface.value = oldActive
            if (prior.isEmpty()) shell("settings delete secure enabled_accessibility_services")
            else shell("settings put secure enabled_accessibility_services $prior")
            shell("settings put secure accessibility_enabled ${if (priorEnabled == "1") "1" else "0"}")
            automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
        }
    }
}
