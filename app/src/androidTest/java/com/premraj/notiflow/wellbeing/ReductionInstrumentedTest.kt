package com.premraj.notiflow.wellbeing

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.content.*
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.premraj.notiflow.R
import com.premraj.notiflow.wellbeing.extras.WellbeingLocales
import com.premraj.notiflow.wellbeing.reduction.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.*

@RunWith(AndroidJUnit4::class)
class ReductionInstrumentedTest {
    @Test fun snoozeStateSurvivesReloadAndThirdGrantIsRefused() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = ReductionSettings(context)
        val pkg = "synthetic.test.${System.nanoTime()}"; val day = LocalDate.now()
        assertTrue(settings.snooze(pkg, day, 1000))
        assertTrue(settings.snooze(pkg, day, 301_000))
        assertFalse(settings.snooze(pkg, day, 601_000))
        assertEquals(SnoozeState(day.toString(), 2, 601_000), settings.snoozeState(pkg))
    }
    @Test fun serviceBindsShowsTenSecondSchedulePauseAndKeepsSnoozeDisabled() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = ReductionSettings(context)
        val original = settings.options.first()
        val local = WellbeingLocales.saved(context)
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).bufferedReader().use { it.readText().trim() }
        val prior = shell("settings get secure enabled_accessibility_services").takeUnless { it == "null" }.orEmpty()
        val priorEnabled = shell("settings get secure accessibility_enabled").takeIf { it == "1" } ?: "0"
        val component = "${context.packageName}/com.premraj.notiflow.wellbeing.reduction.ReductionAccessibilityService"
        val resolvedClock = listOf("com.google.android.deskclock", "com.android.deskclock").firstNotNullOfOrNull { pkg ->
            context.packageManager.getLaunchIntentForPackage(pkg)?.let { pkg to it }
        }
        assertNotNull("This runtime test needs an observed Clock app", resolvedClock)
        val (clock, launch) = resolvedClock!!
        suspend fun await(label: String, condition: () -> Boolean) {
            withTimeout(20_000) { while (!condition()) delay(100) }
            assertTrue(label, condition())
        }
        fun find(text: String): AccessibilityNodeInfo? {
            val root = automation.rootInActiveWindow ?: return null
            val found = root.findAccessibilityNodeInfosByText(text).firstOrNull()
            @Suppress("DEPRECATION")
            root.recycle()
            return found
        }
        try {
            val minute = LocalTime.now().let { it.hour * 60 + it.minute }
            settings.update { ReductionOptions(enabled = true, focus = FocusSchedule("Focus", true,
                (minute + 1439) % 1440, (minute + 3) % 1440, (1..7).toSet(), setOf(clock))) }
            val activeServices = (prior.split(':').filter { it.isNotBlank() && it != component } + component).joinToString(":")
            if (component in prior.split(':') && !ReductionAccessibilityService.connected.value) {
                val withoutComponent = prior.split(':').filter { it.isNotBlank() && it != component }.joinToString(":")
                if (withoutComponent.isEmpty()) shell("settings delete secure enabled_accessibility_services")
                else shell("settings put secure enabled_accessibility_services $withoutComponent")
                delay(200)
            }
            shell("settings put secure enabled_accessibility_services $activeServices")
            shell("settings put secure accessibility_enabled 1")
            await("Service connected") { ReductionAccessibilityService.connected.value }
            val service = context.getSystemService(AccessibilityManager::class.java).getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .first { it.resolveInfo.serviceInfo.name.endsWith("ReductionAccessibilityService") }
            assertEquals(0, service.capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT)
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            await("Focus pause shown") { find(local.getString(R.string.wb_focus_time)) != null }
            assertFalse(find(local.getString(R.string.wb_snooze))!!.isEnabled)
            assertFalse(find(local.getString(R.string.wb_review_limits))!!.isEnabled)
            await("Ten-second pause completes") { find(local.getString(R.string.wb_review_limits))?.isEnabled == true }
            assertFalse(find(local.getString(R.string.wb_snooze_unavailable))!!.isEnabled)
            assertTrue(find(local.getString(R.string.wb_break_home))!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("Overlay closes on Home") { find(local.getString(R.string.wb_pause_complete)) == null }
        } finally {
            settings.update { original }
            if (prior.isEmpty() || prior == "''") shell("settings delete secure enabled_accessibility_services")
            else shell("settings put secure enabled_accessibility_services $prior")
            shell("settings put secure accessibility_enabled $priorEnabled")
            automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
        }
    }
}
